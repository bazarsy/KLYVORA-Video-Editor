package com.klyvora.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun Clip.shown() = ((end - start) / speed).toLong()

/** CapCut-style timeline: fixed centre playhead, content scrolls under it. */
@Composable
fun Timeline(vm: Editor, position: Long, zoom: Float, onSeek: (Int, Long) -> Unit, onTab: (Int) -> Unit) {
    val clips = vm.clips
    val total = clips.sumOf { it.shown() }
    val current = clips.getOrNull(vm.selected) ?: return
    val now = clips.take(vm.selected).sumOf { it.shown() } + (position / current.speed).toLong()
    val scroll = rememberScrollState()
    val density = LocalDensity.current.density
    val pxPerMs = zoom * density / 1000f
    val dragged by scroll.interactionSource.collectIsDraggedAsState()
    var user by remember { mutableStateOf(false) }
    val seek by rememberUpdatedState(onSeek)
    val list by rememberUpdatedState(clips)

    LaunchedEffect(dragged, scroll.isScrollInProgress) {
        if (dragged) user = true else if (!scroll.isScrollInProgress) user = false
    }
    LaunchedEffect(now, zoom, scroll.maxValue) { if (!user) scroll.scrollTo((now * pxPerMs).toInt()) }
    LaunchedEffect(zoom) {
        snapshotFlow { scroll.value }.collect { value ->
            if (user) {
                var left = (value / pxPerMs).toLong()
                var i = 0
                while (i < list.lastIndex && left >= list[i].shown()) { left -= list[i].shown(); i++ }
                seek(i, (left * list[i].speed).toLong().coerceIn(0, list[i].end - list[i].start))
            }
        }
    }

    fun width(ms: Long) = (ms * zoom / 1000f).dp

    @Composable
    fun Lane(tab: Int, color: Color, label: (Clip) -> String) = Row {
        clips.forEachIndexed { i, c ->
            val text = label(c)
            Box(Modifier.width(width(c.shown())).height(20.dp).padding(horizontal = 1.dp).clip(RoundedCornerShape(5.dp))
                .background(if (text.isEmpty()) Color(0x10FFFFFF) else color)
                .clickable { vm.selected = i; onTab(tab) }, Alignment.CenterStart) {
                Text(text.ifEmpty { "＋" }, Modifier.padding(horizontal = 4.dp), fontSize = 10.sp, maxLines = 1)
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val half = maxWidth / 2
            Row(Modifier.horizontalScroll(scroll)) {
                Spacer(Modifier.width(half))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(Modifier.width(width(total)).height(14.dp)) {
                        val step = if (zoom < 30f) 5 else 1
                        for (second in 0..(total / 1000).toInt() step step) {
                            Text("${second / 60}:${"%02d".format(second % 60)}", Modifier.offset(x = width(second * 1000L)),
                                fontSize = 9.sp, color = Color.Gray)
                        }
                    }
                    Row {
                        clips.forEachIndexed { i, c ->
                            key(i) {
                                var drag by remember { mutableFloatStateOf(0f) }
                                var held by remember { mutableStateOf(false) }
                                Box(Modifier.zIndex(if (held) 1f else 0f)
                                    .graphicsLayer { translationX = drag; scaleY = if (held) 1.15f else 1f; alpha = if (held) 0.8f else 1f }
                                    .pointerInput(clips, zoom) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { held = true; vm.selected = i },
                                            onDragCancel = { held = false; drag = 0f },
                                            onDragEnd = {
                                                val centre = clips.take(i).sumOf { it.shown() } + c.shown() / 2 + drag / pxPerMs
                                                var to = 0
                                                var edge = 0L
                                                while (to < clips.lastIndex && centre > edge + clips[to].shown()) { edge += clips[to].shown(); to++ }
                                                held = false; drag = 0f
                                                vm.move(i, to)
                                            }
                                        ) { change, amount -> change.consume(); drag += amount.x }
                                    }) {
                                    Thumb(c, i == vm.selected, { a, b -> vm.change { it.copy(start = a, end = b) } }, zoom) { vm.selected = i }
                                }
                            }
                        }
                    }
                    Lane(5, Color(0xFF7C3AED)) { if (it.text.isEmpty()) "" else "T ${it.text}" }
                    Lane(10, Color(0xFF0E7490)) { if (it.pip.isEmpty()) "" else "🖼" }
                    Lane(1, Color(0xFFBE185D)) { listOf(it.fx, it.filter, it.trans).filter { s -> s.isNotEmpty() }.joinToString(" · ") }
                    Box(Modifier.width(width(total)).height(20.dp).clip(RoundedCornerShape(5.dp))
                        .background(if (vm.music.isEmpty()) Color(0x10FFFFFF) else Color(0xFF15803D)).clickable { onTab(9) },
                        Alignment.CenterStart) {
                        Text(if (vm.music.isEmpty()) t("＋ موسيقى", "＋ Music") else "🎵 ♪♫♪♫♪♫", Modifier.padding(horizontal = 4.dp), fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.width(half))
            }
            Box(Modifier.align(Alignment.Center).width(2.dp).height(154.dp).background(Color.White))
        }
    }
}
