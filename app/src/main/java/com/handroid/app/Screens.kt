// SPDX-License-Identifier: GPL-3.0-or-later
package com.handroid.app

import android.content.Context
import android.media.*
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlin.math.roundToInt

private fun t(a: String, b: String) = if (Look.isTurkish()) a else b
private val speeds = listOf("ultrafast", "superfast", "veryfast", "faster", "fast", "medium", "slow", "slower", "veryslow")

object Opt {
    var format by mutableStateOf("MP4"); var codec by mutableStateOf("H.265"); var hardware by mutableStateOf(false)
    var size by mutableStateOf("Orijinal"); var custom by mutableStateOf("540"); var scaler by mutableStateOf("bicubic")
    var fps by mutableStateOf(""); var pix by mutableStateOf(""); var speed by mutableStateOf("medium"); var svt by mutableStateOf("8")
    var tune by mutableStateOf(""); var byBitrate by mutableStateOf(false); var rf by mutableFloatStateOf(22f)
    var bitrate by mutableStateOf("4000")
    var deint by mutableStateOf(false); var denoise by mutableStateOf(false); var sharpen by mutableStateOf(false)
    var rotate by mutableStateOf("")
    var audio by mutableStateOf("Kopyala"); var abr by mutableStateOf(""); var channels by mutableStateOf(""); var rate by mutableStateOf("")
    var louder by mutableStateOf("0"); var normalize by mutableStateOf(false)
    var subtitles by mutableStateOf(false); var allAudio by mutableStateOf(false); var keep by mutableStateOf(true); var extra by mutableStateOf("")
    var presetMode by mutableStateOf(false); var preset by mutableStateOf("")

    val videoCodec get() = if (format == "WebM" || codec == "AV1") VideoCodec.AV1 else if (codec == "H.264") VideoCodec.H264 else VideoCodec.H265

    fun use(name: String, f: String, c: String, q: Float, s: String) {
        format = f; codec = c; rf = q; size = s; preset = name
        hardware = false; byBitrate = false; fps = ""; pix = ""; speed = "medium"; svt = "8"; tune = ""
        deint = false; denoise = false; sharpen = false; rotate = ""
        audio = "Kopyala"; abr = ""; channels = ""; rate = ""; louder = "0"; normalize = false; allAudio = false
    }

    fun settings(): EncodeSettings {
        val vc = videoCodec
        val a = when {
            format == "WebM" || audio == "Opus" -> AudioCodec.OPUS
            audio == "AAC" -> AudioCodec.AAC
            audio == "Kapalı" -> AudioCodec.NONE
            else -> AudioCodec.COPY
        }
        val video = buildList {
            if (deint) add("yadif")
            if (denoise) add("hqdn3d")
            if (sharpen) add("unsharp")
            if (rotate.isNotEmpty()) add(rotate)
        }
        val sound = buildList {
            if (louder != "0") add("volume=${louder}dB")
            if (normalize) add("loudnorm")
        }
        val scale = if (size == "Orijinal") emptyList() else listOf("-sws_flags", scaler)
        return EncodeSettings(
            container = when (format) { "MKV" -> Container.MKV; "WebM" -> Container.WEBM; else -> Container.MP4 },
            videoCodec = vc, hardware = hardware && Encoder.hasHardware(vc), crf = rf,
            videoBitrateKbps = if (byBitrate) bitrate.toIntOrNull()?.takeIf { it > 0 } else null,
            preset = speed, svtPreset = svt.toInt(),
            tune = tune.takeIf { it.isNotEmpty() && vc != VideoCodec.AV1 && !(vc == VideoCodec.H265 && it == "film") },
            pixelFormat = pix.ifEmpty { null },
            maxShortSide = when (size) { "Orijinal" -> null; "Özel" -> custom.toIntOrNull()?.takeIf { it >= 2 }; else -> size.dropLast(1).toInt() },
            fps = fps.ifEmpty { null }, videoFilters = video,
            audioCodec = a, audioBitrateKbps = abr.toIntOrNull(), channels = channels.toIntOrNull(), sampleRate = rate.toIntOrNull(),
            audioFilters = if (a == AudioCodec.COPY) emptyList() else sound,
            allAudioTracks = allAudio, keepSubtitles = subtitles && format == "MKV", keepMetadata = keep,
            extraArgs = scale + extra.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        )
    }
}

