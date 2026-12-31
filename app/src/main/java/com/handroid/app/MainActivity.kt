package com.handroid.app

import kotlin.math.roundToInt
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.launch

data class Palette(val name: String, val main: Color, val dim: Color, val pale: Color)

// Arayüz dili: seçilen metni verir
private fun tr(turkish: String, english: String) = if (Look.isTurkish()) turkish else english

// Tema, renk ve dil seçimi; uygulama kapansa da hatırlanır
object Look {
    val themes = listOf("Siyah", "Gri", "Açık")
    val palettes = listOf(
        Palette("Apple Müzik Pembesi", Color(0xFFFA2D48), Color(0xFF5C1724), Color(0xFFFFD9DE)),
        Palette("İndigo", Color(0xFF6366F1), Color(0xFF2E2F66), Color(0xFFE0E1FF)),
        Palette("Yeşil", Color(0xFF15803D), Color(0xFF14462A), Color(0xFFD5F5DF)),
        Palette("Turkuaz", Color(0xFF0F766E), Color(0xFF12433F), Color(0xFFCFF3EE)),
        Palette("Turuncu", Color(0xFFC2410C), Color(0xFF5A2A12), Color(0xFFFFE2D1)),
        Palette("Pembe", Color(0xFFBE185D), Color(0xFF5A1735), Color(0xFFFFDAE8))
    )
    val theme = mutableStateOf("Siyah")
    val palette = mutableIntStateOf(3)
    val language = mutableStateOf("auto")

    fun isTurkish() = language.value == "tr" ||
            (language.value == "auto" && java.util.Locale.getDefault().language == "tr")

    private fun prefs(context: Context) = context.getSharedPreferences("look", Context.MODE_PRIVATE)

    fun load(context: Context) {
        theme.value = prefs(context).getString("theme", "Siyah") ?: "Siyah"
        palette.intValue = prefs(context).getInt("palette", 3).coerceIn(0, palettes.lastIndex)
        language.value = prefs(context).getString("language", "auto") ?: "auto"
    }

    fun save(context: Context) {
        prefs(context).edit().putString("theme", theme.value).putInt("palette", palette.intValue)
            .putString("language", language.value).apply()
    }

    fun scheme(): ColorScheme {
        val p = palettes[palette.intValue]
        if (theme.value == "Açık") return lightColorScheme(
            primary = p.main, onPrimary = Color.White,
            primaryContainer = p.pale, onPrimaryContainer = Color(0xFF18181B),
            secondaryContainer = p.pale, onSecondaryContainer = Color(0xFF18181B),
            background = Color.White, surface = Color.White,
            surfaceContainer = Color(0xFFF1F1F4), surfaceContainerHigh = Color(0xFFEBEBEF),
            surfaceContainerHighest = Color(0xFFE4E4E9),
            onBackground = Color(0xFF18181B), onSurface = Color(0xFF18181B)
        )
        val gray = theme.value == "Gri"
        val base = if (gray) Color(0xFF141418) else Color.Black
        return darkColorScheme(
            primary = p.main, onPrimary = Color.White,
            primaryContainer = p.dim, onPrimaryContainer = Color.White,
            secondaryContainer = p.dim, onSecondaryContainer = Color.White,
            background = base, surface = base,
            surfaceContainer = if (gray) Color(0xFF222229) else Color(0xFF17171C),
            surfaceContainerHigh = Color(0xFF26262E), surfaceContainerHighest = Color(0xFF32323B),
            onBackground = Color(0xFFF4F4F5), onSurface = Color(0xFFF4F4F5)
        )
    }
}

private fun tabNames() = listOf(tr("Kaynak", "Source"), "Format", tr("Çıktı", "Output"))

private val icons = listOf(
    lineIcon("M4 5h16v14H4zM10 9l5 3l-5 3z"),
    lineIcon("M4 7h16M4 12h16M4 17h16M9 5v4M15 10v4M8 15v4"),
    lineIcon("M12 4v11M7 10l5 5l5-5M5 20h14")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Look.load(this)
        setContent {
            val light = Look.theme.value == "Açık"
            LaunchedEffect(light) {
                val clear = android.graphics.Color.TRANSPARENT
                val bar = if (light) SystemBarStyle.light(clear, clear) else SystemBarStyle.dark(clear)
                enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
            }
            MaterialTheme(colorScheme = Look.scheme()) { Surface(Modifier.fillMaxSize()) { HandroidApp() } }
        }
    }
}

