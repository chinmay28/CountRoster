package io.github.chinmay28.countroster.core.ui

import io.github.chinmay28.countroster.core.LA
import io.github.chinmay28.countroster.core.domain.BucketPeriod
import io.github.chinmay28.countroster.core.domain.Entry
import io.github.chinmay28.countroster.core.domain.PeriodWindow
import io.github.chinmay28.countroster.core.domain.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.util.Locale

/** Port of apps/web/src/lib/range.test.ts (in America/Los_Angeles, en-US). */
class RangeTest {
    private val r = Range(LA, Locale.US)
    private val MONDAY = PeriodWindow.DEFAULT
    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Instant =
        LocalDateTime.of(y, m, d, h, min).atZone(LA).toInstant()
    private val now = at(2026, 5, 20, 14) // a Wednesday
    private fun e(value: Number, occurredAt: String) =
        Entry("e", "t", value.toDouble(), occurredAt, occurredAt, occurredAt)
    private fun win(dsm: Int = 0, ws: Int = 1, msd: Int = 1, ysm: Int = 1) = PeriodWindow.of(dsm, ws, msd, ysm)
    private fun String.startsAt(prefix: String) = assertTrue("$this should start with $prefix", startsWith(prefix))

    @Test fun resetPeriodOptionsEmptyForNeverAndNoEntries() {
        assertEquals(emptyList<Range.PeriodOption>(), r.resetPeriodOptions("never", MONDAY, "2024-01-01T00:00:00.000-07:00", now))
        assertEquals(emptyList<Range.PeriodOption>(), r.resetPeriodOptions("yearly", MONDAY, null, now))
    }

    @Test fun yearlyWalksBackToTheFirstEntry() {
        val opts = r.resetPeriodOptions("yearly", MONDAY, "2024-06-01T00:00:00.000-07:00", now)
        assertEquals(listOf("This year", "Last year", "2024"), opts.map { it.label })
        opts[0].range.start!!.startsAt("2026-01-01T00:00:00")
        opts[0].range.end!!.startsAt("2027-01-01T00:00:00")
        opts[2].range.start!!.startsAt("2024-01-01T00:00:00")
    }

    @Test fun monthlyLabelsOlderBuckets() {
        val opts = r.resetPeriodOptions("monthly", MONDAY, "2026-02-10T00:00:00", now)
        assertEquals(listOf("This month", "Last month", "Mar 2026", "Feb 2026"), opts.map { it.label })
        opts[3].range.start!!.startsAt("2026-02-01T00:00:00")
        opts[3].range.end!!.startsAt("2026-03-01T00:00:00")
    }

    @Test fun dailyUsesTodayYesterdayThenDates() {
        assertEquals(listOf("Today", "Yesterday", "May 18"), r.resetPeriodOptions("daily", MONDAY, "2026-05-18T09:00:00", now).map { it.label })
    }

    @Test fun capsHowFarBack() {
        assertEquals(10, r.resetPeriodOptions("daily", MONDAY, "2020-01-01T00:00:00", now, 10).size)
    }

    @Test fun todayRangeSpansLocalMidnights() {
        val t = r.todayRange(MONDAY, at(2026, 5, 25, 14, 32))
        assertTrue(t.start!!.contains("T00:00:00") && t.end!!.contains("T00:00:00"))
        assertTrue(!t.start!!.endsWith("Z"))
        assertEquals("2026-05-25T00:00:00.000-07:00", t.start)
    }

    @Test fun resetPeriodRanges() {
        assertNull(r.resetPeriodRange("never", MONDAY, now))
        val d = r.resetPeriodRange("daily", MONDAY, now)!!
        d.start!!.startsAt("2026-05-20T00:00:00"); d.end!!.startsAt("2026-05-21T00:00:00")
        val m = r.resetPeriodRange("monthly", MONDAY, now)!!
        m.start!!.startsAt("2026-05-01T00:00:00"); m.end!!.startsAt("2026-06-01T00:00:00")
        val y = r.resetPeriodRange("yearly", MONDAY, now)!!
        y.start!!.startsAt("2026-01-01T00:00:00"); y.end!!.startsAt("2027-01-01T00:00:00")
        val w = r.resetPeriodRange("weekly", MONDAY, now)!!
        w.start!!.startsAt("2026-05-18T00:00:00"); w.end!!.startsAt("2026-05-25T00:00:00")
        assertEquals("this week", Range.RESET_PERIOD_LABEL["weekly"])
        assertEquals("all time", Range.RESET_PERIOD_LABEL["never"])
    }

