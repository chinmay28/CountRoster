package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.db.Row
import io.github.chinmay28.countroster.core.db.asDouble
import io.github.chinmay28.countroster.core.db.asInt
import io.github.chinmay28.countroster.core.db.asNullDouble
import io.github.chinmay28.countroster.core.db.asNullStr
import io.github.chinmay28.countroster.core.db.asStr

/* Row → type, as server/internal/core/scan.go. */

internal fun trackerFromRow(r: Row) = Tracker(
    id = r["id"].asStr(),
    name = r["name"].asStr(),
    description = r["description"].asNullStr(),
    color = r["color"].asStr(),
    icon = r["icon"].asNullStr(),
    kind = r["kind"].asStr(),
    unit = r["unit"].asNullStr(),
    secondaryUnit = r["secondary_unit"].asNullStr(),
    secondaryFactor = r["secondary_factor"].asNullDouble(),
    target = r["target"].asNullDouble(),
    resetPeriod = r["reset_period"].asStr(),
    weekStart = r["week_start"].asInt(),
    dayStartMinute = r["day_start_minute"].asInt(),
    monthStartDay = r["month_start_day"].asInt(),
    yearStartMonth = r["year_start_month"].asInt(),
    defaultValue = r["default_value"].asDouble(),
    archivedAt = r["archived_at"].asNullStr(),
    sortOrder = r["sort_order"].asInt(),
    isDerived = r["is_derived"].asInt(),
    isHidden = r["is_hidden"].asInt(),
    isSnapshot = r["is_snapshot"].asInt(),
    sectionOrder = r["section_order"].asNullStr(),
    createdAt = r["created_at"].asStr(),
    updatedAt = r["updated_at"].asStr(),
)

internal fun trackerLinkFromRow(r: Row) = TrackerLink(
    id = r["id"].asStr(),
    trackerId = r["tracker_id"].asStr(),
    sourceId = r["source_id"].asStr(),
    coefficient = r["coefficient"].asDouble(),
    sortOrder = r["sort_order"].asInt(),
    createdAt = r["created_at"].asStr(),
)

internal fun entryFromRow(r: Row) = Entry(
    id = r["id"].asStr(),
    trackerId = r["tracker_id"].asStr(),
    value = r["value"].asDouble(),
    occurredAt = r["occurred_at"].asStr(),
    createdAt = r["created_at"].asStr(),
    updatedAt = r["updated_at"].asStr(),
)

internal fun trackerFieldFromRow(r: Row) = TrackerField(
    id = r["id"].asStr(),
    trackerId = r["tracker_id"].asStr(),
    name = r["name"].asStr(),
    kind = r["kind"].asStr(),
    unit = r["unit"].asNullStr(),
    sortOrder = r["sort_order"].asInt(),
    createdAt = r["created_at"].asStr(),
    updatedAt = r["updated_at"].asStr(),
    options = emptyList(),
)

internal fun trackerFieldOptionFromRow(r: Row) = TrackerFieldOption(
    id = r["id"].asStr(),
    fieldId = r["field_id"].asStr(),
    label = r["label"].asStr(),
    color = r["color"].asNullStr(),
    sortOrder = r["sort_order"].asInt(),
)

internal fun entryFieldValueFromRow(r: Row) = EntryFieldValue(
    id = r["id"].asStr(),
    entryId = r["entry_id"].asStr(),
    fieldId = r["field_id"].asStr(),
    optionId = r["option_id"].asNullStr(),
    numberValue = r["number_value"].asNullDouble(),
    textValue = r["text_value"].asNullStr(),
)

internal fun noteFromRow(r: Row) = Note(
    id = r["id"].asStr(),
    trackerId = r["tracker_id"].asStr(),
    entryId = r["entry_id"].asNullStr(),
    body = r["body"].asStr(),
    occurredAt = r["occurred_at"].asStr(),
    createdAt = r["created_at"].asStr(),
    updatedAt = r["updated_at"].asStr(),
)

internal fun noteEditFromRow(r: Row) = NoteEdit(
    id = r["id"].asStr(),
    noteId = r["note_id"].asStr(),
    prevBody = r["prev_body"].asStr(),
    editedAt = r["edited_at"].asStr(),
)

internal fun groupFromRow(r: Row) = TrackerGroup(
    id = r["id"].asStr(),
    name = r["name"].asStr(),
    color = r["color"].asNullStr(),
    sortOrder = r["sort_order"].asInt(),
    createdAt = r["created_at"].asStr(),
    updatedAt = r["updated_at"].asStr(),
)

internal fun Opt<String>.nullable(): Any? = if (isSet) value else null
internal fun Opt<Double>.nullableNum(): Any? = if (isSet) value else null
internal fun placeholders(n: Int) = List(n) { "?" }.joinToString(", ")
