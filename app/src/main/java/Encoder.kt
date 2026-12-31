package com.handroid.app

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File

// Kodlama motoru. Arayüz bunun yalnızca bir kısmını kullanır;
// gelişmiş mod aynı sınıfa daha fazla alan doldurarak bağlanır.

enum class Container(val ext: String, val mime: String) {
    MP4("mp4", "video/mp4"),
    MKV("mkv", "video/x-matroska"),
    WEBM("webm", "video/webm")
}

enum class VideoCodec(val encoder: String, val maxCrf: Float, val mime: String = "") {
    H264("libx264", 51f, "video/avc"),
    H265("libx265", 51f, "video/hevc"),
    AV1("libsvtav1", 63f, "video/av01"),
    VP9("libvpx-vp9", 63f, "video/x-vnd.on2.vp9"),
    VP8("libvpx", 63f, "video/x-vnd.on2.vp8"),
    COPY("copy", 0f)
}

enum class AudioCodec(val encoder: String) {
    COPY("copy"), AAC("aac"), OPUS("libopus"), MP3("libmp3lame"),
    VORBIS("libvorbis"), AC3("ac3"), FLAC("flac"), NONE("")
}

data class EncodeSettings(
    val container: Container = Container.MP4,
    // Video
    val hardware: Boolean = false,      // telefonun donanım kodlayıcısı (MediaCodec)
    val videoCodec: VideoCodec = VideoCodec.H265,
    val crf: Float = 22f,               // her ara değer (22.5 gibi) geçerli
    val videoBitrateKbps: Int? = null,  // verilirse CRF yerine kullanılır
    val preset: String = "medium",      // x264/x265: ultrafast ... placebo
    val cpuUsed: Int = 6,               // VP9: 0 (yavaş) ... 8 (hızlı)
    val svtPreset: Int = 8,             // SVT-AV1: 0 (yavaş) ... 13 (hızlı)
    val tune: String? = null,
    val profile: String? = null,
    val level: String? = null,
    val pixelFormat: String? = null,    // yuv420p, yuv420p10le ...
    val maxShortSide: Int? = null,      // 2160, 1440, 1080, 720, 480 ... null = orijinal
    val width: Int? = null,
    val height: Int? = null,
    val fps: String? = null,            // "30", "24000/1001" ...
    val videoFilters: List<String> = emptyList(),
    // Ses
    val audioCodec: AudioCodec = AudioCodec.COPY,
    val audioBitrateKbps: Int? = null,
    val sampleRate: Int? = null,
    val channels: Int? = null,
    val audioFilters: List<String> = emptyList(),
    // Diğer
    val startSeconds: Double? = null,
    val durationSeconds: Double? = null,
    val allAudioTracks: Boolean = false, // kapalıyken yalnızca ilk ses parçası
    val keepSubtitles: Boolean = false, // yalnızca MKV
    val keepMetadata: Boolean = true,
    val extraArgs: List<String> = emptyList()
)

object Encoder {

