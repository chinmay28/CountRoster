package io.github.chinmay28.countroster.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.countroster.core.domain.PeriodWindow
import io.github.chinmay28.countroster.core.ui.FieldAnswers
import io.github.chinmay28.countroster.core.ui.Format
import io.github.chinmay28.countroster.core.ui.Quick
import io.github.chinmay28.countroster.core.ui.Range
import io.github.chinmay28.countroster.core.ui.Units
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** How long the undo bar stays up (QuickLogPage's UNDO_MS). */
private const val UNDO_MS = 5_000L

private class Undoable(val entryId: String, val noteId: String?, val label: String)

/**
 * The quick-log screen — QuickLogPage.tsx, outside the shell: one tracker,
 * its log control under the thumb (a big tap target for counts and yes/no, a
 * keypad for everything else, read-only for a derived tracker), and a
 * five-second undo instead of a confirmation. A pinned shortcut opens it.
 */
@Composable
fun QuickLogScreen(id: String) {
    val env = LocalEnv.current
    val t = LocalTokens.current
    val state by load(env, id) {
        core.trackers.get(id)?.let { tracker ->
            Triple(tracker, core.entries.forTracker(id), if (tracker.isDerived == 1) emptyList() else core.fields.list(id))
        }
    }
    var undo by remember { mutableStateOf<Undoable?>(null) }
    var answers by remember { mutableStateOf<Map<String, Any?>>(emptyMap()) }
    var keypad by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var whenAt by remember { mutableStateOf<LocalDateTime?>(null) }
    LaunchedEffect(undo) {
        if (undo != null) {
            delay(UNDO_MS)
            undo = null
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { env.nav.back() }) { Icon(WebIcons.Back, contentDescription = "Back") }
            Muted("Quick log", size = 13)
        }
        val data = state?.getOrNull()
        if (state == null) return@Column Muted("Loading…")
        if (data == null) {
            PageTitle("Tracker not found")
            return@Column
        }
        val (tracker, entries, fields) = data
        val zone = ZoneId.systemDefault()
        val range = Range(zone)
        val now = Instant.now()
        val window = PeriodWindow.of(tracker)
        val r = range.resetPeriodRange(tracker.resetPeriod, window, now)
        val headline = when {
            tracker.isSnapshot == 1 -> Range.latestValue(entries)
            r == null -> Range.sumValues(entries)
            else -> Range.sumInRange(entries, r)
        }
        val color = hexColor(tracker.color)
        val mode = Quick.mode(tracker)

        Text(tracker.name, style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = t.text), modifier = Modifier.padding(top = 8.dp))
        Text(Format.formatValue(tracker, headline), style = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold, color = color))
        Units.formatSecondary(tracker.kind, tracker.secondaryUnit, tracker.secondaryFactor, headline)?.let { Muted(it) }
        Muted(if (tracker.isSnapshot == 1) "current" else Range.RESET_PERIOD_LABEL[tracker.resetPeriod].orEmpty())
        range.priorPeriodToDate(entries, tracker.resetPeriod, window, now)?.let {
            Muted("${it.label} by now: ${Format.formatValue(tracker, it.value)}", size = 13)
        }
        if (tracker.isSnapshot == 1 && entries.size >= 1 && keypad.toDoubleOrNull() != null) {
            val delta = Quick.readingDelta(keypad.toDouble(), entries.last().value)
            Muted("${if (delta >= 0) "+" else ""}${Format.num(delta)} from the last reading", size = 13)
        }

        fun logValue(value: Double?) {
            val at = whenAt?.let { Format.fromDatetimeLocalValue(it.toString(), zone) }
            val a = normalizeAnswers(fields, answers)
            val body = note.trim()
            env.act(onDone = { ids: Pair<String, String?> ->
                undo = Undoable(ids.first, ids.second, "Logged ${Format.formatValue(tracker, value ?: tracker.defaultValue)}")
                keypad = ""
                note = ""
                whenAt = null
                answers = FieldAnswers.emptyAnswers(fields)
            }) { logWithNote(this, tracker.id, value, at, a, body) }
        }

        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (mode) {
                Quick.Mode.READONLY -> Muted("A derived tracker's value is computed from its sources, so there is nothing to log here.")
                Quick.Mode.TAP -> Box(
                    Modifier.fillMaxWidth(0.8f).aspectRatio(1f).align(Alignment.CenterHorizontally).clip(CircleShape).background(color)
                        .clickable { logValue(null) }.semantics { contentDescription = "Log ${tracker.name}" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (tracker.kind == "boolean") "Yes" else "+${Format.num(tracker.defaultValue)}",
                        style = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Bold, color = inkOn(tracker.color)),
                    )
                }
                Quick.Mode.KEYPAD -> Keypad(keypad, { keypad = it }, tracker.unit, tracker.color) {
                    logValue(keypad.toDoubleOrNull())
                }
            }
            if (mode != Quick.Mode.READONLY) {
                if (fields.isNotEmpty()) FieldsInput(fields, answers, { answers = it }, tracker.color)
                WhenField("When (optional)", whenAt) { whenAt = it }
                Field("Note (optional)", note, { note = it }, placeholder = "Describe this entry…")
            }
            WebButton("Open ${tracker.name}", { env.nav.tracker(tracker.id) }, kind = BtnKind.GHOST)
        }

        undo?.let { u ->
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(12.dp)).background(t.ink).padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(u.label, style = TextStyle(color = androidx.compose.ui.graphics.Color.White, fontSize = 15.sp), modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    undo = null
                    env.act { u.noteId?.let { core.notes.delete(it) }; core.entries.delete(u.entryId) }
                }) { Text("Undo", color = t.primary) }
            }
        }
    }
}

/** NumberKeypad.tsx: digits, a decimal point and backspace that never shift under a thumb. */
@Composable
private fun Keypad(value: String, onChange: (String) -> Unit, unit: String?, accent: String, onLog: () -> Unit) {
    val t = LocalTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            (value.ifEmpty { "0" }) + (unit?.let { " $it" } ?: ""),
            style = TextStyle(fontFamily = Mono, fontSize = 32.sp, color = if (value.isEmpty()) t.muted else t.text, textAlign = TextAlign.End),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.surface).padding(16.dp),
        )
        for (row in listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(".", "0", "⌫"))) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (key in row) {
                    Box(
                        Modifier.weight(1f).aspectRatio(2f).clip(RoundedCornerShape(12.dp)).background(t.surface)
                            .clickable {
                                onChange(
                                    when (key) {
                                        "⌫" -> value.dropLast(1)
                                        "." -> if (value.contains('.')) value else value.ifEmpty { "0" } + "."
                                        else -> if (value == "0") key else value + key
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) { Text(key, style = TextStyle(fontFamily = Mono, fontSize = 24.sp, color = t.text)) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WebButton("−", { onChange(if (value.startsWith("-")) value.drop(1) else "-$value") }, Modifier.weight(1f))
            WebButton("Log", onLog, Modifier.weight(3f), kind = BtnKind.PRIMARY, tint = accent, enabled = value.toDoubleOrNull() != null)
        }
    }
}
