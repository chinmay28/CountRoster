package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.LA
import io.github.chinmay28.countroster.core.TestApp
import io.github.chinmay28.countroster.core.localISO
import io.github.chinmay28.countroster.core.mayDay
import io.github.chinmay28.countroster.core.obj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Port of server/internal/core/stats_test.go, the period-bucketing cases
 * (periods.test.ts via Go) included exactly. The Go suite runs in the host's
 * zone; this one pins America/Los_Angeles, which the -07:00 fixtures assume,
 * and repeats the period cases in two more zones.
 */
class StatsTest {
    private fun local(y: Int, m: Int, d: Int, h: Int, min: Int, zone: ZoneId = LA): Instant =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant()

    @Test fun bucketSumsPerDayZeroFillingGaps() {
        val a = TestApp()
        val tr = a.create("name" to "Steps", "kind" to "number")
        a.log(tr.id, "value" to 3, "occurred_at" to mayDay("20", 12))
        a.log(tr.id, "value" to 4, "occurred_at" to mayDay("20", 18))
        a.log(tr.id, "value" to 5, "occurred_at" to mayDay("22", 12))
        val buckets = a.app.stats.bucket(tr.id, mayDay("20", 0), mayDay("23", 0), BucketPeriod.DAY)
        for (i in 1 until buckets.size) assertEquals(buckets[i - 1].end, buckets[i].start)
        assertEquals(12.0, buckets.sumOf { it.value }, 0.0)
        assertEquals(3, buckets.sumOf { it.count })
        assertTrue(buckets.any { it.value == 0.0 && it.count == 0 })
    }

    @Test fun bucketFiltersByInstantAcrossOffsets() {
        val a = TestApp()
        val tr = a.create("name" to "Steps", "kind" to "number")
        a.log(tr.id, "value" to 7, "occurred_at" to mayDay("20", 12))
        val buckets = a.app.stats.bucket(tr.id, "2026-05-20T15:00:00.000Z", "2026-05-21T00:00:00.000Z", BucketPeriod.DAY)
        assertEquals(7.0, buckets.sumOf { it.value }, 0.0)
        assertEquals(1, buckets.sumOf { it.count })
    }

    @Test fun bucketReportsUtcBoundsAndLabels() {
        val a = TestApp()
        val tr = a.create("name" to "Steps", "kind" to "number")
        val b = a.app.stats.bucket(tr.id, mayDay("20", 0), mayDay("22", 0), BucketPeriod.DAY)
        assertEquals(listOf("2026-05-20", "2026-05-21"), b.map { it.label })
        assertEquals("2026-05-20T07:00:00.000Z", b[0].start)
        assertEquals("2026-05-21T07:00:00.000Z", b[0].end)
    }

    @Test fun streakCurrentRunEndingToday() {
        val a = TestApp()
        val tr = a.create("name" to "Floss", "kind" to "boolean")
        for (d in listOf("23", "24", "25")) a.log(tr.id, "value" to 1, "occurred_at" to mayDay(d, 12))
        assertEquals(Streak(3, 3), a.app.stats.streakFor(tr.id))
    }

    @Test fun streakAnchorsToYesterday() {
        val a = TestApp()
        val tr = a.create("name" to "Floss", "kind" to "boolean")
        for (d in listOf("23", "24")) a.log(tr.id, "value" to 1, "occurred_at" to mayDay(d, 12))
        assertEquals(Streak(2, 2), a.app.stats.streakFor(tr.id))
    }

    @Test fun streakBreaksOnGap() {
        val a = TestApp()
        val tr = a.create("name" to "Floss", "kind" to "boolean")
        for (d in listOf("18", "19", "20", "25")) a.log(tr.id, "value" to 1, "occurred_at" to mayDay(d, 12))
        assertEquals(Streak(1, 3), a.app.stats.streakFor(tr.id))
    }

    @Test fun streakEmptyTracker() {
        val a = TestApp()
        assertEquals(Streak(0, 0), a.app.stats.streakFor(a.create("name" to "Empty").id))
    }

    @Test fun targetProgressAllTime() {
        val a = TestApp()
        val tr = a.create("name" to "Books", "kind" to "count", "target" to 10, "reset_period" to "never")
        a.log(tr.id, "value" to 4, "occurred_at" to mayDay("01", 12))
        a.log(tr.id, "value" to 3, "occurred_at" to mayDay("20", 12))
        val p = a.app.stats.targetProgressFor(tr.id)
        assertEquals(10.0, p.target!!, 0.0)
        assertEquals(7.0, p.current, 0.0)
        assertEquals(0.7, p.ratio!!, 0.001)
    }

