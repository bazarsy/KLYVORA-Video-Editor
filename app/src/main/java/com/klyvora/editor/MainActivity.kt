@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.klyvora.editor

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.*
import androidx.media3.transformer.Composition
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

fun t(ar: String, en: String) = if (Locale.getDefault().language == "ar") ar else en

class Editor(app: Application) : AndroidViewModel(app) {
    var clips by mutableStateOf(Store.load(app)); private set
    var selected by mutableIntStateOf(0)
    var progress by mutableStateOf<Int?>(null)
    var message by mutableStateOf("")
    var result by mutableStateOf<Uri?>(null)
    private val undo = mutableStateListOf<List<Clip>>()
    private val redo = mutableStateListOf<List<Clip>>()
    private var transformer: Transformer? = null
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    private fun set(list: List<Clip>) {
        clips = list; selected = selected.coerceIn(0, maxOf(0, list.lastIndex)); Store.save(getApplication(), list)
    }
    fun commit(list: List<Clip>) { if (list != clips) { undo.add(clips); redo.clear(); set(list) } }
    fun change(f: (Clip) -> Clip) = commit(clips.mapIndexed { i, c -> if (i == selected) f(c) else c })
    fun undo() { if (canUndo) { redo.add(clips); set(undo.removeAt(undo.lastIndex)) } }
    fun redo() { if (canRedo) { undo.add(clips); set(redo.removeAt(redo.lastIndex)) } }

    fun import(uris: List<Uri>) {
        val app = getApplication<Application>()
        val added = uris.mapNotNull { uri -> runCatching {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(app, uri)
                Clip(uri.toString(), r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong())
            } finally { r.release() }
        }.getOrNull() }
        if (added.size < uris.size) message = t("تعذّر فتح بعض الملفات", "Some files could not be opened")
        commit(clips + added)
    }

    fun export(short: Int, vertical: Boolean) {
        val app: Context = getApplication()
        val file = File(app.cacheDir, "export.mp4").apply { delete() }
        result = null; message = ""
        runCatching {
            transformer = Transformer.Builder(app).setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(c: Composition, r: ExportResult) { publish(file) }
                    override fun onError(c: Composition, r: ExportResult, e: ExportException) {
                        progress = null; message = "${t("فشل التصدير", "Export failed")}: ${e.errorCodeName}"; file.delete()
                    }
                }).build()
            progress = 0
            transformer!!.start(composition(clips, short, vertical), file.path)
        }.onFailure { progress = null; message = it.message ?: "Error" }
    }

    private fun publish(file: File) {
        val cr = getApplication<Application>().contentResolver
        runCatching {
            val v = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "KLYVORA_${System.currentTimeMillis()}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/KLYVORA")
            }
            val uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)!!
            cr.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            result = uri; message = t("حُفظ في Movies/KLYVORA", "Saved to Movies/KLYVORA")
        }.onFailure { message = it.message ?: "Save failed" }
        file.delete(); progress = null
    }

    fun poll() {
        val h = ProgressHolder()
        if (transformer?.getProgress(h) == Transformer.PROGRESS_STATE_AVAILABLE && progress != null) progress = h.progress
    }
    fun cancel() { transformer?.cancel(); progress = null }
}

class MainActivity : ComponentActivity() {
    private val vm: Editor by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFF8B5CF6), secondary = Color(0xFF38BDF8),
                background = Color(0xFF0B0B12), surface = Color(0xFF17171F))) {
                Surface(Modifier.fillMaxSize()) { Screen(vm) }
            }
        }
    }
}

