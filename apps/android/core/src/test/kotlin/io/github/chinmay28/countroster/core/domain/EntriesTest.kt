package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.TestApp
import io.github.chinmay28.countroster.core.assertThrows
import io.github.chinmay28.countroster.core.db.asInt
import io.github.chinmay28.countroster.core.obj
import io.github.chinmay28.countroster.core.values
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of server/internal/core/entries_test.go. */
class EntriesTest {
    @Test fun logUsesDefaultValue() {
        val a = TestApp()
        val tr = a.create("name" to "Reps", "default_value" to 10)
        val e = a.app.entries.log(tr.id, null)
        assertEquals(10.0, e.value, 0.0)
        assertEquals(tr.id, e.trackerId)
    }

    @Test fun logCustomValueAndOccurredAt() {
        val a = TestApp()
        val tr = a.create("name" to "Weight", "kind" to "number")
        val e = a.log(tr.id, "value" to 175.4, "occurred_at" to "2026-04-01T08:00:00.000-07:00")
        assertEquals(175.4, e.value, 0.0)
        assertEquals("2026-04-01T08:00:00.000-07:00", e.occurredAt)
    }

    @Test fun logUnknownTracker() {
        assertThrows<NotFoundError> { TestApp().app.entries.log("does-not-exist", null) }
    }

    @Test fun logManyBatchAcrossTrackers() {
        val a = TestApp()
        val coffee = a.create("name" to "Coffee", "default_value" to 1)
        val water = a.create("name" to "Water", "default_value" to 2)
        val entries = a.app.entries.logMany(
            listOf(
                obj("tracker_id" to water.id, "value" to 3),
                obj("tracker_id" to coffee.id),
                obj("tracker_id" to water.id, "occurred_at" to "2026-05-24T12:00:00.000-07:00"),
            ),
        )
        assertEquals(listOf(3.0, 1.0, 2.0), values(entries))
        assertEquals(listOf(water.id, coffee.id, water.id), entries.map { it.trackerId })
        assertEquals("2026-05-24T12:00:00.000-07:00", entries[2].occurredAt)
        assertEquals(2, a.app.entries.forTracker(water.id).size)
    }

    @Test fun logManyRollsBackOnUnknownTracker() {
        val a = TestApp()
        val tr = a.create("name" to "Coffee")
        assertThrows<NotFoundError> {
            a.app.entries.logMany(
                listOf(obj("tracker_id" to tr.id, "value" to 1), obj("tracker_id" to "does-not-exist", "value" to 2)),
            )
        }
        assertTrue(a.app.entries.forTracker(tr.id).isEmpty())
    }

    @Test fun logManyRejectsDerivedAndEmpty() {
        val a = TestApp()
        val source = a.create("name" to "Source")
        val derived = a.create("name" to "Derived", "links" to listOf(obj("source_id" to source.id, "coefficient" to 1)))
        assertThrows<DerivedTrackerError> { a.app.entries.logMany(listOf(obj("tracker_id" to derived.id, "value" to 1))) }
        assertThrows<ValidationError> { a.app.entries.logMany(emptyList<Any?>()) }
    }

    @Test fun updateEntry() {
        val a = TestApp()
        val tr = a.create("name" to "Coffee")
        val e = a.app.entries.log(tr.id, null)
        a.setTime("2026-05-25T13:00:00.000-07:00")
        val patched = a.app.entries.update(e.id, obj("value" to 2))
        assertEquals(2.0, patched.value, 0.0)
        assertNotEquals(e.updatedAt, patched.updatedAt)
    }

    @Test fun updateUnknownEntry() {
        assertThrows<NotFoundError> { TestApp().app.entries.update("nope", obj("value" to 1)) }
    }

    @Test fun deleteEntry() {
        val a = TestApp()
        val tr = a.create("name" to "X")
        val e = a.app.entries.log(tr.id, null)
        a.app.entries.delete(e.id)
        assertNull(a.app.entries.get(e.id))
    }

    @Test fun forTrackerOrdersByOccurredAt() {
        val a = TestApp()
        val tr = a.create("name" to "X")
        val e1 = a.log(tr.id, "occurred_at" to "2026-05-20T10:00:00.000-07:00")
        val e2 = a.log(tr.id, "occurred_at" to "2026-05-22T10:00:00.000-07:00")
        val e3 = a.log(tr.id, "occurred_at" to "2026-05-21T10:00:00.000-07:00")
        assertEquals(listOf(e1.id, e3.id, e2.id), a.app.entries.forTracker(tr.id).map { it.id })
    }

    @Test fun forTrackerRangeFilter() {
        val a = TestApp()
        val tr = a.create("name" to "X")
        a.log(tr.id, "occurred_at" to "2026-05-20T10:00:00.000-07:00")
        val inside = a.log(tr.id, "occurred_at" to "2026-05-22T10:00:00.000-07:00")
        a.log(tr.id, "occurred_at" to "2026-05-24T10:00:00.000-07:00")
        val filtered = a.app.entries.forTracker(
            tr.id, TimeRange("2026-05-21T00:00:00.000-07:00", "2026-05-23T00:00:00.000-07:00"),
        )
        assertEquals(listOf(inside.id), filtered.map { it.id })
    }

    @Test fun forTrackerComparesByInstantAcrossOffsets() {
        val a = TestApp()
        val tr = a.create("name" to "X")
        a.log(tr.id, "occurred_at" to "2026-05-22T03:00:00.000+00:00")
        val sameDay = a.log(tr.id, "occurred_at" to "2026-05-22T20:00:00.000+00:00")
        val today = a.app.entries.forTracker(
            tr.id, TimeRange("2026-05-22T00:00:00.000-08:00", "2026-05-23T00:00:00.000-08:00"),
        )
        assertEquals(listOf(sameDay.id), today.map { it.id })
    }

    @Test fun trackerDeleteCascadesEntries() {
        val a = TestApp()
        val tr = a.create("name" to "X")
        a.app.entries.log(tr.id, null)
        a.app.entries.log(tr.id, null)
        a.storage.exec("DELETE FROM trackers WHERE id = ?", tr.id)
        val rows = a.storage.query("SELECT COUNT(*) AS c FROM entries WHERE tracker_id = ?", tr.id)
        assertEquals(0, rows[0]["c"].asInt())
    }
}
