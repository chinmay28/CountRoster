package io.github.chinmay28.countroster

import android.app.Application
import io.github.chinmay28.countroster.phone.PhoneData

/** Process-wide singletons: the mode store and, once opened, the phone's database. */
class CountRosterApp : Application() {
    val modes by lazy { ModeStore(this) }

    /** Opened on first use — never in server mode. */
    val phone by lazy { PhoneData(this) }
}

val android.content.Context.countRoster: CountRosterApp get() = applicationContext as CountRosterApp

/** The version as the web client and the server write it: "v2026.11.130" ("dev" for a local build). */
val displayVersion: String
    get() = BuildConfig.VERSION_NAME.let { if (it.firstOrNull()?.isDigit() == true) "v$it" else it }
