package com.handroid.app

import android.content.Context
import android.media.*
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.roundToInt

private fun t(a: String, b: String) = if (Look.isTurkish()) a else b

object Adaptive {
    var on by mutableStateOf(false)
    var lossless by mutableStateOf(true)
    var percent by mutableFloatStateOf(50f)
    var audio by mutableStateOf("Önerilen")
    var abr by mutableStateOf("128")
    val active get() = Opt.presetMode && on

    class Source(val bytes: Long, val seconds: Double, val mime: String, val video: Double, val audio: Double, val side: Int,
                 val width: Int, val height: Int, val fps: Double)

    fun read(context: Context, uri: Uri): Source {
        val bytes = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { if (it.moveToFirst()) it.getLong(0) else 0L }
        }.getOrNull() ?: 0L
        var us = 0L; var mime = ""; var audio = 0.0; var side = 0
        var width = 1920; var height = 1080; var fps = 30.0
        val x = MediaExtractor()
        runCatching {
            x.setDataSource(context, uri, null)
            for (i in 0 until x.trackCount) {
                val f = x.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (f.containsKey(MediaFormat.KEY_DURATION)) us = maxOf(us, f.getLong(MediaFormat.KEY_DURATION))
                if (m.startsWith("video/") && mime.isEmpty()) {
                    mime = m
                    width = f.getInteger(MediaFormat.KEY_WIDTH); height = f.getInteger(MediaFormat.KEY_HEIGHT)
                    side = minOf(width, height)
                    if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) fps = runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }
                        .getOrElse { f.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }
                }
                if (m.startsWith("audio/") && audio == 0.0)
                    audio = if (f.containsKey(MediaFormat.KEY_BIT_RATE)) f.getInteger(MediaFormat.KEY_BIT_RATE).toDouble() else 128000.0
            }
        }
        x.release()
        val seconds = us / 1e6
        val total = if (seconds > 0) bytes * 8 / seconds else 0.0
        return Source(bytes, seconds, mime, (total - audio).coerceAtLeast(0.0), audio, side, width, height, fps)
    }

    // Aynı görüntü için gereken bit hızı oranı (H.264 = 1). Yaklaşık değerlerdir.
    private fun cost(mime: String) = when (mime) {
        "video/hevc" -> 0.65; "video/av01" -> 0.55; "video/x-vnd.on2.vp9" -> 0.7
        "video/avc" -> 1.0; else -> 1.4
    }

    fun target(s: Source): Double = videoBps(s, settings(s))

    private fun videoBps(s: Source, e: EncodeSettings): Double {
        if (!active) return e.videoBitrateKbps?.let { it * 1000.0 }
            ?: (Encoder.rfKbps(s.width.toDouble(), s.height.toDouble(), s.fps, s.video + s.audio, e) * 1000.0)
        val ratio = cost(e.videoCodec.mime) / cost(s.mime) * (if (e.hardware) 1.25 else 1.0)
        return if (lossless) s.video * minOf(ratio, 1.0) else s.video * (1 - percent / 100.0)
    }

    fun settings(s: Source): EncodeSettings {
        val base = Opt.settings()
        if (!active || s.video <= 0) return base
        val webm = base.container == Container.WEBM
        val codec = when {
            webm || audio == "Opus" -> AudioCodec.OPUS
            audio == "AAC" -> AudioCodec.AAC
            else -> AudioCodec.COPY
        }
        return base.copy(
            videoBitrateKbps = (videoBps(s, base) / 1000).roundToInt().coerceAtLeast(100),
            maxShortSide = null, videoFilters = emptyList(), audioFilters = emptyList(),
            audioCodec = codec, audioBitrateKbps = if (codec == AudioCodec.COPY) null else abr.toInt(),
            channels = null, sampleRate = null
        )
    }

    fun estimate(s: Source): Long {
        val e = settings(s)
        val a = when (e.audioCodec) {
            AudioCodec.NONE -> 0.0
            AudioCodec.COPY -> s.audio
            else -> (e.audioBitrateKbps ?: 128) * 1000.0
        }
        return ((videoBps(s, e) + a) * s.seconds / 8).toLong()
    }
}

fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_000_000.0)

@Composable
fun SizeBox(videos: List<Uri>) {
    if (videos.isEmpty()) return
    val context = LocalContext.current
    val sources by produceState(emptyList<Adaptive.Source>(), videos) {
        value = withContext(Dispatchers.IO) { videos.map { Adaptive.read(context, it) } }
    }
    if (sources.isEmpty()) return
    val input = sources.sumOf { it.bytes }
    val output = sources.sumOf { Adaptive.estimate(it) }
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp)) {
            Text(t("Girilen ${mb(input)} → tahmini ${mb(output)}", "Input ${mb(input)} → about ${mb(output)}"), fontWeight = FontWeight.Bold)
            sources.singleOrNull()?.let {
                val from = "%.2f".format(it.video / 1e6)
                val to = "%.2f".format(Adaptive.target(it) / 1e6)
                val codec = it.mime.substringAfter('/').uppercase()
                Text(t("Görüntü: $codec $from Mb/s → $to Mb/s", "Video: $codec $from Mb/s → $to Mb/s"))
            }
            if (!Adaptive.active && !Opt.byBitrate && !Opt.hardware)
                Text(t("Yazılım RF modunda kaba tahmindir", "Rough estimate for software RF"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (input > 0) {
                val saving = ((input - output) * 100.0 / input).roundToInt()
                Text(if (saving >= 0) t("Yaklaşık %$saving küçülme", "About $saving% smaller")
                else t("Yaklaşık %${-saving} büyüme", "About ${-saving}% larger"), color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun AdaptivePanel() {
    var open by remember { mutableStateOf(false) }
    Expander(t("Uyarlanabilir mod", "Adaptive mode"), if (Adaptive.on) t("Açık", "On") else "", open, { open = !open }) {
        Toggle(t("Uyarlanabilir modu kullan", "Use adaptive mode"), Adaptive.on) { Adaptive.on = it }
        if (!Adaptive.on) return@Expander
        Text("Video", fontWeight = FontWeight.Bold)
        Chips(listOf("H.264", "H.265", "AV1"), Opt.codec) { Opt.codec = it; if (Opt.format == "WebM") Opt.format = "MP4" }
        if (remember(Opt.codec) { Encoder.hasHardware(Opt.videoCodec) })
            Toggle(t("Donanım kodlayıcı", "Hardware encoder"), Opt.hardware) { Opt.hardware = it }
        Chips(listOf("K", "S"), if (Adaptive.lossless) "K" else "S", label = {
            if (it == "K") t("Kayıpsız görünüm", "Visually lossless") else t("Sıkıştır", "Compress")
        }) { Adaptive.lossless = it == "K" }
        if (!Adaptive.lossless) {
            Text(t("%${Adaptive.percent.roundToInt()} sıkıştırma", "${Adaptive.percent.roundToInt()}% compression"))
            Slider(Adaptive.percent, { Adaptive.percent = it }, valueRange = 10f..90f)
        }
        Text(t("Ses", "Audio"), fontWeight = FontWeight.Bold)
        Chips(listOf("Önerilen", "AAC", "Opus"), Adaptive.audio, label = { if (it == "Önerilen") t(it, "Recommended") else it }) { Adaptive.audio = it }
        if (Adaptive.audio != "Önerilen") Chips(listOf("96", "128", "192", "256"), Adaptive.abr, label = { "$it kbps" }) { Adaptive.abr = it }
    }
}
