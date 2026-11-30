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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.countroster.bridge.ShortcutPinner
import io.github.chinmay28.countroster.core.domain.CompositionSlice
import io.github.chinmay28.countroster.core.domain.Entry
import io.github.chinmay28.countroster.core.domain.FieldBreakdownSlice
import io.github.chinmay28.countroster.core.domain.Note
import io.github.chinmay28.countroster.core.domain.NoteEdit
import io.github.chinmay28.countroster.core.domain.PeriodWindow
import io.github.chinmay28.countroster.core.domain.StatBucket
import io.github.chinmay28.countroster.core.domain.Streak
import io.github.chinmay28.countroster.core.domain.TargetProgress
import io.github.chinmay28.countroster.core.domain.TimeRange
import io.github.chinmay28.countroster.core.domain.Tracker
import io.github.chinmay28.countroster.core.domain.TrackerField
import io.github.chinmay28.countroster.core.domain.TrackerLink
import io.github.chinmay28.countroster.core.ui.FieldAnswers
import io.github.chinmay28.countroster.core.ui.Format
import io.github.chinmay28.countroster.core.ui.Range
import io.github.chinmay28.countroster.core.ui.Units
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

private class Detail(
    val tracker: Tracker,
    val entries: List<Entry>,
    val notes: List<Note>,
    val fields: List<TrackerField>,
    val links: List<TrackerLink>,
    val names: Map<String, String>,
    val progress: TargetProgress,
    val streak: Streak,
    val composition: List<CompositionSlice>,
    val breakdowns: List<Pair<TrackerField, List<FieldBreakdownSlice>>>,
)

/**
 * A tracker — TrackerDetailPage.tsx: the summary (headline, windowed
 * breakdown, target and streak), what a derived tracker is made of, the
 * field breakdowns, logging, the entries three ways (this window, by
 * period, all) and the notes.
 */