@Composable
fun Btn(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(onClick, enabled = enabled) { Text(label) }

@Composable
fun Line(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically, content)

@Composable
fun Adjust(label: String, value: Float, range: ClosedFloatingPointRange<Float>, done: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Text(label)
    Slider(v, { v = it }, valueRange = range, onValueChangeFinished = { done(v) })
}

@Composable
fun Screen(vm: Editor) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.import(it) }
    var short by remember { mutableIntStateOf(720) }
    var vertical by remember { mutableStateOf(true) }
    val clip = vm.clips.getOrNull(vm.selected)
    val busy = vm.progress != null
    val player = remember(clip, busy) {
        if (clip == null || busy) null else ExoPlayer.Builder(context).build().apply {
            setVideoEffects(clip.videoEffects() + listOfNotNull(clip.textEffect()))
            setMediaItem(clip.mediaItem()); setPlaybackSpeed(clip.speed)
            volume = if (clip.mute) 0f else 1f; prepare()
        }
    }
    DisposableEffect(player) { onDispose { player?.release() } }
    LaunchedEffect(busy) { while (busy) { vm.poll(); delay(500) } }
    var tab by remember { mutableIntStateOf(0) }
    val activity = context as ComponentActivity
    DisposableEffect(player) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) player?.pause()
        }
        activity.lifecycle.addObserver(o); onDispose { activity.lifecycle.removeObserver(o) }
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp), Arrangement.spacedBy(8.dp)) {
        Text("KLYVORA · Create Beyond Limits", color = MaterialTheme.colorScheme.secondary)
        Line {
            Button({ picker.launch(arrayOf("video/*")) }, enabled = !busy) { Text(t("استيراد", "Import")) }
            Btn(t("تراجع", "Undo"), vm.canUndo && !busy) { vm.undo() }
            Btn(t("إعادة", "Redo"), vm.canRedo && !busy) { vm.redo() }
            Btn(t("مشروع جديد", "New"), !busy) { vm.commit(emptyList()) }
        }
        if (player != null) key(player) {
            AndroidView({ PlayerView(it).apply { this.player = player } }, Modifier.fillMaxWidth().weight(1f))
        } else Spacer(Modifier.weight(1f))
        Line {
            vm.clips.forEachIndexed { i, c ->
                FilterChip(i == vm.selected, { vm.selected = i },
                    { Text("${i + 1} · ${"%.1f".format((c.end - c.start) / 1000f / c.speed)}s") },
                    Modifier.width(((c.end - c.start) / c.speed / 100).coerceIn(80f, 280f).dp), enabled = !busy)
            }
        }
        if (busy) {
            Text("${vm.progress}%")
            LinearProgressIndicator({ (vm.progress ?: 0) / 100f }, Modifier.fillMaxWidth())
            Btn(t("إلغاء", "Cancel")) { vm.cancel() }
        }
        Text(vm.message)
        vm.result?.let { uri -> Btn(t("مشاركة", "Share")) {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
        } }
        if (clip != null && !busy) {
            Column(Modifier.height(190.dp).verticalScroll(rememberScrollState())) {
            fun move(d: Int) {
                val j = vm.selected + d
                if (j in vm.clips.indices) {
                    vm.commit(vm.clips.toMutableList().apply { java.util.Collections.swap(this, vm.selected, j) })
                    vm.selected = j
                }
            }
            when (tab) {
            0 -> {
            Line {
                Btn(t("قسم", "Split")) {
                    val at = clip.start + (player?.currentPosition ?: 0)
                    if (at > clip.start + 200 && at < clip.end - 200) vm.commit(vm.clips.toMutableList().apply {
                        set(vm.selected, clip.copy(end = at)); add(vm.selected + 1, clip.copy(start = at))
                    })
                }
                Btn(t("نسخ", "Duplicate")) { vm.commit(vm.clips.toMutableList().apply { add(vm.selected, clip) }) }
                Btn(t("حذف", "Delete")) { vm.commit(vm.clips.filterIndexed { i, _ -> i != vm.selected }) }
                Btn(t("تقديم", "Earlier")) { move(-1) }
                Btn(t("تأخير", "Later")) { move(1) }
            }
            var trim by remember(clip) { mutableStateOf(clip.start.toFloat()..clip.end.toFloat()) }
            Text(t("القص", "Trim"))
            RangeSlider(trim, { trim = it }, valueRange = 0f..clip.duration.toFloat().coerceAtLeast(1f),
                onValueChangeFinished = {
                    if (trim.endInclusive - trim.start >= 200f)
                        vm.change { it.copy(start = trim.start.toLong(), end = trim.endInclusive.toLong()) }
                    else trim = clip.start.toFloat()..clip.end.toFloat()
                })
            Line {
                Btn(t("تدوير", "Rotate")) { vm.change { it.copy(rotation = (it.rotation + 90) % 360) } }
                Btn(t("قلب", "Flip")) { vm.change { it.copy(flip = !it.flip) } }
                FilterChip(clip.mute, { vm.change { it.copy(mute = !it.mute) } }, { Text(t("كتم", "Mute")) })
                FilterChip(clip.gray, { vm.change { it.copy(gray = !it.gray) } }, { Text(t("أبيض وأسود", "B&W")) })
            }
            }
            1 -> {
            Line {
                FilterChip(clip.filter == "", { vm.change { it.copy(filter = "") } }, { Text(t("بدون", "None")) })
                FILTERS.forEach { f ->
                    FilterChip(clip.filter == f.name, { vm.change { it.copy(filter = f.name) } }, { Text(f.name) })
                }
            }
            Adjust(t("شدة الفلتر", "Intensity"), clip.strength, 0f..1f) { x -> vm.change { it.copy(strength = x) } }
            Btn(t("طبّق على كل المقاطع", "Apply to all")) {
                vm.commit(vm.clips.map { it.copy(filter = clip.filter, strength = clip.strength) })
            }
            }
            2 -> {
            Line {
                listOf(0.25f, 0.5f, 1f, 2f, 4f).forEach { s ->
                    FilterChip(clip.speed == s, { vm.change { it.copy(speed = s) } }, { Text("${s}x") })
                }
            }
            }
            3 -> {
            Adjust(t("السطوع", "Brightness"), clip.brightness, -0.5f..0.5f) { x -> vm.change { it.copy(brightness = x) } }
            Adjust(t("التباين", "Contrast"), clip.contrast, -0.8f..0.8f) { x -> vm.change { it.copy(contrast = x) } }
            Adjust(t("التشبع", "Saturation"), clip.saturation, -100f..100f) { x -> vm.change { it.copy(saturation = x) } }
            }
            4 -> {
            var text by remember(clip) { mutableStateOf(clip.text) }
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(t("نص على المقطع", "Clip text")) })
            Btn(t("تطبيق النص", "Apply text")) { vm.change { it.copy(text = text) } }
            }
            5 -> {
            Line {
                listOf(480, 720, 1080).forEach { p -> FilterChip(short == p, { short = p }, { Text("${p}p") }) }
                FilterChip(vertical, { vertical = !vertical }, { Text(if (vertical) "9:16" else "16:9") })
            }
            Button({ vm.export(short, vertical) }, Modifier.fillMaxWidth()) { Text(t("تصدير MP4", "Export MP4")) }
            Text("KLYVORA Video Editor 1.0.0 — Created by Hamza Amer Hashem (حمزة عامر هاشم) — Free & Offline — Open Source")
            }
            }
            }
            Line {
                listOf(t("تحرير", "Edit"), t("فلاتر", "Filters"), t("السرعة", "Speed"), t("الألوان", "Adjust"),
                    t("النص", "Text"), t("تصدير", "Export")).forEachIndexed { i, n ->
                    FilterChip(tab == i, { tab = i }, { Text(n) })
                }
            }
        }
    }
}
