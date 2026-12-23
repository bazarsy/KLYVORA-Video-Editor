package com.klyvora.editor

import android.content.Context
import android.net.Uri
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.*
import androidx.media3.transformer.*
import com.google.common.collect.ImmutableList
import org.json.JSONArray
import org.json.JSONObject

data class Clip(
    val uri: String, val duration: Long, val start: Long = 0, val end: Long = duration,
    val speed: Float = 1f, val rotation: Float = 0f, val flip: Boolean = false, val mute: Boolean = false,
    val brightness: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f,
    val gray: Boolean = false, val text: String = "",
    val filter: String = "", val strength: Float = 1f,
    val fx: String = "", val fxAmount: Float = 0.4f, val fxSpeed: Float = 1f, val image: Boolean = false, val warmth: Float = 0f, val tint: Float = 0f, val trans: String = "",
    val pip: String = "", val pipVideo: Boolean = false, val pipX: Float = 0.72f, val pipY: Float = 0.22f,
    val pipSize: Float = 0.4f, val pipAlpha: Float = 1f,
    val tSize: Float = 1f, val tX: Float = 0.5f, val tY: Float = 0.8f, val sSize: Float = 1f, val sX: Float = 0.5f, val sY: Float = 0.35f, val zoom: Float = 1f, val panX: Float = 0f, val panY: Float = 0f, val angle: Float = 0f, val crop: Float = 0f, val volume: Float = 1f, val tStyle: String = "", val tAnim: String = "", val sticker: String = "", val motion: String = "", val tColor: Int = 0, val font: String = "", val subs: String = "", val flipV: Boolean = false, val invert: Boolean = false
) {
    fun json() = JSONObject().put("uri", uri).put("duration", duration).put("start", start).put("end", end)
        .put("speed", speed.toDouble()).put("rotation", rotation.toDouble()).put("flip", flip).put("mute", mute)
        .put("brightness", brightness.toDouble()).put("contrast", contrast.toDouble())
        .put("saturation", saturation.toDouble()).put("gray", gray).put("text", text)
        .put("filter", filter).put("strength", strength.toDouble())
        .put("fx", fx).put("fxAmount", fxAmount.toDouble()).put("fxSpeed", fxSpeed.toDouble()).put("image", image).put("warmth", warmth.toDouble()).put("tint", tint.toDouble()).put("trans", trans).put("pip", pip).put("pipVideo", pipVideo).put("pipX", pipX.toDouble())
        .put("pipY", pipY.toDouble()).put("pipSize", pipSize.toDouble()).put("pipAlpha", pipAlpha.toDouble())
        .put("tSize", tSize.toDouble())
        .put("tX", tX.toDouble())
        .put("tY", tY.toDouble())
        .put("sSize", sSize.toDouble())
        .put("sX", sX.toDouble())
        .put("sY", sY.toDouble())
        .put("zoom", zoom.toDouble())
        .put("panX", panX.toDouble())
        .put("panY", panY.toDouble())
        .put("angle", angle.toDouble())
        .put("crop", crop.toDouble())
        .put("volume", volume.toDouble()).put("tStyle", tStyle).put("tAnim", tAnim).put("sticker", sticker).put("motion", motion).put("tColor", tColor).put("font", font).put("subs", subs).put("flipV", flipV).put("invert", invert)

    fun mediaItem() = if (image) MediaItem.Builder().setUri(Uri.parse(uri)).setImageDurationMs(end - start).build()
        else MediaItem.Builder().setUri(Uri.parse(uri)).setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start).setEndPositionMs(end).build()
    ).build()

    fun videoEffects(): MutableList<Effect> {
        val list = mutableListOf<Effect>()
        if (rotation != 0f || flip) list += ScaleAndRotateTransformation.Builder()
            .setScale(if (flip) -1f else 1f, 1f).setRotationDegrees(rotation).build()
        if (warmth != 0f || tint != 0f) list += RgbAdjustment.Builder()
            .setRedScale(1f + warmth).setGreenScale(1f - tint).setBlueScale(1f - warmth).build()
        if (crop > 0f) list += Crop(-1f + crop, 1f - crop, -1f + crop, 1f - crop)
        if (flipV) list += ScaleAndRotateTransformation.Builder().setScale(1f, -1f).build()
        if (angle != 0f) list += ScaleAndRotateTransformation.Builder().setRotationDegrees(angle).build()
        if (zoom != 1f || panX != 0f || panY != 0f) list += MatrixTransformation {
            android.graphics.Matrix().apply { setScale(zoom, zoom); postTranslate(panX, panY) }
        }
        if (motion == "shake" || motion == "pulse") list += MatrixTransformation { us ->
            val s = us / 1_000_000f
            android.graphics.Matrix().apply {
                if (motion == "shake") { setScale(1.08f, 1.08f); postTranslate(kotlin.math.sin(s * 37) * 0.04f, kotlin.math.cos(s * 29) * 0.04f) }
                else (1.05f + kotlin.math.sin(s * 6) * 0.05f).let { setScale(it, it) }
            }
        }
        if (motion == "strobe" || motion == "flicker") list += RgbMatrix { us, _ ->
            val k = if (motion == "strobe") (if (us / 100_000 % 2 == 0L) 1.6f else 1f) else 1f + kotlin.math.sin(us / 30_000f) * 0.2f
            floatArrayOf(k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, 1f)
        }
        if (invert) list += RgbFilter.createInvertedFilter()
        if (brightness != 0f) list += Brightness(brightness)
        if (contrast != 0f) list += Contrast(contrast)
        if (saturation != 0f) list += HslAdjustment.Builder().adjustSaturation(saturation).build()
        if (gray) list += RgbFilter.createGrayscaleFilter()
        FILTERS.find { it.name == filter }?.let { f ->
            val k = strength
            list += RgbAdjustment.Builder().setRedScale(1f + (f.r - 100) / 100f * k)
                .setGreenScale(1f + (f.g - 100) / 100f * k).setBlueScale(1f + (f.bl - 100) / 100f * k).build()
            if (f.b != 0) list += Brightness(f.b / 100f * k)
            if (f.c != 0) list += Contrast(f.c / 100f * k)
            if (f.s != 0) list += HslAdjustment.Builder().adjustSaturation(f.s * k).build()
        }
        return list
    }

    fun fxEffect(): Effect? = if (fx.isEmpty()) null
        else OverlayEffect(ImmutableList.of<TextureOverlay>(Particles(fx, fxAmount, fxSpeed)))

    fun pipEffect(): Effect? = if (pip.isEmpty()) null
        else OverlayEffect(ImmutableList.of<TextureOverlay>(Pip(this)))

    fun textEffect(): Effect? = if (text.isBlank() && sticker.isEmpty() && subs.isEmpty()) null
        else OverlayEffect(ImmutableList.of<TextureOverlay>(Caption(this)))
}

