package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.TestApp
import io.github.chinmay28.countroster.core.obj
import io.github.chinmay28.countroster.core.values
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of server/internal/core/derived_snapshot_test.go and snapshot_test.go. */
class SnapshotTest {
    private class NetWorth(val a: TestApp, val checking: Tracker, val brokerage: Tracker, val netWorth: Tracker)

    private fun netWorthSetup(): NetWorth {
        val a = TestApp()
        val checking = a.create("name" to "Checking", "kind" to "number", "is_snapshot" to 1)
        val brokerage = a.create("name" to "Brokerage", "kind" to "number", "is_snapshot" to 1)
        a.log(checking.id, "value" to 1000, "occurred_at" to "2026-03-05T10:00:00.000-07:00")
        a.log(brokerage.id, "value" to 500, "occurred_at" to "2026-04-10T10:00:00.000-07:00")
        a.log(checking.id, "value" to 1200, "occurred_at" to "2026-04-20T10:00:00.000-07:00")
        a.log(checking.id, "value" to 1100, "occurred_at" to "2026-05-10T10:00:00.000-07:00")
        val netWorth = a.create(
            "name" to "Net worth", "kind" to "number", "is_snapshot" to 1,
            "links" to listOf(obj("source_id" to checking.id, "coefficient" to 1), obj("source_id" to brokerage.id, "coefficient" to 1)),
        )
        return NetWorth(a, checking, brokerage, netWorth)
    }

    @Test fun derivedSnapshotFlags() {
        val n = netWorthSetup().netWorth
        assertEquals(1, n.isDerived)
        assertEquals(1, n.isSnapshot)
        assertEquals("never", n.resetPeriod)
    }

    @Test fun derivedSnapshotEffectiveEntries() {
        val s = netWorthSetup()
        val entries = s.a.app.entries.forTracker(s.netWorth.id)
        assertEquals(listOf(1000.0, 1500.0, 1700.0, 1600.0), values(entries))
        assertTrue(entries.all { it.trackerId == s.netWorth.id })
    }

    @Test fun derivedSnapshotCollapsesSameDayReadings() {
        val a = TestApp()
        val checking = a.create("name" to "Checking", "kind" to "number", "is_snapshot" to 1)
        val savings = a.create("name" to "Savings", "kind" to "number", "is_snapshot" to 1)
        val broker = a.create("name" to "Broker", "kind" to "number", "is_snapshot" to 1)
        a.log(checking.id, "value" to 66000, "occurred_at" to "2026-06-04T10:23:00.000-07:00")
        a.log(savings.id, "value" to 234000, "occurred_at" to "2026-06-04T10:24:00.000-07:00")
        a.log(broker.id, "value" to 1681284, "occurred_at" to "2026-06-04T10:25:00.000-07:00")
        val net = a.create(
            "name" to "Net worth", "kind" to "number", "is_snapshot" to 1,
            "links" to listOf(checking, savings, broker).map { obj("source_id" to it.id, "coefficient" to 1) },
        )
        assertEquals(listOf(1981284.0), values(a.app.entries.forTracker(net.id)))
    }

    @Test fun derivedSnapshotKeepsDistinctDays() {
        val s = netWorthSetup()
        assertEquals(listOf(1000.0, 1500.0, 1700.0, 1600.0), values(s.a.app.entries.forTracker(s.netWorth.id)))
    }

    @Test fun derivedSnapshotTargetProgress() {
        val s = netWorthSetup()
        s.a.app.trackers.update(s.netWorth.id, obj("target" to 3200))
        val p = s.a.app.stats.targetProgressFor(s.netWorth.id)
        assertEquals(1600.0, p.current, 0.0)
        assertEquals(0.5, p.ratio!!, 0.0)
    }

    @Test fun derivedSnapshotNegativeCoefficients() {
        val s = netWorthSetup()
        val loan = s.a.create("name" to "Loan", "kind" to "number", "is_snapshot" to 1)
        s.a.log(loan.id, "value" to 400, "occurred_at" to "2026-05-01T10:00:00.000-07:00")
        val equity = s.a.create(
            "name" to "Equity", "kind" to "number", "is_snapshot" to 1,
            "links" to listOf(obj("source_id" to s.checking.id, "coefficient" to 1), obj("source_id" to loan.id, "coefficient" to -1)),
        )
        assertEquals(700.0, s.a.app.stats.targetProgressFor(equity.id).current, 0.0)
        assertEquals(listOf(1100.0, -400.0), s.a.app.stats.composition(equity.id).map { it.total })
    }

    @Test fun derivedSnapshotBucketsCarryLevel() {
        val s = netWorthSetup()
        val buckets = s.a.app.stats.bucket(
            s.netWorth.id, "2026-03-01T00:00:00.000-07:00", "2026-07-01T00:00:00.000-07:00", BucketPeriod.MONTH,
        )
        val populated = buckets.filter { it.count > 0 }
        assertEquals(listOf(1000.0 to 1, 1700.0 to 2, 1600.0 to 1), populated.map { it.value to it.count })
        val trailing = buckets.drop(buckets.indexOfLast { it.count > 0 } + 1)
        assertTrue(trailing.isNotEmpty())
        assertTrue(trailing.all { it.value == 1600.0 && it.count == 0 })
    }