    fun hasHardware(codec: VideoCodec): Boolean =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            val real = if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated
            else !info.name.startsWith("OMX.google.") && !info.name.startsWith("c2.android.")
            info.isEncoder && real && info.supportedTypes.any { it.equals(codec.mime, ignoreCase = true) }
        }

    // Donanım H.265 10 bit: çip hem Main10'u hem P010 girişini desteklemeli
    fun hasHardware10Bit(): Boolean =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && !info.name.startsWith("OMX.google.") && !info.name.startsWith("c2.android.") &&
                    info.supportedTypes.any { it.equals("video/hevc", true) } &&
                    info.getCapabilitiesForType("video/hevc").let { c ->
                        54 in c.colorFormats && c.profileLevels.any { it.profile == 2 }
                    }
        }

    fun buildArgs(context: Context, input: Uri, outputPath: String, s: EncodeSettings): Array<String> {
        val a = mutableListOf("-hide_banner", "-y")
        s.startSeconds?.let { a += listOf("-ss", it.toString()) }
        a += listOf("-i", FFmpegKitConfig.getSafParameterForRead(context, input))
        s.durationSeconds?.let { a += listOf("-t", it.toString()) }

        a += listOf("-map", "0:v:0")
        if (s.audioCodec != AudioCodec.NONE) a += listOf("-map", if (s.allAudioTracks) "0:a?" else "0:a:0?")
        if (s.keepSubtitles && s.container == Container.MKV) a += listOf("-map", "0:s?", "-c:s", "copy")

        if (s.hardware && s.videoCodec != VideoCodec.COPY) hardwareVideo(a, s, context, input)
        else video(a, s)
        audio(a, s, context, input)

        if (s.keepMetadata) a += listOf("-map_metadata", "0")
        else a += listOf("-map_metadata", "-1", "-map_chapters", "-1")

        if (s.container == Container.MP4) {
            a += listOf("-movflags", "+faststart")
        }
        a += s.extraArgs
        a += outputPath
        return a.toTypedArray()
    }

    // Donanım H.265 çıktısındaki ara tam kareleri işaretler (bkz. HevcFix).
    // Düzeltilmiş dosyayı, gerek yoksa veya olmazsa eldekini döndürür.
    fun fixSeeking(context: Context, input: Uri, encoded: File, s: EncodeSettings): File {
        if (!s.hardware || s.videoCodec != VideoCodec.H265) return encoded
        val raw = File(context.cacheDir, "raw.hevc")
        val patched = File(context.cacheDir, "patched.hevc")
        val result = File(context.cacheDir, "fixed.${s.container.ext}")
        fun run(vararg args: String) =
            ReturnCode.isSuccess(FFmpegKit.executeWithArguments(arrayOf("-hide_banner", "-y", *args)).getReturnCode())
        try {
            if (!run("-i", encoded.path, "-map", "0:v:0", "-c", "copy", "-bsf:v", "hevc_mp4toannexb", raw.path)) return encoded
            if (HevcFix.patch(raw, patched) <= 0) return encoded
            val fps = s.fps ?: sourceFps(context, input).toString()
            val args = mutableListOf("-r", fps, "-i", patched.path, "-i", encoded.path,
                "-map", "0:v", "-map", "1:a?", "-map", "1:s?", "-c", "copy",
                "-map_metadata", "1", "-map_chapters", "1",
                // Ham akışta zaman damgası yok; kare sırasından yazılır
                "-bsf:v", "setts=ts=N/($fps*TB)")
            if (s.container == Container.MP4) args += listOf("-tag:v", "hvc1", "-movflags", "+faststart")
            args += result.path
            return if (run(*args.toTypedArray())) result else encoded
        } finally {
            raw.delete()
            patched.delete()
        }
    }

    private fun video(a: MutableList<String>, s: EncodeSettings) {
        val codec = s.videoCodec
        a += listOf("-c:v", codec.encoder)
        if (codec == VideoCodec.COPY) return

        val bitrate = s.videoBitrateKbps
        val crf = s.crf.coerceIn(0f, codec.maxCrf)
        // SVT-AV1 ve libvpx yalnızca tam sayı CRF alır
        val whole = crf.toInt().toString()
        when (codec) {
            VideoCodec.H264, VideoCodec.H265 -> {
                a += listOf("-preset", s.preset)
                if (bitrate != null) a += listOf("-b:v", "${bitrate}k") else a += listOf("-crf", crf.toString())
            }
            VideoCodec.AV1 -> {
                a += listOf("-preset", s.svtPreset.coerceIn(0, 13).toString())
                if (bitrate != null) a += listOf("-b:v", "${bitrate}k") else a += listOf("-crf", whole)
            }
            VideoCodec.VP9 -> {
                a += listOf("-cpu-used", s.cpuUsed.coerceIn(0, 8).toString(), "-row-mt", "1")
                if (bitrate != null) a += listOf("-b:v", "${bitrate}k") else a += listOf("-crf", whole, "-b:v", "0")
            }
            VideoCodec.VP8 -> {
                if (bitrate != null) a += listOf("-b:v", "${bitrate}k")
                else a += listOf("-crf", whole.toInt().coerceAtLeast(4).toString(), "-b:v", "20M")
            }
            VideoCodec.COPY -> Unit
        }
        s.tune?.let { a += listOf("-tune", it) }
        s.profile?.let { a += listOf("-profile:v", it) }
        s.level?.let { a += listOf("-level", it) }
        // H.264 her oynatıcıda açılsın diye varsayılan 8 bit 4:2:0
        val pixel = s.pixelFormat ?: if (codec == VideoCodec.H264) "yuv420p" else null
        pixel?.let { a += listOf("-pix_fmt", it) }
        if (codec == VideoCodec.H265 && s.container == Container.MP4) a += listOf("-tag:v", "hvc1")
        s.fps?.let { a += listOf("-r", it) }

        filters(a, s)
    }

    private fun filters(a: MutableList<String>, s: EncodeSettings) {
        val filters = mutableListOf<String>()
        val short = s.maxShortSide
        if (s.width != null || s.height != null) {
            filters += "scale=${s.width ?: -2}:${s.height ?: -2}"
        } else if (short != null) {
            // Kısa kenarı sınırlar (dikey videoda da doğru), asla büyütmez
            filters += "scale='if(gt(iw,ih),-2,trunc(min(iw,$short)/2)*2)':" +
                    "'if(gt(iw,ih),trunc(min(ih,$short)/2)*2,-2)'"
        }
        filters += s.videoFilters
        if (filters.isNotEmpty()) a += listOf("-vf", filters.joinToString(","))
    }

    // Donanım kodlayıcıda CRF yok: RF değeri yaklaşık bir bit hızına çevrilir
    private fun hardwareVideo(a: MutableList<String>, s: EncodeSettings, context: Context, input: Uri) {
        val name = when (s.videoCodec) {
            VideoCodec.H264 -> "h264_mediacodec"
            VideoCodec.H265 -> "hevc_mediacodec"
            VideoCodec.AV1 -> "av1_mediacodec"
            VideoCodec.VP9 -> "vp9_mediacodec"
            else -> "vp8_mediacodec"
        }
        val kbps = s.videoBitrateKbps ?: estimateKbps(context, input, s)
        // Sabit kare hızı ve saniyede bir anahtar kare: ileri sarmada takılmayı önlemek için
        val fps = s.fps?.toDoubleOrNull() ?: sourceFps(context, input)
        val gop = Math.round(fps).toInt()
        val tenBit = s.videoCodec == VideoCodec.H265 && s.pixelFormat == "yuv420p10le" && hasHardware10Bit()
        a += listOf("-c:v", name, "-b:v", "${kbps}k", "-pix_fmt", if (tenBit) "p010le" else "nv12")
        if (tenBit) a += listOf("-profile:v", "main10")
        a += listOf("-g", gop.toString(), "-bf", "0", "-force_key_frames", "expr:gte(t,n_forced*1)")
        a += listOf("-fps_mode", "cfr", "-r", s.fps ?: fps.toString())
        if (s.videoCodec == VideoCodec.H265 && s.container == Container.MP4) a += listOf("-tag:v", "hvc1")
        filters(a, s)
    }

    private fun sourceFps(context: Context, input: Uri): Double {
        val extractor = MediaExtractor()
        val fps = try {
            extractor.setDataSource(context, input, null)
            val video = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .first { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            try {
                video.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble()
            } catch (e: ClassCastException) {
                video.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble()
            }
        } catch (e: Exception) {
            30.0
        } finally {
            extractor.release()
        }
        return if (fps in 1.0..240.0) fps else 30.0
    }

    private fun estimateKbps(context: Context, input: Uri, s: EncodeSettings): Int {
        var w = 1920.0
        var h = 1080.0
        var fps = 30.0
        var source = 0.0
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, input, null)
            val video = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            if (video != null) {
                w = video.getInteger(MediaFormat.KEY_WIDTH).toDouble()
                h = video.getInteger(MediaFormat.KEY_HEIGHT).toDouble()
                if (video.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    fps = try {
                        video.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble()
                    } catch (e: ClassCastException) {
                        video.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble()
                    }
                }
            }
        } catch (e: Exception) {
            // okunamazsa 1080p30 varsayılır
        } finally {
            extractor.release()
        }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, input)
            source = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toDoubleOrNull() ?: 0.0
        } catch (e: Exception) {
            source = 0.0
        } finally {
            retriever.release()
        }
        return rfKbps(w, h, fps, source, s)
    }

    // Donanım kodlayıcının RF'den bit hızı hesabı; boyut tahmini de bunu kullanır
    fun rfKbps(width: Double, height: Double, rate: Double, source: Double, s: EncodeSettings): Int {
        var w = width
        var h = height
        var fps = rate
        val limit = s.maxShortSide
        if (limit != null && minOf(w, h) > limit) {
            val scale = limit / minOf(w, h)
            w *= scale
            h *= scale
        }
        s.fps?.toDoubleOrNull()?.let { fps = it }
        val bitsPerPixel = when (s.videoCodec) {
            VideoCodec.H264, VideoCodec.VP8 -> 0.12
            VideoCodec.AV1 -> 0.06
            else -> 0.08
        } * Math.pow(2.0, (22.0 - s.crf) / 6.0)
        var kbps = w * h * fps * bitsPerPixel / 1000
        // Kaynaktan büyük dosya üretmesin
        if (source > 0) kbps = minOf(kbps, source / 1000)
        return kbps.toInt().coerceAtLeast(200)
    }

    private fun audio(a: MutableList<String>, s: EncodeSettings, context: Context, input: Uri) {
        var codec = s.audioCodec
        if (codec == AudioCodec.NONE) {
            a += "-an"
            return
        }
        // Kaynağın sesi kapsayıcıya kopyalanamıyorsa yeniden kodla
        if (s.container == Container.WEBM && codec != AudioCodec.VORBIS) codec = AudioCodec.OPUS
        if (s.container == Container.MP4 && codec == AudioCodec.COPY && !fitsMp4(context, input)) codec = AudioCodec.AAC

        a += listOf("-c:a", codec.encoder)
        if (codec == AudioCodec.COPY) return
        if (codec != AudioCodec.FLAC) {
            val fallback = if (codec == AudioCodec.OPUS) 128 else 160
            a += listOf("-b:a", "${s.audioBitrateKbps ?: fallback}k")
        }
        s.sampleRate?.let { a += listOf("-ar", it.toString()) }
        s.channels?.let { a += listOf("-ac", it.toString()) }
        // Düzeni belirsiz ("2 channels") parçaları AAC, Opus ise bazı 5.1 (side) düzenlerini kabul etmez
        val af = s.audioFilters.toMutableList()
        if (s.channels == null) af += "aformat=channel_layouts=7.1|5.1|stereo|mono"
        if (af.isNotEmpty()) a += listOf("-af", af.joinToString(","))
    }

    private fun fitsMp4(context: Context, input: Uri): Boolean {
        val ok = setOf("audio/mp4a-latm", "audio/mpeg", "audio/ac3", "audio/eac3", "audio/opus", "audio/flac")
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, input, null)
            (0 until extractor.trackCount)
                .mapNotNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
                .filter { it.startsWith("audio/") }
                .all { it in ok }
        } catch (e: Exception) {
            false
        } finally {
            extractor.release()
        }
    }
}
