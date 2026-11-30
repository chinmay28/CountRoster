package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.TestApp
import io.github.chinmay28.countroster.core.assertThrows
import io.github.chinmay28.countroster.core.db.asInt
import io.github.chinmay28.countroster.core.obj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of server/internal/core/notes_test.go. */
class NotesTest {
    @Test fun createNote() {
        val a = TestApp()
        val tr = a.create("name" to "Mood")
        val n = a.app.notes.create(obj("tracker_id" to tr.id, "body" to "Feeling alright today."))
        assertEquals("Feeling alright today.", n.body)
        assertEquals(tr.id, n.trackerId)
        assertNull(n.entryId)
    }

    @Test fun createNoteAttachedToEntry() {
        val a = TestApp()
        val tr = a.create("name" to "Mood")
        val e = a.app.entries.log(tr.id, null)
        val n = a.app.notes.create(obj("tracker_id" to tr.id, "entry_id" to e.id, "body" to "afternoon"))
        assertEquals(e.id, n.entryId)
    }

    @Test fun editRecordsHistory() {
        val a = TestApp()
        val tr = a.create("name" to "Mood")
        val created = a.app.notes.create(obj("tracker_id" to tr.id, "body" to "Felt off today."))
        a.setTime("2026-05-25T13:00:00.000-07:00")
        val edited = a.app.notes.update(created.id, obj("body" to "Felt better after a walk."))
        assertEquals("Felt better after a walk.", edited.body)
        assertNotEquals(created.updatedAt, edited.updatedAt)
        val history = a.app.notes.history(created.id)
        assertEquals(1, history.size)
        assertEquals("Felt off today.", history[0].prevBody)
    }

    @Test fun editAppendsHistoryAcrossEdits() {
        val a = TestApp()
        a.setTime("2026-05-25T10:00:00.000-07:00")
        val tr = a.create("name" to "X")
        val n = a.app.notes.create(obj("tracker_id" to tr.id, "body" to "v1"))
        a.setTime("2026-05-25T11:00:00.000-07:00")
        a.app.notes.update(n.id, obj("body" to "v2"))
        a.setTime("2026-05-25T12:00:00.000-07:00")
        a.app.notes.update(n.id, obj("body" to "v3"))
        assertEquals(listOf("v1", "v2"), a.app.notes.history(n.id).map { it.prevBody })
        assertEquals("v3", a.app.notes.get(n.id)!!.body)
    }

    @Test fun editNoopWhenUnchanged() {
        val a = TestApp()
        val tr = a.create("name" to "X")
        val n = a.app.notes.create(obj("tracker_id" to tr.id, "body" to "same"))
        a.app.notes.update(n.id, obj("body" to "same"))
        assertTrue(a.app.notes.history(n.id).isEmpty())
    }

    @Test fun editUnknownNote() {
        assertThrows<NotFoundError> { TestApp().app.notes.update("nope", obj("body" to "x")) }
    }

    @Test fun deleteNoteCascadesEditsKeepsEntry() {
        val a = TestApp()
        val tr = a.create("name" to "X")
        val e = a.app.entries.log(tr.id, null)
        val n = a.app.notes.create(obj("tracker_id" to tr.id, "entry_id" to e.id, "body" to "v1"))
        a.app.notes.update(n.id, obj("body" to "v2"))
        a.app.notes.delete(n.id)
        val rows = a.storage.query("SELECT COUNT(*) AS c FROM note_edits WHERE note_id = ?", n.id)
        assertEquals(0, rows[0]["c"].asInt())
        assertNotNull(a.app.entries.get(e.id))
    }

    @Test fun deleteEntryNullsNoteEntryId() {
        val a = TestApp()
        val tr = a.create("name" to "X")
        val e = a.app.entries.log(tr.id, null)
        val n = a.app.notes.create(obj("tracker_id" to tr.id, "entry_id" to e.id, "body" to "v1"))
        a.app.entries.delete(e.id)
        val reread = a.app.notes.get(n.id)!!
        assertNull(reread.entryId)
        assertEquals("v1", reread.body)
    }