    @Test fun derivedSnapshotSeedsCarryFromBeforeRange() {
        val s = netWorthSetup()
        val buckets = s.a.app.stats.bucket(
            s.netWorth.id, "2026-06-05T00:00:00.000-07:00", "2026-06-25T00:00:00.000-07:00", BucketPeriod.MONTH,
        )
        assertTrue(buckets.isNotEmpty())
        assertTrue(buckets.all { it.value == 1600.0 && it.count == 0 })
    }

    @Test fun ordinarySnapshotCarriesLevelAcrossBuckets() {
        val s = netWorthSetup()
        val buckets = s.a.app.stats.bucket(
            s.checking.id, "2026-02-01T00:00:00.000-07:00", "2026-07-01T00:00:00.000-07:00", BucketPeriod.MONTH,
        )
        val first = buckets.indexOfFirst { it.count > 0 }
        val last = buckets.indexOfLast { it.count > 0 }
        assertEquals(listOf(1000.0, 1200.0, 1100.0), buckets.filter { it.count > 0 }.map { it.value })
        assertTrue(buckets.take(first).all { it.value == 0.0 })
        assertTrue(buckets.drop(last + 1).all { it.value == 1100.0 && it.count == 0 })
    }

    @Test fun derivedSnapshotComposition() {
        val s = netWorthSetup()
        val slices = s.a.app.stats.composition(s.netWorth.id)
        assertEquals(listOf(s.checking.id, s.brokerage.id), slices.map { it.sourceId })
        assertEquals(listOf(1100.0 to 3, 500.0 to 1), slices.map { it.total to it.count })
    }

    @Test fun derivedSnapshotCompositionScoped() {
        val s = netWorthSetup()
        fun comp(start: String, end: String) =
            s.a.app.stats.composition(s.netWorth.id, TimeRange(start, end)).map { it.total to it.count }
        assertEquals(listOf(1200.0 to 1, 500.0 to 1), comp("2026-04-01T00:00:00.000-07:00", "2026-05-01T00:00:00.000-07:00"))
        assertEquals(listOf(1100.0 to 1, 500.0 to 0), comp("2026-05-01T00:00:00.000-07:00", "2026-06-01T00:00:00.000-07:00"))
        assertEquals(listOf(1000.0 to 1, 0.0 to 0), comp("2026-03-01T00:00:00.000-07:00", "2026-04-01T00:00:00.000-07:00"))
    }

    // --- snapshot_test.go ---

    @Test fun snapshotDefaultsOff() {
        assertEquals(0, TestApp().create("name" to "Coffee").isSnapshot)
    }

    @Test fun snapshotNormalizesResetPeriodOnCreate() {
        val tr = TestApp().create("name" to "Net worth", "kind" to "number", "is_snapshot" to 1, "reset_period" to "monthly")
        assertEquals(1, tr.isSnapshot)
        assertEquals("never", tr.resetPeriod)
    }

    @Test fun snapshotNormalizesResetPeriodOnUpdate() {
        val a = TestApp()
        val tr = a.create("name" to "Weight", "reset_period" to "weekly")
        val updated = a.app.trackers.update(tr.id, obj("is_snapshot" to 1))
        assertEquals(1, updated.isSnapshot)
        assertEquals("never", updated.resetPeriod)
        assertEquals("never", a.app.trackers.update(tr.id, obj("reset_period" to "daily")).resetPeriod)
    }

    @Test fun snapshotBucketsTakeLastReading() {
        val a = TestApp()
        val tr = a.create("name" to "Net worth", "kind" to "number", "is_snapshot" to 1)
        a.log(tr.id, "value" to 1000, "occurred_at" to "2026-04-05T10:00:00.000-07:00")
        a.log(tr.id, "value" to 1200, "occurred_at" to "2026-04-20T10:00:00.000-07:00")
        a.log(tr.id, "value" to 1100, "occurred_at" to "2026-05-10T10:00:00.000-07:00")
        val buckets = a.app.stats.bucket(tr.id, "2026-03-01T00:00:00.000-07:00", "2026-06-01T00:00:00.000-07:00", BucketPeriod.MONTH)
        assertEquals(listOf(1200.0 to 2, 1100.0 to 1), buckets.filter { it.count > 0 }.map { it.value to it.count })
        assertTrue(buckets.any { it.count == 0 })
    }

    @Test fun ordinaryBucketsStillSum() {
        val a = TestApp()
        val tr = a.create("name" to "Sales", "kind" to "number")
        a.log(tr.id, "value" to 10, "occurred_at" to "2026-04-05T10:00:00.000-07:00")
        a.log(tr.id, "value" to 15, "occurred_at" to "2026-04-20T10:00:00.000-07:00")
        val buckets = a.app.stats.bucket(tr.id, "2026-04-01T00:00:00.000-07:00", "2026-05-01T00:00:00.000-07:00", BucketPeriod.MONTH)
        assertEquals(25.0, buckets[0].value, 0.0)
    }

    @Test fun snapshotTargetProgressUsesLatest() {
        val a = TestApp()
        val tr = a.create("name" to "Net worth", "kind" to "number", "is_snapshot" to 1, "target" to 2000)
        a.log(tr.id, "value" to 800, "occurred_at" to "2026-05-01T10:00:00.000-07:00")
        a.log(tr.id, "value" to 1000, "occurred_at" to "2026-05-20T10:00:00.000-07:00")
        val p = a.app.stats.targetProgressFor(tr.id)
        assertEquals(1000.0, p.current, 0.0)
        assertEquals(0.5, p.ratio!!, 0.0)
    }
}
