package io.github.chinmay28.countroster.core.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Period bucketing, ported **exactly** from server/internal/core/periods.go
 * (itself a port of aggregations/periods.ts). Host-local-time math in [zone]
 * — the device's zone in the app, as the server uses its own — honoring the
 * tracker's period window. `PeriodsTest` carries the Go suite's cases.
 *
 * Go's `time.Date` normalizes out-of-range components (month 0 is last
 * December, day 0 the previous month's last day); [at] reproduces that by
 * normalizing the month first and then adding days, as Go does.
 */
enum class BucketPeriod(val wire: String) {
    DAY("day"), WEEK("week"), MONTH("month"), YEAR("year");

    companion object {
        fun of(s: String): BucketPeriod? = entries.firstOrNull { it.wire == s }
    }
}

data class PeriodWindow(
    /** Minutes after local midnight a day begins (420 = 7:00 AM → 6:59 AM). */
    val dayStartMinute: Int,
    /** 0 = Sunday, 1 = Monday. */
    val weekStart: Int,
    /** 1..28; also the day a year begins on. */
    val monthStartDay: Int,
    /** 1..12. */
    val yearStartMonth: Int,
) {
    companion object {
        val DEFAULT = PeriodWindow(0, 1, 1, 1)

        /** Out-of-range components fall back to the calendar default. */
        fun of(dayStartMinute: Int, weekStart: Int, monthStartDay: Int, yearStartMonth: Int) = PeriodWindow(
            dayStartMinute = if (dayStartMinute in 0..1439) dayStartMinute else DEFAULT.dayStartMinute,
            weekStart = if (weekStart == 0 || weekStart == 1) weekStart else DEFAULT.weekStart,
            monthStartDay = if (monthStartDay in 1..28) monthStartDay else DEFAULT.monthStartDay,
            yearStartMonth = if (yearStartMonth in 1..12) yearStartMonth else DEFAULT.yearStartMonth,
        )

        /** A tracker's window; a missing tracker buckets by the plain calendar. */
        fun of(t: Tracker?): PeriodWindow =
            if (t == null) DEFAULT else of(t.dayStartMinute, t.weekStart, t.monthStartDay, t.yearStartMonth)
    }
}

object Periods {
    /** Go's `time.Date(y, m, d, 0, dayStartMinute, 0, 0, Local)`, normalization included. */
    fun at(w: PeriodWindow, y: Int, m: Int, d: Int, zone: ZoneId): ZonedDateTime {
        val date = LocalDate.of(y, 1, 1).plusMonths((m - 1).toLong()).plusDays((d - 1).toLong())
        return ZonedDateTime.of(date.atStartOfDay().plusMinutes(w.dayStartMinute.toLong()), zone)
    }

    /** The start of the *logical* day containing [instant]. */
    fun dayStart(w: PeriodWindow, instant: Instant, zone: ZoneId): ZonedDateTime {
        val l = instant.atZone(zone)
        var d = l.dayOfMonth
        if (l.hour * 60 + l.minute < w.dayStartMinute) d--
        return at(w, l.year, l.monthValue, d, zone)
    }

    fun bucketStart(instant: Instant, period: BucketPeriod, w: PeriodWindow, zone: ZoneId): ZonedDateTime {
        val day = dayStart(w, instant, zone)
        val y = day.year
        var m = day.monthValue
        val d = day.dayOfMonth
        return when (period) {
            BucketPeriod.DAY -> day
            BucketPeriod.WEEK -> {
                val dow = goWeekday(day.dayOfWeek)
                val diff = (dow - w.weekStart + 7) % 7
                at(w, y, m, d - diff, zone)
            }
            BucketPeriod.MONTH -> {
                if (d < w.monthStartDay) m--
                at(w, y, m, w.monthStartDay, zone)
            }
            BucketPeriod.YEAR -> {
                var start = at(w, y, w.yearStartMonth, w.monthStartDay, zone)
                if (day.toInstant().isBefore(start.toInstant())) {
                    start = at(w, y - 1, w.yearStartMonth, w.monthStartDay, zone)
                }
                start
            }
        }
    }

    fun bucketEnd(instant: Instant, period: BucketPeriod, w: PeriodWindow, zone: ZoneId): ZonedDateTime {
        val start = bucketStart(instant, period, w, zone)
        val y = start.year
        val m = start.monthValue
        val d = start.dayOfMonth
        return when (period) {
            BucketPeriod.DAY -> at(w, y, m, d + 1, zone)
            BucketPeriod.WEEK -> at(w, y, m, d + 7, zone)
            BucketPeriod.MONTH -> at(w, y, m + 1, d, zone)
            BucketPeriod.YEAR -> at(w, y + 1, m, d, zone)
        }
    }

    /** "2026-05-25", "2026-W21", "2026-05", "2026" — named for the date the bucket opens on. */
    fun bucketLabel(start: ZonedDateTime, period: BucketPeriod, zone: ZoneId): String {
        val l = start.withZoneSameInstant(zone)
        val yyyy = "%04d".format(l.year)
        return when (period) {
            BucketPeriod.DAY -> "$yyyy-%02d-%02d".format(l.monthValue, l.dayOfMonth)
            BucketPeriod.WEEK -> "$yyyy-W%02d".format(isoWeekNumber(l.toLocalDate()))
            BucketPeriod.MONTH -> "$yyyy-%02d".format(l.monthValue)
            BucketPeriod.YEAR -> yyyy
        }
    }

    /** The TS helper's ISO week (1..53), from the local calendar date — quirks included. */
    fun isoWeekNumber(date: LocalDate): Int {
        var day = goWeekday(date.dayOfWeek)
        if (day == 0) day = 7
        val thursday = date.plusDays((4 - day).toLong())
        val yearStart = LocalDate.of(thursday.year, 1, 1)
        val days = thursday.toEpochDay() - yearStart.toEpochDay()
        return ((days + 1 + 6) / 7).toInt()
    }

    /** Go's Weekday: 0 = Sunday … 6 = Saturday. */
    private fun goWeekday(d: DayOfWeek): Int = d.value % 7
}