    @Test fun updateNoteRedatesWithoutHistory() {
        val a = TestApp()
        val tr = a.create("name" to "Mood")
        val n = a.app.notes.create(obj("tracker_id" to tr.id, "body" to "Note"))
        val moved = a.app.notes.update(n.id, obj("occurred_at" to "2026-05-01T09:00:00.000-07:00"))
        assertEquals("2026-05-01T09:00:00.000-07:00", moved.occurredAt)
        assertEquals("Note", moved.body)
        assertTrue(a.app.notes.history(n.id).isEmpty())
    }

    @Test fun updateNoteBodyAndDateTogether() {
        val a = TestApp()
        val tr = a.create("name" to "Mood")
        val n = a.app.notes.create(obj("tracker_id" to tr.id, "body" to "before"))
        a.setTime("2026-05-25T13:00:00.000-07:00")
        val updated = a.app.notes.update(n.id, obj("body" to "after", "occurred_at" to "2026-04-01T08:00:00.000-07:00"))
        assertEquals("after", updated.body)
        assertEquals("2026-04-01T08:00:00.000-07:00", updated.occurredAt)
        assertEquals(listOf("before"), a.app.notes.history(n.id).map { it.prevBody })
    }
}

/** Port of server/internal/core/groups_test.go. */
class GroupsTest {
    @Test fun groupCreateGetList() {
        val a = TestApp()
        val g = a.app.groups.create(obj("name" to "Health", "color" to "#4ECDC4"))
        assertEquals("Health", g.name)
        assertEquals("#4ECDC4", g.color)
        assertEquals(g.id, a.app.groups.get(g.id)!!.id)
        assertEquals(listOf(g.id), a.app.groups.list().map { it.id })
    }

    @Test fun groupUpdate() {
        val a = TestApp()
        val g = a.app.groups.create(obj("name" to "Old"))
        assertEquals("New", a.app.groups.update(g.id, obj("name" to "New")).name)
        assertThrows<NotFoundError> { a.app.groups.update("nope", obj("name" to "x")) }
    }

    @Test fun groupMembership() {
        val a = TestApp()
        val g = a.app.groups.create(obj("name" to "Morning"))
        val trA = a.create("name" to "A")
        val trB = a.create("name" to "B")
        for (id in listOf(trA.id, trB.id, trA.id)) a.app.groups.addTracker(g.id, id) // 3rd add is idempotent
        assertEquals(listOf(trA.id, trB.id), a.app.groups.trackersIn(g.id).map { it.id })
        a.app.groups.reorderMembers(g.id, listOf(trB.id, trA.id))
        assertEquals(listOf(trB.id, trA.id), a.app.groups.trackersIn(g.id).map { it.id })
        a.app.groups.removeTracker(g.id, trB.id)
        assertEquals(listOf(trA.id), a.app.groups.trackersIn(g.id).map { it.id })
    }

    @Test fun groupReorder() {
        val a = TestApp()
        val gA = a.app.groups.create(obj("name" to "A"))
        val gB = a.app.groups.create(obj("name" to "B"))
        val gC = a.app.groups.create(obj("name" to "C"))
        assertEquals(listOf(gA.id, gB.id, gC.id), a.app.groups.list().map { it.id })
        a.app.groups.reorder(listOf(gC.id, gA.id, gB.id))
        assertEquals(listOf(gC.id, gA.id, gB.id), a.app.groups.list().map { it.id })
    }

    @Test fun groupDeleteCascadesMemberships() {
        val a = TestApp()
        val g = a.app.groups.create(obj("name" to "Temp"))
        val tr = a.create("name" to "T")
        a.app.groups.addTracker(g.id, tr.id)
        a.app.groups.delete(g.id)
        assertNull(a.app.groups.get(g.id))
        assertTrue(a.storage.query("SELECT * FROM tracker_group_memberships WHERE group_id = ?", g.id).isEmpty())
    }
}
