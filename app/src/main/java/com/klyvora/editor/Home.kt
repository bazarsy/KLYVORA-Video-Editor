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
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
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
        ids.forEach { id ->
            val clips = remember(id) { Store.load(context, id) }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).clickable { vm.open(id) }.padding(10.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                clips.firstOrNull()?.let { Thumb(it, false) { vm.open(id) } }
                Column(Modifier.weight(1f)) {
                    Text(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(id.toLong())))
                    Text("${clips.size} " + t("مقطع", "clips"), fontSize = 12.sp, color = Color.Gray)
                }
                TextButton({ doomed = id }) { Text("🗑") }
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
