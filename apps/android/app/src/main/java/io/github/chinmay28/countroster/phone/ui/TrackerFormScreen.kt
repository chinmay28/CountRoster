package io.github.chinmay28.countroster.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.chinmay28.countroster.core.domain.Tracker
import io.github.chinmay28.countroster.core.domain.TrackerField
import io.github.chinmay28.countroster.core.domain.TrackerLink
import io.github.chinmay28.countroster.core.ui.Format
import io.github.chinmay28.countroster.core.ui.Units

/** The form's editable copy of a custom field (TrackerFieldsEditor.tsx). */
private class FieldRow(val id: String?, name: String, kind: String, unit: String, options: List<Pair<String?, String>>) {
    var name by mutableStateOf(name)
    var kind by mutableStateOf(kind)
    var unit by mutableStateOf(unit)
    val options = mutableStateListOf<Pair<String?, String>>().apply { addAll(options) }
}

private class LinkRow(sourceId: String, coefficient: String) {
    var sourceId by mutableStateOf(sourceId)
    var coefficient by mutableStateOf(coefficient)
}

private val SWATCHES = listOf(
    "#4ECDC4", "#2F9E93", "#6BAED6", "#3B82F6", "#8E7DBE", "#D4A5C4",
    "#E76F51", "#EF4444", "#F4A261", "#EAB308", "#61A664", "#B08968", "#888888", "#1F2933",
)

private const val CUSTOM_UNIT = "__custom"

/**
 * New / edit tracker — TrackerFormPage.tsx, its fields and its rules: a
 * derived tracker needs a source, a choice field an option, a secondary unit
 * a factor; "snapshot" is a reset choice that maps to is_snapshot. The
 * hidden checkbox exists only while hidden mode is unlocked.
 */
@Composable
fun TrackerFormScreen(id: String?) {
    val env = LocalEnv.current
    val editing = id != null
    val loaded by load(env, id) {
        val all = core.trackers.list(includeHidden = true)
        val t = id?.let { core.trackers.get(it) }
        Triple(t, all.filter { it.isDerived != 1 && it.id != id }, Pair(t?.let { core.trackers.links(it.id) }.orEmpty(), t?.let { core.fields.list(it.id) }.orEmpty()))
    }
    val result = loaded ?: return Muted("Loading…", Modifier.padding(16.dp))
    val (existing, available, rest) = result.getOrElse { return ErrorText(it.message ?: "") }
    if (editing && existing == null) return ErrorText("Tracker not found")
    TrackerForm(existing, available, rest.first, rest.second)
}

