package com.noteflow.pad.engine

import android.util.Log
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import com.noteflow.pad.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/** Turns ink into text. */
internal interface InkRecognizer {
    /**
     * What [line] may say, the likeliest first. Text that starts with a space begins a new word after [before].
     *
     * @param line ink that is about [HEIGHT] tall.
     * @param ruled whether to tell the recognizer how tall a line is. It then sees small letters as small ones.
     */
    suspend fun recognize(line: InkLine, before: String, ruled: Boolean): List<String>

    fun close() = Unit

    companion object {
        const val HEIGHT = 140f
    }
}

/** Reads ink on the device with ML Kit. */
internal class MlKitRecognizer(private val client: DigitalInkRecognizer) : InkRecognizer {
    override suspend fun recognize(line: InkLine, before: String, ruled: Boolean): List<String> {
        val ink = Ink.builder()
        for (stroke in line.strokes) {
            val s = Ink.Stroke.builder()
            for (p in stroke) s.addPoint(Ink.Point.create(p.x, p.y, p.t))
            // A dot needs a second point to count as a stroke.
            stroke.singleOrNull()?.let { s.addPoint(Ink.Point.create(it.x + 0.6f, it.y + 0.6f, it.t + 12L)) }
            ink.addStroke(s.build())
        }
        val context = RecognitionContext.builder().setPreContext(before)
        if (ruled) context.setWritingArea(WritingArea(line.width + 100f, InkRecognizer.HEIGHT * 2.1f))
        return try {
            client.recognize(ink.build(), context.build()).await().candidates.map { it.text }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) Log.w("LinenBeautify", "recognize failed", e)
            emptyList()
        }
    }

    override fun close() = client.close()
}
