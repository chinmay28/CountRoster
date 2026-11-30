package io.github.chinmay28.countroster.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.countroster.core.domain.PeriodWindow
import io.github.chinmay28.countroster.core.domain.Tracker
import io.github.chinmay28.countroster.core.ui.Format
import io.github.chinmay28.countroster.core.ui.Range
import io.github.chinmay28.countroster.core.ui.Units
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** One section of the roster: a group's trackers, or the ungrouped rest. */
private class Section(val key: String, val title: String?, val trackers: List<Tracker>)

private class HomeData(val trackers: List<Tracker>, val totals: Map<String, Double>, val sections: List<Section>)

/**
 * Home — HomePage.tsx: the roster of active trackers, each showing its
 * reset-window total (a snapshot: its latest reading) with a one-tap log
 * button; grouped trackers under their group's heading, the rest under
 * "Ungrouped".
 */
@Composable
fun HomeScreen() {
    val env = LocalEnv.current
    val state by load(env) {
        val zone = ZoneId.systemDefault()
        val range = Range(zone)
        val now = Instant.now()
        val trackers = core.trackers.list(includeHidden = env.hiddenEnabled)
        val totals = trackers.associate { t ->
            val r = range.resetPeriodRange(t.resetPeriod, PeriodWindow.of(t), now)
            val entries = if (r != null) core.entries.forTracker(t.id, r) else core.entries.forTracker(t.id)
            t.id to if (t.isSnapshot == 1) Range.latestValue(entries) else Range.sumValues(entries)
        }
        val byId = trackers.associateBy { it.id }
        val grouped = HashSet<String>()
        val sections = mutableListOf<Section>()
        for (g in core.groups.list()) {
            val active = core.groups.trackersIn(g.id).filter { it.id in byId }.map { byId.getValue(it.id) }
            if (active.isEmpty()) continue
            grouped += active.map { it.id }
            sections += Section(g.id, g.name, active)
        }
        val ungrouped = trackers.filter { it.id !in grouped }
        if (ungrouped.isNotEmpty()) sections += Section("__ungrouped", if (sections.isNotEmpty()) "Ungrouped" else null, ungrouped)
        HomeData(trackers, totals, sections)
    }
    val result = state ?: return Muted("Loading trackers…", Modifier.padding(16.dp))
    val data = result.getOrElse { return ErrorText("Failed to load: ${it.message}") }

    if (data.trackers.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            PageTitle("No trackers yet")
            Muted("Create your first tracker to start logging.", Modifier.padding(vertical = 12.dp))
            WebButton("New tracker", { env.nav.newTracker() }, kind = BtnKind.PRIMARY)
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        for (section in data.sections) {
            if (section.title != null) {
                item(key = "title-${section.key}") {
                    Text(
                        section.title,
                        style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, color = LocalTokens.current.muted),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            items(section.trackers, key = { "${section.key}-${it.id}" }) { tracker ->
                TrackerCard(tracker, data.totals[tracker.id] ?: 0.0)
            }
        }
    }
}

/**
 * TrackerCard.tsx: name, the headline total in the tracker's colour (and its
 * secondary unit), what window it covers, and a round "+" that opens a
 * value / when / note panel — blank logs the tracker's default.
 */
@Composable
fun TrackerCard(tracker: Tracker, total: Double) {
    val env = LocalEnv.current
    val t = LocalTokens.current
    var open by remember { mutableStateOf(false) }
    var value by remember { mutableStateOf("") }
    var whenAt by remember { mutableStateOf<LocalDateTime?>(null) }
    var note by remember { mutableStateOf("") }
    val color = hexColor(tracker.color)

    WebCard(topAccent = color) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).clickable { env.nav.tracker(tracker.id) }) {
                Text(tracker.name, style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = t.text))
                Text(
                    Format.formatValue(tracker, total),
                    style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = color),
                    modifier = Modifier.padding(top = 6.dp),
                )
                Units.formatSecondary(tracker.kind, tracker.secondaryUnit, tracker.secondaryFactor, total)?.let { Muted(it, size = 13) }
                Muted(
                    (if (tracker.isSnapshot == 1) "current" else Range.RESET_PERIOD_LABEL[tracker.resetPeriod].orEmpty()) +
                        if (tracker.isHidden == 1) " · hidden" else "",
                    size = 13,
                )
            }
            if (tracker.isDerived != 1) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(color).clickable { open = !open }
                        .semantics { contentDescription = "Log ${tracker.name}" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (open) "×" else "+", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = inkOn(tracker.color)))
                }
            }
        }
        if (open) {
            HorizontalDivider(color = t.border, modifier = Modifier.padding(vertical = 12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Value", value, { value = it }, placeholder = "Default ${Format.num(tracker.defaultValue)}", number = true)
                WhenField("When (optional)", whenAt) { whenAt = it }
                Field("Note (optional)", note, { note = it }, placeholder = "Describe this entry…", singleLine = false, minLines = 2)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    WebButton("Log", {
                        val v = value.trim().toDoubleOrNull()
                        val at = whenAt?.let { Format.fromDatetimeLocalValue(it.toString()) }
                        val body = note.trim()
                        env.act(onDone = { value = ""; whenAt = null; note = ""; open = false }) {
                            logWithNote(this, tracker.id, v, at, emptyMap(), body)
                        }
                    }, kind = BtnKind.PRIMARY, small = true)
                }
            }
        }
    }
}

/** Log one entry and, when there is one, the note that describes it (as the web does: two writes). */
fun logWithNote(
    data: io.github.chinmay28.countroster.phone.PhoneData,
    trackerId: String,
    value: Double?,
    occurredAt: String?,
    answers: Map<String, Any?>,
    note: String,
): Pair<String, String?> {
    val body = buildMap<String, Any?> {
        value?.let { put("value", it) }
        occurredAt?.let { put("occurred_at", it) }
        if (io.github.chinmay28.countroster.core.ui.FieldAnswers.hasAnyAnswer(answers)) put("fields", answers)
    }
    val entry = data.core.entries.log(trackerId, body)
    val noteId = if (note.isNotEmpty()) {
        data.core.notes.create(
            buildMap {
                put("tracker_id", trackerId)
                put("entry_id", entry.id)
                put("body", note)
                occurredAt?.let { put("occurred_at", it) }
            },
        ).id
    } else {
        null
    }
    return entry.id to noteId
}
