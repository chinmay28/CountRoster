package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.db.Storage
import io.github.chinmay28.countroster.core.db.asDouble
import io.github.chinmay28.countroster.core.db.asInt
import io.github.chinmay28.countroster.core.domain.FieldService.Companion.attachEntryFields
import io.github.chinmay28.countroster.core.domain.FieldService.Companion.resolveEntryFields
import io.github.chinmay28.countroster.core.domain.FieldService.Companion.writeEntryFields

/** Port of server/internal/core/entries.go. */
class EntryService internal constructor(private val st: Storage, private val clock: Clock) {

    fun log(trackerId: String, raw: Any? = null): Entry {
        val input = Validate.entryLogInput(raw)
        val rows = st.query("SELECT default_value, is_derived FROM trackers WHERE id = ?", trackerId)
        if (rows.isEmpty()) throw NotFoundError("Tracker", trackerId)
        if (rows[0]["is_derived"].asInt() == 1) throw DerivedTrackerError(DERIVED_LOG_MESSAGE)

        val now = clock.nowISO()
        val id = Ids.new()
        val value = if (input.value.isSet) input.value.value!! else rows[0]["default_value"].asDouble()
        val occurredAt = if (input.occurredAt.isSet) input.occurredAt.value!! else now
        // Resolved before the insert so a bad answer leaves nothing behind.
        val fields = resolveEntryFields(st, trackerId, input.fields)
        st.transaction { tx ->
            tx.exec(
                """INSERT INTO entries (id, tracker_id, value, occurred_at, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?)""",
                id, trackerId, value, occurredAt, now, now,
            )
            writeEntryFields(tx, id, fields)
        }
        return get(id) ?: error("entry insert succeeded but row not found: $id")
    }

    fun logMany(raw: Any?): List<Entry> {
        val inputs = Validate.entryLogMany(raw)
        val inserted = mutableListOf<String>()
        st.transaction { tx ->
            val defaults = HashMap<String, Double>()
            for (item in inputs) {
                if (item.trackerId in defaults) continue
                val rows = tx.query("SELECT default_value, is_derived FROM trackers WHERE id = ?", item.trackerId)
                if (rows.isEmpty()) throw NotFoundError("Tracker", item.trackerId)
                if (rows[0]["is_derived"].asInt() == 1) throw DerivedTrackerError(DERIVED_LOG_MESSAGE)
                defaults[item.trackerId] = rows[0]["default_value"].asDouble()
            }
            val now = clock.nowISO()
            for (item in inputs) {
                val id = Ids.new()
                val value = if (item.input.value.isSet) item.input.value.value!! else defaults[item.trackerId]!!
                val occurredAt = if (item.input.occurredAt.isSet) item.input.occurredAt.value!! else now
                val fields = resolveEntryFields(tx, item.trackerId, item.input.fields)
                tx.exec(
                    """INSERT INTO entries (id, tracker_id, value, occurred_at, created_at, updated_at)
           VALUES (?, ?, ?, ?, ?, ?)""",
                    id, item.trackerId, value, occurredAt, now, now,
                )
                writeEntryFields(tx, id, fields)
                inserted += id
            }
        }
        val rows = st.query(
            "SELECT * FROM entries WHERE id IN (${placeholders(inserted.size)})",
            *inserted.toTypedArray(),
        )
        val byId = attachEntryFields(st, rows.map(::entryFromRow)).associateBy { it.id }
        return inserted.map { byId[it] ?: error("entry insert succeeded but row not found: $it") }
    }

    fun update(id: String, raw: Any?): Entry {
        val patch = Validate.entryPatch(raw)
        val existing = get(id) ?: throw NotFoundError("Entry", id)
        val fields = if (patch.hasFields) resolveEntryFields(st, existing.trackerId, patch.fields) else emptyList()

        val sets = mutableListOf<String>()
        val params = mutableListOf<Any?>()
        if (patch.value.isSet) { sets += "value = ?"; params += patch.value.value }
        if (patch.occurredAt.isSet) { sets += "occurred_at = ?"; params += patch.occurredAt.value }
        if (sets.isEmpty() && fields.isEmpty()) return existing

        st.transaction { tx ->
            if (sets.isNotEmpty()) {
                sets += "updated_at = ?"
                params += clock.nowISO()
                params += id
                tx.exec("UPDATE entries SET " + sets.joinToString(", ") + " WHERE id = ?", *params.toTypedArray())
            }
            writeEntryFields(tx, id, fields)
        }
        return get(id) ?: throw NotFoundError("Entry", id)
    }

    fun delete(id: String) = st.exec("DELETE FROM entries WHERE id = ?", id)

    fun get(id: String): Entry? {
        val row = st.query("SELECT * FROM entries WHERE id = ?", id).firstOrNull() ?: return null
        return attachEntryFields(st, listOf(entryFromRow(row))).first()
    }

    /** A tracker's effective entries (a derived tracker's virtual stream), oldest first. */
    fun forTracker(trackerId: String, range: TimeRange = TimeRange()): List<Entry> {
        val source = effectiveEntrySource(st, trackerId)
        val where = mutableListOf<String>()
        val params = source.params.toMutableList()
        if (!range.start.isNullOrEmpty()) {
            where += "julianday(occurred_at) >= julianday(?)"
            params += range.start
        }
        if (!range.end.isNullOrEmpty()) {
            where += "julianday(occurred_at) < julianday(?)"
            params += range.end
        }
        val whereSql = if (where.isEmpty()) "" else " WHERE " + where.joinToString(" AND ")
        val rows = st.query(
            "SELECT * FROM ${source.sql}$whereSql\n       ORDER BY occurred_at ASC, id ASC",
            *params.toTypedArray(),
        )
        return attachEntryFields(st, rows.map(::entryFromRow))
    }

    internal companion object {
        const val DERIVED_LOG_MESSAGE =
            "Cannot log entries on a derived tracker; its value is computed from its sources."
    }
}