    @Test fun targetProgressDailyClampsRatio() {
        val a = TestApp()
        val tr = a.create("name" to "Water", "kind" to "count", "target" to 2, "reset_period" to "daily")
        a.log(tr.id, "value" to 2)
        a.log(tr.id, "value" to 3)
        val p = a.app.stats.targetProgressFor(tr.id)
        assertEquals(5.0, p.current, 0.0)
        assertEquals(1.0, p.ratio!!, 0.0)
    }

    @Test fun targetProgressNullTarget() {
        val a = TestApp()
        val tr = a.create("name" to "Mood", "kind" to "number")
        a.log(tr.id, "value" to 1)
        val p = a.app.stats.targetProgressFor(tr.id)
        assertNull(p.target)
        assertNull(p.ratio)
        assertEquals(1.0, p.current, 0.0)
    }

    // --- period bucketing (ports periods.test.ts) ---------------------------

    private val zones = listOf(LA, ZoneId.of("UTC"), ZoneId.of("Asia/Kolkata"))
    private val W = PeriodWindow.DEFAULT
    private fun start(i: Instant, p: BucketPeriod, w: PeriodWindow = W, z: ZoneId = LA) = Periods.bucketStart(i, p, w, z)
    private fun end(i: Instant, p: BucketPeriod, w: PeriodWindow = W, z: ZoneId = LA) = Periods.bucketEnd(i, p, w, z)

    @Test fun bucketStartDay() {
        for (z in zones) {
            val s = start(local(2026, 5, 25, 14, 32, z), BucketPeriod.DAY, z = z)
            assertEquals(listOf(0, 0, 25), listOf(s.hour, s.minute, s.dayOfMonth))
        }
    }

    @Test fun bucketStartWeekMonday() {
        for (z in zones) {
            val s = start(local(2026, 5, 27, 14, 0, z), BucketPeriod.WEEK, z = z)
            assertEquals(DayOfWeek.MONDAY, s.dayOfWeek)
            assertEquals(25, s.dayOfMonth)
        }
    }

    private val sundayWeek = PeriodWindow.of(0, 0, 1, 1)

    @Test fun bucketStartWeekSunday() {
        val s = start(local(2026, 5, 27, 14, 0), BucketPeriod.WEEK, sundayWeek)
        assertEquals(DayOfWeek.SUNDAY, s.dayOfWeek)
        assertEquals(24, s.dayOfMonth)
    }

    @Test fun bucketStartMonthYear() {
        val i = local(2026, 5, 25, 14, 0)
        val m = start(i, BucketPeriod.MONTH)
        assertEquals(1 to 5, m.dayOfMonth to m.monthValue)
        val y = start(i, BucketPeriod.YEAR)
        assertEquals(listOf(1, 1, 2026), listOf(y.monthValue, y.dayOfMonth, y.year))
    }

    @Test fun bucketEnds() {
        val i = local(2026, 5, 25, 14, 0)
        val e = end(i, BucketPeriod.DAY)
        assertEquals(26 to 0, e.dayOfMonth to e.hour)
        val wed = local(2026, 5, 27, 14, 0)
        assertEquals(Duration.ofDays(7), Duration.between(start(wed, BucketPeriod.WEEK), end(wed, BucketPeriod.WEEK)))
        val me = end(i, BucketPeriod.MONTH)
        assertEquals(1 to 6, me.dayOfMonth to me.monthValue)
    }

    @Test fun bucketLabels() {
        fun label(y: Int, m: Int, d: Int, p: BucketPeriod) = Periods.bucketLabel(local(y, m, d, 0, 0).atZone(LA), p, LA)
        assertEquals("2026-01-05", label(2026, 1, 5, BucketPeriod.DAY))
        assertEquals("2026-05", label(2026, 5, 1, BucketPeriod.MONTH))
        assertEquals("2026", label(2026, 1, 1, BucketPeriod.YEAR))
        assertEquals("2026-W02", label(2026, 1, 5, BucketPeriod.WEEK))
    }

    // --- custom period windows ----------------------------------------------

