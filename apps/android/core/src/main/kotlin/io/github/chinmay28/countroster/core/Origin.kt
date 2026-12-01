package io.github.chinmay28.countroster.core

import java.net.URI
import java.util.Locale

/**
 * Where a CountRoster server is: a scheme, a host and a port, and nothing
 * else.
 *
 * Everything the thin client trusts is keyed on this. The web view loads only
 * this origin (anything else opens in the browser), so the native bridge is
 * only ever offered to the server's own page, and a download is fetched from
 * it with the web view's cookies only when its path is on it.
 */
data class Origin(val scheme: String, val host: String, val port: Int) {

    init {
        require(scheme == "http" || scheme == "https") { "scheme must be http or https" }
        require(host.isNotEmpty()) { "host must not be empty" }
        require(port in 1..65535) { "port out of range" }
    }

    val secure: Boolean get() = scheme == "https"

    /** The host as it goes into a URL: an IPv6 literal in brackets. */
    private val urlHost: String get() = if (host.contains(':')) "[$host]" else host

    /** "https://cr.example.com" or "http://192.168.1.20:8787", with no trailing slash. */
    override fun toString(): String {
        val defaultPort = if (secure) 443 else 80
        return if (port == defaultPort) "$scheme://$urlHost" else "$scheme://$urlHost:$port"
    }

    /** The address of [path] on this origin. */
    fun url(path: String = "/"): String = toString() + (if (path.startsWith("/")) path else "/$path")

    /** Whether [url] is on this origin: same scheme, host and port. */
    fun contains(url: String): Boolean = of(url) == this

    companion object {
        /** The port `countroster serve` listens on unless told otherwise. */
        const val DEFAULT_PORT = 8787

        /**
         * Reads what somebody typed into "server address".
         *
         * Forgiving about what people type: no scheme means http, and a bare
         * host with no port means CountRoster's own 8787, so "pi.local" is the
         * same server as "http://pi.local:8787". A path, query or fragment is
         * dropped; the app always opens the server's root. Credentials in the
         * address are refused rather than dropped, since keeping them would
         * put a password in the preferences and dropping them silently would
         * surprise.
         */
        fun parse(input: String): Result<Origin> {
            val text = input.trim()
            if (text.isEmpty()) return Result.failure(IllegalArgumentException("Enter the server’s address."))
            if (text.any { it.isWhitespace() }) {
                return Result.failure(IllegalArgumentException("An address has no spaces in it."))
            }
            val typedScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(text)
            val withScheme = if (typedScheme) text else "http://$text"
            val uri = try {
                URI(withScheme)
            } catch (_: Exception) {
                return Result.failure(IllegalArgumentException("That is not an address: $text"))
            }
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme != "http" && scheme != "https") {
                return Result.failure(IllegalArgumentException("The address must start with http:// or https://."))
            }
            if (uri.rawUserInfo != null) {
                return Result.failure(IllegalArgumentException("Leave the user name and password out of the address."))
            }
            val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.lowercase(Locale.ROOT)
            if (host.isNullOrEmpty()) {
                return Result.failure(IllegalArgumentException("That address has no host: $text"))
            }
            val port = when {
                uri.port > 0 -> uri.port
                scheme == "https" -> 443
                // "http://pi.local" spelled out in full still means port 80 (a
                // reverse proxy, say); only a bare host gets 8787.
                !typedScheme -> DEFAULT_PORT
                else -> 80
            }
            return runCatching { Origin(scheme, host, port) }
        }

        /** The origin of a full URL, or null when it is not http(s). */
        fun of(url: String): Origin? = try {
            val uri = URI(url)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.lowercase(Locale.ROOT)
            if ((scheme != "http" && scheme != "https") || host.isNullOrEmpty()) {
                null
            } else {
                val port = if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80
                Origin(scheme, host, port)
            }
        } catch (_: Exception) {
            null
        }

        /**
         * Whether [path] (from the page, over the bridge) is a path on the
         * page's own origin, and not a scheme-relative URL to another host.
         */
        fun isSameOriginPath(path: String?): Boolean =
            path != null && path.startsWith("/") && !path.startsWith("//") && !path.contains('\\')
    }
}
