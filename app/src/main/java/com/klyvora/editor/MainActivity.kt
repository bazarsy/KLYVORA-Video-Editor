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
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import java.io.File
import java.util.Locale


class Editor(app: Application) : AndroidViewModel(app) {
    var clips by mutableStateOf(emptyList<Clip>()); private set
    var project by mutableStateOf<String?>(null); private set
    fun open(id: String) {
        clips = Store.load(getApplication(), id); undo.clear(); redo.clear(); selected = 0; message = ""; result = null; project = id; loadSound(id)
    }
    private val ui = app.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val audio = app.getSharedPreferences("project", Context.MODE_PRIVATE)
    var music by mutableStateOf(""); private set
    var musicVolume by mutableFloatStateOf(0.6f); private set
    var videoVolume by mutableFloatStateOf(1f); private set
    fun loadSound(id: String) {
        music = audio.getString("m_$id", "") ?: ""
        musicVolume = audio.getFloat("mv_$id", 0.6f); videoVolume = audio.getFloat("vv_$id", 1f)
    }
    fun sound(uri: String = music, mv: Float = musicVolume, vv: Float = videoVolume) {
        music = uri; musicVolume = mv; videoVolume = vv
        project?.let { audio.edit().putString("m_$it", uri).putFloat("mv_$it", mv).putFloat("vv_$it", vv).apply() }
    }
    val songFrom get() = project?.let { audio.getLong("mf_$it", 0) } ?: 0L
    val songTo get() = project?.let { audio.getLong("mt_$it", 0) } ?: 0L
    var songRange by mutableIntStateOf(0); private set
    fun range(from: Long, to: Long) { project?.let { audio.edit().putLong("mf_$it", from).putLong("mt_$it", to).apply() }; songRange++ }
    var listening by mutableStateOf(false); private set
    private fun background(work: () -> () -> Unit) {
        if (listening) return
        listening = true; message = t("جارٍ العمل… لا تغلق التطبيق", "Working… keep the app open")
        kotlin.concurrent.thread {
            val done = runCatching(work)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                listening = false; message = done.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: ""
                done.getOrNull()?.invoke()
            }
        }
    }
    fun installModel(uri: Uri) = background { Speech.install(getApplication(), uri); { message = t("تم تثبيت النموذج", "Model installed") } }
    fun transcribe() {
        val index = selected
        val clip = clips.getOrNull(index) ?: return
        val id = project
        background {
            val lines = Speech.transcribe(getApplication(), clip)
            val apply: () -> Unit = {
                if (lines.isEmpty()) message = t("لم يتم التعرف على كلام", "No speech found")
                else if (project == id) commit(clips.map { if (it == clip) it.copy(subs = lines) else it })
            }
            apply
        }
    }
    fun keep(uri: Uri) = runCatching {
        getApplication<Application>().contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    fun close() { if (progress == null) project = null }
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
        clips = list; selected = selected.coerceIn(0, maxOf(0, list.lastIndex)); project?.let { Store.save(getApplication(), it, list) }
    }
    fun commit(list: List<Clip>) { if (list != clips) { undo.add(clips); redo.clear(); set(list) } }
    fun change(f: (Clip) -> Clip) = commit(clips.mapIndexed { i, c -> if (i == selected) f(c) else c })
    fun move(from: Int, to: Int) {
        if (from == to || from !in clips.indices || to !in clips.indices) return
        commit(clips.toMutableList().apply { add(to, removeAt(from)) }); selected = to
    }
    fun undo() { if (canUndo) { redo.add(clips); set(undo.removeAt(undo.lastIndex)) } }
    fun redo() { if (canRedo) { undo.add(clips); set(redo.removeAt(redo.lastIndex)) } }

    fun import(uris: List<Uri>) {
        val app = getApplication<Application>()
        val added = uris.mapNotNull { uri -> runCatching {
            runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            if (app.contentResolver.getType(uri)?.startsWith("image") == true)
                return@runCatching Clip(uri.toString(), 10000, end = ui.getInt("imgSec", 3) * 1000L, image = true)
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(app, uri)
                Clip(uri.toString(), r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong())
            } finally { r.release() }
        }.onFailure { message = "${it.javaClass.simpleName}: ${it.message}" }.getOrNull() }
        if (added.size < uris.size) message = t("تعذّر فتح بعض الملفات", "Some files could not be opened") + " " + message
        commit(clips + added)
    }

    fun export(short: Int, ratio: Float, layout: Int) {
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
            transformer!!.start(composition(clips, short, ratio, layout, music, musicVolume, videoVolume, songFrom, songTo), file.path)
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
        appContext = applicationContext
        accent = getSharedPreferences("ui", Context.MODE_PRIVATE).getInt("accent", 0)
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFF8B5CF6), secondary = Color(0xFF38BDF8),
                background = Color.Black, surface = Color.Black)) {
                Surface(Modifier.fillMaxSize()) { App(vm) }
            }
        }
    }
}

