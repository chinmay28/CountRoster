package io.github.chinmay28.countroster.core.ui

import io.github.chinmay28.countroster.core.backup.JsJson
import io.github.chinmay28.countroster.core.domain.Entry
import io.github.chinmay28.countroster.core.domain.EntryFieldValue
import io.github.chinmay28.countroster.core.domain.Tracker
import io.github.chinmay28.countroster.core.domain.TrackerField

/** Port of apps/web/src/lib/color.ts. */
object Colors {
    private val hex = Regex("^#?([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$")

    /** [r, g, b] 0–255, or null. */
    fun parseHex(s: String): IntArray? {
        val m = hex.matchEntire(s.trim()) ?: return null
        var h = m.groupValues[1]
        if (h.length == 3) h = h.map { "$it$it" }.joinToString("")
        val n = h.toInt(16)
        return intArrayOf((n shr 16) and 0xff, (n shr 8) and 0xff, n and 0xff)
    }

    private fun luminance(rgb: IntArray): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(rgb[0]) + 0.7152 * channel(rgb[1]) + 0.0722 * channel(rgb[2])
    }

    /** Near-black or white ink for text on [bg]. */
    fun readableInk(bg: String): String {
        val rgb = parseHex(bg) ?: return "#ffffff"
        return if (luminance(rgb) > 0.55) "#0b0f12" else "#ffffff"
    }
}

/** Port of apps/web/src/lib/fields.ts — how custom-field answers read. */
object FieldAnswers {
    private val OPTION_PALETTE = listOf(
        "#4ECDC4", "#F4A261", "#8E7DBE", "#6BAED6", "#E76F51", "#61A664", "#D4A5C4", "#B08968",
    )

    fun sliceColor(color: String?, index: Int): String = color ?: OPTION_PALETTE[index % OPTION_PALETTE.size]

    fun answerFor(entry: Entry, fieldId: String): EntryFieldValue? = entry.fields.firstOrNull { it.fieldId == fieldId }

    /** An entry's answers as the log/patch body takes them; unanswered fields map to null. */
    fun answersFromEntry(entry: Entry, fields: List<TrackerField>): Map<String, Any?> =
        fields.associate { f ->
            val v = answerFor(entry, f.id)
            f.id to when {
                v == null -> null
                f.kind == "choice" -> v.optionId
                f.kind == "text" -> v.textValue
                else -> v.numberValue
            }
        }

    fun emptyAnswers(fields: List<TrackerField>): Map<String, Any?> = fields.associate { it.id to null }

    fun hasAnyAnswer(answers: Map<String, Any?>) = answers.values.any { it != null && it != "" }

    data class Chip(val key: String, val label: String, val color: String?)

    fun formatAnswer(field: TrackerField, value: EntryFieldValue): Chip = when (field.kind) {
        "choice" -> {
            val index = field.options.indexOfFirst { it.id == value.optionId }
            val option = field.options.getOrNull(index)
            Chip(value.id, option?.label ?: "Unknown", option?.let { sliceColor(it.color, index) })
        }
        "flag" -> Chip(value.id, "${if ((value.numberValue ?: 0.0) != 0.0) "✓" else "✗"} ${field.name}", null)
        "number" -> Chip(
            value.id,
            "${field.name} ${value.numberValue?.let { JsJson.numberString(it) } ?: ""}${field.unit?.let { " $it" } ?: ""}",
            null,
        )
        else -> Chip(value.id, value.textValue ?: "", null)
    }

    fun entryChips(entry: Entry, fields: List<TrackerField>): List<Chip> {
        val byId = fields.associateBy { it.id }
        return entry.fields.mapNotNull { v -> byId[v.fieldId]?.let { formatAnswer(it, v) } }
    }

    fun chartableFields(fields: List<TrackerField>) = fields.filter { it.kind != "number" }
}

/** Port of apps/web/src/lib/quick.ts — which control the quick-log screen is built around. */
object Quick {
    enum class Mode { TAP, KEYPAD, READONLY }

    fun mode(t: Tracker): Mode = when {
        t.isDerived == 1 -> Mode.READONLY
        t.isSnapshot == 1 -> Mode.KEYPAD
        t.kind == "count" || t.kind == "boolean" -> Mode.TAP
        else -> Mode.KEYPAD
    }

    private fun decimalPlaces(v: Double) = JsJson.numberString(v).substringAfter('.', "").length

    /** next − previous, rounded to the precision the two readings carry. */
    fun readingDelta(next: Double, previous: Double): Double {
        val places = minOf(maxOf(decimalPlaces(next), decimalPlaces(previous)), 10)
        val factor = Math.pow(10.0, places.toDouble())
        return Format.jsRound((next - previous) * factor) / factor
    }
}

/**
 * Hidden-tracker mode — apps/web/src/app/HiddenMode.tsx. Unlocking takes as
 * many brand taps as the year's digits sum to (2026 → 10) within 10 seconds;
 * while unlocked, 3 taps within 3 seconds lock it. Session-only: a fresh
 * process always starts locked.
 */
class HiddenMode {
    var enabled = false
        private set
    private var taps = listOf<Long>()

    /** Registers one tap; true when it flipped the mode. */
    fun registerTap(nowMs: Long, year: Int): Boolean {
        val windowMs = if (enabled) LOCK_WINDOW_MS else UNLOCK_WINDOW_MS
        val needed = if (enabled) LOCK_TAP_COUNT else unlockTapCount(year)
        taps = taps.filter { nowMs - it < windowMs } + nowMs
        if (taps.size >= needed) {
            taps = emptyList()
            enabled = !enabled
            return true
        }
        return false
    }

    companion object {
        const val UNLOCK_WINDOW_MS = 10_000L
        const val LOCK_TAP_COUNT = 3
        const val LOCK_WINDOW_MS = 3_000L

        fun unlockTapCount(year: Int): Int = year.toString().sumOf { it - '0' }
    }
}