private fun probe(context: Context, uri: Uri): List<Pair<String, String>> = runCatching {
    val rows = mutableListOf<Pair<String, String>>()
    MediaMetadataRetriever().let { r ->
        r.setDataSource(context, uri)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let {
            val s = it / 1000
            rows += t("Süre", "Duration") to "%02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
        }
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.let {
            rows += t("Toplam bit hızı", "Container bitrate") to "%.2f Mb/s".format(it / 1e6)
        }
        r.release()
    }
    val x = MediaExtractor()
    x.setDataSource(context, uri, null)
    for (i in 0 until x.trackCount) {
        val f = x.getTrackFormat(i)
        val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
        fun num(k: String) = runCatching { f.getInteger(k) }.getOrNull()
        val video = mime.startsWith("video/")
        if (!video && !mime.startsWith("audio/")) continue
        rows += (if (video) t("Video akışı", "Video stream") else t("Ses akışı", "Audio stream")) to ""
        rows += "Codec" to mime.substringAfter('/')
        if (video) {
            rows += t("Boyut", "Dimensions") to "${num(MediaFormat.KEY_WIDTH)}×${num(MediaFormat.KEY_HEIGHT)}"
            num(MediaFormat.KEY_FRAME_RATE)?.let { rows += t("Kare hızı", "Frame rate") to "$it fps" }
            num("color-standard")?.let { rows += t("Renk uzayı", "Color space") to when (it) { 1 -> "bt709"; 6 -> "bt2020"; else -> "bt601" } }
        } else {
            num(MediaFormat.KEY_CHANNEL_COUNT)?.let { rows += t("Kanal", "Channels") to "$it" }
            num(MediaFormat.KEY_SAMPLE_RATE)?.let { rows += t("Örnekleme", "Sample rate") to "${it / 1000f} kHz" }
        }
        num(MediaFormat.KEY_BIT_RATE)?.let { rows += t("Bit hızı", "Bitrate") to "${it / 1000} kb/s" }
    }
    x.release()
    rows
}.getOrDefault(emptyList())

@Composable
fun SourceInfo(uri: Uri) {
    val context = LocalContext.current
    val rows by produceState(emptyList<Pair<String, String>>(), uri) { value = withContext(Dispatchers.IO) { probe(context, uri) } }
    rows.forEach { (k, v) ->
        if (v.isEmpty()) Text(k, fontWeight = FontWeight.Bold)
        else Row(Modifier.fillMaxWidth()) { Text(k, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant); Text(v) }
    }
}

