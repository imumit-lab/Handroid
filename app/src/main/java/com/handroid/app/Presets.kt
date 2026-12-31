// SPDX-License-Identifier: GPL-3.0-or-later
package com.handroid.app

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

private fun t(a: String, b: String) = if (Look.isTurkish()) a else b

// Kullanıcının kaydettiği ön ayarlar; uygulama kapansa da kalır
object UserPresets {
    val list = mutableStateListOf<JSONObject>()
    private var loaded = false

    private fun prefs(context: Context) = context.getSharedPreferences("presets", Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val array = JSONArray(prefs(context).getString("list", "[]"))
            for (i in 0 until array.length()) list.add(array.getJSONObject(i))
        }
    }

    private fun store(context: Context) =
        prefs(context).edit().putString("list", JSONArray(list.toList()).toString()).apply()

    // Aynı adla kaydedilirse eskisinin yerine geçer
    fun add(context: Context, name: String) {
        val o = JSONObject()
            .put("name", name).put("format", Opt.format).put("codec", Opt.codec).put("hardware", Opt.hardware)
            .put("size", Opt.size).put("custom", Opt.custom).put("scaler", Opt.scaler).put("fps", Opt.fps)
            .put("pix", Opt.pix).put("speed", Opt.speed).put("svt", Opt.svt).put("tune", Opt.tune)
            .put("byBitrate", Opt.byBitrate).put("rf", Opt.rf.toDouble()).put("bitrate", Opt.bitrate)
            .put("deint", Opt.deint).put("denoise", Opt.denoise).put("sharpen", Opt.sharpen).put("rotate", Opt.rotate)
            .put("audio", Opt.audio).put("abr", Opt.abr).put("channels", Opt.channels).put("rate", Opt.rate)
            .put("louder", Opt.louder).put("normalize", Opt.normalize).put("subtitles", Opt.subtitles)
            .put("allAudio", Opt.allAudio).put("keep", Opt.keep)
        val old = list.indexOfFirst { it.optString("name") == name }
        if (old >= 0) list[old] = o else list.add(o)
        Opt.preset = key(name)
        store(context)
    }

    fun remove(context: Context, o: JSONObject) {
        list.remove(o)
        store(context)
    }

    fun key(name: String) = "user:$name"

    fun apply(o: JSONObject) {
        Opt.format = o.optString("format", "MP4"); Opt.codec = o.optString("codec", "H.265")
        Opt.hardware = o.optBoolean("hardware"); Opt.size = o.optString("size", "Orijinal")
        Opt.custom = o.optString("custom", "540"); Opt.scaler = o.optString("scaler", "bicubic")
        Opt.fps = o.optString("fps"); Opt.pix = o.optString("pix"); Opt.speed = o.optString("speed", "medium")
        Opt.svt = o.optString("svt", "8"); Opt.tune = o.optString("tune")
        Opt.byBitrate = o.optBoolean("byBitrate"); Opt.rf = o.optDouble("rf", 22.0).toFloat()
        Opt.bitrate = o.optString("bitrate", "4000")
        Opt.deint = o.optBoolean("deint"); Opt.denoise = o.optBoolean("denoise"); Opt.sharpen = o.optBoolean("sharpen")
        Opt.rotate = o.optString("rotate")
        Opt.audio = o.optString("audio", "Kopyala"); Opt.abr = o.optString("abr")
        Opt.channels = o.optString("channels"); Opt.rate = o.optString("rate")
        Opt.louder = o.optString("louder", "0"); Opt.normalize = o.optBoolean("normalize")
        Opt.subtitles = o.optBoolean("subtitles"); Opt.allAudio = o.optBoolean("allAudio")
        Opt.keep = o.optBoolean("keep", true)
        Opt.preset = key(o.optString("name"))
    }
}

private fun summary(format: String, codec: String, rate: String, size: String) =
    "$format · $codec · $rate · " + when (size) {
        "Orijinal" -> t("orijinal boyut", "original size")
        "Özel" -> t("özel boyut", "custom size")
        else -> size
    }

@Composable
private fun PresetCard(
    name: String, detail: String, selected: Boolean, onClick: () -> Unit, onDelete: (() -> Unit)? = null
) {
    Card(onClick, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(16.dp)) {
                Text(name, fontWeight = FontWeight.Bold)
                Text(detail)
            }
            if (onDelete != null) TextButton(onDelete) { Text("✕", color = MaterialTheme.colorScheme.onSurface) }
        }
    }
}

// Hazır ve kayıtlı ön ayarlar, kaydetme, içe/dışa aktarma
@Composable
fun PresetList() {
    val context = LocalContext.current
    remember { UserPresets.load(context) }
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    fun soon() = Toast.makeText(context, t("Henüz hazır değil", "Not ready yet"), Toast.LENGTH_SHORT).show()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            listOf(t("Dengeli", "Balanced"), "MP4", "H.265", "22", "Orijinal"),
            listOf(t("Küçük dosya", "Small file"), "MKV", "AV1", "32", "720p"),
            listOf(t("Uyumlu", "Compatible"), "MP4", "H.264", "22", "1080p")
        ).forEach { (n, f, c, q, s) ->
            PresetCard(n, summary(f, c, "RF $q", s), Opt.preset == n, { Adaptive.on = false; Opt.use(n, f, c, q.toFloat(), s) })
        }
        UserPresets.list.forEach { o ->
            val n = o.optString("name")
            val quality = if (o.optBoolean("byBitrate")) "${o.optString("bitrate")} kbps"
            else "RF " + o.optDouble("rf", 22.0).toString().removeSuffix(".0")
            PresetCard(
                n, summary(o.optString("format"), if (o.optString("format") == "WebM") "AV1" else o.optString("codec"),
                    quality, o.optString("size")),
                Opt.preset == UserPresets.key(n), { Adaptive.on = false; UserPresets.apply(o) }, { UserPresets.remove(context, o) }
            )
        }
        Button({ name = ""; naming = true }, Modifier.fillMaxWidth().height(48.dp)) {
            Text(t("Ön ayar kaydet", "Save preset"), fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ soon() }, Modifier.weight(1f).height(48.dp)) { Text(t("İçe aktar", "Import")) }
            OutlinedButton({ soon() }, Modifier.weight(1f).height(48.dp)) { Text(t("Dışa aktar", "Export")) }
        }
    }

    if (naming) AlertDialog(
        onDismissRequest = { naming = false },
        title = { Text(t("Ön ayar adı", "Preset name")) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true) },
        confirmButton = {
            TextButton({ UserPresets.add(context, name.trim()); naming = false }, enabled = name.isNotBlank()) {
                Text(t("Kaydet", "Save"))
            }
        },
        dismissButton = { TextButton({ naming = false }) { Text(t("Vazgeç", "Cancel")) } }
    )
}