@Composable
fun TrackerDetailScreen(id: String) {
    val env = LocalEnv.current
    val state by load(env, id) {
        val tracker = core.trackers.get(id)?.takeIf { it.isHidden == 0 || env.hiddenEnabled }
            ?: return@load null as Detail?
        val derived = tracker.isDerived == 1
        val fields = if (derived) emptyList() else core.fields.list(id)
        val now = Instant.now()
        val reset = Range(ZoneId.systemDefault()).resetPeriodRange(tracker.resetPeriod, PeriodWindow.of(tracker), now) ?: TimeRange()
        Detail(
            tracker = tracker,
            entries = core.entries.forTracker(id),
            notes = core.notes.forTracker(id),
            fields = fields,
            links = if (derived) core.trackers.links(id) else emptyList(),
            names = if (derived) core.trackers.list(includeArchived = true, includeHidden = true).associate { it.id to it.name } else emptyMap(),
            progress = core.stats.targetProgressFor(id),
            streak = core.stats.streakFor(id),
            composition = if (derived) core.stats.composition(id, reset) else emptyList(),
            breakdowns = FieldAnswers.chartableFields(fields).map { it to core.stats.fieldBreakdown(id, it.id, reset) },
        )
    }
    val result = state ?: return Muted("Loading…", Modifier.padding(16.dp))
    val d = result.getOrElse { return ErrorText(it.message ?: "Failed to load") }
    if (d == null) {
        Column(Modifier.padding(24.dp)) {
            PageTitle("Tracker not found")
            WebButton("Back home", { env.nav.home() }, Modifier.padding(top = 12.dp))
        }
        return
    }
    val tracker = d.tracker
    val isDerived = tracker.isDerived == 1
    val isSnapshot = tracker.isSnapshot == 1
    val zone = ZoneId.systemDefault()
    val range = remember(zone) { Range(zone) }
    val now = Instant.now()
    val window = PeriodWindow.of(tracker)
    val total = Range.sumValues(d.entries)
    val periodRange = range.resetPeriodRange(tracker.resetPeriod, window, now)
    val headline = when {
        isSnapshot -> Range.latestValue(d.entries)
        periodRange == null -> total
        else -> Range.sumInRange(d.entries, periodRange)
    }
    val headlineLabel = when {
        isSnapshot -> "current value"
        tracker.resetPeriod == "never" -> "all-time total"
        else -> Range.RESET_PERIOD_LABEL[tracker.resetPeriod].orEmpty()
    }
    val breakdown = if (isSnapshot) range.snapshotStats(d.entries) else range.windowStats(d.entries, window, now)
    val notesByEntry = d.notes.filter { it.entryId != null }.groupBy { it.entryId!! }
    val standalone = d.notes.filter { it.entryId == null }
    val color = hexColor(tracker.color)
    val t = LocalTokens.current
    val context = LocalContext.current
    var confirmArchive by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Header
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { env.nav.back() }) { Icon(WebIcons.Back, contentDescription = "Back") }
                Box(Modifier.size(12.dp).clip(CircleShape).background(color))
                Text(
                    tracker.name, style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = t.text),
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                )
            }
            Muted(
                listOfNotNull(
                    Format.KIND_LABELS[tracker.kind],
                    "derived".takeIf { isDerived },
                    "snapshot".takeIf { isSnapshot },
                    "hidden".takeIf { tracker.isHidden == 1 },
                    tracker.unit,
                ).joinToString(" · "),
                size = 13,
            )
            tracker.description?.takeIf { it.isNotBlank() }?.let { Muted(it, Modifier.padding(top = 4.dp)) }
            Flow {
                if (!isDerived) WebButton("Quick log", { env.nav.quick(tracker.id) }, small = true)
                WebButton("Edit", { env.nav.edit(tracker.id) }, small = true)
                if (ShortcutPinner.isSupported(context)) {
                    WebButton("Add to home screen", {
                        if (ShortcutPinner.pin(context, tracker.id, tracker.name, tracker.color)) env.message("Confirm on your home screen.")
                    }, small = true)
                }
                WebButton("Archive", { confirmArchive = true }, small = true, kind = BtnKind.DANGER)
            }
        }

        // Summary
        WebCard {
            Text(Format.formatValue(tracker, headline), style = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, color = color))
            Units.formatSecondary(tracker.kind, tracker.secondaryUnit, tracker.secondaryFactor, headline)?.let { Muted(it) }
            Muted("$headlineLabel · ${d.entries.size} entries")
            Flow {
                for (stat in breakdown) {
                    Column {
                        Muted(stat.label, size = 12)
                        Text(Format.formatValue(tracker, stat.value), style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = color))
                    }
                }
            }
            d.progress.target?.let { target ->
                Column(Modifier.padding(top = 12.dp)) {
                    Muted("${Format.formatValue(tracker, d.progress.current)} of ${Format.formatValue(tracker, target)} target", size = 13)
                    ShareBar(d.progress.ratio ?: 0.0, color, Modifier.padding(top = 4.dp))
                }
            }
            if (!isSnapshot && d.streak.longest > 0) {
                Muted(
                    "Streak: ${d.streak.current} day${if (d.streak.current == 1) "" else "s"} · longest ${d.streak.longest}",
                    Modifier.padding(top = 8.dp), size = 13,
                )
            }
            Muted(Format.describePeriodWindow(tracker.dayStartMinute, tracker.weekStart, tracker.monthStartDay, tracker.yearStartMonth), Modifier.padding(top = 6.dp), size = 12)
        }

        if (isDerived) DerivationCard(d.links, d.names, d.composition, tracker)
        for ((field, slices) in d.breakdowns) BreakdownCard(field, slices, tracker, periodRange != null)
        if (!isDerived) LogCard(tracker, d.fields)
        EntriesSection(tracker, d.entries, d.fields, notesByEntry, range, now)
        NotesSection(tracker, standalone)
    }

    if (confirmArchive) {
        AlertDialog(
            onDismissRequest = { confirmArchive = false },
            text = { Text("Archive \"${tracker.name}\"? You can restore it later from the Data page.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmArchive = false
                    env.act(onDone = { env.nav.home() }) { core.trackers.archive(tracker.id) }
                }) { Text("Archive") }
            },
            dismissButton = { TextButton(onClick = { confirmArchive = false }) { Text("Cancel") } },
        )
    }
}

private fun coefficient(c: Double): String = when (c) {
    1.0 -> "+"
    -1.0 -> "−"
    else -> (if (c < 0) "− " else "+ ") + Format.num(Math.abs(c)) + " ×"
}

