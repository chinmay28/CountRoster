package io.github.chinmay28.countroster

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import io.github.chinmay28.countroster.phone.ui.CountRosterTheme
import io.github.chinmay28.countroster.phone.ui.PhoneApp

/**
 * "Run on this phone": the native CountRoster (Compose), over the database
 * in [io.github.chinmay28.countroster.phone.PhoneData]. No server process
 * and no web view.
 */
class PhoneActivity : ComponentActivity() {
    /** A pinned quick-log shortcut's tracker, consumed once by the UI. */
    private val quick = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) quick.value = intent.getStringExtra(EXTRA_QUICK_TRACKER)
        val data = countRoster.phone
        setContent {
            CountRosterTheme {
                PhoneApp(
                    data = data,
                    quickTracker = quick.value,
                    onQuickHandled = { quick.value = null },
                    switchToServer = {
                        startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_SWITCH_TO_SERVER))
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_QUICK_TRACKER)?.let { quick.value = it }
    }

    companion object {
        const val EXTRA_QUICK_TRACKER = "io.github.chinmay28.countroster.QUICK_TRACKER"
    }
}
