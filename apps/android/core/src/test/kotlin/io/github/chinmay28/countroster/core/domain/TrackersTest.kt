package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.TestApp
import io.github.chinmay28.countroster.core.assertThrows
import io.github.chinmay28.countroster.core.obj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of server/internal/core/trackers_test.go. */
class TrackersTest {
    @Test fun createTrackerDefaults() {
        val a = TestApp()
        val tr = a.create("name" to "Water")
        assertEquals("Water", tr.name)
        assertEquals("number", tr.kind)
        assertEquals("never", tr.resetPeriod)
        assertEquals(1.0, tr.defaultValue, 0.0)
        assertEquals("#888888", tr.color)
        assertNull(tr.archivedAt)
        assertTrue(tr.id.isNotEmpty())
        assertEquals(tr.createdAt, tr.updatedAt)
    }

    @Test fun createTrackerRejectsEmptyName() {
        assertThrows<ValidationError> { TestApp().create("name" to "   ") }
    }

    @Test fun createTrackerRejectsInvalidColor() {
        assertThrows<ValidationError> { TestApp().create("name" to "X", "color" to "red") }
    }

    @Test fun updateTracker() {
        val a = TestApp()
        val created = a.create("name" to "Coffee")
        a.setTime("2026-05-25T15:00:00.000-07:00")
        val updated = a.app.trackers.update(created.id, obj("name" to "Espresso", "target" to 3))
        assertEquals("Espresso", updated.name)
        assertEquals(3.0, updated.target!!, 0.0)
        assertNotEquals(created.updatedAt, updated.updatedAt)
        assertEquals(created.createdAt, updated.createdAt)
    }

    @Test fun archiveUnarchive() {
        val a = TestApp()
        val tr = a.create("name" to "Pushups")
        a.app.trackers.archive(tr.id)
        assertNotNull(a.app.trackers.get(tr.id)!!.archivedAt)
        a.app.trackers.unarchive(tr.id)
        assertNull(a.app.trackers.get(tr.id)!!.archivedAt)
    }

    @Test fun listExcludesArchived() {
        val a = TestApp()
        val trA = a.create("name" to "A")
        val trB = a.create("name" to "B")
        a.app.trackers.archive(trB.id)
        assertEquals(listOf(trA.id), a.app.trackers.list().map { it.id })
        assertEquals(2, a.app.trackers.list(includeArchived = true).size)
    }

    @Test fun deleteCascades() {
        val a = TestApp()
        val tr = a.create("name" to "Temp")
        val entry = a.app.entries.log(tr.id, null)
        a.app.notes.create(obj("tracker_id" to tr.id, "entry_id" to entry.id, "body" to "hi"))
        a.app.trackers.delete(tr.id)
        assertNull(a.app.trackers.get(tr.id))
        assertNull(a.app.entries.get(entry.id))
        assertTrue(a.app.notes.forTracker(tr.id).isEmpty())
    }

    @Test fun deleteUnknownIsNoop() {
        TestApp().app.trackers.delete("nope")
    }

    @Test fun reorder() {
        val a = TestApp()
        val trA = a.create("name" to "A", "sort_order" to 0)
        val trB = a.create("name" to "B", "sort_order" to 1)
        val trC = a.create("name" to "C", "sort_order" to 2)
        a.app.trackers.reorder(listOf(trC.id, trA.id, trB.id))
        assertEquals(listOf(trC.id, trA.id, trB.id), a.app.trackers.list().map { it.id })
    }

    @Test fun updateUnknownTracker() {
        assertThrows<NotFoundError> {
            TestApp().app.trackers.update("00000000-0000-0000-0000-000000000000", obj("name" to "X"))
        }
    }

    @Test fun patchNullClearsNullableField() {
        val a = TestApp()
        val tr = a.create("name" to "X", "description" to "temp", "target" to 5)
        val updated = a.app.trackers.update(tr.id, obj("description" to null, "target" to null))
        assertNull(updated.description)
        assertNull(updated.target)
    }

    @Test fun sectionOrderRoundTripsAndClears() {
        val a = TestApp()
        val tr = a.create("name" to "Water", "section_order" to "summary,entries,trends")
        assertEquals("summary,entries,trends", tr.sectionOrder)
        val updated = a.app.trackers.update(tr.id, obj("section_order" to "trends,summary,entries"))
        assertEquals("trends,summary,entries", updated.sectionOrder)
        val kept = a.app.trackers.update(tr.id, obj("name" to "Hydration"))
        assertEquals("trends,summary,entries", kept.sectionOrder)
        val cleared = a.app.trackers.update(tr.id, obj("section_order" to null))
        assertNull(cleared.sectionOrder)
    }

    @Test fun sectionOrderDefaultsToNull() {
        assertNull(TestApp().create("name" to "Water").sectionOrder)
    }

    @Test fun sectionOrderRejectsMalformedLists() {
        val a = TestApp()
        for (bad in listOf("summary,,entries", "summary,entries,summary", "Summary,entries", "summary, entries", "summary;entries")) {
            assertThrows<ValidationError> { a.create("name" to "Water", "section_order" to bad) }
        }
    }

    @Test fun secondaryUnitRoundTripsAndClears() {
        val a = TestApp()
        val tr = a.create(
            "name" to "Papu Weight", "unit" to "g",
            "secondary_unit" to "lb+16oz", "secondary_factor" to 0.002204622621848776,
        )
        assertEquals("lb+16oz", tr.secondaryUnit)
        assertEquals(0.002204622621848776, tr.secondaryFactor!!, 0.0)
        val kept = a.app.trackers.update(tr.id, obj("name" to "Baby weight"))
        assertEquals("lb+16oz", kept.secondaryUnit)
        assertNotNull(kept.secondaryFactor)
        val cleared = a.app.trackers.update(tr.id, obj("secondary_unit" to null, "secondary_factor" to null))
        assertNull(cleared.secondaryUnit)
        assertNull(cleared.secondaryFactor)
    }

    @Test fun secondaryUnitDefaultsToNull() {
        val tr = TestApp().create("name" to "Water")
        assertNull(tr.secondaryUnit)
        assertNull(tr.secondaryFactor)
    }

    @Test fun secondaryUnitAcceptsWellFormedSpecs() {
        val a = TestApp()
        for (good in listOf("lb", "fl oz", "$", "lb+16oz", "lb + 16 oz", "ft+12in", "st+14lb+16oz")) {
            a.create("name" to "W", "secondary_unit" to good, "secondary_factor" to 1)
        }
    }

    @Test fun secondaryUnitRejectsMalformedSpecs() {
        val a = TestApp()
        for (bad in listOf("lb+oz", "lb+", "+16oz", "lb+0oz", "lb+16", "st+14lb+16oz+2q")) {
            assertThrows<ValidationError> { a.create("name" to "W", "secondary_unit" to bad) }
        }
    }
}