fun clipOf(o: JSONObject) = Clip(
    o.getString("uri"), o.getLong("duration"), o.getLong("start"), o.getLong("end"),
    o.getDouble("speed").toFloat(), o.getDouble("rotation").toFloat(), o.getBoolean("flip"), o.getBoolean("mute"),
    o.getDouble("brightness").toFloat(), o.getDouble("contrast").toFloat(), o.getDouble("saturation").toFloat(),
    o.getBoolean("gray"), o.getString("text"),
    o.optString("filter", ""), o.optDouble("strength", 1.0).toFloat(),
    o.optString("fx", ""), o.optDouble("fxAmount", 0.4).toFloat(), o.optDouble("fxSpeed", 1.0).toFloat(), o.optBoolean("image", false), o.optDouble("warmth", 0.0).toFloat(), o.optDouble("tint", 0.0).toFloat(), o.optString("trans", ""), o.optString("pip", ""), o.optBoolean("pipVideo"),
    o.optDouble("pipX", 0.72).toFloat(), o.optDouble("pipY", 0.22).toFloat(),
    o.optDouble("pipSize", 0.4).toFloat(), o.optDouble("pipAlpha", 1.0).toFloat(),
    o.optDouble("tSize", 1.0).toFloat(),
    o.optDouble("tX", 0.5).toFloat(),
    o.optDouble("tY", 0.8).toFloat(),
    o.optDouble("sSize", 1.0).toFloat(),
    o.optDouble("sX", 0.5).toFloat(),
    o.optDouble("sY", 0.35).toFloat(),
    o.optDouble("zoom", 1.0).toFloat(),
    o.optDouble("panX", 0.0).toFloat(),
    o.optDouble("panY", 0.0).toFloat(),
    o.optDouble("angle", 0.0).toFloat(),
    o.optDouble("crop", 0.0).toFloat(),
    o.optDouble("volume", 1.0).toFloat(),
    o.optString("tStyle", ""),
    o.optString("tAnim", ""),
    o.optString("sticker", ""),
    o.optString("motion", ""),
    o.optInt("tColor"), font = o.optString("font", ""), subs = o.optString("subs", ""),
    flipV = o.optBoolean("flipV"),
    invert = o.optBoolean("invert")
)