val Panel = Color(0xFF17142A)
var accent by mutableIntStateOf(0)
val PALETTES = listOf(listOf(0xFF7C3AED, 0xFFDB2777, 0xFF06B6D4), listOf(0xFFF59E0B, 0xFFEF4444, 0xFFDB2777),
    listOf(0xFF10B981, 0xFF06B6D4, 0xFF3B82F6), listOf(0xFFB45309, 0xFFF5C451, 0xFFB45309))
val Glow: Brush get() = Brush.linearGradient(PALETTES[accent.coerceIn(0, 3)].map { Color(it) })
val Night = Brush.verticalGradient(listOf(Color(0xFF140B2E), Color(0xFF05050A), Color(0xFF05050A)))

@Composable
fun Line(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content)

@Composable
fun Tool(icon: String, label: String, on: Boolean = false, onClick: () -> Unit) =
    Column(Modifier.width(76.dp).clip(RoundedCornerShape(18.dp)).background(if (on) Color(0xFF3B2170) else Panel)
        .border(if (on) 2.dp else 1.dp, if (on) Glow else Brush.linearGradient(listOf(Color(0x22FFFFFF), Color(0x08FFFFFF))), RoundedCornerShape(18.dp))
        .clickable(onClick = onClick).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(icon, fontSize = 22.sp)
        Text(label, fontSize = 11.sp, maxLines = 1)
    }

@Composable
fun Adjust(label: String, value: Float, range: ClosedFloatingPointRange<Float>, done: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Text(label, fontSize = 12.sp)
    Slider(v, { v = it }, valueRange = range, onValueChangeFinished = { done(v) })
}

@Composable
fun Thumb(c: Clip, on: Boolean, onTrim: ((Long, Long) -> Unit)? = null, perSec: Float = 25f, onClick: () -> Unit) {
    var from by remember(c) { mutableLongStateOf(c.start) }
    var to by remember(c) { mutableLongStateOf(c.end) }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, c.uri, c.start) {
        value = withContext(Dispatchers.IO) {
            if (c.image) return@withContext loadImage(context, c.uri, 200)?.asImageBitmap()
            val r = MediaMetadataRetriever()
            runCatching {
                r.setDataSource(context, Uri.parse(c.uri))
                r.getScaledFrameAtTime(c.start * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 200, 200)?.asImageBitmap()
            }.also { r.release() }.getOrNull()
        }
    }
    Box(Modifier.width(((to - from) / c.speed * perSec / 1000f).dp).height(52.dp)
        .clip(RoundedCornerShape(8.dp)).background(Panel)
        .border(2.dp, if (on) Color.White else Color.Transparent, RoundedCornerShape(8.dp)).clickable(onClick = onClick)) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Text("%.1fs".format((to - from) / 1000f / c.speed), Modifier.align(Alignment.BottomCenter).padding(4.dp), fontSize = 10.sp)
        if (on && onTrim != null) listOf(true, false).forEach { left ->
            Box(Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd).width(24.dp).fillMaxHeight()
                .background(Color.White).pointerInput(c, perSec) {
                    detectHorizontalDragGestures(onDragEnd = { onTrim(from, to) }, onDragCancel = { from = c.start; to = c.end }) { change, dx ->
                        change.consume()
                        val ms = (dx / density / perSec * 1000 * c.speed).toLong()
                        if (left) from = (from + ms).coerceIn(0L, maxOf(0L, to - 200))
                        else to = (to + ms).coerceIn(minOf(c.duration, from + 200), c.duration)
                    }
                }, Alignment.Center) { Text(if (left) "‹" else "›", color = Color.Black, fontSize = 20.sp) }
        }
    }
}

fun loadImage(context: Context, uri: String, max: Int) = runCatching {
    android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))) { d, info, _ ->
        d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        d.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / max))
    }
}.getOrNull()