    @Test fun dayWindowStartsAtDayStartMinute() {
        val w = PeriodWindow.of(7 * 60, 1, 1, 1)
        for (z in zones) {
            val early = local(2026, 5, 25, 3, 30, z)
            val s = start(early, BucketPeriod.DAY, w, z)
            assertEquals(listOf(24, 7, 0), listOf(s.dayOfMonth, s.hour, s.minute))
            val e = end(early, BucketPeriod.DAY, w, z)
            assertEquals(25 to 7, e.dayOfMonth to e.hour)
            val late = start(local(2026, 5, 25, 9, 0, z), BucketPeriod.DAY, w, z)
            assertEquals(25 to 7, late.dayOfMonth to late.hour)
            assertEquals(25, start(local(2026, 5, 25, 7, 0, z), BucketPeriod.DAY, w, z).dayOfMonth)
            assertEquals("2026-05-24", Periods.bucketLabel(s, BucketPeriod.DAY, z))
        }
    }

    @Test fun weekAndMonthWindowsShiftWithDayStart() {
        val w = PeriodWindow.of(7 * 60, 1, 1, 1)
        val week = start(local(2026, 5, 25, 3, 30), BucketPeriod.WEEK, w)
        assertEquals(18 to 7, week.dayOfMonth to week.hour)
        val month = start(local(2026, 5, 1, 3, 30), BucketPeriod.MONTH, w)
        assertEquals(listOf(4, 1, 7), listOf(month.monthValue, month.dayOfMonth, month.hour))
    }

    @Test fun monthWindowStartsOnMonthStartDay() {
        val w = PeriodWindow.of(0, 1, 8, 1)
        val after = start(local(2026, 5, 20, 12, 0), BucketPeriod.MONTH, w)
        assertEquals(5 to 8, after.monthValue to after.dayOfMonth)
        val before = local(2026, 5, 3, 12, 0)
        val s = start(before, BucketPeriod.MONTH, w)
        assertEquals(4 to 8, s.monthValue to s.dayOfMonth)
        val e = end(before, BucketPeriod.MONTH, w)
        assertEquals(5 to 8, e.monthValue to e.dayOfMonth)
        val jan = start(local(2026, 1, 3, 12, 0), BucketPeriod.MONTH, w)
        assertEquals(listOf(2025, 12, 8), listOf(jan.year, jan.monthValue, jan.dayOfMonth))
        assertEquals("2026-04", Periods.bucketLabel(s, BucketPeriod.MONTH, LA))
    }

    @Test fun yearWindowStartsOnYearStartMonth() {
        val w = PeriodWindow.of(0, 1, 1, 4)
        val may = start(local(2026, 5, 20, 12, 0), BucketPeriod.YEAR, w)
        assertEquals(2026 to 4, may.year to may.monthValue)
        val feb = local(2026, 2, 10, 12, 0)
        val s = start(feb, BucketPeriod.YEAR, w)
        assertEquals(2025 to 4, s.year to s.monthValue)
        val e = end(feb, BucketPeriod.YEAR, w)
        assertEquals(listOf(2026, 4, 1), listOf(e.year, e.monthValue, e.dayOfMonth))
        val uk = PeriodWindow.of(0, 1, 6, 4)
        val tax = start(local(2026, 4, 5, 12, 0), BucketPeriod.YEAR, uk)
        assertEquals(listOf(2025, 4, 6), listOf(tax.year, tax.monthValue, tax.dayOfMonth))
    }

    @Test fun outOfRangeWindowComponentsFallBackToCalendar() {
        val w = PeriodWindow.of(0, 1, 0, 0)
        assertEquals(1, w.monthStartDay)
        assertEquals(1, w.yearStartMonth)
    }

    @Test fun bucketUsesTrackerPeriodWindow() {
        val a = TestApp()
        val tr = a.create("name" to "Rent", "kind" to "number", "month_start_day" to 8)
        assertEquals(8, tr.monthStartDay)
        a.log(tr.id, "value" to 10, "occurred_at" to localISO(2026, 5, 3, 12, 0))
        a.log(tr.id, "value" to 4, "occurred_at" to localISO(2026, 5, 20, 12, 0))
        val buckets = a.app.stats.bucket(tr.id, localISO(2026, 4, 8, 0, 0), localISO(2026, 6, 8, 0, 0), BucketPeriod.MONTH)
        assertEquals(listOf("2026-04" to 10.0, "2026-05" to 4.0), buckets.map { it.label to it.value })
    }

