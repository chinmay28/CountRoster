package io.github.chinmay28.countroster

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import io.github.chinmay28.countroster.core.AppMode
import io.github.chinmay28.countroster.core.Origin

/**
 * The first screen: is CountRoster on a server elsewhere, or on this phone?
 *
 * Shown once on a fresh install (an install that already has engine data
 * skips it), and again whenever the strip above the page is tapped or a
 * switch to a server has no address yet. Only the choice is made here, and
 * nothing is saved until Continue: Back leaves the app exactly as it was.
 */
class SetupActivity : ComponentActivity() {
    private var mode: AppMode? = null

    private lateinit var remote: View
    private lateinit var phone: View
    private lateinit var remoteFields: View
    private lateinit var address: EditText
    private lateinit var addressHelp: TextView
    private lateinit var go: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        remote = findViewById(R.id.card_remote)
        phone = findViewById(R.id.card_phone)
        remoteFields = findViewById(R.id.remote_fields)
        address = findViewById(R.id.address)
        addressHelp = findViewById(R.id.address_help)
        go = findViewById(R.id.go)
        findViewById<TextView>(R.id.version).text = getString(R.string.setup_version, BuildConfig.VERSION_NAME)
        findViewById<View>(R.id.dev_badge).apply {
            DevBadge.circle(this)
            setOnClickListener { DevBadge.flash(this@SetupActivity) }
        }

        val store = ModeStore(this)
        val existing = store.load()
        if (savedInstanceState == null) address.setText(existing.serverAddress)

        val canRunHere = store.canRunHere()
        if (!canRunHere) {
            phone.isEnabled = false
            phone.alpha = 0.5f
            findViewById<TextView>(R.id.phone_body).setText(R.string.setup_phone_unavailable)
        }

        remote.setOnClickListener { choose(AppMode.REMOTE) }
        phone.setOnClickListener { if (canRunHere) choose(AppMode.ON_PHONE) }
        address.doAfterTextChanged { showAddressError(null); refresh() }
        address.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_GO && go.isEnabled) go.performClick()
            action == EditorInfo.IME_ACTION_GO
        }
        go.setOnClickListener { save(store) }

        val asked = ModeStore.modeOf(intent.getStringExtra(EXTRA_MODE))
        val restored = ModeStore.modeOf(savedInstanceState?.getString(STATE_MODE))
        choose(restored ?: asked ?: existing.mode ?: if (canRunHere) null else AppMode.REMOTE)
        if (mode == AppMode.REMOTE && address.text.isNullOrBlank()) address.requestFocus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mode?.let { outState.putString(STATE_MODE, ModeStore.modeValue(it)) }
    }

    private fun save(store: ModeStore) {
        val m = mode ?: return
        var c = store.load().copy(mode = m)
        if (m == AppMode.REMOTE) {
            val o = Origin.parse(address.text.toString()).getOrElse {
                showAddressError(it.message)
                return
            }
            c = c.copy(serverAddress = o.toString())
        }
        store.save(c)
        ModeShortcut.update(this, c)
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(MainActivity.ACTION_MODE_CHANGED)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        finish()
    }

    private fun showAddressError(message: String?) {
        addressHelp.text = message ?: getString(R.string.setup_address_hint)
        addressHelp.setTextColor(getColor(if (message == null) R.color.countroster_muted else R.color.countroster_danger))
    }

    private fun choose(m: AppMode?) {
        mode = m
        remote.isActivated = m == AppMode.REMOTE
        phone.isActivated = m == AppMode.ON_PHONE
        remoteFields.visibility = if (m == AppMode.REMOTE) View.VISIBLE else View.GONE
        refresh()
    }

    private fun refresh() {
        go.isEnabled = when (mode) {
            AppMode.REMOTE -> !address.text.isNullOrBlank()
            AppMode.ON_PHONE -> true
            null -> false
        }
    }

    companion object {
        private const val EXTRA_MODE = "io.github.chinmay28.countroster.SETUP_MODE"
        private const val STATE_MODE = "mode"

        /** The first screen, with [mode] chosen already (a switch to a server with no address). */
        fun intent(context: Context, mode: AppMode? = null): Intent =
            Intent(context, SetupActivity::class.java).apply {
                if (mode != null) putExtra(EXTRA_MODE, ModeStore.modeValue(mode))
            }
    }
}
