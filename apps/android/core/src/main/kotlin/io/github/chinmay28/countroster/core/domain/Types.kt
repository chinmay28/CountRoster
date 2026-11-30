package io.github.chinmay28.countroster.core.domain

/*
 * The row types of server/internal/core/types.go, field for field. Integer
 * flags stay 0|1 Ints as on the wire, so the port reads like the Go.
 */

data class Tracker(
    val id: String,
    val name: String,
    val description: String?,
    val color: String,
    val icon: String?,
    val kind: String,
    val unit: String?,
    val secondaryUnit: String?,
    val secondaryFactor: Double?,
    val target: Double?,
    val resetPeriod: String,
    val weekStart: Int,
    val dayStartMinute: Int,
    val monthStartDay: Int,
    val yearStartMonth: Int,
    val defaultValue: Double,
    val archivedAt: String?,
    val sortOrder: Int,
    val isDerived: Int,
    val isHidden: Int,
    val isSnapshot: Int,
    val sectionOrder: String?,
    val createdAt: String,
    val updatedAt: String,
)

data class TrackerLink(
    val id: String,
    val trackerId: String,
    val sourceId: String,
    val coefficient: Double,
    val sortOrder: Int,
    val createdAt: String,
)

data class TrackerField(
    val id: String,
    val trackerId: String,
    val name: String,
    val kind: String,
    val unit: String?,
    val sortOrder: Int,
    val createdAt: String,
    val updatedAt: String,
    val options: List<TrackerFieldOption>,
)

data class TrackerFieldOption(
    val id: String,
    val fieldId: String,
    val label: String,
    val color: String?,
    val sortOrder: Int,
)

/** One entry's answer to one field: choice → optionId, flag/number → numberValue, text → textValue. */
data class EntryFieldValue(
    val id: String,
    val entryId: String,
    val fieldId: String,
    val optionId: String?,
    val numberValue: Double?,
    val textValue: String?,
)

data class Entry(
    val id: String,
    val trackerId: String,
    val value: Double,
    val occurredAt: String,
    val createdAt: String,
    val updatedAt: String,
    val fields: List<EntryFieldValue> = emptyList(),
)

data class Note(
    val id: String,
    val trackerId: String,
    val entryId: String?,
    val body: String,
    val occurredAt: String,
    val createdAt: String,
    val updatedAt: String,
)

/** One row of a note's append-only edit log: what the body WAS before an edit. */
data class NoteEdit(val id: String, val noteId: String, val prevBody: String, val editedAt: String)

data class TrackerGroup(
    val id: String,
    val name: String,
    val color: String?,
    val sortOrder: Int,
    val createdAt: String,
    val updatedAt: String,
)

data class StatBucket(
    val start: String,
    val end: String,
    val label: String,
    var value: Double = 0.0,
    var count: Int = 0,
    var min: Double = 0.0,
    var max: Double = 0.0,
)

data class TargetProgress(val target: Double?, val current: Double, val ratio: Double?)

data class CompositionSlice(
    val sourceId: String,
    val name: String,
    val color: String,
    val coefficient: Double,
    val total: Double,
    val count: Int,
)

/** One bucket of a field breakdown; key is an option id, "1"/"0" for a flag, the text, or "" for unset. */
data class FieldBreakdownSlice(
    val fieldId: String,
    val key: String,
    val label: String,
    val color: String?,
    val total: Double,
    val count: Int,
)

data class Streak(val current: Int, val longest: Int)

/** Inclusive start, exclusive end, ISO 8601; null = unbounded. */
data class TimeRange(val start: String? = null, val end: String? = null)