@Composable
fun Expander(title: String, value: String = "", open: Boolean, onToggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val turn by animateFloatAsState(if (open) 180f else 0f, spring(0.6f, 400f), label = "arrow")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold)
            Text(value, Modifier.padding(end = 10.dp))
            Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), Alignment.Center) {
                Icon(chevronDown, null, Modifier.size(22.dp).graphicsLayer { rotationZ = turn })
            }
        }
        AnimatedVisibility(open, enter = expandVertically(spring(0.7f, 400f)) + slideInVertically { -it / 4 } + fadeIn(),
            exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(14.dp, 0.dp, 14.dp, 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

private val chevronDown = lineIcon("M6 9l6 6l6-6")

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Expander(title, "", open, { open = !open }, content)
}

// Seçenek listesi aynı animasyonla yerinde açılır
@Composable
private fun Pick(title: String, options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Expander(title, options.firstOrNull { it.first == value }?.second ?: "", open, { open = !open }) {
        options.forEach { (k, label) ->
            Text(label, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if (k == value) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { onPick(k); open = false }.padding(12.dp))
        }
    }
}

private fun same(vararg v: String) = v.map { it to it }

@Composable
private fun QualitySlider(value: Float, max: Float, onChange: (Float) -> Unit) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val main = MaterialTheme.colorScheme.primary
    val knob = MaterialTheme.colorScheme.onSurface
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    val shown = value.coerceIn(0f, max)
    fun at(x: Float, width: Int, edge: Float) = ((x - edge) / (width - 2 * edge) * max * 2).roundToInt().coerceIn(0, (max * 2).toInt()) / 2f

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(t("Kalite", "Quality factor"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
        Text("RF " + if (shown % 1f == 0f) shown.toInt().toString() else shown.toString(),
            Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).padding(14.dp, 6.dp),
            color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.ExtraBold)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ onChange((shown - 0.5f).coerceAtLeast(0f)) }) { Text("−", fontSize = 30.sp, color = Color(0xFFD93A2B)) }
        Canvas(Modifier.weight(1f).height(44.dp)
            .pointerInput(max) { detectTapGestures { onChange(at(it.x, size.width, 11.dp.toPx())) } }
            .pointerInput(max) { detectHorizontalDragGestures { c, _ -> c.consume(); onChange(at(c.position.x, size.width, 11.dp.toPx())) } }) {
            val edge = 11.dp.toPx()
            val y = size.height / 2
            val here = Offset(edge + (size.width - 2 * edge) * shown / max, y)
            drawLine(track, Offset(edge, y), Offset(size.width - edge, y), 6.dp.toPx(), StrokeCap.Round)
            drawLine(main, Offset(edge, y), here, 6.dp.toPx(), StrokeCap.Round)
            drawCircle(main, 11.dp.toPx(), here)
            drawCircle(knob, 8.dp.toPx(), here)
        }
        TextButton({ onChange((shown + 0.5f).coerceAtMost(max)) }) { Text("+", fontSize = 28.sp, color = Color(0xFF43A047)) }
    }
    Row(Modifier.fillMaxWidth()) {
        Text(t("En iyi kalite", "Best quality"), Modifier.weight(1f), color = faint)
        Text(t("En küçük", "Smallest"), color = faint)
    }
}

@Composable
fun FormatTab() {
    Toggle(t("Basit mod", "Simple mode"), Opt.presetMode) { Opt.presetMode = it }
    AnimatedContent(Opt.presetMode, label = "preset") { easy ->
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (easy) { AdaptivePanel(); PresetList() } else Detailed()
        }
    }
}

