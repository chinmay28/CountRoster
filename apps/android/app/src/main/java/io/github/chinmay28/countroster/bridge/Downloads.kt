package io.github.chinmay28.countroster.bridge

import io.github.chinmay28.countroster.core.mode.Origin
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The bridge's saveUrl: fetch a same-origin path from the server into a file. */
object Downloads {
    private val dispositionName = Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)

    /** The absolute URL for [path] on [origin]; null for anything that isn't a same-origin path. */
    fun sameOriginUrl(origin: Origin, path: String): String? =
        if (path.startsWith("/") && !path.startsWith("//") && !path.contains('\\')) origin.toString() + path else null

    fun filenameFromDisposition(header: String?): String? =
        header?.let { dispositionName.find(it)?.groupValues?.get(1)?.trim() }
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }

    /** Downloads [url] into [dest]; returns the filename the server suggested, if any. */
    fun download(url: String, cookie: String?, dest: File): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 5 * 60_000
            cookie?.let { conn.setRequestProperty("Cookie", it) }
            val status = conn.responseCode
            if (status != 200) throw IOException("the server answered $status")
            dest.outputStream().use { out -> conn.inputStream.use { it.copyTo(out) } }
            return filenameFromDisposition(conn.getHeaderField("Content-Disposition"))
        } finally {
            conn.disconnect()
        }
    }
}
