package com.klyvora.editor

import android.graphics.*
import android.text.*
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import kotlin.math.abs
import kotlin.math.sin

val TEXT_COLORS = listOf(0xFFFFFFFF, 0xFF000000, 0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00, 0xFF34C759, 0xFF00C7FF, 0xFF007AFF, 0xFFAF52DE, 0xFFFF2D92).map { it.toInt() }
val TEXT_STYLES = listOf("bg", "outline", "shadow", "glow", "bold", "italic", "underline", "gradient")
val TEXT_ANIMS = listOf("type", "words", "fade", "up", "left", "bounce", "pulse", "spin", "zoom", "shake", "blink")

/** Text and emoji sticker drawn over a clip. */
class Caption(private val c: Clip) : BitmapOverlay() {
    private var frames: Array<Bitmap>? = null
    private var w = 720
    private var h = 1280
    private var turn = 0
    private var start = -1L
    private var drawn = false

    override fun configure(videoSize: Size) {
        w = videoSize.width; h = videoSize.height; frames = null; drawn = false
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val f = frames ?: Array(2) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }.also { frames = it }
        if (drawn && c.tAnim.isEmpty() && c.subs.isEmpty()) return f[turn]
        if (start < 0 || presentationTimeUs < start) start = presentationTimeUs
        val time = (presentationTimeUs - start) / 1_000_000f
        turn = 1 - turn
        f[turn].eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(f[turn])
        val unit = minOf(w, h) / 100f
        if (c.sticker.isNotEmpty()) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = unit * 20 * c.sSize; textAlign = Paint.Align.CENTER }
            canvas.drawText(c.sticker, w * c.sX, h * c.sY, p)
        }
        val now = c.start + (time * 1000).toLong()
        val line = c.subs.lineSequence().map { it.split("|", limit = 3) }
            .firstOrNull { it.size == 3 && now >= (it[0].toLongOrNull() ?: 0) && now <= (it[1].toLongOrNull() ?: 0) }?.get(2)
        val words = if (c.subs.isEmpty()) c.text else line ?: ""
        if (words.isNotBlank()) draw(canvas, words, time, unit)
        drawn = true
        return f[turn]
    }

    private fun draw(canvas: Canvas, full: String, time: Float, unit: Float) {
        val style = c.tStyle.split(",")
        val p = (time / 0.8f).coerceIn(0f, 1f)
        val text = when (c.tAnim) {
            "type" -> full.take((time * 12).toInt())
            "words" -> full.split(" ").take((time * 3).toInt() + 1).joinToString(" ")
            else -> full
        }
        if (text.isEmpty()) return
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = unit * 8 * c.tSize
            color = TEXT_COLORS[c.tColor % TEXT_COLORS.size]
            val look = (if ("bold" in style) 1 else 0) + (if ("italic" in style) 2 else 0)
            typeface = runCatching {
                if (c.font.startsWith("/")) Typeface.create(Typeface.createFromFile(c.font), look)
                else Typeface.create(c.font.ifEmpty { "sans-serif" }, look)
            }.getOrDefault(Typeface.DEFAULT)
            isUnderlineText = "underline" in style
            if ("shadow" in style) setShadowLayer(unit, unit / 2, unit / 2, Color.BLACK)
            if ("glow" in style) setShadowLayer(unit * 3, 0f, 0f, color)
            if ("gradient" in style) shader = LinearGradient(0f, 0f, w * 0.8f, 0f, color, Color.MAGENTA, Shader.TileMode.MIRROR)
        }
        val width = minOf((w * 0.9f).toInt(), Layout.getDesiredWidth(full, paint).toInt() + 2)
        fun layout(tp: TextPaint) = StaticLayout.Builder.obtain(text, 0, text.length, tp, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        val block = layout(paint)
        var x = w * c.tX
        var y = h * c.tY
        var scale = 1f
        var turnBy = 0f
        var alpha = 1f
        when (c.tAnim) {
            "fade" -> alpha = p
            "up" -> y += (1 - p) * h * 0.3f
            "left" -> x -= (1 - p) * w
            "bounce" -> y -= abs(sin(time * 5)) * unit * 6
            "pulse" -> scale = 1f + sin(time * 6) * 0.1f
            "spin" -> turnBy = (1 - p) * 360
            "zoom" -> scale = 0.1f + 0.9f * p
            "shake" -> x += sin(time * 40) * unit
            "blink" -> alpha = if ((time * 2).toInt() % 2 == 0) 1f else 0.15f
        }
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(turnBy)
        canvas.scale(scale, scale)
        canvas.translate(-width / 2f, -block.height / 2f)
        canvas.saveLayerAlpha(-w.toFloat(), -h.toFloat(), w.toFloat(), h.toFloat(), (alpha * 255).toInt())
        if ("bg" in style) canvas.drawRoundRect(-unit * 2, -unit, width + unit * 2, block.height + unit, unit * 2, unit * 2,
            Paint().apply { color = 0xAA000000.toInt() })
        if ("outline" in style) layout(TextPaint(paint).apply {
            this.style = Paint.Style.STROKE; strokeWidth = unit; shader = null
            color = if (c.tColor == 1) Color.WHITE else Color.BLACK
        }).draw(canvas)
        block.draw(canvas)
        canvas.restore()
        canvas.restore()
    }
}