@Composable
private fun Detailed() {
    val auto = "" to t("Otomatik", "Auto")
    val source = "" to t("Kaynakla aynı", "Same as source")
    Section(t("Genel", "General")) {
        Chips(listOf("MP4", "MKV", "WebM"), Opt.format) { Opt.format = it }
        Text(t("Ön ayarlar", "Presets"), fontWeight = FontWeight.Bold)
        PresetList()
    }
    Section("Video") {
        val vc = Opt.videoCodec
        Text(t("Çözünürlük", "Resolution"))
        Chips(listOf("Orijinal", "1080p", "720p", "480p", "Özel"), Opt.size) { Opt.size = it }
        if (Opt.size == "Özel") OutlinedTextField(Opt.custom, { Opt.custom = it }, label = { Text(t("Kısa kenar (piksel)", "Short side (px)")) })
        if (Opt.size != "Orijinal") Pick(t("Ölçekleme", "Scaling"), same("bicubic", "bilinear", "lanczos"), Opt.scaler) { Opt.scaler = it }
        Pick(t("Kare hızı", "Framerate"), listOf(source, "24000/1001" to "23.976", "24" to "24", "25" to "25",
            "30000/1001" to "29.97", "30" to "30", "50" to "50", "60" to "60"), Opt.fps) { Opt.fps = it }
        Pick(t("Video kodlayıcı", "Video encoder"), if (Opt.format == "WebM") same("AV1") else same("H.264", "H.265", "AV1"),
            if (Opt.format == "WebM") "AV1" else Opt.codec) { Opt.codec = it }
        val canHardware = remember(vc) { Encoder.hasHardware(vc) }
        Text(t("Kodlama yöntemi", "Encoding method"))
        Chips(if (canHardware) listOf("Yazılım", "Donanım") else listOf("Yazılım"),
            if (canHardware && Opt.hardware) "Donanım" else "Yazılım",
            label = { if (it == "Donanım") t(it, "Hardware") else t(it, "Software") }) { Opt.hardware = it == "Donanım" }
        if (canHardware && Opt.hardware && vc == VideoCodec.H265 && remember { Encoder.hasHardware10Bit() }) {
            Pick(t("Piksel biçimi", "Pixel format"), listOf(auto, "yuv420p" to "8 bit", "yuv420p10le" to "10 bit"), Opt.pix) { Opt.pix = it }
        }
        if (!(canHardware && Opt.hardware)) {
            Pick(t("Piksel biçimi", "Pixel format"), listOf(auto, "yuv420p" to "8 bit", "yuv420p10le" to "10 bit"), Opt.pix) { Opt.pix = it }
            if (vc == VideoCodec.AV1) Pick(t("Hız (küçük = yavaş)", "Speed (lower = slower)"), (0..13).map { "$it" to "$it" }, Opt.svt) { Opt.svt = it }
            else {
                Pick(t("Kodlama hızı", "Encoding speed"), speeds.map { it to it }, Opt.speed) { Opt.speed = it }
                Pick("Tune", listOf(auto) + same("film", "animation", "grain"), Opt.tune) { Opt.tune = it }
            }
        }
        Chips(listOf("RF", t("Bit hızı", "Bitrate")), if (Opt.byBitrate) t("Bit hızı", "Bitrate") else "RF") { Opt.byBitrate = it != "RF" }
        if (Opt.byBitrate) OutlinedTextField(Opt.bitrate, { Opt.bitrate = it }, label = { Text("kbps") })
        else QualitySlider(Opt.rf, vc.maxCrf) { Opt.rf = it }
    }
    Section(t("Video filtreleri", "Video filters")) {
        Toggle("Deinterlace", Opt.deint) { Opt.deint = it }
        Toggle(t("Gürültü azaltma", "Denoise"), Opt.denoise) { Opt.denoise = it }
        Toggle(t("Keskinleştirme", "Sharpen"), Opt.sharpen) { Opt.sharpen = it }
        Pick(t("Döndür / çevir", "Rotate / flip"), listOf("" to t("Yok", "None"), "transpose=1" to "90°", "hflip,vflip" to "180°",
            "transpose=2" to "270°", "hflip" to t("Aynala", "Mirror")), Opt.rotate) { Opt.rotate = it }
    }
    Section(t("Ses", "Audio")) {
        if (Opt.format == "WebM") Text("Opus")
        else Pick("Codec", listOf("Kopyala" to t("Kopyala", "Copy"), "AAC" to "AAC", "Opus" to "Opus", "Kapalı" to t("Sessiz", "No audio")), Opt.audio) { Opt.audio = it }
        Pick(t("Bit hızı", "Bitrate"), listOf(auto) + listOf("96", "128", "160", "192", "256", "320").map { it to "$it kbps" }, Opt.abr) { Opt.abr = it }
        Pick(t("Kanal", "Channels"), listOf(source, "1" to "Mono", "2" to "Stereo"), Opt.channels) { Opt.channels = it }
        Toggle(t("Tüm ses parçalarını koru", "Keep all audio tracks"), Opt.allAudio) { Opt.allAudio = it }
        Pick(t("Örnekleme", "Sample rate"), listOf(source, "44100" to "44.1 kHz", "48000" to "48 kHz"), Opt.rate) { Opt.rate = it }
    }
    Section(t("Ses filtreleri", "Audio filters")) {
        Pick(t("Ses düzeyi", "Volume"), listOf("-6", "-3", "0", "3", "6").map { it to "$it dB" }, Opt.louder) { Opt.louder = it }
        Toggle(t("Sesi normalleştir", "Normalize loudness"), Opt.normalize) { Opt.normalize = it }
        Text(t("Ses \"Kopyala\" iken filtre uygulanmaz", "Filters do not apply to copied audio"))
    }
    Section(t("Altyazılar", "Subtitles")) {
        if (Opt.format == "MKV") Toggle(t("Altyazıları koru", "Keep subtitles"), Opt.subtitles) { Opt.subtitles = it }
        else Text(t("Yalnızca MKV", "MKV only"))
    }
    Section("Metadata") { Toggle(t("Tarih ve metadata koru", "Keep date and metadata"), Opt.keep) { Opt.keep = it } }
}