    @Test fun sums() {
        assertEquals(3.0, Range.sumValues(listOf(e(1, "x"), e(2.5, "x"), e(-0.5, "x"))), 0.0)
        val entries = listOf(
            e(1, "2026-05-19T12:00:00-07:00"), e(2, "2026-05-20T00:00:00-07:00"),
            e(4, "2026-05-20T23:59:00-07:00"), e(8, "2026-05-21T00:00:00-07:00"),
        )
        assertEquals(6.0, Range.sumInRange(entries, TimeRange("2026-05-20T00:00:00-07:00", "2026-05-21T00:00:00-07:00")), 0.0)
    }

    private val days = listOf(e(3, "2026-05-19T09:00:00"), e(5, "2026-05-19T18:00:00"), e(7, "2026-05-20T10:00:00"))

    @Test fun priorPeriodToDate() {
        assertEquals(Range.PriorPeriodStat("yesterday", 3.0), r.priorPeriodToDate(days, "daily", MONDAY, now))
        assertEquals(
            Range.PriorPeriodStat("last week", 12.0),
            r.priorPeriodToDate(listOf(e(3, "2026-05-13T09:00:00"), e(5, "2026-05-13T16:00:00"), e(9, "2026-05-11T08:00:00")), "weekly", MONDAY, now),
        )
        val older = days + e(1, "2026-04-02T09:00:00") + e(1, "2025-04-02T09:00:00")
        assertEquals("last month", r.priorPeriodToDate(older, "monthly", MONDAY, now)?.label)
        assertEquals("last year", r.priorPeriodToDate(older, "yearly", MONDAY, now)?.label)
        assertEquals(
            Range.PriorPeriodStat("last month", 4.0),
            r.priorPeriodToDate(listOf(e(4, "2026-02-27T09:00:00"), e(6, "2026-03-02T09:00:00")), "monthly", MONDAY, at(2026, 3, 31, 23)),
        )
        assertNull(r.priorPeriodToDate(days, "never", MONDAY, now))
        assertNull(r.priorPeriodToDate(emptyList(), "daily", MONDAY, now))
        assertNull(r.priorPeriodToDate(listOf(e(7, "2026-05-20T10:00:00")), "daily", MONDAY, now))
        assertEquals(Range.PriorPeriodStat("yesterday", 0.0), r.priorPeriodToDate(listOf(e(7, "2026-05-18T10:00:00")), "daily", MONDAY, now))
    }

    @Test fun windowStats() {
        val stats = r.windowStats(
            listOf(e(1, "2026-05-20T09:00:00"), e(2, "2026-05-04T09:00:00"), e(4, "2026-02-01T09:00:00"), e(8, "2025-06-01T09:00:00")),
            MONDAY, now,
        )
        assertEquals(listOf("week" to 1.0, "month" to 3.0, "year" to 7.0, "all-time" to 15.0), stats.map { it.key to it.value })
        assertEquals(
            listOf("month" to 0.0, "year" to 5.0, "all-time" to 8.0),
            r.windowStats(listOf(e(5, "2026-02-01T09:00:00"), e(3, "2025-06-01T09:00:00")), MONDAY, now).map { it.key to it.value },
        )
        assertEquals(listOf(Range.WindowStat("all-time", "all-time", 5.0)), r.windowStats(listOf(e(5, "2026-05-20T09:00:00")), MONDAY, now))
        assertEquals(listOf(Range.WindowStat("all-time", "all-time", 0.0)), r.windowStats(emptyList(), MONDAY, now))
    }

    @Test fun periodWindows() {
        val day7 = win(dsm = 420)
        val early = r.todayRange(day7, at(2026, 5, 25, 3, 30))
        early.start!!.startsAt("2026-05-24T07:00:00"); early.end!!.startsAt("2026-05-25T07:00:00")
        r.todayRange(day7, at(2026, 5, 25, 9)).start!!.startsAt("2026-05-25T07:00:00")

        val m8 = r.resetPeriodRange("monthly", win(msd = 8), at(2026, 5, 3, 12))!!
        m8.start!!.startsAt("2026-04-08T00:00:00"); m8.end!!.startsAt("2026-05-08T00:00:00")

        val opts = r.resetPeriodOptions("monthly", win(msd = 8), "2026-03-20T00:00:00", at(2026, 5, 20, 12))
        assertEquals(listOf("This month", "Last month", "Mar 2026"), opts.map { it.label })
        opts[0].range.start!!.startsAt("2026-05-08T00:00:00")
        opts[2].range.start!!.startsAt("2026-03-08T00:00:00")

        val fy = r.lastNBuckets(BucketPeriod.YEAR, 2, win(ysm = 4), at(2026, 2, 10))
        fy.start!!.startsAt("2024-04-01T00:00:00"); fy.end!!.startsAt("2026-04-01T00:00:00")

        val entries = listOf(e(3, "2026-05-03T12:00:00"), e(4, "2026-05-20T12:00:00"))
        val n = at(2026, 5, 25, 12)
        assertEquals(4.0, r.windowStats(entries, win(msd = 8), n).first { it.key == "month" }.value, 0.0)
        val calendar = r.windowStats(entries, MONDAY, n)
        assertNull(calendar.firstOrNull { it.key == "month" })
        assertEquals(7.0, calendar.first { it.key == "all-time" }.value, 0.0)
    }