@Composable
private fun TrackerForm(t: Tracker?, available: List<Tracker>, links: List<TrackerLink>, fields: List<TrackerField>) {
    val env = LocalEnv.current
    var name by remember { mutableStateOf(t?.name.orEmpty()) }
    var isHidden by remember { mutableStateOf(t?.isHidden == 1) }
    var isDerived by remember { mutableStateOf(t?.isDerived == 1) }
    var kind by remember { mutableStateOf(t?.kind ?: "count") }
    var color by remember { mutableStateOf(t?.color ?: "#4ECDC4") }
    var unit by remember { mutableStateOf(t?.unit.orEmpty()) }
    var secondaryUnit by remember { mutableStateOf(t?.secondaryUnit.orEmpty()) }
    var secondaryFactor by remember { mutableStateOf(t?.secondaryFactor?.let(Format::num).orEmpty()) }
    var defaultValue by remember { mutableStateOf(Format.num(t?.defaultValue ?: 1.0)) }
    var reset by remember { mutableStateOf(if (t?.isSnapshot == 1) "snapshot" else t?.resetPeriod ?: "daily") }
    var target by remember { mutableStateOf(t?.target?.let(Format::num).orEmpty()) }
    var description by remember { mutableStateOf(t?.description.orEmpty()) }
    var dayStart by remember { mutableStateOf(Format.minuteToTimeInput(t?.dayStartMinute ?: 0)) }
    var weekStart by remember { mutableStateOf(t?.weekStart ?: 1) }
    var monthStartDay by remember { mutableStateOf(t?.monthStartDay ?: 1) }
    var yearStartMonth by remember { mutableStateOf(t?.yearStartMonth ?: 1) }
    val linkRows = remember { mutableStateListOf<LinkRow>().apply { addAll(links.map { LinkRow(it.sourceId, Format.num(it.coefficient)) }) } }
    val fieldRows = remember {
        mutableStateListOf<FieldRow>().apply {
            addAll(fields.map { f -> FieldRow(f.id, f.name, f.kind, f.unit.orEmpty(), f.options.map { it.id to it.label }) })
        }
    }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(isDerived) { if (isDerived && linkRows.isEmpty()) linkRows += LinkRow("", "1") }

    fun submit() {
        error = null
        val ls = linkRows.filter { it.sourceId.isNotEmpty() }.map { mapOf("source_id" to it.sourceId, "coefficient" to (it.coefficient.toDoubleOrNull() ?: 0.0)) }
        if (isDerived && ls.isEmpty()) return run { error = "A derived tracker needs at least one source." }
        val fs = if (isDerived) emptyList() else fieldRows.filter { it.name.isNotBlank() }.map { f ->
            buildMap<String, Any?> {
                f.id?.let { put("id", it) }
                put("name", f.name.trim())
                put("kind", f.kind)
                put("unit", if (f.kind == "number" && f.unit.isNotBlank()) f.unit.trim() else null)
                put(
                    "options",
                    if (f.kind == "choice") {
                        f.options.filter { it.second.isNotBlank() }.map { (oid, label) ->
                            buildMap<String, Any?> { oid?.let { put("id", it) }; put("label", label.trim()) }
                        }
                    } else {
                        emptyList<Any?>()
                    },
                )
            }
        }
        fs.firstOrNull { it["kind"] == "choice" && (it["options"] as List<*>).isEmpty() }?.let {
            return run { error = "\"${it["name"]}\" is a choice field, so it needs at least one option." }
        }
        val su = secondaryUnit.trim()
        val sf = secondaryFactor.trim().toDoubleOrNull()
        val hasSecondary = su.isNotEmpty() && sf != null && sf != 0.0
        if (su.isNotEmpty() && !hasSecondary) return run { error = "\"$su\" needs a conversion factor to be shown." }
        val snapshot = reset == "snapshot"
        val input = buildMap<String, Any?> {
            put("name", name.trim())
            put("color", color)
            put("kind", if (isDerived) "number" else kind)
            put("default_value", if (isDerived) 0.0 else defaultValue.toDoubleOrNull() ?: 0.0)
            put("reset_period", if (snapshot) "never" else reset)
            put("is_snapshot", if (snapshot) 1 else 0)
            put("day_start_minute", Format.timeInputFromValue(dayStart))
            put("week_start", weekStart)
            put("month_start_day", monthStartDay)
            put("year_start_month", yearStartMonth)
            if (env.hiddenEnabled) put("is_hidden", if (isHidden) 1 else 0)
        }
        val desc = description.trim()
        val u = unit.trim()
        val tgt = target.trim().toDoubleOrNull()
        saving = true
        env.act(onFail = { saving = false }, onDone = { trackerId: String ->
            env.nav.back()
            if (t == null) env.nav.tracker(trackerId)
        }) {
            val trackerId = if (t != null) {
                core.trackers.update(
                    t.id,
                    input + mapOf(
                        "description" to desc.ifEmpty { null },
                        "unit" to u.ifEmpty { null },
                        "secondary_unit" to if (hasSecondary) su else null,
                        "secondary_factor" to if (hasSecondary) sf else null,
                        "target" to tgt,
                        "links" to if (isDerived) ls else emptyList(),
                    ),
                )
                if (!isDerived) core.fields.replace(t.id, fs)
                t.id
            } else {
                val created = core.trackers.create(
                    input + buildMap {
                        if (desc.isNotEmpty()) put("description", desc)
                        if (u.isNotEmpty()) put("unit", u)
                        if (hasSecondary) { put("secondary_unit", su); put("secondary_factor", sf) }
                        tgt?.let { put("target", it) }
                        if (isDerived) put("links", ls)
                    },
                )
                if (fs.isNotEmpty()) core.fields.replace(created.id, fs)
                created.id
            }
            trackerId
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { env.nav.back() }) { Icon(WebIcons.Back, contentDescription = "Back") }
            PageTitle(if (t != null) "Edit tracker" else "New tracker")
        }
        Field("Name", name, { name = it })
        if (env.hiddenEnabled) CheckRow("Hidden tracker (only visible while hidden mode is unlocked)", isHidden) { isHidden = it }
        CheckRow("Derived tracker (computed from other trackers)", isDerived) { isDerived = it }
        if (!isDerived) Select("Kind", kind, Format.KIND_LABELS.toList(), { kind = it })

        Column {
            Muted("Color", size = 13)
            Flow {
                for (s in SWATCHES) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(hexColor(s))
                            .border(if (s.equals(color, true)) 3.dp else 1.dp, if (s.equals(color, true)) LocalTokens.current.text else LocalTokens.current.border, CircleShape)
                            .clickable { color = s },
                    )
                }
            }
            Field("Hex", color, { color = it }, Modifier.padding(top = 6.dp))
        }

        Field("Unit (optional)", unit, { unit = it }, placeholder = "e.g. ml, $, km")
        val presets = Units.presetsFor(unit)
        if (presets.isNotEmpty() || secondaryUnit.isNotEmpty()) {
            val custom = secondaryUnit.isNotEmpty() && presets.none { it.unit == secondaryUnit }
            Select(
                "Also show as (optional)",
                if (secondaryUnit.isEmpty()) "" else if (custom) CUSTOM_UNIT else secondaryUnit,
                listOf("" to "Nothing — just the unit above") + presets.map { it.unit to it.label } + (CUSTOM_UNIT to "Something else…"),
                { v ->
                    when (v) {
                        "" -> { secondaryUnit = ""; secondaryFactor = "" }
                        CUSTOM_UNIT -> { if (secondaryUnit.isEmpty() || !custom) { secondaryUnit = " "; secondaryFactor = "" } }
                        else -> { secondaryUnit = v; secondaryFactor = Format.num(presets.first { it.unit == v }.factor) }
                    }
                },
            )
            if (custom) {
                Field("Unit", secondaryUnit.trimStart(), { secondaryUnit = it.ifEmpty { " " } }, placeholder = "lb, or lb+16oz")
                Field("Factor (× the value)", secondaryFactor, { secondaryFactor = it }, number = true)
            }
            val preview = Units.formatSecondary(kind, secondaryUnit.trim(), secondaryFactor.toDoubleOrNull(), 1.0)
            preview?.let { Muted("1${if (unit.isNotBlank()) " ${unit.trim()}" else ""} reads as $it", size = 12) }
        } else {
            Muted("Also show as: give a unit like g, kg, ml or km for conversions.", size = 12)
        }

        if (!isDerived) Field("Default value (per tap)", defaultValue, { defaultValue = it }, number = true)
        Select("Reset every", reset, Format.RESET_PERIOD_OPTIONS, { reset = it })
        Field("Target (optional)", target, { target = it }, number = true)

        if (isDerived) {
            SectionTitle("Sources")
            if (available.isEmpty()) Muted("Create some ordinary trackers first to link them here.")
            for (row in linkRows) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("×", row.coefficient, { row.coefficient = it }, Modifier.weight(0.3f), number = true)
                    Select(
                        "Tracker", row.sourceId, listOf("" to "Choose a tracker…") + available.map { it.id to it.name },
                        { row.sourceId = it }, Modifier.weight(0.7f),
                    )
                    IconButton(onClick = { linkRows.remove(row) }) { Icon(WebIcons.Close, contentDescription = "Remove source") }
                }
            }
            WebButton("Add source", { linkRows += LinkRow("", "1") }, small = true)
        }

        SectionTitle("Periods")
        Muted(Format.describePeriodWindow(Format.timeInputFromValue(dayStart), weekStart, monthStartDay, yearStartMonth), size = 13)
        Select("Day starts at", dayStart, (0 until 24).map { h -> Format.minuteToTimeInput(h * 60).let { it to Format.formatClockMinute(h * 60) } }, { dayStart = it })
        Select("Week starts on", weekStart, Format.WEEK_START_OPTIONS, { weekStart = it })
        Select("Month starts on", monthStartDay, (1..28).map { it to "the ${Format.ordinal(it)}" }, { monthStartDay = it })
        Select("Year starts in", yearStartMonth, Format.MONTH_NAMES.mapIndexed { i, m -> (i + 1) to m }, { yearStartMonth = it })

        Field("Description (optional)", description, { description = it }, singleLine = false, minLines = 2)

        if (!isDerived) FieldsEditor(fieldRows)

        error?.let { ErrorText(it) }
        WebButton(if (t != null) "Save" else "Create tracker", { submit() }, kind = BtnKind.PRIMARY, enabled = !saving && name.isNotBlank())
    }
}

