package com.klyvora.editor

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

var lang by mutableStateOf("")
fun t(ar: String, en: String) = if (lang == "ar") ar else en

fun setLang(c: Context, value: String) {
    lang = value
    c.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putString("lang", value).apply()
}

@Composable
fun App(vm: Editor) {
    val context = LocalContext.current
    remember { lang = context.getSharedPreferences("ui", Context.MODE_PRIVATE).getString("lang", "") ?: "" }
    val direction = if (lang == "en") LayoutDirection.Ltr else LayoutDirection.Rtl
    val density = androidx.compose.ui.platform.LocalDensity.current
    val width = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val scaled = androidx.compose.ui.unit.Density(density.density * (width / 390f).coerceIn(0.82f, 1f), density.fontScale.coerceAtMost(1.1f))
    CompositionLocalProvider(LocalLayoutDirection provides direction, androidx.compose.ui.platform.LocalDensity provides scaled) {
        when {
            lang.isEmpty() -> Welcome()
            vm.project == null -> Projects(vm)
            else -> {
                BackHandler { vm.close() }
                Screen(vm)
            }
        }
    }
}

@Composable
fun Welcome() {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(Glow).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("🎬", fontSize = 72.sp)
        Text("KLYVORA", fontSize = 40.sp)
        Text("Create Beyond Limits")
        Spacer(Modifier.height(24.dp))
        Text("أهلاً وسهلاً! اختر لغتك\nWelcome! Choose your language", textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        listOf("ar" to "العربية", "en" to "English").forEach { (code, name) ->
            Button({ setLang(context, code) }, Modifier.fillMaxWidth().padding(4.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Black)) { Text(name, fontSize = 18.sp) }
        }
        Spacer(Modifier.height(32.dp))
        Text("تطوير حمزة عامر هاشم", fontSize = 12.sp)
    }
}

@Composable
fun Projects(vm: Editor) {
    val context = LocalContext.current
    var ids by remember { mutableStateOf(Store.ids(context)) }
    var doomed by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(Night).systemBarsPadding().padding(16.dp).verticalScroll(rememberScrollState()),
        Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("KLYVORA", Modifier.weight(1f), color = Color(0xFF38BDF8), fontSize = 28.sp)
            TextButton({ setLang(context, if (lang == "ar") "en" else "ar") }) { Text(if (lang == "ar") "English" else "العربية") }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Glow).clickable { vm.open(System.currentTimeMillis().toString()) }
            .padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("＋", fontSize = 44.sp)
            Text(t("مشروع جديد", "New project"), fontSize = 20.sp)
        }
        Text(t("مشاريعي", "My projects"), fontSize = 18.sp)
        if (ids.isEmpty()) Text(t("لا توجد مشاريع بعد", "No projects yet"), color = Color.Gray)
        ids.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { id ->
                    val clips = remember(id, ids) { Store.load(context, id) }
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(Panel)
                        .border(1.dp, Glow, RoundedCornerShape(20.dp)).clickable { vm.open(id) }) {
                        Cover(clips.firstOrNull())
                        Column(Modifier.padding(10.dp)) {
                            Text(SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(id.toLong())))
                            val seconds = (clips.sumOf { ((it.end - it.start) / it.speed).toDouble() } / 1000).toInt()
                            Text("🎞 ${clips.size} · ⏱ ${seconds}s", fontSize = 12.sp, color = Color.Gray)
                            Row {
                                TextButton({ Store.save(context, System.currentTimeMillis().toString(), clips); ids = Store.ids(context) }) { Text("⧉") }
                                TextButton({ doomed = id }) { Text("🗑") }
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text("تطوير حمزة عامر هاشم", Modifier.align(Alignment.CenterHorizontally), fontSize = 12.sp, color = Color.Gray)
    }
    doomed?.let { id ->
        AlertDialog({ doomed = null },
            { TextButton({ Store.delete(context, id); ids = Store.ids(context); doomed = null }) { Text(t("حذف", "Delete")) } },
            dismissButton = { TextButton({ doomed = null }) { Text(t("إلغاء", "Cancel")) } },
            title = { Text(t("حذف المشروع؟", "Delete project?")) })
    }
}

@Composable
fun Cover(c: Clip?) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, c?.uri) {
        value = if (c == null) null else withContext(Dispatchers.IO) {
            if (c.image) loadImage(context, c.uri, 500)?.asImageBitmap() else {
                val r = MediaMetadataRetriever()
                runCatching {
                    r.setDataSource(context, Uri.parse(c.uri))
                    r.getScaledFrameAtTime(c.start * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 500, 500)?.asImageBitmap()
                }.also { r.release() }.getOrNull()
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(170.dp).background(Color.Black), Alignment.Center) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Text("🎬", fontSize = 40.sp)
    }
}
