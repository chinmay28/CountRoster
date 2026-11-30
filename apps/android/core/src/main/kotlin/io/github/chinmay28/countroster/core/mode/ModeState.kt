package io.github.chinmay28.countroster.core.mode

/**
 * Where CountRoster runs: in a web view over a server's own client, or as the
 * native app on this phone. Each mode keeps its own state — the server's
 * address, the phone's database — and switching touches neither, so a switch
 * is instant and lossless in both directions.
 */
enum class AppMode(val key: String) {
    SERVER("server"),
    PHONE("phone");

    companion object {
        fun of(key: String?): AppMode? = entries.firstOrNull { it.key == key }
    }
}

/** What is remembered: the chosen mode (null until the first screen is answered) and the server's address. */
data class ModeState(val mode: AppMode? = null, val serverAddress: String? = null) {
    val serverOrigin: Origin? get() = serverAddress?.let { Origin.parse(it).getOrNull() }
}

/** Where the app goes on launch or after a switch. */
sealed interface Destination {
    /** The two-card first screen. [preselect] is the card to start on. */
    data class Setup(val preselect: AppMode?, val prefillAddress: String?, val returnTo: AppMode?) : Destination

    /** The server's web client in the origin-locked web view. */
    data class Server(val origin: Origin) : Destination

    /** The native app. */
    data object Phone : Destination
}

/**
 * Every decision about modes, as plain functions so they're tested on the
 * JVM (`ModeSwitchTest`). The app's stores and activities only carry them out.
 */
object ModeSwitch {
    /** Where a launch goes. */
    fun onLaunch(state: ModeState, legacy: LegacyHint? = null): Destination = when (state.mode) {
        AppMode.PHONE -> Destination.Phone
        AppMode.SERVER -> state.serverOrigin?.let { Destination.Server(it) }
            ?: Destination.Setup(AppMode.SERVER, state.serverAddress, returnTo = null)
        null -> Destination.Setup(
            preselect = legacy?.mode,
            prefillAddress = state.serverAddress ?: legacy?.remoteUrl,
            returnTo = null,
        )
    }

    /**
     * A one-tap switch to [target]. Switching to the server with no address
     * yet asks for one first — and Back from there returns to where the user
     * was ([Destination.Setup.returnTo]), unchanged.
     */
    fun switchTo(state: ModeState, target: AppMode): Pair<ModeState, Destination> = when (target) {
        AppMode.PHONE -> state.copy(mode = AppMode.PHONE) to Destination.Phone
        AppMode.SERVER -> {
            val origin = state.serverOrigin
            if (origin != null) {
                state.copy(mode = AppMode.SERVER) to Destination.Server(origin)
            } else {
                // Nothing to connect to yet: leave the mode alone until an address is given.
                state to Destination.Setup(AppMode.SERVER, state.serverAddress, returnTo = state.mode)
            }
        }
    }

    /** The setup screen's Continue. The address must parse for the server card. */
    fun choose(state: ModeState, mode: AppMode, typedAddress: String?, defaultScheme: String): Result<Pair<ModeState, Destination>> =
        when (mode) {
            AppMode.PHONE -> Result.success(state.copy(mode = AppMode.PHONE) to Destination.Phone)
            AppMode.SERVER -> Origin.parse(typedAddress.orEmpty(), defaultScheme).map { origin ->
                state.copy(mode = AppMode.SERVER, serverAddress = origin.toString()) to Destination.Server(origin)
            }
        }

    /** Back on the setup screen: return to the mode the user came from, or leave the app. */
    fun backFromSetup(setup: Destination.Setup, state: ModeState): Destination? = when (setup.returnTo) {
        AppMode.PHONE -> Destination.Phone
        AppMode.SERVER -> state.serverOrigin?.let { Destination.Server(it) }
        null -> null
    }

    /** The always-visible badge: "On this phone", or the server's host. */
    fun badge(state: ModeState): String = when (state.mode) {
        AppMode.PHONE -> "On this phone"
        AppMode.SERVER -> state.serverOrigin?.display ?: "Server"
        null -> ""
    }

    /** The switch action's label, from the side the user is on. */
    fun switchLabel(state: ModeState, from: AppMode): String = when (from) {
        AppMode.PHONE -> state.serverOrigin?.let { "Use a server · ${it.display}" } ?: "Use a server…"
        AppMode.SERVER -> "Use on this phone"
    }
}

/**
 * What the old (engine-based) app left behind: its mode from engine.json
 * ("local" or "remote" + remote_url), used to preselect the first screen for
 * someone upgrading.
 */
data class LegacyHint(val mode: AppMode?, val remoteUrl: String?) {
    companion object {
        private val modeRe = Regex("\"mode\"\\s*:\\s*\"(local|remote)\"")
        private val urlRe = Regex("\"remote_url\"\\s*:\\s*\"([^\"]*)\"")

        /** Parses engine.json's `{"mode": "...", "remote_url": "..."}`; null for anything else. */
        fun fromEngineJson(json: String?): LegacyHint? {
            if (json.isNullOrBlank()) return null
            val mode = modeRe.find(json)?.groupValues?.get(1) ?: return null
            val url = urlRe.find(json)?.groupValues?.get(1)?.replace("\\/", "/")?.takeIf { it.isNotEmpty() }
            return LegacyHint(if (mode == "remote") AppMode.SERVER else AppMode.PHONE, url)
        }
    }
}

/**
 * The one-time offer to bring the old engine's database into the native app.
 * The schema is the server's in both, so the file moves as it is.
 */
object LegacyMigration {
    enum class Offer { NONE, OFFER }

    /**
     * Offer only when the old file exists, the user hasn't answered the offer,
     * and the native database is still empty — never over data they made here.
     */
    fun offer(oldDbExists: Boolean, answered: Boolean, nativeHasTrackers: Boolean): Offer =
        if (oldDbExists && !answered && !nativeHasTrackers) Offer.OFFER else Offer.NONE
}