@Composable
fun HandroidApp() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Her giriş "uri\nad" biçiminde saklanır
    var saved by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val videos = saved.map { Uri.parse(it.substringBefore('\n')) to it.substringAfter('\n') }
    val pager = rememberPagerState { saved.size }
    var compact by remember { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val added = uris.filter { uri -> videos.none { it.first == uri } }.mapNotNull { uri ->
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) "$uri\n" + c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
            }
        }
        if (added.isNotEmpty()) {
            val first = saved.size
            saved = ArrayList(saved + added)
            scope.launch { pager.scrollToPage(first) }
        }
    }
    val scrollWatcher = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -4f) compact = true else if (available.y > 4f) compact = false
                return Offset.Zero
            }
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().nestedScroll(scrollWatcher)) {
            AnimatedContent(tab, transitionSpec = {
                val d = if (targetState > initialState) 1 else -1
                (slideInHorizontally { d * it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -d * it / 3 } + fadeOut())
            }, label = "tab") { page ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .statusBarsPadding().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Handroid", Modifier.weight(1f), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                        IconButton(onClick = { settings = true }) { Text("⚙", fontSize = 26.sp) }
                    }
                    when (page) {
                        0 -> SourceTab(
                            videos, pager,
                            onAdd = { picker.launch(arrayOf("video/*")) },
                            onRemove = { i -> saved = ArrayList(saved.filterIndexed { n, _ -> n != i }) },
                            onClear = { saved = arrayListOf() }
                        )
                        1 -> { SizeBox(videos.map { it.first }); FormatTab() }
                        else -> EncodeSection(videos)
                    }
                    Spacer(Modifier.navigationBarsPadding().height(88.dp))
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp)) {
                Dock(tab, compact) { tab = it; compact = false }
            }
            AnimatedVisibility(
                visible = settings,
                enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut()
            ) { SettingsPage { settings = false } }
        }
    }
}

@Composable
fun Chips(
    options: List<String>, selected: String, label: (String) -> String = { it }, onSelect: (String) -> Unit
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(44.dp)) {
        val gap = 2.dp
        val width = (maxWidth - gap * (options.size - 1)) / options.size
        val index = options.indexOf(selected)
        val x by androidx.compose.animation.core.animateDpAsState(
            (width + gap) * index.coerceAtLeast(0),
            androidx.compose.animation.core.spring(dampingRatio = 0.75f, stiffness = 400f), label = "pill"
        )
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            options.forEach { _ ->
                Box(Modifier.width(width).height(44.dp).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer))
            }
        }
        if (index >= 0) Box(Modifier.offset(x = x).width(width).height(44.dp).clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.primary))
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            options.forEach { o ->
                val color by androidx.compose.animation.animateColorAsState(
                    if (o == selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, label = "text")
                Box(Modifier.width(width).height(44.dp).clip(RoundedCornerShape(22.dp)).clickable { onSelect(o) },
                    contentAlignment = Alignment.Center) {
                    Text(label(o), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, color = color)
                }
            }
        }
    }
}

@Composable
fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

