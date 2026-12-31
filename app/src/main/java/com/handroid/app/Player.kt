// SPDX-License-Identifier: GPL-3.0-or-later
package com.handroid.app

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

private fun t(a: String, b: String) = if (Look.isTurkish()) a else b

// Yuvarlak köşeli, dolu simgeler
private fun solidIcon(path: String) =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.White), stroke = SolidColor(Color.White),
            strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round)
        .build()

private val playIcon = solidIcon("M8 6v12l10-6z")
private val pauseIcon = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
    .addPath(addPathNodes("M8 6v12M16 6v12"), stroke = SolidColor(Color.White), strokeLineWidth = 4f, strokeLineCap = StrokeCap.Round)
    .build()
private val backIcon = solidIcon("M11 7v10l-7-5zM20 7v10l-7-5z")
private val forwardIcon = solidIcon("M13 7v10l7-5zM4 7v10l7-5z")

@Composable
fun SourceTab(
    videos: List<Pair<Uri, String>>, pager: PagerState,
    onAdd: () -> Unit, onRemove: (Int) -> Unit, onClear: () -> Unit
) {
    Button(onAdd, Modifier.fillMaxWidth().height(56.dp)) {
        Text(if (videos.isEmpty()) t("Video seç", "Choose videos") else t("Video ekle", "Add videos"),
            fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
    if (videos.isEmpty()) {
        Text(t("Henüz video seçilmedi", "No video selected"))
        return
    }
    val index = pager.currentPage.coerceIn(0, videos.lastIndex)
    val (uri, name) = videos[index]

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(t("Toplam ${videos.size} video", "${videos.size} videos in total"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
        Text("${index + 1} / ${videos.size}",
            Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).padding(14.dp, 6.dp),
            color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.ExtraBold)
    }
    HorizontalPager(pager, Modifier.fillMaxWidth(), pageSpacing = 12.dp, key = { videos[it].first.toString() }) { page ->
        // Yalnızca duran sayfada oynatıcı kurulur
        Player(videos[page].first, page == pager.settledPage)
    }
    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        TextButton({ onRemove(index) }) { Text(t("Bu videoyu kaldır", "Remove this video")) }
        if (videos.size > 1) TextButton(onClear) { Text(t("Tümünü kaldır", "Remove all")) }
    }
    SourceInfo(uri)
}

private fun time(ms: Int) = (ms / 1000).let {
    if (it >= 3600) "%d:%02d:%02d".format(it / 3600, it / 60 % 60, it % 60) else "%02d:%02d".format(it / 60, it % 60)
}

@Composable
private fun Player(uri: Uri, active: Boolean) {
    var view by remember { mutableStateOf<VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }

    fun seek(ms: Int) {
        if (duration <= 0) return
        position = ms.coerceIn(0, duration)
        view?.seekTo(position)
    }
    fun toggle() {
        val v = view ?: return
        if (duration <= 0) return
        if (playing) v.pause() else v.start()
        playing = !playing
    }
    LaunchedEffect(active) { if (!active) { playing = false; view = null } }
    LaunchedEffect(playing) {
        while (playing) {
            delay(200)
            val v = view ?: break
            position = v.currentPosition
            if (!v.isPlaying) playing = false
        }
    }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
        Box(Modifier.fillMaxWidth().height(220.dp).background(Color.Black), Alignment.Center) {
            if (active) AndroidView(
                factory = { c ->
                    VideoView(c).apply {
                        setVideoURI(uri)
                        setOnPreparedListener {
                            duration = it.duration
                            seekTo(position.coerceAtLeast(1))
                        }
                        setOnCompletionListener { playing = false; position = duration }
                        view = this
                    }
                },
                onRelease = { it.stopPlayback() }
            )
            Box(Modifier.matchParentSize().clickable { toggle() })
        }
        Column(Modifier.padding(14.dp, 4.dp, 14.dp, 12.dp)) {
            SeekBar(if (duration > 0) position.toFloat() / duration else 0f) { seek((it * duration).toInt()) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(time(position), Modifier.weight(1f), fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton({ seek(position - 10_000) }, Modifier.size(44.dp)) {
                        Icon(backIcon, t("10 saniye geri", "Back 10 seconds"))
                    }
                    FilledIconButton({ toggle() }, Modifier.size(60.dp)) {
                        Icon(if (playing) pauseIcon else playIcon, if (playing) t("Durdur", "Pause") else t("Oynat", "Play"),
                            Modifier.size(30.dp))
                    }
                    FilledTonalIconButton({ seek(position + 10_000) }, Modifier.size(44.dp)) {
                        Icon(forwardIcon, t("10 saniye ileri", "Forward 10 seconds"))
                    }
                }
                Text(time(duration), Modifier.weight(1f), fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
    }
}

// RF çubuğuyla aynı görünüm
@Composable
private fun SeekBar(fraction: Float, onSeek: (Float) -> Unit) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val main = MaterialTheme.colorScheme.primary
    val knob = MaterialTheme.colorScheme.onSurface
    val seek by rememberUpdatedState(onSeek)
    fun at(x: Float, width: Int, edge: Float) = ((x - edge) / (width - 2 * edge)).coerceIn(0f, 1f)

    Canvas(Modifier.fillMaxWidth().height(32.dp)
        .pointerInput(Unit) { detectTapGestures { seek(at(it.x, size.width, 9.dp.toPx())) } }
        .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> c.consume(); seek(at(c.position.x, size.width, 9.dp.toPx())) } }) {
        val edge = 9.dp.toPx()
        val y = size.height / 2
        val here = Offset(edge + (size.width - 2 * edge) * fraction.coerceIn(0f, 1f), y)
        drawLine(track, Offset(edge, y), Offset(size.width - edge, y), 5.dp.toPx(), StrokeCap.Round)
        drawLine(main, Offset(edge, y), here, 5.dp.toPx(), StrokeCap.Round)
        drawCircle(main, 9.dp.toPx(), here)
        drawCircle(knob, 6.dp.toPx(), here)
    }
}