    @Test fun offsetPeriodRange() {
        val d0 = r.offsetPeriodRange(BucketPeriod.DAY, MONDAY, 0, now)
        d0.start!!.startsAt("2026-05-20T00:00:00"); d0.end!!.startsAt("2026-05-21T00:00:00")
        r.offsetPeriodRange(BucketPeriod.DAY, MONDAY, 3, now).start!!.startsAt("2026-05-17T00:00:00")
        r.offsetPeriodRange(BucketPeriod.WEEK, MONDAY, 1, now).start!!.startsAt("2026-05-11T00:00:00")
        r.offsetPeriodRange(BucketPeriod.YEAR, MONDAY, 2, now).start!!.startsAt("2024-01-01T00:00:00")
        val feb = r.offsetPeriodRange(BucketPeriod.MONTH, MONDAY, 3, now)
        feb.start!!.startsAt("2026-02-01T00:00:00"); feb.end!!.startsAt("2026-03-01T00:00:00")
        val y7 = r.offsetPeriodRange(BucketPeriod.DAY, win(dsm = 420), 1, now)
        y7.start!!.startsAt("2026-05-19T07:00:00"); y7.end!!.startsAt("2026-05-20T07:00:00")
    }

    @Test fun windowProseLabel() {
        fun at(p: BucketPeriod, back: Int) = r.windowProseLabel(r.offsetPeriodRange(p, MONDAY, back, now).start!!, p, MONDAY, now)
        assertEquals("today", at(BucketPeriod.DAY, 0))
        assertEquals("yesterday", at(BucketPeriod.DAY, 1))
        assertEquals("this month", at(BucketPeriod.MONTH, 0))
        assertEquals("last year", at(BucketPeriod.YEAR, 1))
        assertEquals("on May 18", at(BucketPeriod.DAY, 2))
        assertEquals("in Feb 2026", at(BucketPeriod.MONTH, 3))
        assertEquals("in 2024", at(BucketPeriod.YEAR, 2))
        assertEquals("in the week of May 4", at(BucketPeriod.WEEK, 2))
        assertEquals("", r.windowProseLabel("not-a-date", BucketPeriod.DAY, MONDAY, now))
    }

    @Test fun periodRowLabel() {
        fun bucketOf(p: BucketPeriod, back: Int) = r.lastNBuckets(p, back + 1, MONDAY, now).start!!
        assertEquals("Today", r.periodRowLabel(bucketOf(BucketPeriod.DAY, 0), BucketPeriod.DAY, MONDAY, now))
        assertEquals("Yesterday", r.periodRowLabel(bucketOf(BucketPeriod.DAY, 1), BucketPeriod.DAY, MONDAY, now))
        assertEquals("This week", r.periodRowLabel(bucketOf(BucketPeriod.WEEK, 0), BucketPeriod.WEEK, MONDAY, now))
        assertEquals("Last week", r.periodRowLabel(bucketOf(BucketPeriod.WEEK, 1), BucketPeriod.WEEK, MONDAY, now))
        assertEquals("This month", r.periodRowLabel(bucketOf(BucketPeriod.MONTH, 0), BucketPeriod.MONTH, MONDAY, now))
        assertEquals("Last year", r.periodRowLabel(bucketOf(BucketPeriod.YEAR, 1), BucketPeriod.YEAR, MONDAY, now))
        assertEquals("Mar 2026", r.periodRowLabel(bucketOf(BucketPeriod.MONTH, 2), BucketPeriod.MONTH, MONDAY, now))
        assertEquals("2024", r.periodRowLabel(bucketOf(BucketPeriod.YEAR, 2), BucketPeriod.YEAR, MONDAY, now))
        r.periodRowLabel(bucketOf(BucketPeriod.WEEK, 3), BucketPeriod.WEEK, MONDAY, now).startsAt("Week of ")
        val sunday = win(ws = 0)
        val sundayStart = r.lastNBuckets(BucketPeriod.WEEK, 1, sunday, now).start!!
        assertEquals("This week", r.periodRowLabel(sundayStart, BucketPeriod.WEEK, sunday, now))
        r.periodRowLabel(sundayStart, BucketPeriod.WEEK, MONDAY, now).startsAt("Week of ")
        assertEquals("", r.periodRowLabel("not-a-date", BucketPeriod.DAY, MONDAY, now))
        // The stats service's UTC bucket starts read the same as local ones.
        assertEquals("Today", r.periodRowLabel("2026-05-20T07:00:00.000Z", BucketPeriod.DAY, MONDAY, now))
    }
}
