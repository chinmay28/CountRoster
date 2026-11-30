package io.github.chinmay28.countroster

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.chinmay28.countroster.bridge.QuickShortcut
import io.github.chinmay28.countroster.core.mode.AppMode
import io.github.chinmay28.countroster.core.mode.Destination
import io.github.chinmay28.countroster.core.mode.ModeSwitch

/**
 * The launcher entry: no UI of its own. It reads the remembered mode and
 * opens the first screen, the server's web client or the native app — and
 * carries out the launcher shortcuts ("Switch to server", "Switch to phone")
 * and pinned quick-log shortcuts, which all arrive here.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        route(this, intent)
        finish()
    }

    companion object {
        const val EXTRA_PATH = "io.github.chinmay28.countroster.PATH"
        const val ACTION_SWITCH_TO_SERVER = "io.github.chinmay28.countroster.SWITCH_TO_SERVER"
        const val ACTION_SWITCH_TO_PHONE = "io.github.chinmay28.countroster.SWITCH_TO_PHONE"

        /** Opens wherever [intent] (a launch, a shortcut) should land. */
        fun route(context: Context, intent: Intent?) {
            val modes = context.countRoster.modes
            var state = modes.load()
            val destination = when (intent?.action) {
                ACTION_SWITCH_TO_SERVER -> ModeSwitch.switchTo(state, AppMode.SERVER).also { state = it.first }.second
                ACTION_SWITCH_TO_PHONE -> ModeSwitch.switchTo(state, AppMode.PHONE).also { state = it.first }.second
                else -> ModeSwitch.onLaunch(state, if (state.mode == null) modes.legacyHint() else null)
            }
            modes.save(state)
            val quickPath = intent?.getStringExtra(EXTRA_PATH)?.takeIf(QuickShortcut::isQuickPath)
            context.startActivity(open(context, destination, quickPath).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }

        /** The activity for [d]; a quick-log path opens that tracker's quick screen in either mode. */
        fun open(context: Context, d: Destination, quickPath: String? = null): Intent = when (d) {
            is Destination.Setup -> SetupActivity.intent(context, d)
            is Destination.Server -> Intent(context, ServerActivity::class.java).apply {
                putExtra(ServerActivity.EXTRA_ORIGIN, d.origin.toString())
                quickPath?.let { putExtra(EXTRA_PATH, it) }
            }
            Destination.Phone -> Intent(context, PhoneActivity::class.java).apply {
                quickPath?.let { putExtra(PhoneActivity.EXTRA_QUICK_TRACKER, it.removePrefix("/trackers/").removeSuffix("/quick")) }
            }
        }
    }
}
