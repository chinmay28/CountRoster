package io.github.chinmay28.countroster

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.chinmay28.countroster.core.AppConfig
import io.github.chinmay28.countroster.core.AppMode
import io.github.chinmay28.countroster.core.ModeSwitch
import io.github.chinmay28.countroster.core.SwitchTarget

/**
 * The one-tap switch's words, and the launcher shortcut that carries it:
 * long-press the icon for "Switch to this phone" or "Switch to pi.local",
 * beside any pinned quick-log shortcuts. What it says and whether it exists
 * is [ModeSwitch.target]; this only puts it on the launcher.
 */
object ModeShortcut {
    const val ACTION_SWITCH = "io.github.chinmay28.countroster.SWITCH_MODE"
    const val EXTRA_TARGET = "target"
    private const val ID = "switch_mode"

    /** "On this phone" or "Server · pi.local", for the strip. */
    fun currentLabel(context: Context, config: AppConfig): String = when (config.mode) {
        AppMode.ON_PHONE -> context.getString(R.string.strip_on_phone)
        else -> config.origin().getOrNull()
            ?.let { context.getString(R.string.strip_server, ModeSwitch.serverName(it)) }
            ?: context.getString(R.string.setup_remote_title)
    }

    /** "Switch to this phone", "Switch to pi.local" or "Connect to a server". */
    fun targetLabel(context: Context, t: SwitchTarget): String = when (t) {
        SwitchTarget.Phone -> context.getString(R.string.switch_to_phone)
        is SwitchTarget.Server -> context.getString(R.string.switch_to_server, ModeSwitch.serverName(t.origin))
        SwitchTarget.NewServer -> context.getString(R.string.switch_to_new_server)
    }

    private fun shortLabel(context: Context, t: SwitchTarget): String = when (t) {
        SwitchTarget.Phone -> context.getString(R.string.shortcut_phone_short)
        is SwitchTarget.Server -> ModeSwitch.serverName(t.origin)
        SwitchTarget.NewServer -> context.getString(R.string.shortcut_new_server_short)
    }

    /** Puts the shortcut for where one tap would go from [config], or takes it away. */
    fun update(context: Context, config: AppConfig) {
        val app = context.applicationContext
        val target = ModeSwitch.target(config, ModeStore.engineAvailable(app))
        val mode = config.mode
        runCatching {
            if (target == null || mode == null) {
                ShortcutManagerCompat.removeDynamicShortcuts(app, listOf(ID))
                return
            }
            val intent = Intent(app, MainActivity::class.java)
                .setAction(ACTION_SWITCH)
                .putExtra(EXTRA_TARGET, ModeStore.modeValue(ModeSwitch.other(mode)))
            val info = ShortcutInfoCompat.Builder(app, ID)
                .setShortLabel(shortLabel(app, target))
                .setLongLabel(targetLabel(app, target))
                .setIcon(IconCompat.createWithResource(app, R.mipmap.ic_launcher))
                .setIntent(intent)
                .setRank(0)
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(app, info)
        }
    }

    /** The mode a switch intent asks for, or null when [intent] is not one. */
    fun requested(intent: Intent?): AppMode? {
        if (intent?.action != ACTION_SWITCH) return null
        // Reopened from Recents, the intent is the old one: not a new request.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        return ModeStore.modeOf(intent.getStringExtra(EXTRA_TARGET))
    }
}
