package io.github.chinmay28.countroster.core.ui

import io.github.chinmay28.countroster.core.backup.JsJson
import io.github.chinmay28.countroster.core.domain.BucketPeriod
import io.github.chinmay28.countroster.core.domain.Tracker
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Port of apps/web/src/lib/format.ts — how the web client writes numbers,
 * durations and dates — so the phone app reads like the web app. The cases
 * in format.test.ts are ported to `FormatTest`. Dates use en-US-shaped
 * patterns in the device locale (the browser's toLocaleString differs a
 * little per locale; this keeps one shape).
 */
object Format {
    val KIND_LABELS = linkedMapOf(
        "count" to "Count",
        "number" to "Number",
        "duration" to "Duration",
        "boolean" to "Yes / No",
        "choice" to "Choice",
    )

    /** The tracker form's "Reset every" choices; "snapshot" = reset_period 'never' + is_snapshot 1. */
    val RESET_PERIOD_OPTIONS = listOf(
        "never" to "Never (cumulative)",
        "daily" to "Day",
        "weekly" to "Week",
        "monthly" to "Month",
        "yearly" to "Year",
        "snapshot" to "Not applicable — snapshot stat",
    )

    val WEEK_START_OPTIONS = listOf(1 to "Monday", 0 to "Sunday")

    val MONTH_NAMES = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    /** 1 → "1st", 22 → "22nd". */
    fun ordinal(n: Int): String {
        val rem100 = n % 100
        if (rem100 in 11..13) return "${n}th"
        return when (n % 10) {
            1 -> "${n}st"
            2 -> "${n}nd"
            3 -> "${n}rd"
            else -> "${n}th"
        }
    }

    /** 420 → "07:00". */
    fun minuteToTimeInput(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

    /** "07:00" → 420; 0 if blank. */
    fun timeInputFromValue(value: String): Int {
        val parts = value.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return 0
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return h * 60 + m
    }

    /** 420 → "7:00 AM". */
    fun formatClockMinute(minute: Int, locale: Locale = Locale.US): String =
        LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern("h:mm a", locale))

    /** "Days 7:00 AM–6:59 AM · Weeks from Sunday · …", or the all-calendar sentence. */
    fun describePeriodWindow(dayStartMinute: Int, weekStart: Int, monthStartDay: Int, yearStartMonth: Int): String {
        val parts = mutableListOf<String>()
        if (dayStartMinute != 0) {
            val end = (dayStartMinute + 1439) % 1440
            parts += "Days ${formatClockMinute(dayStartMinute)}–${formatClockMinute(end)}"
        }
        if (weekStart != 1) parts += "Weeks from Sunday"
        if (monthStartDay != 1) parts += "Months from the ${ordinal(monthStartDay)}"
        if (yearStartMonth != 1) parts += "Years from ${MONTH_NAMES[yearStartMonth - 1]}"
        return if (parts.isEmpty()) "Calendar days, weeks, months and years" else parts.joinToString(" · ")
    }

    /** JavaScript's Math.round: halves round toward +∞. */
    fun jsRound(x: Double): Double = Math.floor(x + 0.5)

    /** Seconds as "1h 5m 3s". */
    fun formatDuration(totalSeconds: Double): String {
        val sign = if (totalSeconds < 0) "-" else ""
        var s = Math.abs(jsRound(totalSeconds)).toLong()
        val h = s / 3600
        s -= h * 3600
        val m = s / 60
        s -= m * 60
        val parts = mutableListOf<String>()
        if (h != 0L) parts += "${h}h"
        if (m != 0L) parts += "${m}m"
        if (s != 0L || parts.isEmpty()) parts += "${s}s"
        return sign + parts.joinToString(" ")
    }

    /** "$", "€", "£" … — written before the number with no space. */
    fun isCurrencyUnit(unit: String): Boolean =
        unit.isNotEmpty() && unit.codePoints().allMatch { Character.getType(it) == Character.CURRENCY_SYMBOL.toInt() }

    fun round2(x: Double) = jsRound(x * 100) / 100

    /** JS String(number). */
    fun num(x: Double): String = JsJson.numberString(x)

    /** en-US toLocaleString with at most 2 fraction digits: 1981284 → "1,981,284". */
    fun grouped(abs: Double): String {
        val s = num(round2(abs))
        if (s.contains('e')) return s
        val intPart = s.substringBefore('.')
        val frac = s.substringAfter('.', "")
        val withCommas = intPart.reversed().chunked(3).joinToString(",").reversed()
        return if (frac.isEmpty()) withCommas else "$withCommas.$frac"
    }

