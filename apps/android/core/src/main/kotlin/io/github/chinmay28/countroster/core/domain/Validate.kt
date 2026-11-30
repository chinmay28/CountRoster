package io.github.chinmay28.countroster.core.domain

/*
 * Port of server/internal/core/validate.go (itself a port of the Zod
 * schemas). Inputs are JSON-shaped values — Map<String, Any?>, List<Any?>,
 * Number, String, Boolean, null — so the phone app's screens send the very
 * bodies the web client sends the server, and get the same answers: the same
 * defaults, limits, messages and issue paths. Unknown keys are ignored.
 */

/** A tri-state patch field: absent, explicit null, or a value. */
data class Opt<out T>(val present: Boolean = false, val isNull: Boolean = false, val value: T? = null) {
    val isSet: Boolean get() = present && !isNull

    companion object {
        fun <T> of(v: T) = Opt(present = true, value = v)
        fun <T> nul() = Opt<T>(present = true, isNull = true)
    }
}

internal val hexColorRe = Regex("^#[0-9a-fA-F]{6}$")
internal val datetimeRe = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?(Z|[+-]\d{2}:\d{2})$""")
private val sectionKeyRe = Regex("^[a-z][a-z0-9_-]{0,39}$")
private val subdivisionRe = Regex("""^(\d+(?:\.\d+)?)\s*([^\d\s].*)$""")
private const val MAX_SECONDARY_UNIT_PARTS = 3

/** A comma-separated list of unique, well-formed section keys ("" = default order). */
fun validSectionOrder(s: String): Boolean {
    if (s.isEmpty()) return true
    val keys = s.split(",")
    if (keys.size > 20) return false
    val seen = HashSet<String>()
    for (k in keys) {
        if (!sectionKeyRe.matches(k) || !seen.add(k)) return false
    }
    return true
}

/** "lb", or parts joined with "+" each later one prefixed by its count ("lb+16oz"). */
fun validSecondaryUnit(s: String): Boolean {
    if (s.isEmpty()) return true
    val parts = s.split("+")
    if (parts.size > MAX_SECONDARY_UNIT_PARTS) return false
    parts.forEachIndexed { i, part ->
        val text = part.trim()
        if (text.isEmpty()) return false
        if (i == 0) return@forEachIndexed
        val m = subdivisionRe.matchEntire(text) ?: return false
        val per = m.groupValues[1].toDoubleOrNull() ?: return false
        if (per.isInfinite() || per.isNaN() || per <= 0) return false
    }
    return true
}

val TRACKER_KINDS = setOf("count", "number", "duration", "boolean", "choice")
val RESET_PERIODS = setOf("never", "daily", "weekly", "monthly", "yearly")
val FIELD_KINDS = setOf("choice", "flag", "number", "text")

internal class VCtx {
    val issues = mutableListOf<Issue>()

    fun add(code: String, msg: String, vararg path: Any) {
        issues += Issue(code, path.toList(), msg)
    }

    fun check() {
        if (issues.isNotEmpty()) throw ValidationError(issues.toList())
    }

    fun str(
        m: Map<String, Any?>, key: String, required: Boolean, nullable: Boolean,
        minLen: Int, maxLen: Int, trim: Boolean,
    ): Opt<String> {
        if (!m.containsKey(key)) {
            if (required) add("invalid_type", "Required", key)
            return Opt()
        }
        val v = m[key]
        if (v == null) {
            if (!nullable) {
                add("invalid_type", "Expected string, received null", key)
                return Opt()
            }
            return Opt.nul()
        }
        var s = v as? String ?: run {
            add("invalid_type", "Expected string", key)
            return Opt()
        }
        if (trim) s = s.trim()
        val l = s.length // UTF-16 code units, like JavaScript's String.length
        if (l < minLen) {
            add("too_small", "String must contain at least $minLen character(s)", key)
        } else if (maxLen >= 0 && l > maxLen) {
            add("too_big", "String must contain at most $maxLen character(s)", key)
        }
        return Opt.of(s)
    }

    fun num(
        m: Map<String, Any?>, key: String, nullable: Boolean, integer: Boolean,
        bounded: Boolean, min: Double, max: Double,
    ): Opt<Double> {
        if (!m.containsKey(key)) return Opt()
        val v = m[key]
        if (v == null) {
            if (!nullable) {
                add("invalid_type", "Expected number, received null", key)
                return Opt()
            }
            return Opt.nul()
        }
        val f = numVal(v) ?: run {
            add("invalid_type", "Expected number", key)
            return Opt()
        }
        if (integer && f != Math.floor(f)) add("invalid_type", "Expected integer, received float", key)
        if (bounded) {
            if (f < min) {
                add("too_small", "Number must be greater than or equal to ${ftoa(min)}", key)
            } else if (f > max) {
                add("too_big", "Number must be less than or equal to ${ftoa(max)}", key)
            }
        }
        return Opt.of(f)
    }

    fun zeroOne(m: Map<String, Any?>, key: String): Opt<Int> {
        if (!m.containsKey(key)) return Opt()
        val f = numVal(m[key])
        if (f == null || (f != 0.0 && f != 1.0)) {
            add("invalid_union", "Expected 0 or 1", key)
            return Opt()
        }
        return Opt.of(f.toInt())
    }

    fun enum(m: Map<String, Any?>, key: String, allowed: Set<String>): Opt<String> {
        if (!m.containsKey(key)) return Opt()
        val s = m[key] as? String
        if (s == null || s !in allowed) {
            add("invalid_enum_value", "Invalid enum value for $key", key)
            return Opt()
        }
        return Opt.of(s)
    }

    fun datetime(m: Map<String, Any?>, key: String): Opt<String> {
        if (!m.containsKey(key)) return Opt()
        val s = m[key] as? String
        if (s == null || !datetimeRe.matches(s)) {
            add("invalid_string", "Invalid datetime", key)
            return Opt()
        }
        return Opt.of(s)
    }

    fun absorb(inner: VCtx, vararg prefix: Any) {
        for (iss in inner.issues) add(iss.code, iss.message, *prefix, *iss.path.toTypedArray())
    }
}

/** A finite number, or null. Booleans are not numbers (as in Go and Zod). */
internal fun numVal(v: Any?): Double? {
    val f = when (v) {
        is Double -> v
        is Float -> v.toDouble()
        is Long -> v.toDouble()
        is Int -> v.toDouble()
        is Short -> v.toDouble()
        is Number -> v.toDouble()
        else -> return null
    }
    return if (f.isInfinite() || f.isNaN()) null else f
}

private fun ftoa(f: Double): String = if (f == Math.floor(f) && !f.isInfinite()) f.toLong().toString() else f.toString()

@Suppress("UNCHECKED_CAST")
internal fun asObject(v: Any?): Map<String, Any?>? = v as? Map<String, Any?>

private fun expectedObject(): Nothing =
    throw ValidationError(listOf(Issue("invalid_type", emptyList(), "Expected object")))

private fun expectedArray(): Nothing =
    throw ValidationError(listOf(Issue("invalid_type", emptyList(), "Expected array")))

private fun Opt<Double>.asIntOpt(): Opt<Int> = Opt(present, isNull, value?.toInt())

private fun <T> Opt<T>.orDefault(def: T): Opt<T> = if (!present || isNull) Opt.of(def) else this

// --- Trackers ---------------------------------------------------------------

data class TrackerLinkInput(val sourceId: String, val coefficient: Double)

data class TrackerPatch(
    val name: Opt<String> = Opt(),
    val description: Opt<String> = Opt(),
    val color: Opt<String> = Opt(),
    val icon: Opt<String> = Opt(),
    val kind: Opt<String> = Opt(),
    val unit: Opt<String> = Opt(),
    val secondaryUnit: Opt<String> = Opt(),
    val secondaryFactor: Opt<Double> = Opt(),
    val target: Opt<Double> = Opt(),
    val resetPeriod: Opt<String> = Opt(),
    val weekStart: Opt<Int> = Opt(),
    val dayStartMinute: Opt<Int> = Opt(),
    val monthStartDay: Opt<Int> = Opt(),
    val yearStartMonth: Opt<Int> = Opt(),
    val defaultValue: Opt<Double> = Opt(),
    val sortOrder: Opt<Int> = Opt(),
    val isHidden: Opt<Int> = Opt(),
    val isSnapshot: Opt<Int> = Opt(),
    val sectionOrder: Opt<String> = Opt(),
    val links: List<TrackerLinkInput> = emptyList(),
    val hasLinks: Boolean = false,
)

private fun parseTrackerFields(c: VCtx, m: Map<String, Any?>, nameRequired: Boolean): TrackerPatch {
    var p = TrackerPatch(
        name = c.str(m, "name", nameRequired, false, 1, 120, true),
        description = c.str(m, "description", false, true, 0, 2000, false),
        icon = c.str(m, "icon", false, true, 0, 60, false),
        unit = c.str(m, "unit", false, true, 0, 30, false),
        secondaryFactor = c.num(m, "secondary_factor", true, false, false, 0.0, 0.0),
        kind = c.enum(m, "kind", TRACKER_KINDS),
        target = c.num(m, "target", true, false, false, 0.0, 0.0),
        resetPeriod = c.enum(m, "reset_period", RESET_PERIODS),
        dayStartMinute = c.num(m, "day_start_minute", false, true, true, 0.0, 1439.0).asIntOpt(),
        monthStartDay = c.num(m, "month_start_day", false, true, true, 1.0, 28.0).asIntOpt(),
        yearStartMonth = c.num(m, "year_start_month", false, true, true, 1.0, 12.0).asIntOpt(),
        defaultValue = c.num(m, "default_value", false, false, false, 0.0, 0.0),
        sortOrder = c.num(m, "sort_order", false, true, false, 0.0, 0.0).asIntOpt(),
        isHidden = c.zeroOne(m, "is_hidden"),
        isSnapshot = c.zeroOne(m, "is_snapshot"),
    )

    if (m.containsKey("color")) {
        val s = m["color"] as? String
        if (s == null || !hexColorRe.matches(s)) {
            c.add("invalid_string", "expected a 6-digit hex color like #4ECDC4", "color")
        } else {
            p = p.copy(color = Opt.of(s))
        }
    }

    val su = c.str(m, "secondary_unit", false, true, 0, 40, false)
    if (su.present) {
        p = p.copy(secondaryUnit = su)
        if (!su.isNull && !validSecondaryUnit(su.value!!)) {
            c.add(
                "invalid_string",
                "expected a unit like \"lb\", or one with its subdivision like \"lb+16oz\"",
                "secondary_unit",
            )
            p = p.copy(secondaryUnit = Opt())
        }
    }

    val so = c.str(m, "section_order", false, true, 0, 400, false)
    if (so.present) {
        p = p.copy(sectionOrder = so)
        if (!so.isNull && !validSectionOrder(so.value!!)) {
            c.add(
                "invalid_string",
                "expected a comma-separated list of unique section keys like \"summary,trends,entries\"",
                "section_order",
            )
            p = p.copy(sectionOrder = Opt())
        }
    }

    if (m.containsKey("week_start")) {
        val f = numVal(m["week_start"])
        if (f == null || (f != 0.0 && f != 1.0)) {
            c.add("invalid_union", "Expected 0 or 1", "week_start")
        } else {
            p = p.copy(weekStart = Opt.of(f.toInt()))
        }
    }

    if (m.containsKey("links") && m["links"] != null) {
        val arr = m["links"] as? List<*>
        if (arr == null) {
            c.add("invalid_type", "Expected array", "links")
        } else if (arr.size > 50) {
            c.add("too_big", "Array must contain at most 50 element(s)", "links")
        } else {
            val links = mutableListOf<TrackerLinkInput>()
            arr.forEachIndexed { i, item ->
                val lm = asObject(item)
                if (lm == null) {
                    c.add("invalid_type", "Expected object", "links", i)
                    return@forEachIndexed
                }
                val lc = VCtx()
                val sourceId = lc.str(lm, "source_id", true, false, 1, -1, false)
                val coefficient = lc.num(lm, "coefficient", false, false, false, 0.0, 0.0)
                c.absorb(lc, "links", i)
                links += TrackerLinkInput(sourceId.value ?: "", if (coefficient.isSet) coefficient.value!! else 1.0)
            }
            p = p.copy(links = links, hasLinks = true)
        }
    }
    return p
}

object Validate {
    /** A create body, with the schema defaults applied. */
    fun trackerInput(v: Any?): TrackerPatch {
        val m = asObject(v) ?: expectedObject()
        val c = VCtx()
        val p = parseTrackerFields(c, m, true)
        c.check()
        return p.copy(
            color = p.color.orDefault("#888888"),
            kind = p.kind.orDefault("number"),
            resetPeriod = p.resetPeriod.orDefault("never"),
            weekStart = p.weekStart.orDefault(1),
            dayStartMinute = p.dayStartMinute.orDefault(0),
            monthStartDay = p.monthStartDay.orDefault(1),
            yearStartMonth = p.yearStartMonth.orDefault(1),
            defaultValue = p.defaultValue.orDefault(1.0),
            sortOrder = p.sortOrder.orDefault(0),
            isHidden = p.isHidden.orDefault(0),
            isSnapshot = p.isSnapshot.orDefault(0),
        )
    }

    /** An update body: everything optional, no defaults. */
    fun trackerPatch(v: Any?): TrackerPatch {
        val m = asObject(v) ?: expectedObject()
        val c = VCtx()
        val p = parseTrackerFields(c, m, false)
        c.check()
        return p
    }

    fun linksInput(v: Any?): List<TrackerLinkInput> {
        val c = VCtx()
        val p = parseTrackerFields(c, mapOf("links" to v), false)
        c.check()
        return p.links
    }

    // --- Tracker fields ------------------------------------------------------

    const val MAX_FIELDS_PER_TRACKER = 20
    const val MAX_OPTIONS_PER_FIELD = 50
    const val MAX_FIELD_TEXT_VALUE_LEN = 500

    data class FieldOptionInput(val id: Opt<String>, val label: String, val color: Opt<String>)
    data class FieldInput(
        val id: Opt<String>,
        val name: String,
        val kind: String,
        val unit: Opt<String>,
        val options: List<FieldOptionInput>,
    )

    /** The `fields` list of a replace-the-whole-set write. */
    fun trackerFieldsInput(v: Any?): List<FieldInput> {
        val arr = (v ?: emptyList<Any?>()) as? List<*> ?: expectedArray()
        val c = VCtx()
        if (arr.size > MAX_FIELDS_PER_TRACKER) {
            c.add("too_big", "Array must contain at most $MAX_FIELDS_PER_TRACKER element(s)")
        }
        val out = mutableListOf<FieldInput>()
        arr.forEachIndexed { i, raw ->
            val m = asObject(raw)
            if (m == null) {
                c.add("invalid_type", "Expected object", i)
                return@forEachIndexed
            }
            val fc = VCtx()
            val id = fc.str(m, "id", false, false, 1, -1, false)
            val name = fc.str(m, "name", true, false, 1, 60, true).value ?: ""
            val kind = fc.enum(m, "kind", FIELD_KINDS).value ?: ""
            val unit = fc.str(m, "unit", false, true, 0, 30, false)
            if (!m.containsKey("kind")) fc.add("invalid_type", "Required", "kind")

            val options = mutableListOf<FieldOptionInput>()
            if (m.containsKey("options") && m["options"] != null) {
                val opts = m["options"] as? List<*>
                if (opts == null) {
                    fc.add("invalid_type", "Expected array", "options")
                } else if (opts.size > MAX_OPTIONS_PER_FIELD) {
                    fc.add("too_big", "Array must contain at most $MAX_OPTIONS_PER_FIELD element(s)", "options")
                } else {
                    opts.forEachIndexed { j, rawOpt ->
                        val om = asObject(rawOpt)
                        if (om == null) {
                            fc.add("invalid_type", "Expected object", "options", j)
                            return@forEachIndexed
                        }
                        val oc = VCtx()
                        val oid = oc.str(om, "id", false, false, 1, -1, false)
                        val label = oc.str(om, "label", true, false, 1, 60, true).value ?: ""
                        var color = Opt<String>()
                        if (om.containsKey("color")) {
                            val cv = om["color"]
                            if (cv == null) {
                                color = Opt.nul()
                            } else if (cv is String && hexColorRe.matches(cv)) {
                                color = Opt.of(cv)
                            } else {
                                oc.add("invalid_string", "expected a 6-digit hex color like #4ECDC4", "color")
                            }
                        }
                        fc.absorb(oc, "options", j)
                        options += FieldOptionInput(oid, label, color)
                    }
                }
            }
            if (kind == "choice" && options.isEmpty()) {
                fc.add("too_small", "A choice field needs at least one option", "options")
            }
            if (kind != "" && kind != "choice" && options.isNotEmpty()) {
                fc.add("invalid_type", "Only a choice field can carry options", "options")
            }
            c.absorb(fc, i)
            out += FieldInput(id, name, kind, unit, options)
        }
        c.check()
        return out
    }

    // --- Entries ---------------------------------------------------------------

    data class EntryFieldInput(val fieldId: String, val raw: Any?)
    data class EntryLogInput(
        val value: Opt<Double>,
        val occurredAt: Opt<String>,
        val fields: List<EntryFieldInput>,
        val hasFields: Boolean,
    )
    data class EntryLogItem(val trackerId: String, val input: EntryLogInput)

    private fun parseEntryFields(c: VCtx, m: Map<String, Any?>): Pair<List<EntryFieldInput>, Boolean> {
        if (!m.containsKey("fields") || m["fields"] == null) return emptyList<EntryFieldInput>() to false
        val fm = asObject(m["fields"]) ?: run {
            c.add("invalid_type", "Expected object", "fields")
            return emptyList<EntryFieldInput>() to false
        }
        val out = mutableListOf<EntryFieldInput>()
        for (k in fm.keys.sorted()) {
            val raw = fm[k]
            val ok = raw == null || raw is String || raw is Boolean || numVal(raw) != null
            if (!ok) {
                c.add("invalid_type", "Expected an option id, number, boolean, string, or null", "fields", k)
                continue
            }
            out += EntryFieldInput(k, raw)
        }
        return out to true
    }

    fun entryLogInput(v: Any?): EntryLogInput {
        val m = asObject(v ?: emptyMap<String, Any?>()) ?: expectedObject()
        val c = VCtx()
        val value = c.num(m, "value", false, false, false, 0.0, 0.0)
        val occurredAt = c.datetime(m, "occurred_at")
        val (fields, hasFields) = parseEntryFields(c, m)
        c.check()
        return EntryLogInput(value, occurredAt, fields, hasFields)
    }

    fun entryPatch(v: Any?): EntryLogInput = entryLogInput(v)

    fun entryLogMany(v: Any?): List<EntryLogItem> {
        val arr = v as? List<*> ?: expectedArray()
        val c = VCtx()
        if (arr.isEmpty()) c.add("too_small", "Array must contain at least 1 element(s)")
        if (arr.size > 500) c.add("too_big", "Array must contain at most 500 element(s)")
        val items = mutableListOf<EntryLogItem>()
        arr.forEachIndexed { i, raw ->
            val m = asObject(raw)
            if (m == null) {
                c.add("invalid_type", "Expected object", i)
                return@forEachIndexed
            }
            val ic = VCtx()
            val trackerId = ic.str(m, "tracker_id", true, false, 1, -1, false)
            val value = ic.num(m, "value", false, false, false, 0.0, 0.0)
            val occurredAt = ic.datetime(m, "occurred_at")
            val (fields, hasFields) = parseEntryFields(ic, m)
            c.absorb(ic, i)
            items += EntryLogItem(trackerId.value ?: "", EntryLogInput(value, occurredAt, fields, hasFields))
        }
        c.check()
        return items
    }

    // --- Notes ---------------------------------------------------------------

    data class NoteInput(val trackerId: String, val entryId: Opt<String>, val body: String, val occurredAt: Opt<String>)
    data class NotePatch(val body: Opt<String>, val occurredAt: Opt<String>)

    fun noteInput(v: Any?): NoteInput {
        val m = asObject(v) ?: expectedObject()
        val c = VCtx()
        val trackerId = c.str(m, "tracker_id", true, false, 1, -1, false)
        val entryId = c.str(m, "entry_id", false, true, 0, -1, false)
        val body = c.str(m, "body", true, false, 0, 100_000, false)
        val occurredAt = c.datetime(m, "occurred_at")
        c.check()
        return NoteInput(trackerId.value!!, entryId, body.value!!, occurredAt)
    }

    fun notePatch(v: Any?): NotePatch {
        val m = asObject(v) ?: expectedObject()
        val c = VCtx()
        val p = NotePatch(c.str(m, "body", false, false, 0, 100_000, false), c.datetime(m, "occurred_at"))
        c.check()
        return p
    }

    // --- Groups ----------------------------------------------------------------

    data class GroupPatch(val name: Opt<String>, val color: Opt<String>, val sortOrder: Opt<Int>)

    private fun parseGroupFields(c: VCtx, m: Map<String, Any?>, nameRequired: Boolean): GroupPatch {
        val name = c.str(m, "name", nameRequired, false, 1, 120, true)
        val sortOrder = c.num(m, "sort_order", false, true, false, 0.0, 0.0).asIntOpt()
        var color = Opt<String>()
        if (m.containsKey("color")) {
            val v = m["color"]
            if (v == null) {
                color = Opt.nul()
            } else if (v is String && hexColorRe.matches(v)) {
                color = Opt.of(v)
            } else {
                c.add("invalid_string", "expected a 6-digit hex color like #4ECDC4", "color")
            }
        }
        return GroupPatch(name, color, sortOrder)
    }

    fun groupInput(v: Any?): GroupPatch {
        val m = asObject(v) ?: expectedObject()
        val c = VCtx()
        val p = parseGroupFields(c, m, true)
        c.check()
        return p.copy(sortOrder = p.sortOrder.orDefault(0))
    }

    fun groupPatch(v: Any?): GroupPatch {
        val m = asObject(v) ?: expectedObject()
        val c = VCtx()
        val p = parseGroupFields(c, m, false)
        c.check()
        return p
    }
}