@Composable
private fun DerivationCard(links: List<TrackerLink>, names: Map<String, String>, slices: List<CompositionSlice>, tracker: Tracker) {
    val env = LocalEnv.current
    WebCard {
        SectionTitle("Derived from")
        if (links.isEmpty()) {
            Muted("No sources linked. Add sources from Edit to compute a value.")
        }
        val total = slices.sumOf { Math.abs(it.total) }.takeIf { it > 0 } ?: 1.0
        for (link in links) {
            val slice = slices.firstOrNull { it.sourceId == link.sourceId }
            Column(Modifier.padding(vertical = 4.dp).clickable { env.nav.tracker(link.sourceId) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(coefficient(link.coefficient), style = TextStyle(fontFamily = Mono, fontSize = 14.sp, color = LocalTokens.current.muted))
                    Text(
                        names[link.sourceId] ?: "Unknown tracker",
                        style = TextStyle(fontSize = 15.sp, color = LocalTokens.current.text),
                        modifier = Modifier.padding(start = 8.dp).weight(1f),
                    )
                    slice?.let { Text(Format.formatValue(tracker, it.total), style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)) }
                }
                slice?.let { ShareBar(Math.abs(it.total) / total, hexColor(it.color), Modifier.padding(top = 4.dp)) }
            }
        }
        if (slices.isNotEmpty()) {
            Muted(
                if (tracker.resetPeriod == "never") "All time" else Range.RESET_PERIOD_LABEL[tracker.resetPeriod].orEmpty().replaceFirstChar { it.uppercase() },
                Modifier.padding(top = 4.dp), size = 12,
            )
        }
    }
}

@Composable
private fun BreakdownCard(field: TrackerField, slices: List<FieldBreakdownSlice>, tracker: Tracker, windowed: Boolean) {
    WebCard {
        SectionTitle("By ${field.name.lowercase()}")
        val total = slices.sumOf { Math.abs(it.total) }.takeIf { it > 0 } ?: 1.0
        slices.forEachIndexed { i, s ->
            val color = if (s.key == "") LocalTokens.current.muted else hexColor(FieldAnswers.sliceColor(s.color, i))
            Column(Modifier.padding(vertical = 4.dp)) {
                Row {
                    Text(s.label, style = TextStyle(fontSize = 14.sp, color = LocalTokens.current.text), modifier = Modifier.weight(1f))
                    Text(
                        "${Format.formatValue(tracker, s.total)} · ${s.count}",
                        style = TextStyle(fontSize = 13.sp, color = LocalTokens.current.muted),
                    )
                }
                ShareBar(Math.abs(s.total) / total, color, Modifier.padding(top = 3.dp))
            }
        }
        if (windowed) Muted(Range.RESET_PERIOD_LABEL[tracker.resetPeriod].orEmpty().replaceFirstChar { it.uppercase() }, size = 12)
    }
}

