package com.klyvora.editor

import android.graphics.Matrix
import androidx.media3.common.Effect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.RgbMatrix
import kotlin.math.sin

val TRANSITIONS = listOf(
    "fade" to "🌑", "white" to "⚪", "flash" to "⚡", "zoom in" to "🔍", "zoom out" to "🔎", "left" to "⬅", "right" to "➡",
    "up" to "⬆", "down" to "⬇", "spin" to "🌀", "shake" to "📳", "stretch" to "↔", "flip" to "🔄", "bounce" to "🏀"
)

fun transition(kind: String, ratio: Float, speed: Float): Effect? {
    if (kind.isEmpty()) return null
    var start = -1L
    fun progress(us: Long): Float {
        if (start < 0 || us < start) start = us
        return ((us - start) / (600_000f * speed)).coerceIn(0f, 1f)
    }
    if (kind == "fade" || kind == "white" || kind == "flash") return RgbMatrix { us, _ ->
        val p = progress(us)
        val gain = if (kind == "flash") 1f else p
        val add = when (kind) { "white" -> 1f - p; "flash" -> (1f - p) * 1.5f; else -> 0f }
        floatArrayOf(gain, 0f, 0f, 0f, 0f, gain, 0f, 0f, 0f, 0f, gain, 0f, add, add, add, 1f)
    }
    return MatrixTransformation { us ->
        val p = progress(us)
        val q = (1f - p) * (1f - p)
        Matrix().apply {
            when (kind) {
                "zoom in" -> setScale(1f - q * 0.8f, 1f - q * 0.8f)
                "zoom out" -> setScale(1f + q, 1f + q)
                "left" -> setTranslate(q * 2, 0f)
                "right" -> setTranslate(-q * 2, 0f)
                "up" -> setTranslate(0f, -q * 2)
                "down" -> setTranslate(0f, q * 2)
                "spin" -> { setScale(ratio, 1f); postRotate(q * 180); postScale((1f - q * 0.7f) / ratio, 1f - q * 0.7f) }
                "shake" -> setTranslate(sin(p * 40) * (1f - p) * 0.12f, 0f)
                "stretch" -> setScale(1f + q * 2, 1f)
                "flip" -> setScale(maxOf(0.05f, p), 1f)
                "bounce" -> { val s = 1f + sin(p * 12) * (1f - p) * 0.25f; setScale(s, s) }
            }
        }
    }
}
