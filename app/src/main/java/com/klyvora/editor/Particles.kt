package com.klyvora.editor

import android.graphics.*
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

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
        val up = kind == "bubbles" || kind == "gold"
        repeat((15 + amount * 120).toInt()) {
            val x0 = rnd.nextFloat()
            val y0 = rnd.nextFloat()
            val s = (0.4f + rnd.nextFloat()) * unit
            val v = (0.08f + rnd.nextFloat() * 0.2f) * if (kind == "rain") 5f else 1f
            val y = ((y0 + time * v * if (up) -1 else 1) % 1f + 1f) % 1f * h
            var x = x0 * w + sin(time * 2 + y0 * 9) * unit * 2
            if (kind == "stars") x = ((x0 - time * v * 0.5f) % 1f + 1f) % 1f * w
            p.style = Paint.Style.FILL
            p.strokeWidth = s / 3
            p.textSize = s * 4
            p.color = when (kind) {
                "hearts" -> Color.rgb(255, 80, 150)
                "gold" -> Color.rgb(255, 200, 70)
                "rain" -> Color.argb(150, 190, 215, 255)
                else -> Color.WHITE
            }
            when (kind) {
                "stars" -> { c.drawLine(x, y, x + s * 6, y - s * 6, p.apply { alpha = 110 }); p.alpha = 255; c.drawCircle(x, y, s / 2, p) }
                "rain" -> c.drawLine(x, y, x - s, y + s * 5, p)
                "hearts" -> c.drawText("♥", x, y, p)
                "sparkles" -> { p.alpha = (abs(sin(time * 3 + x0 * 20)) * 255).toInt(); c.drawText("✦", x0 * w, y0 * h, p) }
                "bubbles" -> { p.style = Paint.Style.STROKE; c.drawCircle(x, y, s * 1.6f, p) }
                else -> c.drawCircle(x, y, s / 2, p)
            }
        }
        return bmp
    }
}
