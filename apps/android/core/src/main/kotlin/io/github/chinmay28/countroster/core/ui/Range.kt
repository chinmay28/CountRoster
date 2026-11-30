package io.github.chinmay28.countroster.core.ui

import io.github.chinmay28.countroster.core.domain.BucketPeriod
import io.github.chinmay28.countroster.core.domain.Entry
import io.github.chinmay28.countroster.core.domain.PeriodWindow
import io.github.chinmay28.countroster.core.domain.Periods
import io.github.chinmay28.countroster.core.domain.TimeRange
import io.github.chinmay28.countroster.core.domain.TimeUtil
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Port of apps/web/src/lib/range.ts: the windows a tracker's numbers are read
 * over — today / this week / …, stepping back a window at a time, the
 * windowed breakdown, the pace comparison. Boundaries come from [Periods],
 * the same bucketing the stats service uses, so the two always agree.
 */
class Range(private val zone: ZoneId, private val locale: Locale = Locale.getDefault()) {

    private fun start(now: Instant, p: BucketPeriod, w: PeriodWindow) = Periods.bucketStart(now, p, w, zone)
    private fun end(t: ZonedDateTime, p: BucketPeriod, w: PeriodWindow) = Periods.bucketEnd(t.toInstant(), p, w, zone)
    private fun iso(t: ZonedDateTime) = TimeUtil.toLocalISO(t)
    private fun prev(t: ZonedDateTime, p: BucketPeriod, w: PeriodWindow) = start(t.toInstant().minusMillis(1), p, w)

    fun currentPeriodRange(period: BucketPeriod, w: PeriodWindow, now: Instant): TimeRange =
        offsetPeriodRange(period, w, 0, now)

    /** The bucket [offset] steps before the current one (0 = in progress). */
    fun offsetPeriodRange(period: BucketPeriod, w: PeriodWindow, offset: Int, now: Instant): TimeRange {
        var s = start(now, period, w)
        repeat(offset) { s = prev(s, period, w) }
        return TimeRange(iso(s), iso(end(s, period, w)))
    }

    fun todayRange(w: PeriodWindow, now: Instant) = currentPeriodRange(BucketPeriod.DAY, w, now)

    /** The current reset window; null for 'never' (all-time). */
    fun resetPeriodRange(resetPeriod: String, w: PeriodWindow, now: Instant): TimeRange? {
        val p = RESET_TO_BUCKET[resetPeriod] ?: return null
        return currentPeriodRange(p, w, now)
    }

    /** One windowed total in the summary breakdown. */
    data class WindowStat(val key: String, val label: String, val value: Double)

    /** This week / month / year / all-time, narrower windows equal to the next broader one dropped. */
    fun windowStats(entries: List<Entry>, w: PeriodWindow, now: Instant): List<WindowStat> {
        val ordered = listOf(
            BucketPeriod.WEEK to "this week",
            BucketPeriod.MONTH to "this month",
            BucketPeriod.YEAR to "this year",
        ).map { (p, label) -> WindowStat(p.wire, label, sumInRange(entries, currentPeriodRange(p, w, now))) } +
            WindowStat("all-time", "all-time", sumValues(entries))
        return ordered.filterIndexed { i, stat -> i == ordered.size - 1 || stat.value != ordered[i + 1].value }
    }

    data class PriorPeriodStat(val label: String, val value: Double)

    /** What the previous reset period had reached by the same point; null when nothing compares. */
    fun priorPeriodToDate(entries: List<Entry>, resetPeriod: String, w: PeriodWindow, now: Instant): PriorPeriodStat? {
        val period = RESET_TO_BUCKET[resetPeriod] ?: return null
        val s = start(now, period, w)
        if (entries.none { instant(it.occurredAt)?.isBefore(s.toInstant()) == true }) return null
        val priorStart = prev(s, period, w)
        val priorEnd = end(priorStart, period, w)
        val cutoff = minOf(
            priorStart.toInstant().toEpochMilli() + (now.toEpochMilli() - s.toInstant().toEpochMilli()),
            priorEnd.toInstant().toEpochMilli(),
        )
        return PriorPeriodStat(
            PRIOR_PERIOD_LABEL.getValue(period),
            sumInRange(entries, TimeRange(iso(priorStart), TimeUtil.toLocalISO(Instant.ofEpochMilli(cutoff), zone))),
        )
    }

    /** All-time high and low for a snapshot tracker; empty with no entries. */
    fun snapshotStats(entries: List<Entry>): List<WindowStat> {
        if (entries.isEmpty()) return emptyList()
        return listOf(
            WindowStat("all-time-high", "all-time high", entries.maxOf { it.value }),
            WindowStat("all-time-low", "all-time low", entries.minOf { it.value }),
        )
    }

    data class PeriodOption(val value: String, val label: String, val range: TimeRange)

    /** The current reset window, the previous one, then dated ones back to [earliest]; newest first. */
    fun resetPeriodOptions(resetPeriod: String, w: PeriodWindow, earliest: String?, now: Instant, max: Int = 120): List<PeriodOption> {
        val period = RESET_TO_BUCKET[resetPeriod] ?: return emptyList()
        val earliestAt = earliest?.let(::instant) ?: return emptyList()
        val (current, previous) = RELATIVE_LABELS.getValue(period)
        val options = mutableListOf<PeriodOption>()
        var s = start(now, period, w)
        while (options.size < max) {
            val e = end(s, period, w)
            val label = when (options.size) {
                0 -> current
                1 -> previous
                else -> bucketDateLabel(s, period, now)
            }
            options += PeriodOption(iso(s), label, TimeRange(iso(s), iso(e)))
            if (!s.toInstant().isAfter(earliestAt)) break
            s = prev(s, period, w)
        }
        return options
    }