@Composable
fun Photo(c: Clip, ratio: Float, fit: Int) {
    val context = LocalContext.current
    val bmp = remember(c.uri) { loadImage(context, c.uri, 1000) } ?: return
    var layers by remember { mutableStateOf(emptyList<ImageBitmap>()) }
    LaunchedEffect(c, ratio) {
        val all = listOfNotNull(if (c.fx.isEmpty()) null else Particles(c.fx, c.fxAmount, c.fxSpeed),
            if (c.text.isBlank() && c.sticker.isEmpty()) null else Caption(c))
        all.forEach { it.configure(androidx.media3.common.util.Size(540, (540 / ratio).toInt())) }
        var us = 0L
        while (all.isNotEmpty()) { layers = all.map { it.getBitmap(us).asImageBitmap() }; us += 50_000; delay(50) }
        layers = emptyList()
    }
    val scale = listOf(ContentScale.Fit, ContentScale.Crop, ContentScale.FillBounds)[fit]
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Box(Modifier.aspectRatio(ratio).clip(RoundedCornerShape(2.dp)).background(Color.Black)) {
            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = scale)
            layers.forEach { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        }
    }
}

fun aspectOf(context: Context, c: Clip): Float? = runCatching {
    if (c.image) loadImage(context, c.uri, 200)!!.let { it.width.toFloat() / it.height }
    else {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, Uri.parse(c.uri))
            fun read(key: Int) = r.extractMetadata(key)!!.toFloat()
            val w = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val turn = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
            if (turn % 180 == 0) w / h else h / w
        } finally { r.release() }
    }
}.getOrNull()