/** TrackerFieldsEditor.tsx: the extra details each entry can carry. None is ever required. */
@Composable
private fun FieldsEditor(rows: MutableList<FieldRow>) {
    SectionTitle("Custom fields")
    Muted("Extra details to record with each entry — always optional when logging.", size = 13)
    rows.forEachIndexed { i, f ->
        WebCard(padding = 12.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Field("Field name", f.name, { f.name = it }, Modifier.weight(1f))
                    IconButton(onClick = { if (i > 0) rows.add(i - 1, rows.removeAt(i)) }, enabled = i > 0) { Text("↑") }
                    IconButton(onClick = { if (i < rows.size - 1) rows.add(i + 1, rows.removeAt(i)) }, enabled = i < rows.size - 1) { Text("↓") }
                    IconButton(onClick = { rows.removeAt(i) }) { Icon(WebIcons.Close, contentDescription = "Remove field") }
                }
                Select(
                    "Kind", f.kind,
                    listOf("choice" to "Choice", "flag" to "Yes / No", "number" to "Number", "text" to "Text"),
                    { f.kind = it; if (it == "choice" && f.options.isEmpty()) f.options += (null to "") },
                )
                if (f.kind == "number") Field("Unit (optional)", f.unit, { f.unit = it })
                if (f.kind == "choice") {
                    f.options.forEachIndexed { j, (oid, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Field("Option ${j + 1}", label, { f.options[j] = oid to it }, Modifier.weight(1f))
                            IconButton(onClick = { f.options.removeAt(j) }) { Icon(WebIcons.Close, contentDescription = "Remove option") }
                        }
                    }
                    WebButton("Add option", { f.options += (null to "") }, small = true, kind = BtnKind.GHOST)
                }
            }
        }
    }
    WebButton("Add field", { rows += FieldRow(null, "", "choice", "", listOf(null to "")) }, small = true)
}
