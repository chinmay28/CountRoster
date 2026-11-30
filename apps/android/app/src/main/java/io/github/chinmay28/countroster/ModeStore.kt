package io.github.chinmay28.countroster

import android.content.Context
import io.github.chinmay28.countroster.core.mode.AppMode
import io.github.chinmay28.countroster.core.mode.LegacyHint
import io.github.chinmay28.countroster.core.mode.ModeState
import java.io.File

/**
 * Where the mode lives: which one is chosen and the server's address, in
 * private preferences. Every decision about them is in :core's
 * [io.github.chinmay28.countroster.core.mode.ModeSwitch]; this only stores.
 * Each mode's own data is elsewhere and untouched by a switch: the phone's
 * database under files/phone, the server's in the web view's storage.
 */
class ModeStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("mode", Context.MODE_PRIVATE)

    fun load() = ModeState(AppMode.of(prefs.getString(KEY_MODE, null)), prefs.getString(KEY_SERVER, null))

    fun save(state: ModeState) {
        prefs.edit()
            .putString(KEY_MODE, state.mode?.key)
            .putString(KEY_SERVER, state.serverAddress)
            .apply()
    }

    /** What the engine-based app left: its engine.json (mode, sync server). */
    fun legacyHint(): LegacyHint? =
        LegacyHint.fromEngineJson(runCatching { File(legacyDir, "engine.json").readText() }.getOrNull())

    /** The engine's own database, when the old app ran on this phone. */
    val legacyDatabase: File get() = File(legacyDir, "countroster.sqlite")

    var legacyMigrationAnswered: Boolean
        get() = prefs.getBoolean(KEY_LEGACY_ANSWERED, false)
        set(v) = prefs.edit().putBoolean(KEY_LEGACY_ANSWERED, v).apply()

    private val legacyDir get() = File(app.filesDir, "engine")

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_SERVER = "server_address"
        const val KEY_LEGACY_ANSWERED = "legacy_migration_answered"
    }
}