object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("project", Context.MODE_PRIVATE)
    fun ids(c: Context) = prefs(c).all.keys.filter { it.startsWith("p_") }.map { it.drop(2) }.sortedDescending()
    fun save(c: Context, id: String, clips: List<Clip>) =
        prefs(c).edit().putString("p_$id", JSONArray(clips.map { it.json() }).toString()).apply()
    fun load(c: Context, id: String): List<Clip> = runCatching {
        val a = JSONArray(prefs(c).getString("p_$id", "[]"))
        List(a.length()) { clipOf(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())
    fun delete(c: Context, id: String) = prefs(c).edit().remove("p_$id").apply()
}

val RATIOS = listOf("9:16" to 9f / 16, "16:9" to 16f / 9, "1:1" to 1f, "4:5" to 4f / 5, "3:4" to 3f / 4, "21:9" to 21f / 9, "Auto" to 0f, "2:3" to 2f / 3)
val LAYOUTS = listOf(Presentation.LAYOUT_SCALE_TO_FIT, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP, Presentation.LAYOUT_STRETCH_TO_FIT)

fun composition(clips: List<Clip>, short: Int, ratio: Float, layout: Int,
    music: String = "", musicVolume: Float = 0.6f, videoVolume: Float = 1f, musicFrom: Long = 0, musicTo: Long = 0): Composition {
    val width = if (ratio < 1f) short else (short * ratio).toInt() / 2 * 2
    val height = if (ratio < 1f) (short / ratio).toInt() / 2 * 2 else short
    val items = clips.map { c ->
        val video = c.videoEffects()
        video += Presentation.createForWidthAndHeight(width, height, layout)
        transition(c.trans, ratio, c.speed)?.let { video += it }
        c.fxEffect()?.let { video += it }
        c.pipEffect()?.let { video += it }
        c.textEffect()?.let { video += it }
        val audio = SonicAudioProcessor().apply { setSpeed(c.speed) }
        if (c.speed != 1f) video += SpeedChangeEffect(c.speed)
        val sound = mutableListOf<androidx.media3.common.audio.AudioProcessor>()
        if (c.speed != 1f) sound += audio
        if (videoVolume * c.volume != 1f && !c.image) sound += gain(videoVolume * c.volume)
        EditedMediaItem.Builder(c.mediaItem()).setRemoveAudio(c.mute && !c.image)
            .apply { if (c.image) { setDurationUs((c.end - c.start) * 1000); setFrameRate(30) } }
           
            .setEffects(Effects(sound, video)).build()
    }
    val sequences = mutableListOf(EditedMediaItemSequence(items))
    if (music.isNotEmpty()) sequences += EditedMediaItemSequence(listOf(
        EditedMediaItem.Builder(songItem(music, musicFrom, musicTo)).setRemoveVideo(true)
            .setEffects(Effects(listOf(gain(musicVolume)), emptyList())).build()), true)
    return Composition.Builder(sequences[0], *sequences.drop(1).toTypedArray()).experimentalSetForceAudioTrack(true).build()
}

fun songItem(uri: String, from: Long, to: Long) = MediaItem.Builder().setUri(Uri.parse(uri)).setClippingConfiguration(
    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from)
        .setEndPositionMs(if (to > from) to else androidx.media3.common.C.TIME_END_OF_SOURCE).build()).build()
