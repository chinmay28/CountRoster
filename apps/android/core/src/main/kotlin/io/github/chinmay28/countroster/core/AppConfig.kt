package io.github.chinmay28.countroster.core

/** The two ways the app runs. */
enum class AppMode {
    /** Thin client: the web client of a CountRoster server elsewhere. */
    REMOTE,

    /** The on-device engine (the Go server, on this phone) behind the same web client. */
    ON_PHONE,
}

/**
 * What the app remembers about its modes. Each mode keeps its own state and a
 * switch touches neither: the server address stays here while the phone is
 * in use, and the engine's data directory stays on disk while a server is.
 */
data class AppConfig(
    /** Null until the first screen has been answered (or skipped for an existing install). */
    val mode: AppMode? = null,
    /** The last server address that was connected to, as the person typed it (normalised). */
    val serverAddress: String = "",
) {
    fun origin(): Result<Origin> = Origin.parse(serverAddress)
}