    fun currentPeriodLabel(period: BucketPeriod) = RELATIVE_LABELS.getValue(period).first

    /** "Today" / "Yesterday" / "This week" for the two newest buckets, a date otherwise. */
    fun periodRowLabel(start: String, period: BucketPeriod, w: PeriodWindow, now: Instant): String {
        val s = instant(start) ?: return ""
        val (current, previous) = RELATIVE_LABELS.getValue(period)
        val currentStart = start(now, period, w)
        if (s.compareTo(currentStart.toInstant()) == 0) return current
        if (s.compareTo(prev(currentStart, period, w).toInstant()) == 0) return previous
        return bucketDateLabel(s.atZone(zone), period, now)
    }

    /** How a window reads inside a sentence: "today", "on May 18", "in the week of May 11". */
    fun windowProseLabel(start: String, period: BucketPeriod, w: PeriodWindow, now: Instant): String {
        val label = periodRowLabel(start, period, w, now)
        val (current, previous) = RELATIVE_LABELS.getValue(period)
        if (label == current || label == previous) return label.lowercase()
        if (label.isEmpty()) return ""
        if (period == BucketPeriod.DAY) return "on $label"
        if (period == BucketPeriod.WEEK) return "in the " + label[0].lowercaseChar() + label.substring(1)
        return "in $label"
    }

    /** The [start, end) of the most recent [count] buckets, the in-progress one included. */
    fun lastNBuckets(period: BucketPeriod, count: Int, w: PeriodWindow, now: Instant): TimeRange {
        val e = Periods.bucketEnd(now, period, w, zone)
        var s = start(now, period, w)
        for (i in 1 until count) s = prev(s, period, w)
        return TimeRange(iso(s), iso(e))
    }

    private fun bucketDateLabel(start: ZonedDateTime, period: BucketPeriod, now: Instant): String {
        val sameYear = start.year == now.atZone(zone).year
        fun f(p: String) = start.format(DateTimeFormatter.ofPattern(p, locale))
        return when (period) {
            BucketPeriod.YEAR -> start.year.toString()
            BucketPeriod.MONTH -> f("MMM yyyy")
            BucketPeriod.WEEK -> "Week of " + f(if (sameYear) "MMM d" else "MMM d, yyyy")
            BucketPeriod.DAY -> f(if (sameYear) "MMM d" else "MMM d, yyyy")
        }
    }

    companion object {
        val RESET_TO_BUCKET = mapOf(
            "daily" to BucketPeriod.DAY,
            "weekly" to BucketPeriod.WEEK,
            "monthly" to BucketPeriod.MONTH,
            "yearly" to BucketPeriod.YEAR,
        )

        val RESET_PERIOD_LABEL = mapOf(
            "never" to "all time",
            "daily" to "today",
            "weekly" to "this week",
            "monthly" to "this month",
            "yearly" to "this year",
        )

        val PERIOD_NOUN = mapOf(
            BucketPeriod.DAY to "day", BucketPeriod.WEEK to "week",
            BucketPeriod.MONTH to "month", BucketPeriod.YEAR to "year",
        )

        private val PRIOR_PERIOD_LABEL = mapOf(
            BucketPeriod.DAY to "yesterday", BucketPeriod.WEEK to "last week",
            BucketPeriod.MONTH to "last month", BucketPeriod.YEAR to "last year",
        )

        private val RELATIVE_LABELS = mapOf(
            BucketPeriod.DAY to ("Today" to "Yesterday"),
            BucketPeriod.WEEK to ("This week" to "Last week"),
            BucketPeriod.MONTH to ("This month" to "Last month"),
            BucketPeriod.YEAR to ("This year" to "Last year"),
        )

        /** A tracker that never resets has no window; months are the readable default. */
        fun periodForReset(resetPeriod: String): BucketPeriod = RESET_TO_BUCKET[resetPeriod] ?: BucketPeriod.MONTH

        fun instant(iso: String): Instant? = TimeUtil.parseInstant(iso)?.toInstant()

        fun sumValues(rows: List<Entry>) = rows.sumOf { it.value }

        fun filterInRange(entries: List<Entry>, range: TimeRange): List<Entry> {
            val s = range.start?.let(::instant)
            val e = range.end?.let(::instant)
            return entries.filter {
                val t = instant(it.occurredAt) ?: return@filter false
                (s == null || !t.isBefore(s)) && (e == null || t.isBefore(e))
            }
        }

        fun sumInRange(entries: List<Entry>, range: TimeRange) = sumValues(filterInRange(entries, range))

        /** A snapshot's current value: its newest reading (entries are oldest-first). */
        fun latestValue(entries: List<Entry>) = entries.lastOrNull()?.value ?: 0.0

        @Suppress("unused")
        private fun parse(iso: String): OffsetDateTime? = TimeUtil.parseInstant(iso)
    }
}
