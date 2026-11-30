package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.TestApp
import io.github.chinmay28.countroster.core.assertThrows
import io.github.chinmay28.countroster.core.obj
import io.github.chinmay28.countroster.core.values
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of server/internal/core/derived_test.go. */
class DerivedTest {
    private class Setup(val a: TestApp, val revenue: Tracker, val expenses: Tracker, val profit: Tracker)

    private fun profitSetup(): Setup {
        val a = TestApp()
        val revenue = a.create("name" to "Revenue", "kind" to "number")
        val expenses = a.create("name" to "Expenses", "kind" to "number")
        a.log(revenue.id, "value" to 100, "occurred_at" to "2026-05-25T09:00:00.000-07:00")
        a.log(revenue.id, "value" to 50, "occurred_at" to "2026-05-25T11:00:00.000-07:00")
        a.log(expenses.id, "value" to 30, "occurred_at" to "2026-05-25T10:00:00.000-07:00")
        val profit = a.create(
            "name" to "Profit", "kind" to "number",
            "links" to listOf(
                obj("source_id" to revenue.id, "coefficient" to 1),
                obj("source_id" to expenses.id, "coefficient" to -1),
            ),
        )
        return Setup(a, revenue, expenses, profit)
    }

    @Test fun derivedMarksTrackerAndStoresLinks() {
        val s = profitSetup()
        assertEquals(1, s.profit.isDerived)
        val links = s.a.app.trackers.links(s.profit.id)
        assertEquals(listOf(s.revenue.id, s.expenses.id), links.map { it.sourceId })
        assertEquals(listOf(1.0, -1.0), links.map { it.coefficient })
    }

    @Test fun ordinaryTrackerHasNoLinks() {
        val s = profitSetup()
        assertEquals(0, s.revenue.isDerived)
        assertTrue(s.a.app.trackers.links(s.revenue.id).isEmpty())
    }

    @Test fun derivedEffectiveEntries() {
        val s = profitSetup()
        val entries = s.a.app.entries.forTracker(s.profit.id)
        assertEquals(listOf(100.0, -30.0, 50.0), values(entries))
        assertEquals(120.0, entries.sumOf { it.value }, 0.0)
        assertTrue(entries.all { it.trackerId == s.profit.id })
    }

    @Test fun derivedRefusesDirectLogging() {
        val s = profitSetup()
        assertThrows<DerivedTrackerError> { s.a.log(s.profit.id, "value" to 5) }
    }

    @Test fun derivedBuckets() {
        val s = profitSetup()
        val buckets = s.a.app.stats.bucket(
            s.profit.id, "2026-05-24T00:00:00.000-07:00", "2026-05-27T00:00:00.000-07:00", BucketPeriod.DAY,
        )
        assertEquals(120.0, buckets.sumOf { it.value }, 0.0)
        assertEquals(3, buckets.sumOf { it.count })
    }

    @Test fun derivedTargetProgress() {
        val s = profitSetup()
        s.a.app.trackers.update(s.profit.id, obj("target" to 240))
        val p = s.a.app.stats.targetProgressFor(s.profit.id, "2026-05-25T12:00:00.000-07:00")
        assertEquals(120.0, p.current, 0.0)
        assertEquals(240.0, p.target!!, 0.0)
        assertEquals(0.5, p.ratio!!, 0.0)
    }

    @Test fun derivedComposition() {
        val s = profitSetup()
        val slices = s.a.app.stats.composition(s.profit.id)
        assertEquals(2, slices.size)
        assertEquals(CompositionSlice(s.revenue.id, "Revenue", "#888888", 1.0, 150.0, 2), slices[0])
        assertEquals(s.expenses.id, slices[1].sourceId)
        assertEquals(-30.0, slices[1].total, 0.0)
        assertEquals(1, slices[1].count)
    }

    @Test fun compositionWeighsByCoefficient() {
        val s = profitSetup()
        s.a.app.trackers.setLinks(
            s.profit.id, listOf(TrackerLinkInput(s.revenue.id, 2.0), TrackerLinkInput(s.expenses.id, 1.0)),
        )
        val slices = s.a.app.stats.composition(s.profit.id)
        assertEquals(300.0, slices[0].total, 0.0)
        assertEquals(30.0, slices[1].total, 0.0)
    }

    @Test fun compositionZeroSliceForIdleSource() {
        val s = profitSetup()
        val idle = s.a.create("name" to "Idle", "kind" to "number")
        s.a.app.trackers.setLinks(s.profit.id, listOf(TrackerLinkInput(s.revenue.id, 1.0), TrackerLinkInput(idle.id, 1.0)))
        val slice = s.a.app.stats.composition(s.profit.id).single { it.sourceId == idle.id }
        assertEquals(0.0, slice.total, 0.0)
        assertEquals(0, slice.count)
    }

