package io.github.chinmay28.countroster

import android.content.Context
import androidx.core.content.edit
import io.github.chinmay28.countroster.core.AppConfig
import io.github.chinmay28.countroster.core.AppMode
import io.github.chinmay28.countroster.engine.EngineCommand
import java.io.File

/**
 * Where the app keeps its mode and the server address. Each mode's own data
 * stays where it always was: the engine's database under `files/engine`, the
 * server's on the server. Saving a mode never touches either.
 */
class ModeStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): AppConfig = AppConfig(
        mode = modeOf(prefs.getString(KEY_MODE, null)),
        serverAddress = prefs.getString(KEY_ADDRESS, "") ?: "",
    )

    fun save(config: AppConfig) {
        prefs.edit {
            putString(KEY_MODE, config.mode?.let(::modeValue))
            putString(KEY_ADDRESS, config.serverAddress)
        }
    }

    /**
     * Whether the engine has data here already: an install from before the
     * first screen existed, which keeps running on the phone without seeing it.
     */
    fun hasPhoneData(): Boolean {
        val dir = File(app.filesDir, ENGINE_DIR)
        return File(dir, "countroster.sqlite").exists() || File(dir, "engine.json").exists()
    }

    /** Whether the engine binary is in this install (it is for every ABI the APK installs on). */
    fun canRunHere(): Boolean = engineAvailable(app)

    companion object {
        private const val PREFS = "countroster_mode"
        private const val KEY_MODE = "mode"
        private const val KEY_ADDRESS = "server_address"

        /** The engine's data directory under `filesDir` (EngineHost). */
        const val ENGINE_DIR = "engine"

        const val MODE_REMOTE = "remote"
        const val MODE_ON_PHONE = "phone"

        fun modeValue(mode: AppMode): String = if (mode == AppMode.REMOTE) MODE_REMOTE else MODE_ON_PHONE

        fun modeOf(value: String?): AppMode? = when (value) {
            MODE_REMOTE -> AppMode.REMOTE
            MODE_ON_PHONE -> AppMode.ON_PHONE
            else -> null
        }

        fun engineAvailable(context: Context): Boolean =
            File(context.applicationInfo.nativeLibraryDir, EngineCommand.BINARY_NAME).exists()
    }
}