    @Test fun targetProgressUsesDayWindow() {
        val a = TestApp()
        val tr = a.create("name" to "Water", "kind" to "number", "reset_period" to "daily", "target" to 8, "day_start_minute" to 7 * 60)
        a.log(tr.id, "value" to 5, "occurred_at" to localISO(2026, 5, 25, 3, 0))
        assertEquals(0.0, a.app.stats.targetProgressFor(tr.id, localISO(2026, 5, 25, 9, 0)).current, 0.0)
        assertEquals(5.0, a.app.stats.targetProgressFor(tr.id, localISO(2026, 5, 25, 4, 0)).current, 0.0)
    }

    @Test fun streakUsesDayWindow() {
        val a = TestApp()
        val tr = a.create("name" to "Journal", "kind" to "count", "day_start_minute" to 7 * 60)
        a.log(tr.id, "value" to 1, "occurred_at" to localISO(2026, 5, 23, 20, 0))
        a.log(tr.id, "value" to 1, "occurred_at" to localISO(2026, 5, 24, 20, 0))
        a.log(tr.id, "value" to 1, "occurred_at" to localISO(2026, 5, 25, 2, 0))
        a.setTime(localISO(2026, 5, 25, 3, 0))
        assertEquals(Streak(2, 2), a.app.stats.streakFor(tr.id))
    }

    @Test fun bucketReportsPerBucketMinAndMax() {
        val a = TestApp()
        val tr = a.create("name" to "Steps", "kind" to "number")
        a.log(tr.id, "value" to 3, "occurred_at" to mayDay("20", 9))
        a.log(tr.id, "value" to 8, "occurred_at" to mayDay("20", 12))
        a.log(tr.id, "value" to 5, "occurred_at" to mayDay("20", 15))
        val b = a.app.stats.bucket(tr.id, mayDay("20", 0), mayDay("22", 0), BucketPeriod.DAY)
        assertEquals(listOf(16.0, 3.0, 8.0), listOf(b[0].value, b[0].min, b[0].max))
        assertEquals(listOf(0.0, 0.0, 0.0), listOf(b[1].count.toDouble(), b[1].min, b[1].max))
    }

    @Test fun bucketMinMaxFollowsCarriedSnapshotLevel() {
        val a = TestApp()
        val tr = a.create("name" to "Weight", "kind" to "number", "is_snapshot" to 1)
        a.log(tr.id, "value" to 181, "occurred_at" to mayDay("20", 9))
        a.log(tr.id, "value" to 179, "occurred_at" to mayDay("20", 15))
        val b = a.app.stats.bucket(tr.id, mayDay("20", 0), mayDay("22", 0), BucketPeriod.DAY)
        assertEquals(listOf(179.0, 179.0, 181.0), listOf(b[0].value, b[0].min, b[0].max))
        assertEquals(listOf(179.0, 179.0, 179.0), listOf(b[1].value, b[1].min, b[1].max))
    }

    // --- beyond the Go suite: Go's time.Date normalization edges -------------

    @Test fun weekStartCrossesMonthAndYear() {
        // Thu Jan 1 2026 → Monday Dec 29 2025.
        val s = start(local(2026, 1, 1, 12, 0), BucketPeriod.WEEK)
        assertEquals(listOf(2025, 12, 29), listOf(s.year, s.monthValue, s.dayOfMonth))
        assertEquals("2025-W01", Periods.bucketLabel(s, BucketPeriod.WEEK, LA)) // the TS quirk, kept
    }

    @Test fun dayStartAcrossDst() {
        // Spring forward in LA (Mar 8 2026): the day still opens at local midnight, and lasts 23h.
        val s = start(local(2026, 3, 8, 12, 0), BucketPeriod.DAY)
        val e = end(local(2026, 3, 8, 12, 0), BucketPeriod.DAY)
        assertEquals(Duration.ofHours(23), Duration.between(s, e))
    }

    @Test fun windowParserIgnoresUnusedFields() {
        assertEquals(PeriodWindow.DEFAULT, PeriodWindow.of(null))
        val tr = TestApp().create("name" to "X", "week_start" to 0, "year_start_month" to 4)
        assertEquals(PeriodWindow(0, 0, 1, 4), PeriodWindow.of(tr))
        @Suppress("UNUSED_VARIABLE") val unused = obj()
    }
}
