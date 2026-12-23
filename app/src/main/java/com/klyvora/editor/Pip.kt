package com.klyvora.editor

import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay

lateinit var appContext: Context

fun gain(volume: Float) = ChannelMixingAudioProcessor().apply {
    listOf(1, 2, 6).forEach { putChannelMixingMatrix(ChannelMixingMatrix.create(it, it).scaleBy(volume)) }
}

/** Photo or silent video drawn on top of a clip. */
class Pip(private val c: Clip) : BitmapOverlay() {
    private var frames: Array<Bitmap>? = null
    private var turn = 0
    private var last = -1L
    private var w = 720
    private var h = 1280
    private var video: MediaMetadataRetriever? = null
    private var length = 1L
    private var still: Bitmap? = null

    override fun configure(videoSize: Size) {
        w = videoSize.width; h = videoSize.height; frames = null; last = -1
    }

    private fun source(index: Long): Bitmap? = runCatching {
        if (!c.pipVideo) {
            still ?: loadImage(appContext, c.pip, 900).also { still = it }
        } else {
            val r = video ?: MediaMetadataRetriever().also {
                it.setDataSource(appContext, Uri.parse(c.pip)); video = it
                length = it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 1L
            }
            r.getScaledFrameAtTime((index * 100 % maxOf(1L, length)) * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 480, 480)
        }
    }.getOrNull()

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val f = frames ?: Array(2) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }.also { frames = it }
        val index = if (c.pipVideo) presentationTimeUs / 100_000 else 0L
        if (index != last) {
            last = index
            turn = 1 - turn
            f[turn].eraseColor(Color.TRANSPARENT)
            source(index)?.let {
                val width = w * c.pipSize
                val height = width * it.height / it.width
                val left = w * c.pipX - width / 2
                val top = h * c.pipY - height / 2
                Canvas(f[turn]).drawBitmap(it, null, RectF(left, top, left + width, top + height),
                    Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (c.pipAlpha * 255).toInt() })
            }
        }
        return f[turn]
    }

    override fun release() {
        super.release(); video?.release(); video = null
    }
}