@Composable
fun Screen(vm: Editor) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { vm.import(it) }
    val add = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    val ui = remember { context.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    var ratio by remember { mutableIntStateOf(ui.getInt("ratio2", 6)) }
    var fit by remember { mutableIntStateOf(ui.getInt("fit", 0)) }
    var short by remember { mutableIntStateOf(ui.getInt("quality", 720)) }
    var tab by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    val clip = vm.clips.getOrNull(vm.selected)
    val first = vm.clips.firstOrNull()
    val original = remember(first?.uri) { first?.let { aspectOf(context, it) } ?: (9f / 16) }
    var all by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(40f) }
    var pending by remember { mutableLongStateOf(0L) }
    fun next() { if (vm.selected < vm.clips.lastIndex) vm.selected++ else { pending = 1; all = false } }
    val busy = vm.progress != null
    val aspect = if (RATIOS[ratio].second == 0f) original else RATIOS[ratio].second
    val player = remember(clip, busy, original, ratio, fit, all, vm.selected, vm.videoVolume) {
        if (clip == null || busy || clip.image) null else ExoPlayer.Builder(context).build().apply {
            setVideoEffects(clip.videoEffects() + androidx.media3.effect.Presentation.createForAspectRatio(aspect, LAYOUTS[fit]) + listOfNotNull(transition(clip.trans, aspect, 1f * clip.speed), clip.fxEffect(), clip.pipEffect(), clip.textEffect()))
            setMediaItem(clip.mediaItem()); setPlaybackSpeed(clip.speed)
            repeatMode = if (all) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
            volume = if (clip.mute) 0f else (vm.videoVolume * clip.volume).coerceAtMost(1f); prepare(); playWhenReady = all || (ui.getBoolean("auto", true) && pending == 0L)
            if (pending > 0) { seekTo(pending); position = pending; pending = 0 } else position = 0
        }
    }
    val song = remember(vm.music, busy, vm.songRange) {
        if (vm.music.isEmpty() || busy) null else ExoPlayer.Builder(context).build().apply {
            setMediaItem(songItem(vm.music, vm.songFrom, vm.songTo)); repeatMode = Player.REPEAT_MODE_ONE; prepare()
        }
    }
    DisposableEffect(song) { onDispose { song?.release() } }
    LaunchedEffect(song, all) {
        if (all && song != null) {
            val at = vm.clips.take(vm.selected).sumOf { it.shown() } + position
            while (song.duration <= 0) delay(50)
            song.seekTo(at % song.duration)
        }
    }
    LaunchedEffect(song, playing, all, vm.musicVolume) {
        song?.volume = vm.musicVolume.coerceAtMost(1f); song?.playWhenReady = playing || all
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { vm.keep(uri); vm.sound(uri = uri.toString()); vm.range(0, 0) }
    }
    val pipPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            vm.keep(uri)
            val isVideo = context.contentResolver.getType(uri)?.startsWith("video") == true
            vm.change { it.copy(pip = uri.toString(), pipVideo = isVideo) }
        }
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val file = File(context.filesDir, "font_${System.currentTimeMillis()}.ttf")
            context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            android.graphics.Typeface.createFromFile(file)
            vm.change { it.copy(font = file.path) }
        }.onFailure { vm.message = t("ملف خط غير صالح", "Invalid font file") }
    }
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) vm.installModel(it) }
    var open by remember { mutableStateOf(false) }
    var keepOn by remember { mutableStateOf(ui.getBoolean("keepOn", true)) }
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(keepOn) { view.keepScreenOn = keepOn }
    DisposableEffect(player) {
        player?.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) { if (all && playbackState == Player.STATE_ENDED) next() }
        })
        onDispose { player?.release() }
    }
    LaunchedEffect(all, vm.selected, clip?.image) {
        if (clip?.image == true) {
            position = pending; pending = 0
            if (all) { while (position < clip.end - clip.start) { delay(100); position += 100 }; next() }
        }
    }
    LaunchedEffect(player) { if (player == null) playing = false; while (player != null) { position = player.currentPosition; playing = player.isPlaying; delay(200) } }
    LaunchedEffect(busy) { while (busy) { vm.poll(); delay(500) } }
    val activity = context as ComponentActivity
    DisposableEffect(player) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) { all = false; player?.pause(); song?.pause() }
        }
        activity.lifecycle.addObserver(o); onDispose { activity.lifecycle.removeObserver(o) }
    }

    Column(Modifier.fillMaxSize().background(Night).systemBarsPadding().imePadding().padding(8.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ vm.close() }, enabled = !busy) { Text("⌂", fontSize = 22.sp) }
            Column(Modifier.weight(1f)) {
                Text("KLYVORA", color = Color(0xFF38BDF8), fontSize = 20.sp)
                Text("تطوير حمزة عامر هاشم", color = Color(0xFF8B5CF6), fontSize = 11.sp)
            }
            TextButton({ vm.undo() }, enabled = vm.canUndo && !busy) { Text("↶", fontSize = 22.sp) }
            TextButton({ vm.redo() }, enabled = vm.canRedo && !busy) { Text("↷", fontSize = 22.sp) }
            Box(Modifier.clip(RoundedCornerShape(50)).background(Glow)
                .clickable(enabled = clip != null && !busy) { vm.export(short, aspect, LAYOUTS[fit]) }
                .padding(20.dp, 10.dp)) { Text(t("تصدير ⬆", "Export ⬆"), color = Color.White) }
        }
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(24.dp)).background(Color.Black)
            .border(1.5.dp, Glow, RoundedCornerShape(24.dp)), Alignment.Center) {
            if (player != null) key(player) {
                AndroidView({ PlayerView(it).apply { this.player = player; useController = false } }, Modifier.fillMaxSize())
            }
            if (clip?.image == true && !busy) key(clip) { Photo(clip, aspect, fit) }
            if (busy) Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${vm.progress}%", fontSize = 32.sp)
                LinearProgressIndicator({ (vm.progress ?: 0) / 100f }, Modifier.fillMaxWidth())
                TextButton({ vm.cancel() }) { Text(t("إلغاء", "Cancel")) }
            } else if (clip == null) Column(Modifier.clip(RoundedCornerShape(24.dp)).background(Glow).clickable { add() }
                .padding(48.dp, 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("＋", fontSize = 48.sp)
                Text(t("مشروع جديد · فيديو أو صور", "New project · Video or photos"))
            }
            if (clip != null && !busy && (tab == 5 || tab == 10 || tab == 11))
                Box(Modifier.fillMaxSize().pointerInput(clip, tab) {
                    var dx = 0f
                    var dy = 0f
                    detectDragGestures(onDragStart = { dx = 0f; dy = 0f }, onDragEnd = {
                        val x = dx / size.width
                        val y = dy / size.height
                        fun move(v: Float, d: Float) = (v + d).coerceIn(0f, 1f)
                        vm.change {
                            when (tab) {
                                5 -> it.copy(tX = move(it.tX, x), tY = move(it.tY, y))
                                10 -> it.copy(pipX = move(it.pipX, x), pipY = move(it.pipY, y))
                                else -> it.copy(sX = move(it.sX, x), sY = move(it.sY, y))
                            }
                        }
                    }) { change, amount -> change.consume(); dx += amount.x; dy += amount.y }
                })
        }
        if (vm.message.isNotEmpty()) Text(vm.message, fontSize = 12.sp)
        vm.result?.let { uri -> TextButton({
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
        }) { Text(t("مشاركة على إنستغرام وغيره", "Share")) } }
        if (clip == null || busy) return@Column

        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton({
                    if (all) { pending = position.coerceAtLeast(1); all = false }
                    else {
                        if (vm.selected == vm.clips.lastIndex && position >= clip.end - clip.start - 300) { vm.selected = 0; pending = 0 }
                        else pending = position
                        all = true
                    }
                }) { Text(if (all) "❚❚" else "▶", fontSize = 24.sp) }
                val now = vm.clips.take(vm.selected).sumOf { it.shown() } + (position / clip.speed).toLong()
                Text("%.1f / %.1f".format(now / 1000f, vm.clips.sumOf { it.shown() } / 1000f), Modifier.weight(1f), fontSize = 12.sp)
                TextButton({ zoom = (zoom / 1.5f).coerceAtLeast(10f) }) { Text("－", fontSize = 18.sp) }
                TextButton({ zoom = (zoom * 1.5f).coerceAtMost(200f) }) { Text("＋", fontSize = 18.sp) }
                TextButton({ add() }) { Text("🎞＋", fontSize = 18.sp) }
            }
        }
        Timeline(vm, position, zoom, { index, ms ->
            if (index == vm.selected && !all) { player?.pause(); player?.seekTo(ms); position = ms }
            else { pending = ms.coerceAtLeast(1); all = false; vm.selected = index }
        }) { tab = it }
        Column(Modifier.fillMaxWidth().height((androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.15f).coerceIn(84f, 160f).dp)
            .clip(RoundedCornerShape(18.dp)).background(Color(0x14FFFFFF)).padding(8.dp).verticalScroll(rememberScrollState())) {
            when (tab) {
                0 -> {
                    Line {
                        Tool("⏮", t("للبداية", "To start")) { vm.move(vm.selected, 0) }
                        Tool("⏭", t("للنهاية", "To end")) { vm.move(vm.selected, vm.clips.lastIndex) }
                        Tool("🔁", t("تكرار ×3", "Loop ×3")) { vm.commit(vm.clips.toMutableList().apply { addAll(vm.selected, listOf(clip, clip)) }) }
                        Tool("⇅", t("قلب عمودي", "Flip V"), clip.flipV) { vm.change { it.copy(flipV = !it.flipV) } }
                        Tool("◑", t("نيجاتيف", "Invert"), clip.invert) { vm.change { it.copy(invert = !it.invert) } }
                        Tool("↺", t("إعادة ضبط", "Reset")) { vm.change { it.copy(zoom = 1f, panX = 0f, panY = 0f, angle = 0f, crop = 0f, rotation = 0f, flip = false, flipV = false) } }
                    }
                    Line { listOf("", "shake", "pulse", "strobe", "flicker").forEach { m ->
                        Tool("〰", m.ifEmpty { t("ثابت", "Still") }, clip.motion == m) { vm.change { it.copy(motion = m) } } } }
                    Adjust(t("تكبير", "Zoom"), clip.zoom, 0.3f..3f) { x -> vm.change { it.copy(zoom = x) } }
                    Adjust(t("تحريك أفقي", "Pan X"), clip.panX, -1f..1f) { x -> vm.change { it.copy(panX = x) } }
                    Adjust(t("تحريك عمودي", "Pan Y"), clip.panY, -1f..1f) { x -> vm.change { it.copy(panY = x) } }
                    Adjust(t("تدوير حر", "Angle"), clip.angle, -180f..180f) { x -> vm.change { it.copy(angle = x) } }
                    Adjust(t("قص الأطراف", "Crop"), clip.crop, 0f..0.7f) { x -> vm.change { it.copy(crop = x) } }
                    Adjust(t("صوت المقطع", "Clip volume"), clip.volume, 0f..2f) { x -> vm.change { it.copy(volume = x) } }
                    Line {
                        Tool("✂", t("قسم", "Split")) {
                            val at = clip.start + position
                            if (at > clip.start + 200 && at < clip.end - 200) vm.commit(vm.clips.toMutableList().apply {
                                set(vm.selected, clip.copy(end = at)); add(vm.selected + 1, clip.copy(start = at))
                            })
                        }
                        Tool("⧉", t("نسخ", "Copy")) { vm.commit(vm.clips.toMutableList().apply { add(vm.selected, clip) }) }
                        Tool("🗑", t("حذف", "Delete")) { vm.commit(vm.clips.filterIndexed { i, _ -> i != vm.selected }) }
                        Tool("⟳", t("تدوير", "Rotate")) { vm.change { it.copy(rotation = (it.rotation + 90) % 360) } }
                        Tool("⇋", t("قلب", "Flip")) { vm.change { it.copy(flip = !it.flip) } }
                        Tool("🔇", t("كتم", "Mute"), clip.mute) { vm.change { it.copy(mute = !it.mute) } }
                    }
                }
                1 -> {
                    Line {
                        Tool("⊘", t("بدون", "None"), clip.fx == "") { vm.change { it.copy(fx = "") } }
                        FX.forEach { f -> Tool(f.icon, f.id, clip.fx == f.id) { vm.change { it.copy(fx = f.id) } } }
                    }
                    Adjust(t("الكثافة", "Amount"), clip.fxAmount, 0f..1f) { x -> vm.change { it.copy(fxAmount = x) } }
                    Adjust(t("سرعة المؤثر", "Effect speed"), clip.fxSpeed, 0.2f..3f) { x -> vm.change { it.copy(fxSpeed = x) } }
                }
                2 -> {
                    Line {
                        Tool("⊘", t("بدون", "None"), clip.filter == "") { vm.change { it.copy(filter = "") } }
                        FILTERS.forEach { f -> Tool("◐", f.name, clip.filter == f.name) { vm.change { it.copy(filter = f.name) } } }
                    }
                    Adjust(t("الشدة", "Intensity"), clip.strength, 0f..1f) { x -> vm.change { it.copy(strength = x) } }
                }
                3 -> if (clip.image) Text(t("السرعة للفيديو فقط", "Speed is for video only")) else Line {
                    listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 4f, 8f).forEach { s -> Tool("⏱", "${s}x", clip.speed == s) { vm.change { it.copy(speed = s) } } }
                }
                4 -> {
                    Adjust(t("السطوع", "Brightness"), clip.brightness, -0.5f..0.5f) { x -> vm.change { it.copy(brightness = x) } }
                    Adjust(t("التباين", "Contrast"), clip.contrast, -0.8f..0.8f) { x -> vm.change { it.copy(contrast = x) } }
                    Adjust(t("الحرارة", "Temperature"), clip.warmth, -0.3f..0.3f) { x -> vm.change { it.copy(warmth = x) } }
                    Adjust(t("الصبغة", "Tint"), clip.tint, -0.3f..0.3f) { x -> vm.change { it.copy(tint = x) } }
                    Adjust(t("التشبع", "Saturation"), clip.saturation, -100f..100f) { x -> vm.change { it.copy(saturation = x) } }
                }
                5 -> {
                    if (!clip.image) Line {
                        Tool("🗣", t("كتابة تلقائية", "Auto captions"), clip.subs.isNotEmpty()) {
                            if (Speech.model(context) == null) modelPicker.launch(arrayOf("application/zip")) else vm.transcribe()
                        }
                        Tool("📦", t("نموذج اللغة", "Model")) { modelPicker.launch(arrayOf("application/zip")) }
                        if (clip.subs.isNotEmpty()) Tool("🗑", t("حذف", "Remove")) { vm.change { it.copy(subs = "") } }
                    }
                    if (clip.subs.isNotEmpty()) {
                        var edit by remember(clip.subs) { mutableStateOf(clip.subs) }
                        OutlinedTextField(edit, { edit = it }, Modifier.fillMaxWidth(), label = { Text("start|end|text") })
                        Button({ vm.change { it.copy(subs = edit) } }) { Text(t("حفظ التصحيح", "Save fixes")) }
                    }
                    var text by remember(clip.text) { mutableStateOf(clip.text) }
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(t("النص", "Text")) })
                    Button({ vm.change { it.copy(text = text) } }) { Text(t("تطبيق", "Apply")) }
                    Line {
                        listOf("", "serif", "monospace", "cursive", "casual", "sans-serif-condensed", "sans-serif-black").forEach { f ->
                            Tool("ع", f.ifEmpty { t("أساسي", "Default") }, clip.font == f) { vm.change { it.copy(font = f) } }
                        }
                        Tool("＋", t("استيراد خط", "Import"), clip.font.startsWith("/")) { fontPicker.launch(arrayOf("*/*")) }
                    }
                    Line { TEXT_COLORS.forEachIndexed { i, color -> Box(Modifier.size(34.dp).clip(RoundedCornerShape(50)).background(Color(color))
                        .border(2.dp, if (clip.tColor == i) Color.White else Color.Gray, RoundedCornerShape(50))
                        .clickable { vm.change { it.copy(tColor = i) } }) } }
                    Line { TEXT_STYLES.forEach { name ->
                        val set = clip.tStyle.split(",").filter { it.isNotEmpty() }
                        Tool("Aa", name, name in set) { vm.change { it.copy(tStyle = (if (name in set) set - name else set + name).joinToString(",")) } } } }
                    Line { (listOf("") + TEXT_ANIMS).forEach { a -> Tool("✦", a.ifEmpty { t("ثابت", "Still") }, clip.tAnim == a) { vm.change { it.copy(tAnim = a) } } } }
                    Adjust(t("حجم الخط", "Size"), clip.tSize, 0.4f..3f) { x -> vm.change { it.copy(tSize = x) } }
                    Adjust(t("أفقي", "Horizontal"), clip.tX, 0f..1f) { x -> vm.change { it.copy(tX = x) } }
                    Adjust(t("عمودي", "Vertical"), clip.tY, 0f..1f) { x -> vm.change { it.copy(tY = x) } }
                }
                11 -> {
                    Line {
                        listOf("", "❤️", "🔥", "⭐", "😂", "😍", "😎", "🥳", "👍", "👏", "🎉", "🎂", "🌹", "🦋", "🌙", "☀️", "⚡", "💯", "➡️", "⬇️", "✅", "❓", "📍", "🎬", "📷", "👑", "💎", "🕌", "🎓").forEach { e ->
                            Tool(e.ifEmpty { "⊘" }, "", clip.sticker == e) { vm.change { it.copy(sticker = e) } }
                        }
                    }
                    Adjust(t("الحجم", "Size"), clip.sSize, 0.3f..3f) { x -> vm.change { it.copy(sSize = x) } }
                    Adjust(t("أفقي", "Horizontal"), clip.sX, 0f..1f) { x -> vm.change { it.copy(sX = x) } }
                    Adjust(t("عمودي", "Vertical"), clip.sY, 0f..1f) { x -> vm.change { it.copy(sY = x) } }
                }
                8 -> {
                    Line {
                        Tool("⊘", t("بدون", "None"), clip.trans == "") { vm.change { it.copy(trans = "") } }
                        TRANSITIONS.forEach { (id, icon) -> Tool(icon, id, clip.trans == id) { vm.change { it.copy(trans = id) } } }
                    }
                    Button({ vm.commit(vm.clips.map { it.copy(trans = clip.trans) }) }) { Text(t("طبّق على الكل", "Apply to all")) }
                }
                9 -> {
                    Line {
                        Tool("🎵", t("إضافة", "Add")) { musicPicker.launch(arrayOf("audio/*")) }
                        Tool("🎬", t("صوت من فيديو", "From video")) { musicPicker.launch(arrayOf("video/*")) }
                        if (vm.music.isNotEmpty()) Tool("🗑", t("حذف", "Remove")) { vm.sound(uri = "") }
                        Tool("🔇", t("كتم المقطع", "Mute"), clip.mute) { vm.change { it.copy(mute = !it.mute) } }
                    }
                    if (vm.music.isNotEmpty()) {
                        val length = remember(vm.music) {
                            val r = MediaMetadataRetriever()
                            runCatching { r.setDataSource(context, Uri.parse(vm.music))
                                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toFloat() }
                                .also { r.release() }.getOrDefault(1f).coerceAtLeast(1f)
                        }
                        var part by remember(vm.music, vm.songRange) {
                            mutableStateOf(vm.songFrom.toFloat()..(if (vm.songTo > 0) vm.songTo.toFloat() else length))
                        }
                        Text(t("الجزء المطلوب", "Selected part") + ": %.1f – %.1f s".format(part.start / 1000, part.endInclusive / 1000), fontSize = 12.sp)
                        RangeSlider(part, { part = it }, valueRange = 0f..length, onValueChangeFinished = {
                            if (part.endInclusive - part.start >= 500f) vm.range(part.start.toLong(), part.endInclusive.toLong())
                        })
                    }
                    Adjust(t("صوت الموسيقى", "Music volume"), vm.musicVolume, 0f..1f) { vm.sound(mv = it) }
                    Adjust(t("صوت الفيديو", "Video volume"), vm.videoVolume, 0f..2f) { vm.sound(vv = it) }
                }
                10 -> {
                    Line {
                        Tool("＋", t("فيديو/صورة", "Add")) { pipPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                        if (clip.pip.isNotEmpty()) Tool("🗑", t("حذف", "Remove")) { vm.change { it.copy(pip = "") } }
                    }
                    if (clip.pip.isNotEmpty()) {
                        Adjust(t("الحجم", "Size"), clip.pipSize, 0.1f..1f) { x -> vm.change { it.copy(pipSize = x) } }
                        Adjust(t("أفقي", "Horizontal"), clip.pipX, 0f..1f) { x -> vm.change { it.copy(pipX = x) } }
                        Adjust(t("عمودي", "Vertical"), clip.pipY, 0f..1f) { x -> vm.change { it.copy(pipY = x) } }
                        Adjust(t("الشفافية", "Opacity"), clip.pipAlpha, 0.1f..1f) { x -> vm.change { it.copy(pipAlpha = x) } }
                    }
                }
                6 -> {
                    Line { RATIOS.forEachIndexed { i, r -> Tool("▭", r.first, ratio == i) { ratio = i; ui.edit().putInt("ratio2", i).apply() } } }
                    Line {
                        listOf(t("احتواء", "Fit"), t("ملء", "Fill"), t("تمديد", "Stretch")).forEachIndexed { i, n ->
                            Tool("⛶", n, fit == i) { fit = i; ui.edit().putInt("fit", i).apply() }
                        }
                    }
                }
                else -> {
                    Line {
                        listOf(480, 720, 1080).forEach { q -> Tool("▣", "${q}p", short == q) { short = q; ui.edit().putInt("quality", q).apply() } }
                        Tool("🌐", if (lang == "ar") "English" else "العربية") { setLang(context, if (lang == "ar") "en" else "ar") }
                    }
                    var seconds by remember { mutableIntStateOf(ui.getInt("imgSec", 3)) }
                    var auto by remember { mutableStateOf(ui.getBoolean("auto", true)) }
                    Text(t("لون التطبيق", "App color"), fontSize = 12.sp)
                    Line { listOf("🟣", "🟠", "🟢", "🟡").forEachIndexed { i, icon ->
                        Tool(icon, "${i + 1}", accent == i) { accent = i; ui.edit().putInt("accent", i).apply() } } }
                    Text(t("مدة الصورة الجديدة", "New photo duration"), fontSize = 12.sp)
                    Line { listOf(2, 3, 5, 8).forEach { n -> Tool("⏲", "${n}s", seconds == n) { seconds = n; ui.edit().putInt("imgSec", n).apply() } } }
                    Line {
                        Tool("▶", t("تشغيل تلقائي", "Autoplay"), auto) { auto = !auto; ui.edit().putBoolean("auto", auto).apply() }
                        Tool("☀", t("إبقاء الشاشة", "Keep on"), keepOn) { keepOn = !keepOn; ui.edit().putBoolean("keepOn", keepOn).apply() }
                    }
                    Text("KLYVORA Video Editor — Created by Hamza Amer Hashem (حمزة عامر هاشم) — Free & Offline", fontSize = 11.sp)
                }
            }
        }
        val groups = listOf(
            Triple("✂", t("تحرير", "Edit"), listOf(0, 3, 6)),
            Triple("✨", t("تأثيرات", "Effects"), listOf(1, 2, 4, 8)),
            Triple("T", t("النص", "Text"), listOf(5, 11)),
            Triple("🎵", t("الصوت", "Audio"), listOf(9)),
            Triple("🖼", t("تركيب", "Overlay"), listOf(10)),
            Triple("⚙", t("الإعدادات", "Settings"), listOf(7)))
        val names = mapOf(0 to ("✂" to t("القص", "Cut")), 3 to ("⏱" to t("السرعة", "Speed")), 6 to ("▭" to t("المقاس", "Canvas")),
            1 to ("✨" to t("متحركة", "Motion FX")), 2 to ("◐" to t("فلاتر", "Filters")), 4 to ("🎚" to t("الألوان", "Adjust")),
            8 to ("🔀" to t("انتقالات", "Transitions")), 5 to ("T" to t("كتابة", "Write")), 11 to ("😍" to t("ملصقات", "Stickers")))
        val group = groups.first { tab in it.third }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF0E0B1C)).padding(6.dp)) {
            Line {
                if (open && group.third.size > 1) {
                    Tool("‹", t("رجوع", "Back")) { open = false }
                    group.third.forEach { id -> Tool(names[id]!!.first, names[id]!!.second, tab == id) { tab = id } }
                } else groups.forEach { g -> Tool(g.first, g.second, g == group) { tab = g.third.first(); open = true } }
            }
        }
    }
}