// Alt dock ve ayar kartları OpenStream'den (MIT, Ivor) uyarlandı
@Composable
private fun Dock(selected: Int, compact: Boolean, onSelect: (Int) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val current by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    // Parmak gezdirirken sekme önizlenir, bırakınca açılır
    var scrub by remember { mutableStateOf<Int?>(null) }
    val names = tabNames()
    val index = scrub ?: selected

    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
    val longest = with(LocalDensity.current) {
        names.maxOf { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width }.toDp()
    }
    val closed = if (compact) 54.dp else 58.dp
    val open = if (compact) 54.dp else (longest + 66.dp).coerceIn(100.dp, 200.dp)
    val openWeight = open / closed
    val total = names.size - 1 + openWeight

    // Vurgunun iki ucu: öndeki hızlı, arkadaki yavaş; böylece esneyerek kayar
    var previous by remember { mutableIntStateOf(index) }
    var forward by remember { mutableStateOf(true) }
    if (index != previous) {
        forward = index > previous
        previous = index
    }
    val quick = spring<Float>(dampingRatio = 0.75f, stiffness = 700f)
    val slow = spring<Float>(dampingRatio = 0.75f, stiffness = 260f)
    val left by animateFloatAsState(index / total, if (forward) slow else quick, label = "start")
    val right by animateFloatAsState((index + openWeight) / total, if (forward) quick else slow, label = "end")
    val across by animateDpAsState(closed * (names.size - 1) + open, spring(0.8f, 400f), label = "width")
    val height by animateDpAsState(if (compact) 44.dp else 52.dp, spring(0.8f, 400f), label = "height")
    val highlight = MaterialTheme.colorScheme.primary

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 8.dp
    ) {
        Row(
            Modifier.padding(6.dp).width(across.coerceAtLeast(0.dp)).height(height.coerceAtLeast(40.dp))
                .drawBehind {
                    val from = minOf(left, right) * size.width
                    val to = maxOf(left, right) * size.width
                    drawRoundRect(highlight, Offset(from, 0f), Size(to - from, size.height), CornerRadius(size.height / 2f))
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { scrub = current },
                        onDragEnd = {
                            val target = scrub
                            scrub = null
                            if (target != null) select(target)
                        },
                        onDragCancel = { scrub = null }
                    ) { change, _ ->
                        change.consume()
                        val next = (change.position.x / size.width * names.size).toInt().coerceIn(0, names.lastIndex)
                        if (next != scrub) {
                            scrub = next
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    }
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            names.forEachIndexed { i, name ->
                val on = i == index
                val weight by animateFloatAsState(if (on) openWeight else 1f, quick, label = "tab")
                val tint by animateColorAsState(
                    if (on) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    label = "tint"
                )
                Row(
                    Modifier.weight(weight.coerceAtLeast(0.1f)).fillMaxHeight().clip(CircleShape)
                        .selectable(
                            selected = on,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab
                        ) {
                            if (i != current) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            select(i)
                        },
                    Arrangement.Center, Alignment.CenterVertically
                ) {
                    Icon(icons[i], name, Modifier.size(24.dp), tint = tint)
                    AnimatedVisibility(
                        visible = on && !compact,
                        enter = expandHorizontally() + fadeIn(),
                        exit = shrinkHorizontally() + fadeOut()
                    ) {
                        Text(name, Modifier.padding(start = 8.dp), color = tint, style = style,
                            maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

fun lineIcon(path: String) =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(path), stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round)
        .build()

private val themeIcon = lineIcon("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 3v18M12 7l6 3M12 12l8 3")
private val colorIcon = lineIcon("M12 3C12 3 5 10.5 5 14.5a7 7 0 0 0 14 0C19 10.5 12 3 12 3z")
private val languageIcon = lineIcon("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18")
private val toolsIcon = lineIcon("M4 7h16M10 7V4h4v3M6 7l1 13h10l1-13M10 11v5M14 11v5")
private val aboutIcon = lineIcon("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 11v6M12 7v1")

@Composable
private fun CategoryCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", fontSize = 24.sp)
    }
}

// Seçilen klasörü alt klasörleriyle tarar; aynı ada sahip müzikleri döndürür

@Composable
private fun GroupLabel(title: String) {
    Text(title, Modifier.padding(start = 16.dp, bottom = 8.dp), color = MaterialTheme.colorScheme.primary,
        fontSize = 14.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun SettingCard(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
            Text(title, Modifier.padding(start = 14.dp), fontSize = 16.sp)
        }
        content()
    }
}

@Composable
private fun SettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    var section by rememberSaveable { mutableIntStateOf(0) }
    fun back() { if (section == 0) onBack() else section = 0 }
    BackHandler { back() }
    Surface(Modifier.fillMaxSize()) {
        AnimatedContent(section, transitionSpec = {
            val d = if (targetState > initialState) 1 else -1
            (slideInHorizontally { d * it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -d * it / 3 } + fadeOut())
        }, label = "settings") { page ->
            Column(
                Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                    .navigationBarsPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val titles = listOf(tr("Ayarlar", "Settings"), tr("Görünüm", "Appearance"), tr("Dil", "Language"), tr("Hakkında", "About"), tr("Araçlar", "Tools"))
                IconButton(onClick = { back() }) { Text("←", fontSize = 26.sp) }
                Text(titles[page], fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                when (page) {
                    0 -> {
                        listOf(
                            Triple(themeIcon, 1, tr("Tema ve renk", "Theme and color")),
                            Triple(languageIcon, 2, tr("Uygulama dili", "App language")),
                            Triple(toolsIcon, 4, tr("Ek FFmpeg parametreleri", "Extra FFmpeg arguments")),
                            Triple(aboutIcon, 3, "Handroid")
                        ).chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { (icon, target, text) ->
                                    Column(Modifier.weight(1f).height(140.dp).clip(RoundedCornerShape(24.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .clickable { section = target }.padding(16.dp), Arrangement.SpaceBetween) {
                                        Icon(icon, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
                                        Column {
                                            Text(titles[target], fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                            Text(text, fontSize = 11.sp, maxLines = 2)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        SettingCard(themeIcon, tr("Tema", "Theme")) {
                            Chips(Look.themes, Look.theme.value, label = {
                                when (it) { "Siyah" -> tr(it, "Black"); "Gri" -> tr(it, "Gray"); else -> tr(it, "Light") }
                            }) { Look.theme.value = it; Look.save(context) }
                        }
                        SettingCard(colorIcon, tr("Renk", "Color")) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                Look.palettes.forEachIndexed { i, p ->
                                    Box(
                                        Modifier.size(44.dp).clip(CircleShape).background(p.main)
                                            .clickable(onClickLabel = p.name) { Look.palette.intValue = i; Look.save(context) },
                                        contentAlignment = Alignment.Center
                                    ) { if (i == Look.palette.intValue) Text("✓", color = Color.White) }
                                }
                            }
                        }
                    }
                    2 -> SettingCard(languageIcon, tr("Uygulama dili", "App language")) {
                        Chips(listOf("auto", "tr", "en"), Look.language.value, label = {
                            when (it) { "tr" -> "Türkçe"; "en" -> "English"; else -> tr("Sistem", "System") }
                        }) { Look.language.value = it; Look.save(context) }
                    }
                    4 -> SettingCard(toolsIcon, tr("Ek FFmpeg parametreleri", "Extra FFmpeg arguments")) {
                        OutlinedTextField(Opt.extra, { Opt.extra = it }, Modifier.fillMaxWidth())
                    }
                    else -> SettingCard(aboutIcon, "Handroid") { Text(tr("Sürüm 1.0", "Version 1.0")) }
                }
            }
        }
    }
}
