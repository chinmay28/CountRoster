package io.github.chinmay28.countroster

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.countroster.core.mode.AppMode
import io.github.chinmay28.countroster.core.mode.Destination
import io.github.chinmay28.countroster.core.mode.ModeSwitch
import io.github.chinmay28.countroster.phone.ui.BrandLogo
import io.github.chinmay28.countroster.phone.ui.CountRosterTheme
import io.github.chinmay28.countroster.phone.ui.DevBadgeButton
import io.github.chinmay28.countroster.phone.ui.DevFlash
import io.github.chinmay28.countroster.phone.ui.LocalTokens
import io.github.chinmay28.countroster.phone.ui.Mono

/**
 * The first screen: is CountRoster on a server, or on this phone? Two cards,
 * Continue, the version and the developer badge — SAND Vault's first screen
 * in CountRoster's colours. Also where "Use a server" lands when no address
 * is set yet; Back then returns to the mode the user came from, unchanged.
 */
class SetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val setup = Destination.Setup(
            preselect = AppMode.of(intent.getStringExtra(EXTRA_PRESELECT)),
            prefillAddress = intent.getStringExtra(EXTRA_ADDRESS),
            returnTo = AppMode.of(intent.getStringExtra(EXTRA_RETURN_TO)),
        )
        val modes = countRoster.modes
        setContent {
            CountRosterTheme {
                BackHandler {
                    val back = ModeSwitch.backFromSetup(setup, modes.load())
                    if (back != null) startActivity(MainActivity.open(this, back))
                    finish()
                }
                SetupScreen(setup, displayVersion) { mode, address, scheme ->
                    ModeSwitch.choose(modes.load(), mode, address, scheme).map { (state, dest) ->
                        modes.save(state)
                        startActivity(MainActivity.open(this, dest).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    }.exceptionOrNull()?.message
                }
            }
        }
    }

    companion object {
        private const val EXTRA_PRESELECT = "preselect"
        private const val EXTRA_ADDRESS = "address"
        private const val EXTRA_RETURN_TO = "return_to"

        fun intent(context: Context, d: Destination.Setup): Intent = Intent(context, SetupActivity::class.java)
            .putExtra(EXTRA_PRESELECT, d.preselect?.key)
            .putExtra(EXTRA_ADDRESS, d.prefillAddress)
            .putExtra(EXTRA_RETURN_TO, d.returnTo?.key)
    }
}

/** [onContinue] returns an error message to show, or null once it has moved on. */
@Composable
private fun SetupScreen(setup: Destination.Setup, version: String, onContinue: (AppMode, String, String) -> String?) {
    val t = LocalTokens.current
    var mode by rememberSaveable { mutableStateOf(setup.preselect) }
    val prefill = setup.prefillAddress.orEmpty()
    var address by rememberSaveable { mutableStateOf(prefill.substringAfter("://")) }
    var scheme by rememberSaveable { mutableStateOf(if (prefill.startsWith("https://")) "https" else "http") }
    var error by remember { mutableStateOf<String?>(null) }
    var flash by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(t.bg)) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(12.dp))
            BrandLogo(56.dp)
            Spacer(Modifier.height(10.dp))
            Text("CountRoster", style = TextStyle(fontFamily = Mono, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = t.text))
            Text(
                "TRACK ANYTHING",
                style = TextStyle(fontFamily = Mono, fontSize = 11.sp, letterSpacing = 2.2.sp, color = t.muted),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "Where are your trackers? You can change this later in the app's settings.",
                style = TextStyle(fontSize = 14.sp, color = t.muted),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))

            ChoiceCard(
                selected = mode == AppMode.SERVER,
                title = "Connect to a server",
                body = "Your trackers live on a CountRoster server — a Raspberry Pi, a desktop, a server. " +
                    "This phone opens it, like a browser would, and shares one dataset with every other device.",
                onClick = { mode = AppMode.SERVER; error = null },
            ) {
                Column(Modifier.padding(top = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (s in listOf("https", "http")) {
                            FilterChip(selected = scheme == s, onClick = { scheme = s }, label = { Text(s, fontFamily = Mono) })
                        }
                    }
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it; error = null },
                        label = { Text("Server address") },
                        supportingText = {
                            Text(error ?: "e.g. 192.168.1.20 (port 8787 is assumed) or counts.example.com", color = if (error != null) t.danger else t.muted)
                        },
                        isError = error != null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            ChoiceCard(
                selected = mode == AppMode.PHONE,
                title = "Run on this phone",
                body = "CountRoster runs here, natively: your trackers, entries, notes, groups and stats are " +
                    "stored on this phone and work offline. Move them to or from a server any time with a " +
                    ".countroster.zip backup.",
                onClick = { mode = AppMode.PHONE; error = null },
            )

            Button(
                onClick = { mode?.let { error = onContinue(it, address, scheme) } },
                enabled = when (mode) {
                    AppMode.SERVER -> address.isNotBlank()
                    AppMode.PHONE -> true
                    null -> false
                },
                colors = ButtonDefaults.buttonColors(containerColor = t.primary, contentColor = t.primaryInk),
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
            ) { Text("Continue", fontWeight = FontWeight.SemiBold) }

            Spacer(Modifier.height(16.dp))
            Text("Version $version", style = TextStyle(fontFamily = Mono, fontSize = 11.sp, color = t.muted), textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            DevBadgeButton { flash = true }
        }
        DevFlash(flash) { flash = false }
    }
}

@Composable
private fun ChoiceCard(
    selected: Boolean,
    title: String,
    body: String,
    onClick: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
) {
    val t = LocalTokens.current
    OutlinedCard(
        onClick = onClick,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) t.primary else t.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = TextStyle(fontFamily = Mono, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = t.text))
            Text(body, style = TextStyle(fontSize = 13.sp, color = t.muted), modifier = Modifier.padding(top = 6.dp))
            if (selected && extra != null) extra()
        }
    }
}
