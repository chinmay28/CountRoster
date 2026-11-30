package io.github.chinmay28.countroster.core.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Port of server/internal/timeutil. Persisted timestamps are ISO 8601 with
 * the *local* offset (never UTC "Z"): the offset is what lets period
 * bucketing answer "what day was this in the user's local time".
 */
fun interface Clock {
    fun nowISO(): String
}

/** Wall time in [zone] (the device's zone in the app). */
class SystemClock(private val zone: () -> ZoneId = { ZoneId.systemDefault() }) : Clock {
    override fun nowISO(): String = TimeUtil.toLocalISO(ZonedDateTime.now(zone()))
}

/** A clock pinned at an ISO instant tests can move. */
class FixedClock(var iso: String) : Clock {
    override fun nowISO(): String = iso
}

object TimeUtil {
    private val localIso = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSxxx")
    private val utcIso = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")

    private val withOffset =
        Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?(Z|[+-]\d{2}:\d{2})$""")
    private val dateOnly = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val noOffset = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?$""")

    /** "2026-05-25T14:32:00.123-07:00" — byte-identical to the Go and TS toLocalISO. */
    fun toLocalISO(t: ZonedDateTime): String = localIso.format(t)
    fun toLocalISO(t: OffsetDateTime): String = localIso.format(t)
    fun toLocalISO(t: Instant, zone: ZoneId): String = localIso.format(t.atZone(zone))

    /** JavaScript's toISOString(): milliseconds, always UTC "Z". */
    fun toUTCISO(t: Instant): String = utcIso.format(t.atOffset(ZoneOffset.UTC))

    /**
     * ParseInstant: full timestamps with an offset or "Z" (the offset is kept,
     * so a caller can read the wall clock it was written in), bare dates as
     * UTC midnight, and offset-less timestamps as local time in [zone].
     */
    fun parseInstant(s: String, zone: ZoneId = ZoneId.systemDefault()): OffsetDateTime? = try {
        when {
            withOffset.matches(s) -> OffsetDateTime.parse(s)
            dateOnly.matches(s) -> LocalDate.parse(s).atStartOfDay().atOffset(ZoneOffset.UTC)
            noOffset.matches(s) -> LocalDateTime.parse(s).atZone(zone).toOffsetDateTime()
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}
