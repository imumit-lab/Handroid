package com.handroid.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun tr(turkish: String, english: String) = if (Look.isTurkish()) turkish else english

// Başlat / ilerleme / iptal alanı
@Composable
fun EncodeSection(videos: List<Pair<Uri, String>>) {
    val context = LocalContext.current
    fun start() {
        // İlk çağrı servisi başlatır, diğerleri kuyruğa eklenir
        videos.forEach { (uri, name) ->
            EncodeService.start(context, uri, name, Adaptive.settings(Adaptive.read(context, uri)))
        }
    }
    // Bildirim izni verilmese de kodlama çalışır
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start() }

    SizeBox(videos.map { it.first })
    if (EncodeState.running) {
        val p = EncodeState.progress ?: 0f
        ProgressButton(p)
        OutlinedButton({ EncodeService.cancel(context) }, Modifier.fillMaxWidth().height(56.dp)) {
            Text(tr("Bu işi iptal et", "Cancel this job"))
        }
        if (videos.isNotEmpty()) Button({ start() }, Modifier.fillMaxWidth().height(56.dp)) {
            Text(tr("Kuyruğa ekle", "Add to queue") + " (${videos.size})")
        }
        EncodeState.queue.forEachIndexed { i, job ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}. ${job.name} · ${job.settings.videoCodec.name}", Modifier.weight(1f))
                TextButton({ EncodeState.queue.remove(job) }) { Text("✕") }
            }
        }
    } else {
        Button(
            onClick = {
                if (Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else start()
            },
            modifier = Modifier.fillMaxWidth().height(72.dp),
            enabled = videos.isNotEmpty()
        ) {
            Text(
                if (videos.size > 1) tr("Kodlamayı başlat (${videos.size} video)", "Start encoding (${videos.size} videos)")
                else if (videos.size == 1) tr("Kodlamayı başlat", "Start encoding")
                else tr("Önce video seç", "Choose a video first"),
                fontSize = 16.sp, fontWeight = FontWeight.Bold
            )
        }
    }
    EncodeState.done.forEach { d ->
        // Kart belirirken hafifçe büyür
        val reveal = remember(d) { Animatable(0f) }
        LaunchedEffect(d) { reveal.animateTo(1f, spring(0.65f, 300f)) }
        Surface(Modifier.fillMaxWidth().graphicsLayer {
            alpha = reveal.value.coerceIn(0f, 1f); scaleX = 0.9f + 0.1f * reveal.value; scaleY = scaleX
        }, RoundedCornerShape(20.dp), MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (d.output > 0) "✓" else "✕", Modifier.padding(end = 14.dp), fontSize = 24.sp,
                    color = if (d.output > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Column {
                    Text(d.name, fontWeight = FontWeight.Bold)
                    if (d.output > 0) Text("${mb(d.input)} → ${mb(d.output)}")
                    Text(d.text, fontSize = 12.sp)
                }
            }
        }
    }
}

// M2'deki Hesapla düğmesinin animasyonu: köşeler daralır, düğme dolar
@Composable
private fun ProgressButton(progress: Float) {
    var began by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { began = true }
    val corner by animateDpAsState(if (began) 18.dp else 36.dp, spring(0.6f, 400f), label = "corner")
    val filled by animateFloatAsState(progress, tween(400), label = "fill")
    val fill = MaterialTheme.colorScheme.primary
    Box(
        Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .drawBehind { drawRect(fill, size = Size(size.width * filled, size.height)) },
        Alignment.Center
    ) {
        val left = EncodeState.remaining
        Text("%${(progress * 100).toInt()} • " + if (left.isEmpty()) tr("süre hesaplanıyor", "estimating time")
        else tr("kalan $left", "$left left"),
            color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}
