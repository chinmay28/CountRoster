package io.github.chinmay28.countroster

import io.github.chinmay28.countroster.engine.EngineClient
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads a file the server's page asked to save (`saveUrl` over the
 * bridge), in "Connect to a server" mode. The caller has already checked the
 * path is on the server's own origin; the WebView's cookies for it go along,
 * so the request is the one the page itself would make.
 */
object ServerDownload {
    /** Fetch [url] into [dest]; returns the filename the server suggested, if any. */
    fun download(url: String, cookies: String?, dest: File): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 5 * 60_000
            if (!cookies.isNullOrEmpty()) conn.setRequestProperty("Cookie", cookies)
            val status = conn.responseCode
            if (status != 200) {
                val detail = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull()
                throw IOException("the server answered $status${detail?.let { ": $it" } ?: ""}")
            }
            dest.outputStream().use { out -> conn.inputStream.use { it.copyTo(out) } }
            return EngineClient.filenameFromDisposition(conn.getHeaderField("Content-Disposition"))
        } finally {
            conn.disconnect()
        }
    }
}