    @Test fun compositionScopedToRange() {
        val s = profitSetup()
        s.a.log(s.revenue.id, "value" to 999, "occurred_at" to "2025-06-15T12:00:00.000-07:00")
        val thisYear = s.a.app.stats.composition(
            s.profit.id, TimeRange("2026-01-01T00:00:00.000-07:00", "2027-01-01T00:00:00.000-07:00"),
        )
        assertEquals(listOf(150.0 to 2, -30.0 to 1), thisYear.map { it.total to it.count })
        val lastYear = s.a.app.stats.composition(
            s.profit.id, TimeRange("2025-01-01T00:00:00.000-07:00", "2026-01-01T00:00:00.000-07:00"),
        )
        assertEquals(listOf(999.0 to 1, 0.0 to 0), lastYear.map { it.total to it.count })
        val all = s.a.app.stats.composition(s.profit.id)
        assertEquals(listOf(1149.0, -30.0), all.map { it.total })
    }

    @Test fun compositionEmptyForOrdinaryTracker() {
        val s = profitSetup()
        assertTrue(s.a.app.stats.composition(s.revenue.id).isEmpty())
    }

    @Test fun derivedStreak() {
        val s = profitSetup()
        assertEquals(1, s.a.app.stats.streakFor(s.profit.id).longest)
    }

    @Test fun setLinksReplacesAndClears() {
        val s = profitSetup()
        s.a.app.trackers.setLinks(s.profit.id, listOf(TrackerLinkInput(s.revenue.id, 2.0)))
        assertEquals(300.0, s.a.app.entries.forTracker(s.profit.id).sumOf { it.value }, 0.0)
        s.a.app.trackers.setLinks(s.profit.id, emptyList())
        assertEquals(0, s.a.app.trackers.get(s.profit.id)!!.isDerived)
        assertTrue(s.a.app.entries.forTracker(s.profit.id).isEmpty())
    }

    @Test fun updateReplacesLinks() {
        val s = profitSetup()
        s.a.app.trackers.update(s.profit.id, obj("links" to listOf(obj("source_id" to s.expenses.id, "coefficient" to -2))))
        val links = s.a.app.trackers.links(s.profit.id)
        assertEquals(1, links.size)
        assertEquals(s.expenses.id, links[0].sourceId)
        assertEquals(-2.0, links[0].coefficient, 0.0)
        assertEquals(-60.0, s.a.app.entries.forTracker(s.profit.id).sumOf { it.value }, 0.0)
    }

    @Test fun refusesDeleteAndArchiveOfSourceInUse() {
        val s = profitSetup()
        assertThrows<TrackerInUseError> { s.a.app.trackers.delete(s.expenses.id) }
        assertNotNull(s.a.app.trackers.get(s.expenses.id))
        assertEquals(2, s.a.app.trackers.links(s.profit.id).size)
        assertThrows<TrackerInUseError> { s.a.app.trackers.archive(s.revenue.id) }
        assertNull(s.a.app.trackers.get(s.revenue.id)!!.archivedAt)
    }

    @Test fun derivedTrackerItselfCanBeArchived() {
        val s = profitSetup()
        s.a.app.trackers.archive(s.profit.id)
        assertNotNull(s.a.app.trackers.get(s.profit.id)!!.archivedAt)
    }

    @Test fun inUseErrorNamesDependents() {
        val s = profitSetup()
        s.a.create("name" to "Double revenue", "kind" to "number", "links" to listOf(obj("source_id" to s.revenue.id, "coefficient" to 2)))
        val err = assertThrows<TrackerInUseError> { s.a.app.trackers.delete(s.revenue.id) }
        assertTrue(err.message!!.contains("Profit"))
        assertTrue(err.message!!.contains("Double revenue"))
        assertEquals(
            "Cannot delete this tracker: it is a source for derived trackers \"Double revenue\", \"Profit\". " +
                "Delete or unlink them first.",
            err.message,
        )
    }

    @Test fun deleteSourceAfterDerivedGone() {
        val s = profitSetup()
        s.a.app.trackers.delete(s.profit.id)
        s.a.app.trackers.delete(s.expenses.id)
        assertNull(s.a.app.trackers.get(s.expenses.id))
    }

    @Test fun rejectsInvalidDerivations() {
        val a = TestApp()
        val loop = a.create("name" to "Loop")
        assertThrows<DerivedTrackerError> { a.app.trackers.setLinks(loop.id, listOf(TrackerLinkInput(loop.id, 1.0))) }
        val x = a.create("name" to "X")
        assertThrows<DerivedTrackerError> { a.app.trackers.setLinks(x.id, listOf(TrackerLinkInput("does-not-exist", 1.0))) }
        val src = a.create("name" to "Src")
        val derived = a.create("name" to "D", "links" to listOf(obj("source_id" to src.id, "coefficient" to 1)))
        val meta = a.create("name" to "Meta")
        assertThrows<DerivedTrackerError> {
            a.app.trackers.setLinks(meta.id, listOf(TrackerLinkInput(src.id, 1.0), TrackerLinkInput(derived.id, 1.0)))
        }
        val dup = a.create("name" to "Dup")
        assertThrows<DerivedTrackerError> {
            a.app.trackers.setLinks(dup.id, listOf(TrackerLinkInput(src.id, 1.0), TrackerLinkInput(src.id, 2.0)))
        }
    }
}