    /** Two decimals at most, no trailing zeros, the unit after (or a currency before). */
    fun formatNumber(value: Double, unit: String? = null): String {
        val rounded = round2(value)
        if (unit.isNullOrEmpty()) return num(rounded)
        if (isCurrencyUnit(unit)) {
            val n = grouped(Math.abs(rounded))
            return if (rounded < 0) "-$unit$n" else "$unit$n"
        }
        return "${num(rounded)} $unit"
    }

    /** A value the way its tracker kind wants to be seen. */
    fun formatValue(tracker: Tracker, value: Double): String = when (tracker.kind) {
        "duration" -> formatDuration(value)
        "boolean" -> if (value != 0.0) "Yes" else "No"
        else -> formatNumber(value, tracker.unit)
    }

    private fun local(iso: String, zone: ZoneId): LocalDateTime? = try {
        OffsetDateTime.parse(iso).atZoneSameInstant(zone).toLocalDateTime()
    } catch (_: Exception) {
        null
    }

    private fun pattern(p: String, locale: Locale) = DateTimeFormatter.ofPattern(p, locale)

    /** "May 25, 2026, 2:32 PM". */
    fun formatDateTime(iso: String, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        local(iso, zone)?.format(pattern("MMM d, yyyy, h:mm a", locale)) ?: iso

    /** "May 25, 2026". */
    fun formatDate(iso: String, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        local(iso, zone)?.format(pattern("MMM d, yyyy", locale)) ?: iso

    /** When an entry happened, scaled to the window it is listed in. */
    fun formatWithin(
        iso: String, period: BucketPeriod,
        zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault(),
    ): String {
        val d = local(iso, zone) ?: return iso
        return when (period) {
            BucketPeriod.DAY -> d.format(pattern("h:mm a", locale))
            BucketPeriod.WEEK -> d.format(pattern("EEE h:mm a", locale))
            BucketPeriod.MONTH -> d.format(pattern("MMM d, h:mm a", locale))
            BucketPeriod.YEAR -> d.format(pattern("MMM d", locale))
        }
    }

    /** "just now", "12m ago", "3h ago", "Yesterday", "3d ago", then the date. */
    fun formatRelativeTime(iso: String, now: Instant, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val d = try { OffsetDateTime.parse(iso).toInstant() } catch (_: Exception) { return iso }
        val minutes = Math.floorDiv(now.toEpochMilli() - d.toEpochMilli(), 60_000L)
        if (minutes < 1) return "just now"
        if (minutes < 60) return "${minutes}m ago"
        val hours = minutes / 60
        if (hours < 24) return "${hours}h ago"
        val days = hours / 24
        if (days == 1L) return "Yesterday"
        if (days < 7) return "${days}d ago"
        return formatDate(iso, zone, locale)
    }

    /** An ISO timestamp as a local "yyyy-MM-ddTHH:mm" (what a date/time picker edits). */
    fun toDatetimeLocalValue(iso: String, zone: ZoneId = ZoneId.systemDefault()): String =
        local(iso, zone)?.let { "%04d-%02d-%02dT%02d:%02d".format(it.year, it.monthValue, it.dayOfMonth, it.hour, it.minute) } ?: ""

    /** A local "yyyy-MM-ddTHH:mm" back to ISO 8601 with the local offset (never "Z"). */
    fun fromDatetimeLocalValue(local: String, zone: ZoneId = ZoneId.systemDefault()): String {
        val ldt = LocalDateTime.parse(if (local.length == 16) "$local:00" else local)
        return io.github.chinmay28.countroster.core.domain.TimeUtil.toLocalISO(ldt.atZone(zone))
    }

    /** "Today", "Yesterday", "Tue, Jun 9" or with the year when it isn't this one. */
    fun dateLabel(date: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String = when {
        date.isEqual(today) -> "Today"
        date.isEqual(today.minusDays(1)) -> "Yesterday"
        else -> date.format(pattern(if (date.year != today.year) "EEE, MMM d, yyyy" else "EEE, MMM d", locale))
    }

    /** "Today, 1:15 AM" for a local date-time value. */
    fun datetimeInputLabel(value: LocalDateTime, today: LocalDate, locale: Locale = Locale.getDefault()): String =
        "${dateLabel(value.toLocalDate(), today, locale)}, ${value.format(pattern("h:mm a", locale))}"
}
