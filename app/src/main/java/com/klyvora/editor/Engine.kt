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
    val pipSize: Float = 0.4f, val pipAlpha: Float = 1f
) {
    fun json() = JSONObject().put("uri", uri).put("duration", duration).put("start", start).put("end", end)
        .put("speed", speed.toDouble()).put("rotation", rotation.toDouble()).put("flip", flip).put("mute", mute)
        .put("brightness", brightness.toDouble()).put("contrast", contrast.toDouble())
        .put("saturation", saturation.toDouble()).put("gray", gray).put("text", text)
        .put("filter", filter).put("strength", strength.toDouble())
        .put("fx", fx).put("fxAmount", fxAmount.toDouble()).put("fxSpeed", fxSpeed.toDouble()).put("image", image).put("warmth", warmth.toDouble()).put("tint", tint.toDouble()).put("trans", trans).put("pip", pip).put("pipVideo", pipVideo).put("pipX", pipX.toDouble())
        .put("pipY", pipY.toDouble()).put("pipSize", pipSize.toDouble()).put("pipAlpha", pipAlpha.toDouble())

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

    fun textEffect(): Effect? {
        if (text.isBlank()) return null
        val s = SpannableString(text)
        s.setSpan(AbsoluteSizeSpan(64), 0, s.length, 0)
        s.setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, s.length, 0)
        return OverlayEffect(ImmutableList.of<TextureOverlay>(TextOverlay.createStaticTextOverlay(s)))
    }
}

fun clipOf(o: JSONObject) = Clip(
    o.getString("uri"), o.getLong("duration"), o.getLong("start"), o.getLong("end"),
    o.getDouble("speed").toFloat(), o.getDouble("rotation").toFloat(), o.getBoolean("flip"), o.getBoolean("mute"),
    o.getDouble("brightness").toFloat(), o.getDouble("contrast").toFloat(), o.getDouble("saturation").toFloat(),
    o.getBoolean("gray"), o.getString("text"),
    o.optString("filter", ""), o.optDouble("strength", 1.0).toFloat(),
    o.optString("fx", ""), o.optDouble("fxAmount", 0.4).toFloat(), o.optDouble("fxSpeed", 1.0).toFloat(), o.optBoolean("image", false), o.optDouble("warmth", 0.0).toFloat(), o.optDouble("tint", 0.0).toFloat(), o.optString("trans", ""), o.optString("pip", ""), o.optBoolean("pipVideo"),
    o.optDouble("pipX", 0.72).toFloat(), o.optDouble("pipY", 0.22).toFloat(),
    o.optDouble("pipSize", 0.4).toFloat(), o.optDouble("pipAlpha", 1.0).toFloat()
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

val RATIOS = listOf("9:16" to 9f / 16, "16:9" to 16f / 9, "1:1" to 1f, "4:5" to 4f / 5, "3:4" to 3f / 4, "21:9" to 21f / 9, "Auto" to 0f)
val LAYOUTS = listOf(Presentation.LAYOUT_SCALE_TO_FIT, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP, Presentation.LAYOUT_STRETCH_TO_FIT)

fun composition(clips: List<Clip>, short: Int, ratio: Float, layout: Int,
    music: String = "", musicVolume: Float = 0.6f, videoVolume: Float = 1f): Composition {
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
        if (videoVolume != 1f && !c.image) sound += gain(videoVolume)
        EditedMediaItem.Builder(c.mediaItem()).setRemoveAudio(c.mute && !c.image)
            .apply { if (c.image) { setDurationUs((c.end - c.start) * 1000); setFrameRate(30) } }
           
            .setEffects(Effects(sound, video)).build()
    }
    val sequences = mutableListOf(EditedMediaItemSequence(items))
    if (music.isNotEmpty()) sequences += EditedMediaItemSequence(listOf(
        EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(music))).setRemoveVideo(true)
            .setEffects(Effects(listOf(gain(musicVolume)), emptyList())).build()), true)
    return Composition.Builder(sequences[0], *sequences.drop(1).toTypedArray()).experimentalSetForceAudioTrack(true).build()
}
