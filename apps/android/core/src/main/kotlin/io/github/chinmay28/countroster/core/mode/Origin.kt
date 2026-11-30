package io.github.chinmay28.countroster.core.mode

import java.net.URI

/**
 * A CountRoster server's origin — scheme, host and port, nothing else. The
 * web view is locked to it: navigation inside it stays, anything else opens
 * in the browser.
 */
data class Origin(val scheme: String, val host: String, val port: Int) {
    init {
        require(scheme == "http" || scheme == "https")
    }

    private val defaultPort get() = if (scheme == "https") 443 else 80

    override fun toString(): String =
        "$scheme://${if (host.contains(':')) "[$host]" else host}${if (port == defaultPort) "" else ":$port"}"

    /** What the mode badge shows: "host" or "host:port". */
    val display: String get() = toString().substringAfter("://")

    /** Whether [url] belongs to this origin (same scheme, host and effective port). */
    fun owns(url: String): Boolean = try {
        val u = URI(url)
        val scheme = u.scheme?.lowercase()
        val p = if (u.port == -1) (if (scheme == "https") 443 else 80) else u.port
        scheme == this.scheme && u.host?.lowercase()?.trim('[', ']') == host && p == port
    } catch (_: Exception) {
        false
    }

    companion object {
        /** CountRoster's default port (cmd/countroster serve). */
        const val DEFAULT_PORT = 8787

        /**
         * Reads what someone typed: "192.168.1.20", "pi.local:8787",
         * "https://counts.example.com". With no scheme, [defaultScheme] applies
         * (the setup screen's https/http choice); with no port, a bare http
         * address gets CountRoster's 8787 and https the standard 443 — a
         * server behind TLS is almost always behind a proxy on 443.
         */
        fun parse(input: String, defaultScheme: String = "http"): Result<Origin> {
            val text = input.trim().trimEnd('/')
            if (text.isEmpty()) return Result.failure(IllegalArgumentException("Enter the server's address."))
            val hasScheme = text.contains("://")
            val withScheme = if (hasScheme) text else "$defaultScheme://$text"
            return try {
                val u = URI(withScheme)
                val scheme = u.scheme?.lowercase()
                if (scheme != "http" && scheme != "https") {
                    return Result.failure(IllegalArgumentException("Use an http:// or https:// address."))
                }
                val host = u.host?.lowercase()?.trim('[', ']')
                if (host.isNullOrEmpty()) return Result.failure(IllegalArgumentException("That isn't a server address."))
                if (!u.rawPath.isNullOrEmpty() && u.rawPath != "/") {
                    return Result.failure(IllegalArgumentException("Enter just the server's address, without a path."))
                }
                if (u.rawQuery != null || u.rawFragment != null || u.rawUserInfo != null) {
                    return Result.failure(IllegalArgumentException("Enter just the server's address."))
                }
                val port = when {
                    u.port != -1 -> u.port
                    scheme == "https" -> 443
                    hasScheme -> 80
                    else -> DEFAULT_PORT
                }
                Result.success(Origin(scheme, host, port))
            } catch (_: Exception) {
                Result.failure(IllegalArgumentException("That isn't a server address."))
            }
        }
    }
}
