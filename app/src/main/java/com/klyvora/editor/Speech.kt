package com.klyvora.editor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

object Speech {
    private fun root(c: Context) = File(c.filesDir, "vosk")
    fun model(c: Context): File? = root(c).walk().firstOrNull { File(it, "am").isDirectory || File(it, "final.mdl").isFile }

    fun install(c: Context, zip: Uri) {
        val dir = root(c).apply { deleteRecursively(); mkdirs() }
        ZipInputStream(c.contentResolver.openInputStream(zip)!!).use { z ->
            while (true) {
                val entry = z.nextEntry ?: break
                val out = File(dir, entry.name)
                require(out.canonicalPath.startsWith(dir.canonicalPath + File.separator)) { "bad zip" }
                if (entry.isDirectory) out.mkdirs()
                else { out.parentFile?.mkdirs(); out.outputStream().use { z.copyTo(it) } }
            }
        }
    }

    /** Returns lines of "startMs|endMs|text", timed against the source file. */
    fun transcribe(c: Context, clip: Clip): String {
        val extractor = MediaExtractor()
        extractor.setDataSource(c, Uri.parse(clip.uri), null)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
        } ?: error("no audio")
        val format = extractor.getTrackFormat(track)
        extractor.selectTrack(track)
        extractor.seekTo(clip.start * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val words = mutableListOf<Triple<Long, Long, String>>()
        val model = Model(model(c)!!.path)
        val recognizer = Recognizer(model, 16000f).apply { setWords(true) }
        fun collect(json: String) {
            val list = JSONObject(json).optJSONArray("result") ?: return
            for (i in 0 until list.length()) list.getJSONObject(i).let {
                words += Triple(clip.start + (it.getDouble("start") * 1000).toLong(),
                    clip.start + (it.getDouble("end") * 1000).toLong(), it.getString("word"))
            }
        }
        try {
            val info = MediaCodec.BufferInfo()
            var next = 0.0
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (size < 0 || extractor.sampleTime > clip.end * 1000) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true
                        } else { codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0); extractor.advance() }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (o >= 0) {
                    val pcm = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val frames = info.size / 2 / channels
                    val mono = ShortArray((frames * 16000L / rate).toInt() + 2)
                    var n = 0
                    while (next < frames && n < mono.size) { mono[n++] = pcm.get(next.toInt() * channels); next += rate / 16000.0 }
                    next -= frames
                    if (n > 0 && recognizer.acceptWaveForm(mono, n)) collect(recognizer.result)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            collect(recognizer.finalResult)
        } finally {
            recognizer.close(); model.close(); codec.release(); extractor.release()
        }
        return words.chunked(5).joinToString("\n") { line -> "${line.first().first}|${line.last().second}|${line.joinToString(" ") { it.third }}" }
    }
}
