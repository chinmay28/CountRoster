package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.db.Storage

/**
 * Port of server/internal/core/notes.go. Notes carry an append-only edit
 * log: a body edit first records the *previous* body in note_edits, in the
 * same transaction; an edit that changes nothing writes nothing.
 */
class NoteService internal constructor(private val st: Storage, private val clock: Clock) {

    fun create(raw: Any?): Note {
        val input = Validate.noteInput(raw)
        val now = clock.nowISO()
        val id = Ids.new()
        val occurredAt = if (input.occurredAt.isSet) input.occurredAt.value!! else now
        st.exec(
            """INSERT INTO notes (id, tracker_id, entry_id, body, occurred_at, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)""",
            id, input.trackerId, input.entryId.nullable(), input.body, occurredAt, now, now,
        )
        return get(id) ?: error("note insert succeeded but row not found: $id")
    }

    fun update(id: String, raw: Any?): Note {
        val patch = Validate.notePatch(raw)
        return st.transaction { tx ->
            val existing = tx.query("SELECT * FROM notes WHERE id = ?", id).firstOrNull()?.let(::noteFromRow)
                ?: throw NotFoundError("Note", id)
            val bodyChanged = patch.body.isSet && patch.body.value != existing.body
            val dateChanged = patch.occurredAt.isSet && patch.occurredAt.value != existing.occurredAt
            if (!bodyChanged && !dateChanged) return@transaction existing

            val now = clock.nowISO()
            if (bodyChanged) {
                tx.exec(
                    """INSERT INTO note_edits (id, note_id, prev_body, edited_at)
           VALUES (?, ?, ?, ?)""",
                    Ids.new(), id, existing.body, now,
                )
            }
            val sets = mutableListOf<String>()
            val params = mutableListOf<Any?>()
            if (bodyChanged) { sets += "body = ?"; params += patch.body.value }
            if (dateChanged) { sets += "occurred_at = ?"; params += patch.occurredAt.value }
            sets += "updated_at = ?"
            params += now
            params += id
            tx.exec("UPDATE notes SET " + sets.joinToString(", ") + " WHERE id = ?", *params.toTypedArray())
            noteFromRow(tx.query("SELECT * FROM notes WHERE id = ?", id)[0])
        }
    }

    fun delete(id: String) = st.exec("DELETE FROM notes WHERE id = ?", id)

    fun get(id: String): Note? = st.query("SELECT * FROM notes WHERE id = ?", id).firstOrNull()?.let(::noteFromRow)

    fun history(noteId: String): List<NoteEdit> = st.query(
        """SELECT * FROM note_edits WHERE note_id = ?
       ORDER BY edited_at ASC, id ASC""",
        noteId,
    ).map(::noteEditFromRow)

    fun forTracker(trackerId: String, range: TimeRange = TimeRange()): List<Note> {
        val where = mutableListOf("tracker_id = ?")
        val params = mutableListOf<Any?>(trackerId)
        if (!range.start.isNullOrEmpty()) {
            where += "julianday(occurred_at) >= julianday(?)"
            params += range.start
        }
        if (!range.end.isNullOrEmpty()) {
            where += "julianday(occurred_at) < julianday(?)"
            params += range.end
        }
        return st.query(
            "SELECT * FROM notes WHERE " + where.joinToString(" AND ") + "\n       ORDER BY occurred_at ASC, id ASC",
            *params.toTypedArray(),
        ).map(::noteFromRow)
    }
}
