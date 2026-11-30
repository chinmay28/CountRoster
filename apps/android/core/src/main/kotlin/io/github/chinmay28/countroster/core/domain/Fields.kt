package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.db.Storage
import io.github.chinmay28.countroster.core.db.asInt
import io.github.chinmay28.countroster.core.db.asStr

/**
 * Port of server/internal/core/fields.go: a tracker's custom fields, and the
 * reading/writing of each entry's answers. **No field is ever mandatory** —
 * a blank answer is always valid, so a new field never invalidates entries
 * logged before it.
 */
class FieldService internal constructor(private val st: Storage, private val clock: Clock) {

    fun list(trackerId: String): List<TrackerField> = listFields(st, trackerId)

    /** Rewrites the whole field set; supplied ids keep their rows (and the answers filed against them). */
    fun replace(trackerId: String, raw: Any?): List<TrackerField> {
        val inputs = Validate.trackerFieldsInput(raw)
        val rows = st.query("SELECT is_derived FROM trackers WHERE id = ?", trackerId)
        if (rows.isEmpty()) throw NotFoundError("Tracker", trackerId)
        if (rows[0]["is_derived"].asInt() == 1) throw DerivedTrackerError(DERIVED_FIELDS_MESSAGE)

        val now = clock.nowISO()
        st.transaction { tx ->
            val kindById = tx.query("SELECT id, kind FROM tracker_fields WHERE tracker_id = ?", trackerId)
                .associate { it["id"].asStr() to it["kind"].asStr() }
            val keep = inputs.mapNotNull { i -> i.id.value?.takeIf { i.id.isSet && kindById[it].orEmpty() != "" } }.toSet()
            for (id in kindById.keys) {
                if (id !in keep) tx.exec("DELETE FROM tracker_fields WHERE id = ?", id)
            }
            inputs.forEachIndexed { i, input ->
                var fieldId = input.id.value ?: ""
                if (fieldId !in keep) {
                    fieldId = Ids.new()
                    tx.exec(
                        """INSERT INTO tracker_fields
             (id, tracker_id, name, kind, unit, sort_order,
              created_at, updated_at)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
                        fieldId, trackerId, input.name, input.kind, input.unit.nullable(), i, now, now,
                    )
                } else {
                    tx.exec(
                        """UPDATE tracker_fields
              SET name = ?, kind = ?, unit = ?, sort_order = ?, updated_at = ?
            WHERE id = ?""",
                        input.name, input.kind, input.unit.nullable(), i, now, fieldId,
                    )
                    if (kindById[fieldId] != input.kind) {
                        tx.exec("DELETE FROM entry_field_values WHERE field_id = ?", fieldId)
                    }
                }
                replaceFieldOptions(tx, fieldId, input.options)
            }
        }
        return list(trackerId)
    }

    private fun replaceFieldOptions(tx: Storage, fieldId: String, inputs: List<Validate.FieldOptionInput>) {
        val known = tx.query("SELECT id FROM tracker_field_options WHERE field_id = ?", fieldId)
            .map { it["id"].asStr() }.toSet()
        val keep = inputs.mapNotNull { o -> o.id.value?.takeIf { o.id.isSet && it in known } }.toSet()
        for (id in known) {
            if (id !in keep) tx.exec("DELETE FROM tracker_field_options WHERE id = ?", id)
        }
        inputs.forEachIndexed { i, input ->
            if ((input.id.value ?: "") in keep) {
                tx.exec(
                    """UPDATE tracker_field_options SET label = ?, color = ?, sort_order = ?
          WHERE id = ?""",
                    input.label, input.color.nullable(), i, input.id.value,
                )
            } else {
                tx.exec(
                    """INSERT INTO tracker_field_options (id, field_id, label, color, sort_order)
       VALUES (?, ?, ?, ?, ?)""",
                    Ids.new(), fieldId, input.label, input.color.nullable(), i,
                )
            }
        }
    }

    internal companion object {
        const val DERIVED_FIELDS_MESSAGE = "Cannot define fields on a derived tracker; it has no entries of its own."

        fun listFields(st: Storage, trackerId: String): List<TrackerField> {
            val fields = st.query(
                """SELECT * FROM tracker_fields WHERE tracker_id = ?
      ORDER BY sort_order ASC, created_at ASC""",
                trackerId,
            ).map(::trackerFieldFromRow)
            if (fields.isEmpty()) return fields
            val options = st.query(
                """SELECT o.* FROM tracker_field_options o
       JOIN tracker_fields f ON f.id = o.field_id
      WHERE f.tracker_id = ?
      ORDER BY o.sort_order ASC, o.id ASC""",
                trackerId,
            ).map(::trackerFieldOptionFromRow).groupBy { it.fieldId }
            return fields.map { it.copy(options = options[it.id].orEmpty()) }
        }

        private class FieldDef(val id: String, val name: String, val kind: String, val optionIds: MutableSet<String>)

        class Resolved(val fieldId: String, val set: Boolean, val option: String?, val number: Double?, val text: String?)

        private fun loadFieldDefs(st: Storage, trackerId: String): Map<String, FieldDef> {
            val defs = st.query(
                """SELECT id, name, kind FROM tracker_fields WHERE tracker_id = ?
      ORDER BY sort_order ASC, created_at ASC""",
                trackerId,
            ).associate {
                it["id"].asStr() to FieldDef(it["id"].asStr(), it["name"].asStr(), it["kind"].asStr(), HashSet())
            }
            if (defs.isEmpty()) return defs
            for (r in st.query(
                """SELECT o.id AS id, o.field_id AS field_id FROM tracker_field_options o
       JOIN tracker_fields f ON f.id = o.field_id
      WHERE f.tracker_id = ?""",
                trackerId,
            )) {
                defs[r["field_id"].asStr()]?.optionIds?.add(r["id"].asStr())
            }
            return defs
        }

        /** Interprets raw answers against the field definitions (resolveEntryFields). */
        fun resolveEntryFields(st: Storage, trackerId: String, inputs: List<Validate.EntryFieldInput>): List<Resolved> {
            val defs = loadFieldDefs(st, trackerId)
            val c = VCtx()
            val resolved = mutableListOf<Resolved>()
            for (input in inputs) {
                val def = defs[input.fieldId]
                if (def == null) {
                    c.add("invalid_type", "Unknown field for this tracker", "fields", input.fieldId)
                    continue
                }
                val raw = input.raw
                var out = Resolved(def.id, false, null, null, null)
                when {
                    raw == null -> {}
                    def.kind == "choice" -> {
                        val s = raw as? String
                        if (s == null) {
                            c.add("invalid_type", "Expected an option id", "fields", input.fieldId)
                            continue
                        }
                        if (s != "") {
                            if (s !in def.optionIds) {
                                c.add("invalid_enum_value", "Unknown option for field \"${def.name}\"", "fields", input.fieldId)
                                continue
                            }
                            out = Resolved(def.id, true, s, null, null)
                        }
                    }
                    def.kind == "flag" -> {
                        val n = flagValue(raw)
                        if (n == null) {
                            c.add("invalid_type", "Expected true, false, 0, or 1", "fields", input.fieldId)
                            continue
                        }
                        out = Resolved(def.id, true, null, n, null)
                    }
                    def.kind == "number" -> {
                        val n = numVal(raw)
                        if (n == null) {
                            c.add("invalid_type", "Expected number", "fields", input.fieldId)
                            continue
                        }
                        out = Resolved(def.id, true, null, n, null)
                    }
                    def.kind == "text" -> {
                        val s0 = raw as? String
                        if (s0 == null) {
                            c.add("invalid_type", "Expected string", "fields", input.fieldId)
                            continue
                        }
                        val s = s0.trim()
                        if (s != "") {
                            if (s.length > Validate.MAX_FIELD_TEXT_VALUE_LEN) {
                                c.add(
                                    "too_big",
                                    "String must contain at most ${Validate.MAX_FIELD_TEXT_VALUE_LEN} character(s)",
                                    "fields", input.fieldId,
                                )
                                continue
                            }
                            out = Resolved(def.id, true, null, null, s)
                        }
                    }
                }
                resolved += out
            }
            c.check()
            return resolved
        }

        private fun flagValue(raw: Any?): Double? {
            if (raw is Boolean) return if (raw) 1.0 else 0.0
            val n = numVal(raw) ?: return null
            return if (n != 0.0 && n != 1.0) null else n
        }

        fun writeEntryFields(tx: Storage, entryId: String, resolved: List<Resolved>) {
            for (r in resolved) {
                tx.exec("DELETE FROM entry_field_values WHERE entry_id = ? AND field_id = ?", entryId, r.fieldId)
                if (!r.set) continue
                tx.exec(
                    """INSERT INTO entry_field_values
         (id, entry_id, field_id, option_id, number_value, text_value)
       VALUES (?, ?, ?, ?, ?, ?)""",
                    Ids.new(), entryId, r.fieldId, r.option, r.number, r.text,
                )
            }
        }

        fun attachEntryFields(st: Storage, entries: List<Entry>): List<Entry> {
            if (entries.isEmpty()) return entries
            val ids = entries.map { it.id }.distinct()
            val byEntry = HashMap<String, MutableList<EntryFieldValue>>()
            // Chunked to stay under SQLite's bound-parameter limit (999 before 3.32).
            for (chunk in ids.chunked(500)) {
                for (r in st.query(
                    """SELECT v.* FROM entry_field_values v
       JOIN tracker_fields f ON f.id = v.field_id
      WHERE v.entry_id IN (${placeholders(chunk.size)})
      ORDER BY f.sort_order ASC, f.created_at ASC""",
                    *chunk.toTypedArray(),
                )) {
                    val v = entryFieldValueFromRow(r)
                    byEntry.getOrPut(v.entryId) { mutableListOf() } += v
                }
            }
            return entries.map { e -> byEntry[e.id]?.let { e.copy(fields = it) } ?: e }
        }
    }
}