@Composable
private fun LogCard(tracker: Tracker, fields: List<TrackerField>) {
    val env = LocalEnv.current
    var value by rememberSaveable { mutableStateOf("") }
    var whenAt by remember { mutableStateOf<LocalDateTime?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var answers by remember(fields) { mutableStateOf(FieldAnswers.emptyAnswers(fields)) }
    WebCard {
        SectionTitle("Log an entry")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Value", value, { value = it }, placeholder = Format.num(tracker.defaultValue), number = true)
            WhenField("When (optional, for backdating)", whenAt) { whenAt = it }
            if (fields.isNotEmpty()) FieldsInput(fields, answers, { answers = it }, tracker.color)
            Field("Note (optional)", note, { note = it }, placeholder = "Describe this entry…", singleLine = false, minLines = 2)
            WebButton("Log entry", {
                val v = value.trim().toDoubleOrNull()
                val at = whenAt?.let { Format.fromDatetimeLocalValue(it.toString()) }
                val a = normalizeAnswers(fields, answers)
                val body = note.trim()
                env.act(onDone = {
                    value = ""; whenAt = null; note = ""; answers = FieldAnswers.emptyAnswers(fields)
                }) { logWithNote(this, tracker.id, v, at, a, body) }
            }, kind = BtnKind.PRIMARY, tint = tracker.color, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun EntriesSection(
    tracker: Tracker,
    entries: List<Entry>,
    fields: List<TrackerField>,
    notesByEntry: Map<String, List<Note>>,
    range: Range,
    now: Instant,
) {
    val isDerived = tracker.isDerived == 1
    val window = PeriodWindow.of(tracker)
    val period = Range.periodForReset(tracker.resetPeriod)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var back by rememberSaveable(tracker.id) { mutableIntStateOf(0) }
    val windowRange = range.offsetPeriodRange(period, window, back, now)
    val windowLabel = range.periodRowLabel(windowRange.start!!, period, window, now)
    val earliest = entries.firstOrNull()?.let { Range.instant(it.occurredAt) }

    Column {
        SectionTitle(if (isDerived) (if (tracker.isSnapshot == 1) "Level history" else "Contributing entries") else "Entries")
        Flow {
            Pill(windowLabel, tab == 0, { tab = 0; if (tab == 0) back = 0 })
            Pill("By period", tab == 1, { tab = 1 })
            Pill("All entries", tab == 2, { tab = 2 })
        }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (tab) {
                0 -> {
                    val inWindow = Range.filterInRange(entries, windowRange)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { back++ },
                            enabled = earliest != null && earliest.isBefore(Range.instant(windowRange.start!!)),
                        ) { Icon(WebIcons.Prev, contentDescription = "Previous ${Range.PERIOD_NOUN[period]}") }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(windowLabel, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
                            val sum = if (tracker.isSnapshot == 1) Range.latestValue(inWindow) else Range.sumValues(inWindow)
                            Muted("${Format.formatValue(tracker, sum)} ${range.windowProseLabel(windowRange.start!!, period, window, now)}", size = 13)
                        }
                        IconButton(onClick = { back-- }, enabled = back > 0) { Icon(WebIcons.Next, contentDescription = "Next ${Range.PERIOD_NOUN[period]}") }
                    }
                    if (inWindow.isEmpty()) Muted("Nothing logged ${range.windowProseLabel(windowRange.start!!, period, window, now)}.")
                    for (e in inWindow.asReversed()) EntryRow(tracker, e, fields, notesByEntry[e.id].orEmpty(), Format.formatWithin(e.occurredAt, period), isDerived)
                }
                1 -> PeriodTable(tracker, period, range, now)
                else -> {
                    if (entries.isEmpty()) Muted("No entries yet.")
                    for (e in entries.asReversed()) EntryRow(tracker, e, fields, notesByEntry[e.id].orEmpty(), Format.formatDateTime(e.occurredAt), isDerived)
                }
            }
        }
    }
}

/** PeriodTable.tsx: one row per bucket of the tracker's period, newest first. */
@Composable
private fun PeriodTable(tracker: Tracker, period: io.github.chinmay28.countroster.core.domain.BucketPeriod, range: Range, now: Instant) {
    val env = LocalEnv.current
    val window = PeriodWindow.of(tracker)
    var count by rememberSaveable { mutableIntStateOf(12) }
    val buckets by load(env, tracker.id, count) {
        val r = range.lastNBuckets(period, count, window, now)
        core.stats.bucket(tracker.id, r.start!!, r.end!!, period)
    }
    val rows: List<StatBucket> = buckets?.getOrNull()?.asReversed() ?: return Muted("Loading…")
    for (b in rows) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(range.periodRowLabel(b.start, period, window, now), style = TextStyle(fontSize = 14.sp), modifier = Modifier.weight(1f))
            if (tracker.isSnapshot == 1 && b.count > 1) {
                Muted("${Format.formatValue(tracker, b.min)}–${Format.formatValue(tracker, b.max)}", Modifier.padding(end = 8.dp), size = 12)
            }
            Text(Format.formatValue(tracker, b.value), style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = hexColor(tracker.color)))
            Muted(" · ${b.count}", size = 13)
        }
        HorizontalDivider(color = LocalTokens.current.border)
    }
    WebButton("Show more", { count += 12 }, small = true, kind = BtnKind.GHOST)
}

/** One entry (EntryList.tsx): when, value, its answers and notes; tap to edit. */
@Composable
private fun EntryRow(tracker: Tracker, e: Entry, fields: List<TrackerField>, notes: List<Note>, whenLabel: String, readOnly: Boolean) {
    var editing by remember { mutableStateOf(false) }
    WebCard(Modifier.clickable(enabled = !readOnly) { editing = true }, padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Muted(whenLabel, Modifier.weight(1f), size = 13)
            Text(Format.formatValue(tracker, e.value), style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = hexColor(tracker.color)))
        }
        val chips = FieldAnswers.entryChips(e, fields)
        if (chips.isNotEmpty()) Box(Modifier.padding(top = 6.dp)) { Flow { for (c in chips) AnswerChip(c.label, c.color) } }
        for (n in notes) Text(n.body, style = TextStyle(fontSize = 14.sp, color = LocalTokens.current.text), modifier = Modifier.padding(top = 6.dp))
    }
    if (editing) EntryEditDialog(tracker, e, fields, notes.firstOrNull()) { editing = false }
}

