package com.noteflow.pad.engine

import android.util.Base64
import com.google.gson.Gson
import com.noteflow.pad.model.PageContent
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Compresses page content (strokes + beautified text + shapes + compact images)
 * into a tiny gzip+Base64 string so it stays well within Firestore Spark free tier!
 */
object GzipCodec {
    private val gson = Gson()

    fun encodePage(content: PageContent): String {
        val jsonBytes = gson.toJson(content).toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(jsonBytes) }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    fun decodePage(encoded: String): PageContent {
        if (encoded.isBlank()) return PageContent()
        return runCatching {
            val gzBytes = Base64.decode(encoded, Base64.NO_WRAP)
            val raw = GZIPInputStream(ByteArrayInputStream(gzBytes)).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
            gson.fromJson(raw, PageContent::class.java) ?: PageContent()
        }.getOrElse { PageContent() }
    }
}
