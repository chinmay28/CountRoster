package io.github.chinmay28.countroster.phone.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.countroster.core.backup.ImportResult
import io.github.chinmay28.countroster.core.mode.AppMode
import io.github.chinmay28.countroster.core.mode.LegacyMigration
import io.github.chinmay28.countroster.core.mode.ModeSwitch
import io.github.chinmay28.countroster.countRoster
import java.time.LocalDate

/** Where the source lives — AGPL §13, as AboutSection.tsx links it. */
const val SOURCE_URL = "https://github.com/chinmay28/CountRoster"

/**
 * What the phone app doesn't do yet. Listed here (and in docs/the README)
 * rather than shown as half-working screens.
 */
val NOT_IN_PHONE_APP_YET = listOf(
    "Spending: importing card transactions and filing them into trackers",
    "Automatic cloud backup to Dropbox or Google Drive",
    "Trend charts (the By period table has the same numbers)",
    "Logging several entries at once (Log multiple)",
    "Rearranging a tracker page's sections",
    "Downloading the raw SQLite file",
)

/** Data — DataPage.tsx for the phone: where the data lives, export, restore, archived trackers, about. */
@Composable
fun DataScreen() {
    val env = LocalEnv.current
    val context = LocalContext.current
    val modes = context.countRoster.modes
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var overwrite by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var notices by remember { mutableStateOf(false) }

    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) env.act(onDone = { _: Unit -> env.message("Bundle saved.") }) {
            val bytes = backup.exportBundle(appVersion)
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Couldn't open the file.")
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoreUri = it }
    val state by load(env) {
        Triple(core.trackers.list(includeArchived = true, includeHidden = env.hiddenEnabled).filter { it.archivedAt != null }, legacyOffer(), Unit)
    }
    val archived = state?.getOrNull()?.first.orEmpty()
    val legacy = state?.getOrNull()?.second ?: LegacyMigration.Offer.NONE

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PageTitle("Your data")

        WebCard {
            SectionTitle("Where it lives")
            Muted("On this phone — in the app's private storage, working offline.")
            Muted(
                "Switching to a server keeps everything here untouched, and switching back finds it as you left it. " +
                    "To move trackers between the phone and a server, export a bundle on one and restore it on the other.",
                Modifier.padding(vertical = 8.dp), size = 13,
            )
            WebButton(ModeSwitch.switchLabel(modes.load(), AppMode.PHONE), { env.nav.switchToServer() })
        }

        if (legacy == LegacyMigration.Offer.OFFER) {
            WebCard {
                SectionTitle("Data from the previous version")
                Muted(
                    "This phone still has the trackers the earlier CountRoster app kept on it. Bring them into the phone app? " +
                        "The old copy stays where it is either way.",
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WebButton("Bring them over", {
                        env.act(onDone = { r: ImportResult -> message = "Brought over ${r.total} rows." }) { migrateLegacy() }
                    }, kind = BtnKind.PRIMARY)
                    WebButton("Start fresh", { env.act { declineLegacy() } })
                }
            }
        }

        WebCard {
            SectionTitle("Export")
            Muted(
                "Download a portable backup. The bundle includes a JSON dump and per-table CSVs — the same " +
                    ".countroster.zip a CountRoster server exports and restores.",
            )
            WebButton("Download bundle (.zip)", {
                exportTo.launch("countroster-${LocalDate.now()}.countroster.zip")
            }, Modifier.padding(top = 8.dp), kind = BtnKind.PRIMARY)
        }

        WebCard {
            SectionTitle("Restore")
            Muted("Replace this phone's data with a previously exported bundle — from this app or from a server.")
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                WebButton("Choose a bundle…", { pick.launch(arrayOf("*/*")) })
                restoreUri?.lastPathSegment?.let { Muted(it.substringAfterLast('/'), Modifier.padding(start = 8.dp), size = 12) }
            }
            CheckRow("Overwrite existing data", overwrite) { overwrite = it }
            WebButton("Import bundle", {
                val uri = restoreUri ?: return@WebButton run { message = "Choose a .countroster.zip bundle first." }
                env.act(onDone = { r: ImportResult -> message = "Imported ${r.total} rows (schema v${r.schemaVersion})." }) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Couldn't read the file.")
                    backup.importBundle(bytes, overwrite)
                }
            }, kind = BtnKind.DANGER)
            message?.let { Text(it, style = TextStyle(fontSize = 14.sp, color = LocalTokens.current.primary), modifier = Modifier.padding(top = 8.dp)) }
        }

        WebCard {
            SectionTitle("Archived trackers")
            if (archived.isEmpty()) Muted("Nothing archived.")
            for (t in archived) {
                var confirm by remember(t.id) { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.name, style = TextStyle(fontSize = 15.sp), modifier = Modifier.weight(1f))
                    WebButton("Restore", { env.act { core.trackers.unarchive(t.id) } }, small = true, kind = BtnKind.GHOST)
                    WebButton("Delete", { confirm = true }, small = true, kind = BtnKind.GHOST)
                }
                if (confirm) {
                    AlertDialog(
                        onDismissRequest = { confirm = false },
                        text = { Text("Delete \"${t.name}\" and every entry and note in it? This can't be undone.") },
                        confirmButton = { TextButton(onClick = { confirm = false; env.act { core.trackers.delete(t.id) } }) { Text("Delete") } },
                        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
                    )
                }
            }
        }

        WebCard {
            SectionTitle("Not in the phone app yet")
            Muted("These work when connected to a CountRoster server:", size = 13)
            for (item in NOT_IN_PHONE_APP_YET) Muted("·  $item", Modifier.padding(top = 4.dp), size = 13)
        }

        WebCard {
            SectionTitle("About")
            Muted("CountRoster ${env.data.appVersion} is free software under the GNU Affero General Public License v3.0.")
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WebButton("Source code", { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL))) })
                WebButton("Open-source licences", { notices = true })
            }
        }
    }

    if (notices) {
        val text = remember {
            runCatching { context.assets.open("third-party-notices.txt").bufferedReader().readText() }
                .getOrElse { "The notices ship with release builds; see $SOURCE_URL." }
        }
        AlertDialog(
            onDismissRequest = { notices = false },
            title = { Text("Open-source licences") },
            text = {
                Text(text, style = TextStyle(fontFamily = Mono, fontSize = 10.sp), modifier = Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = { TextButton(onClick = { notices = false }) { Text("Close") } },
        )
    }
}