@Composable
private fun EntryEditDialog(tracker: Tracker, e: Entry, fields: List<TrackerField>, note: Note?, close: () -> Unit) {
    val env = LocalEnv.current
    val zone = ZoneId.systemDefault()
    var value by remember { mutableStateOf(Format.num(e.value)) }
    var whenAt by remember { mutableStateOf<LocalDateTime?>(LocalDateTime.parse(Format.toDatetimeLocalValue(e.occurredAt, zone))) }
    var answers by remember { mutableStateOf(FieldAnswers.answersFromEntry(e, fields)) }
    var body by remember { mutableStateOf(note?.body.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Edit entry") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Value", value, { value = it }, number = true)
                WhenField("When", whenAt) { whenAt = it }
                if (fields.isNotEmpty()) FieldsInput(fields, answers, { answers = it }, tracker.color)
                Field("Note", body, { body = it }, singleLine = false, minLines = 2)
                WebButton(if (confirmDelete) "Really delete?" else "Delete entry", {
                    if (!confirmDelete) confirmDelete = true else env.act(onDone = { close() }) { core.entries.delete(e.id) }
                }, kind = BtnKind.DANGER, small = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val patch = buildMap<String, Any?> {
                    value.trim().toDoubleOrNull()?.let { put("value", it) }
                    put("occurred_at", Format.fromDatetimeLocalValue((whenAt ?: LocalDateTime.now()).toString(), zone))
                    if (fields.isNotEmpty()) put("fields", normalizeAnswers(fields, answers))
                }
                val newBody = body.trim()
                env.act(onDone = { close() }) {
                    core.entries.update(e.id, patch)
                    when {
                        note != null && newBody.isEmpty() -> core.notes.delete(note.id)
                        note != null -> core.notes.update(note.id, mapOf("body" to newBody))
                        newBody.isNotEmpty() -> core.notes.create(
                            mapOf("tracker_id" to tracker.id, "entry_id" to e.id, "body" to newBody, "occurred_at" to e.occurredAt),
                        )
                    }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

/** NotesSection.tsx: journal notes not tied to an entry, each with its edit history. */
@Composable
private fun NotesSection(tracker: Tracker, notes: List<Note>) {
    val env = LocalEnv.current
    var body by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Notes")
        Field("Add a note", body, { body = it }, singleLine = false, minLines = 2)
        WebButton("Add note", {
            val text = body.trim()
            env.act(onDone = { body = "" }) { core.notes.create(mapOf("tracker_id" to tracker.id, "body" to text)) }
        }, enabled = body.isNotBlank(), small = true)
        if (notes.isEmpty()) Muted("No notes yet.")
        for (n in notes.asReversed()) NoteItem(n)
    }
}

@Composable
private fun NoteItem(n: Note) {
    val env = LocalEnv.current
    var editing by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    val edited = n.updatedAt != n.createdAt
    WebCard(padding = 12.dp) {
        Muted(Format.formatDateTime(n.occurredAt), size = 12)
        Text(n.body, style = TextStyle(fontSize = 15.sp, color = LocalTokens.current.text), modifier = Modifier.padding(vertical = 4.dp))
        Actions {
            WebButton("Edit", { editing = true }, small = true, kind = BtnKind.GHOST)
            if (edited) WebButton("History", { showHistory = true }, small = true, kind = BtnKind.GHOST)
            WebButton("Delete", { env.act { core.notes.delete(n.id) } }, small = true, kind = BtnKind.GHOST)
        }
    }
    if (editing) {
        var text by remember { mutableStateOf(n.body) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Edit note") },
            text = { Field("Note", text, { text = it }, singleLine = false, minLines = 3) },
            confirmButton = {
                TextButton(onClick = { env.act(onDone = { editing = false }) { core.notes.update(n.id, mapOf("body" to text)) } }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }
    if (showHistory) {
        val history by load(env, n.id) { core.notes.history(n.id) }
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("Edit history") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Muted("Every earlier version is kept — notes are append-only.", size = 13)
                    for (h: NoteEdit in history?.getOrNull().orEmpty().asReversed()) {
                        Column {
                            Muted("Before ${Format.formatDateTime(h.editedAt)}", size = 12)
                            Text(h.prevBody, style = TextStyle(fontSize = 14.sp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHistory = false }) { Text("Close") } },
        )
    }
}
