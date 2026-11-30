package io.github.chinmay28.countroster.core

/** What happens when the person flips the app between its two modes. */
sealed interface ModeChange {
    /** Nothing stands in the way: save the new mode and open it. */
    data object Apply : ModeChange

    /** The engine is not in this install (a build without it, or a processor it is not built for). */
    data object Unavailable : ModeChange

    /**
     * Thin client with no usable server address yet: the address screen
     * opens, and nothing is saved until an address is given there. Back
     * leaves the app where it was.
     */
    data object NeedsAddress : ModeChange
}

/** Where the one-tap switch (the strip above the page, the launcher shortcut) leads. */
sealed interface SwitchTarget {
    /** The engine on this phone. */
    data object Phone : SwitchTarget

    /** The server the app last connected to. */
    data class Server(val origin: Origin) : SwitchTarget

    /** No server remembered yet: the address screen, then that server. */
    data object NewServer : SwitchTarget
}

/** Where a launch lands, before anything is shown. */
sealed interface Start {
    /** The two-card first screen. */
    data object Setup : Start

    /**
     * The engine on this phone. [remember] is set when the mode was not saved
     * yet: an install from before the first screen existed, which already has
     * engine data and goes on exactly as it did.
     */
    data class Phone(val remember: Boolean = false) : Start

    /** The server at [origin], in the web view. */
    data class Server(val origin: Origin) : Start
}

/**
 * Every decision behind the app's two modes, kept here so it is the same
 * wherever a switch is offered (the strip above the page, the launcher
 * shortcut, the first screen) and can be tested without Android.
 */
object ModeSwitch {
    /**
     * Where a launch goes. [hasPhoneData]: the engine's data directory already
     * holds a database or its config, i.e. this is an upgrade from a version
     * with no first screen. [canRunHere]: the engine is in this install.
     */
    fun start(config: AppConfig, hasPhoneData: Boolean, canRunHere: Boolean): Start = when (config.mode) {
        AppMode.ON_PHONE -> if (canRunHere) Start.Phone() else Start.Setup
        AppMode.REMOTE -> config.origin().fold(onSuccess = { Start.Server(it) }, onFailure = { Start.Setup })
        null -> if (hasPhoneData && canRunHere) Start.Phone(remember = true) else Start.Setup
    }

    fun check(target: AppMode, config: AppConfig, canRunHere: Boolean): ModeChange = when (target) {
        AppMode.ON_PHONE -> if (canRunHere) ModeChange.Apply else ModeChange.Unavailable
        AppMode.REMOTE -> if (config.origin().isSuccess) ModeChange.Apply else ModeChange.NeedsAddress
    }

    fun other(mode: AppMode): AppMode = if (mode == AppMode.REMOTE) AppMode.ON_PHONE else AppMode.REMOTE

    /**
     * What one tap does from [config], or null when there is nowhere to go:
     * before the first screen is answered, or in a thin client on a phone
     * that cannot run the engine.
     */
    fun target(config: AppConfig, canRunHere: Boolean): SwitchTarget? = when (config.mode) {
        null -> null
        AppMode.REMOTE -> if (canRunHere) SwitchTarget.Phone else null
        AppMode.ON_PHONE -> config.origin().fold(
            onSuccess = { SwitchTarget.Server(it) },
            onFailure = { SwitchTarget.NewServer },
        )
    }

    /**
     * A request to be in [target] (a launcher shortcut names the mode it was
     * made for, so a stale one never flips the app back): null when the app
     * is already there, otherwise what switching takes.
     */
    fun request(target: AppMode, config: AppConfig, canRunHere: Boolean): ModeChange? =
        if (config.mode == target) null else check(target, config, canRunHere)

    /**
     * How a server is named on the strip and the shortcut: its host, with the
     * port only when it is not one the address would be typed without.
     */
    fun serverName(o: Origin): String {
        val usual = o.port == Origin.DEFAULT_PORT || o.port == (if (o.secure) 443 else 80)
        val host = if (o.host.contains(':')) "[${o.host}]" else o.host
        return if (usual) host else "$host:${o.port}"
    }
}
