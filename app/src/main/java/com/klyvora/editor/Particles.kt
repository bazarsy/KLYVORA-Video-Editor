package com.klyvora.editor

import android.graphics.*
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class Fx(val id: String, val icon: String, val glyph: String, val color: String, val dir: Int)

val FX = listOf(
    Fx("stars", "🌠", "*", "#FFFFFF", 1),
    Fx("goldstars", "🌟", "*", "#FFD24A", 1),
    Fx("bluestars", "💫", "*", "#7FD4FF", 1),
    Fx("meteors", "☄", "*", "#FF8A3D", 1),
    Fx("starrain", "⭐", "★", "#FFFFFF", 1),
    Fx("goldrain", "🌟", "★", "#FFD24A", 1),
    Fx("starfield", "✨", "★", "#FFFFFF", 0),
    Fx("sparkles", "✨", "✦", "#FFFFFF", 0),
    Fx("goldspark", "💛", "✦", "#FFD24A", 0),
    Fx("pinkspark", "🌸", "✦", "#FF7AC8", 0),
    Fx("bluespark", "🔹", "✦", "#6FC8FF", 0),
    Fx("rainbowspark", "🌈", "✦", "rainbow", 0),
    Fx("diamonds", "💎", "◆", "#BFEFFF", 0),
    Fx("snow", "❄", ".", "#FFFFFF", 1),
    Fx("snowflakes", "❄", "❄", "#FFFFFF", 1),
    Fx("blizzard", "🌨", ".", "#E8F4FF", 3),
    Fx("rain", "🌧", "|", "#BED7FF", 5),
    Fx("heavyrain", "⛈", "|", "#8FB4E8", 8),
    Fx("hearts", "💗", "♥", "#FF5096", 1),
    Fx("redhearts", "❤", "♥", "#FF2D2D", 1),
    Fx("loveup", "💘", "♥", "#FF7AC8", -1),
    Fx("hearts-mix", "💕", "♥", "rainbow", -1),
    Fx("bubbles", "🫧", "o", "#CFF3FF", -1),
    Fx("colorbubbles", "🔵", "o", "rainbow", -1),
    Fx("gold", "🟡", ".", "#FFC846", -1),
    Fx("embers", "🔥", ".", "#FF6A1A", -2),
    Fx("fireflies", "🪲", ".", "#D8FF5A", 0),
    Fx("dust", "🌫", ".", "#D8CBB0", 0),
    Fx("petals", "🌸", "❀", "#FFB7D5", 1),
    Fx("flowers", "🌼", "✿", "#FFFFFF", 1),
    Fx("roses", "🌹", "❀", "#E0234E", 1),
    Fx("leaves", "🍂", "◆", "#D9782D", 1),
    Fx("greenleaves", "🍃", "◆", "#5CC46A", 1),
    Fx("confetti", "🎊", "■", "rainbow", 2),
    Fx("triangles", "🔺", "▲", "rainbow", 1),
    Fx("party", "🎉", "●", "rainbow", 2),
    Fx("music", "🎵", "♪", "#FFFFFF", -1),
    Fx("colormusic", "🎶", "♫", "rainbow", -1),
    Fx("neon", "💠", "o", "#00F0FF", 0),
    Fx("matrix", "🟩", "|", "#30FF70", 4),
)

class Particles(private val kind: String, private val amount: Float, private val speed: Float) : BitmapOverlay() {
    private var frames: Array<Bitmap>? = null
    private var w = 720
    private var h = 1280
    private var turn = 0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun configure(videoSize: Size) {
        w = videoSize.width; h = videoSize.height; frames = null
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val f = frames ?: Array(2) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }.also { frames = it }
        turn = 1 - turn
        val bmp = f[turn]
        bmp.eraseColor(Color.TRANSPARENT)
        val c = Canvas(bmp)
        val time = (presentationTimeUs % 600_000_000L) / 1_000_000f * speed
        val rnd = Random(7)
        val unit = minOf(w, h) / 100f
        val fx = FX.find { it.id == kind } ?: FX[0]
        repeat((15 + amount * 120).toInt()) {
            val x0 = rnd.nextFloat()
            val y0 = rnd.nextFloat()
            val s = (0.4f + rnd.nextFloat()) * unit
            val v = (0.08f + rnd.nextFloat() * 0.2f) * fx.dir
            val y = ((y0 + time * v) % 1f + 1f) % 1f * h
            var x = x0 * w + sin(time * 2 + y0 * 9) * unit * 2
            if (fx.glyph == "*") x = ((x0 - time * v * 0.5f) % 1f + 1f) % 1f * w
            p.style = Paint.Style.FILL
            p.strokeWidth = s / 3
            p.textSize = s * 4
            p.color = if (fx.color == "rainbow") Color.HSVToColor(floatArrayOf(x0 * 360f, 0.7f, 1f)) else Color.parseColor(fx.color)
            if (fx.dir == 0) p.alpha = (abs(sin(time * 3 + x0 * 20)) * 255).toInt()
            when (fx.glyph) {
                "*" -> { p.alpha = 110; c.drawLine(x, y, x + s * 6, y - s * 6, p); p.alpha = 255; c.drawCircle(x, y, s / 2, p) }
                "|" -> c.drawLine(x, y, x, y + s * 5, p)
                "." -> c.drawCircle(x, y, s / 2, p)
                "o" -> { p.style = Paint.Style.STROKE; c.drawCircle(x, y, s * 1.6f, p) }
                else -> c.drawText(fx.glyph, x, y, p)
            }
        }
        return bmp
    }
}
