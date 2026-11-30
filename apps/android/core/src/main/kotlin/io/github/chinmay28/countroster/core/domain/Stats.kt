package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.db.Row
import io.github.chinmay28.countroster.core.db.Storage
import io.github.chinmay28.countroster.core.db.asDouble
import io.github.chinmay28.countroster.core.db.asInt
import io.github.chinmay28.countroster.core.db.asNullStr
import io.github.chinmay28.countroster.core.db.asStr
import java.time.LocalDate
import java.time.ZoneId

/** Port of server/internal/core/stats.go — SQL and arithmetic unchanged. */
class StatsService internal constructor(
    private val st: Storage,
    private val clock: Clock,
    private val zone: () -> ZoneId,
) {
    private fun getTracker(id: String): Tracker? =
        st.query("SELECT * FROM trackers WHERE id = ?", id).firstOrNull()?.let(::trackerFromRow)

    /** Sums entry values into period buckets spanning [start, end); gaps are zero-filled. */
    fun bucket(trackerId: String, start: String, end: String, period: BucketPeriod): List<StatBucket> {
        val z = zone()
        val tracker = getTracker(trackerId)
        val window = PeriodWindow.of(tracker)
        val isSnapshot = tracker != null && tracker.isSnapshot == 1
        val source = effectiveEntrySource(st, trackerId)
        val entries = st.query(
            """SELECT occurred_at, value FROM ${source.sql}
        WHERE julianday(occurred_at) >= julianday(?)
          AND julianday(occurred_at) < julianday(?)
        ORDER BY occurred_at ASC""",
            *(source.params + listOf(start, end)).toTypedArray(),
        )
        val startInstant = TimeUtil.parseInstant(start, z)?.toInstant()
            ?: throw ValidationError(listOf(Issue("invalid_string", listOf("start"), "Invalid datetime")))
        val rangeEnd = TimeUtil.parseInstant(end, z)?.toInstant()
            ?: throw ValidationError(listOf(Issue("invalid_string", listOf("end"), "Invalid datetime")))

        val buckets = mutableListOf<StatBucket>()
        val index = HashMap<String, Int>()
        var cursor = Periods.bucketStart(startInstant, period, window, z)
        while (cursor.toInstant().isBefore(rangeEnd)) {
            val bEnd = Periods.bucketEnd(cursor.toInstant(), period, window, z)
            val label = Periods.bucketLabel(cursor, period, z)
            buckets += StatBucket(
                start = TimeUtil.toUTCISO(cursor.toInstant()),
                end = TimeUtil.toUTCISO(bEnd.toInstant()),
                label = label,
            )
            index[label] = buckets.size - 1
            cursor = bEnd
        }

        for (e in entries) {
            val occurred = TimeUtil.parseInstant(e["occurred_at"].asStr(), z)?.toInstant() ?: continue
            val label = Periods.bucketLabel(Periods.bucketStart(occurred, period, window, z), period, z)
            val b = index[label]?.let { buckets[it] } ?: continue
            val value = e["value"].asDouble()
            if (isSnapshot) b.value = value else b.value += value
            if (b.count == 0 || value < b.min) b.min = value
            if (b.count == 0 || value > b.max) b.max = value
            b.count++
        }

        if (isSnapshot) {
            val prior = st.query(
                """SELECT value FROM ${source.sql}
          WHERE julianday(occurred_at) < julianday(?)
          ORDER BY julianday(occurred_at) DESC, id DESC LIMIT 1""",
                *(source.params + listOf(start)).toTypedArray(),
            )
            var carry: Double? = prior.firstOrNull()?.get("value")?.asDouble()
            for (b in buckets) {
                if (b.count > 0) carry = b.value else if (carry != null) b.value = carry
            }
        }
        for (b in buckets) {
            if (b.count == 0) {
                b.min = b.value
                b.max = b.value
            }
        }
        return buckets
    }

    /** The consecutive-day logging streak, in the tracker's own day window. */
    fun streakFor(trackerId: String): Streak {
        val window = PeriodWindow.of(getTracker(trackerId))
        val source = effectiveEntrySource(st, trackerId)
        val rows = st.query(
            """SELECT DISTINCT date(substr(occurred_at, 1, 19), ?) AS occurred_at
         FROM ${source.sql}
        ORDER BY occurred_at ASC""",
            *(listOf<Any?>(minuteModifier(window.dayStartMinute)) + source.params).toTypedArray(),
        )
        val days = rows.map { it["occurred_at"].asStr() }
        if (days.isEmpty()) return Streak(0, 0)
        val present = days.toHashSet()

        var longest = 1
        var run = 1
        for (i in 1 until days.size) {
            run = if (addDays(days[i - 1], 1) == days[i]) run + 1 else 1
            if (run > longest) longest = run
        }

        val today = shiftBackDays(clock.nowISO(), window.dayStartMinute)
        val anchor = when {
            today in present -> today
            addDays(today, -1) in present -> addDays(today, -1)
            else -> ""
        }
        var current = 0
        if (anchor != "") {
            var day = anchor
            while (day in present) {
                current++
                day = addDays(day, -1)
            }
        }
        return Streak(current, longest)
    }

    /** Progress toward the target within the current reset period (or as of [at]). */
    fun targetProgressFor(trackerId: String, at: String = ""): TargetProgress {
        val z = zone()
        val tracker = getTracker(trackerId) ?: return TargetProgress(null, 0.0, null)
        val target = tracker.target
        val instant = TimeUtil.parseInstant(at.ifEmpty { clock.nowISO() }, z)?.toInstant()
            ?: throw ValidationError(listOf(Issue("invalid_string", listOf("at"), "Invalid datetime")))
        val source = effectiveEntrySource(st, trackerId)

        if (tracker.isSnapshot == 1) {
            val rows = st.query(
                """SELECT value FROM ${source.sql}
          ORDER BY occurred_at DESC, id DESC LIMIT 1""",
                *source.params.toTypedArray(),
            )
            val current = rows.firstOrNull()?.get("value").asDouble()
            return TargetProgress(target, current, ratioFor(target, current))
        }

        val params = source.params.toMutableList()
        var whereSql = ""
        if (tracker.resetPeriod != "never") {
            val period = RESET_TO_PERIOD.getValue(tracker.resetPeriod)
            whereSql = " WHERE julianday(occurred_at) >= julianday(?)" +
                " AND julianday(occurred_at) < julianday(?)"
            val window = PeriodWindow.of(tracker)
            params += TimeUtil.toUTCISO(Periods.bucketStart(instant, period, window, z).toInstant())
            params += TimeUtil.toUTCISO(Periods.bucketEnd(instant, period, window, z).toInstant())
        }
        val rows = st.query("SELECT SUM(value) AS total FROM ${source.sql}$whereSql", *params.toTypedArray())
        val current = rows.firstOrNull()?.get("total")?.asDouble() ?: 0.0
        return TargetProgress(target, current, ratioFor(target, current))
    }

    /** How a derived tracker's total splits across its sources, in derivation order. */
    fun composition(trackerId: String, range: TimeRange = TimeRange()): List<CompositionSlice> {
        val tracker = getTracker(trackerId)
        if (tracker != null && tracker.isSnapshot == 1) return snapshotComposition(trackerId, range)
        val on = mutableListOf("e.tracker_id = l.source_id")
        val params = mutableListOf<Any?>()
        if (!range.start.isNullOrEmpty()) {
            on += "julianday(e.occurred_at) >= julianday(?)"
            params += range.start
        }
        if (!range.end.isNullOrEmpty()) {
            on += "julianday(e.occurred_at) < julianday(?)"
            params += range.end
        }
        params += trackerId
        return slices(
            st.query(
                """SELECT l.source_id AS source_id,
              s.name AS name,
              s.color AS color,
              l.coefficient AS coefficient,
              COALESCE(l.coefficient * SUM(e.value), 0) AS total,
              COUNT(e.id) AS count
         FROM tracker_links l
         JOIN trackers s ON s.id = l.source_id
         LEFT JOIN entries e ON ${on.joinToString(" AND ")}
        WHERE l.tracker_id = ?
        GROUP BY l.id
        ORDER BY l.sort_order ASC, l.created_at ASC""",
                *params.toTypedArray(),
            ),
        )
    }

    private fun snapshotComposition(trackerId: String, range: TimeRange): List<CompositionSlice> {
        val levelWhere = mutableListOf("e.tracker_id = l.source_id")
        val countWhere = mutableListOf("e.tracker_id = l.source_id")
        val params = mutableListOf<Any?>()
        if (!range.end.isNullOrEmpty()) {
            levelWhere += "julianday(e.occurred_at) < julianday(?)"
            params += range.end
        }
        if (!range.start.isNullOrEmpty()) {
            countWhere += "julianday(e.occurred_at) >= julianday(?)"
            params += range.start
        }
        if (!range.end.isNullOrEmpty()) {
            countWhere += "julianday(e.occurred_at) < julianday(?)"
            params += range.end
        }
        params += trackerId
        return slices(
            st.query(
                """SELECT l.source_id AS source_id,
              s.name AS name,
              s.color AS color,
              l.coefficient AS coefficient,
              COALESCE(l.coefficient * (
                SELECT e.value FROM entries e
                 WHERE ${levelWhere.joinToString(" AND ")}
                 ORDER BY julianday(e.occurred_at) DESC, e.id DESC LIMIT 1
              ), 0) AS total,
              (SELECT COUNT(*) FROM entries e
                WHERE ${countWhere.joinToString(" AND ")}) AS count
         FROM tracker_links l
         JOIN trackers s ON s.id = l.source_id
        WHERE l.tracker_id = ?
        ORDER BY l.sort_order ASC, l.created_at ASC""",
                *params.toTypedArray(),
            ),
        )
    }

    /** A tracker's total split across one custom field's answers; "Not set" last. */
    fun fieldBreakdown(trackerId: String, fieldId: String, range: TimeRange = TimeRange()): List<FieldBreakdownSlice> {
        val rows = st.query("SELECT id, kind FROM tracker_fields WHERE id = ? AND tracker_id = ?", fieldId, trackerId)
        if (rows.isEmpty()) throw NotFoundError("Tracker field", fieldId)
        val kind = rows[0]["kind"].asStr()
        if (kind == "number") {
            throw ValidationError(
                listOf(
                    Issue(
                        "invalid_enum_value", listOf("field_id"),
                        "A number field has no distinct answers to break down; chart it instead.",
                    ),
                ),
            )
        }
        val where = mutableListOf("e.tracker_id = ?")
        val params = mutableListOf<Any?>(fieldId, trackerId)
        if (!range.start.isNullOrEmpty()) {
            where += "julianday(e.occurred_at) >= julianday(?)"
            params += range.start
        }
        if (!range.end.isNullOrEmpty()) {
            where += "julianday(e.occurred_at) < julianday(?)"
            params += range.end
        }
        val agg = st.query(
            """SELECT v.option_id AS option_id,
            v.number_value AS number_value,
            v.text_value AS text_value,
            COALESCE(SUM(e.value), 0) AS total,
            COUNT(e.id) AS count
       FROM entries e
       LEFT JOIN entry_field_values v
         ON v.entry_id = e.id AND v.field_id = ?
      WHERE ${where.joinToString(" AND ")}
      GROUP BY v.option_id, v.number_value, v.text_value""",
            *params.toTypedArray(),
        )

        val byKey = LinkedHashMap<String, Pair<Double, Int>>()
        var unsetTotal = 0.0
        var unsetCount = 0
        for (row in agg) {
            val total = row["total"].asDouble()
            val count = row["count"].asInt()
            val key = when {
                row["option_id"] != null -> row["option_id"].asStr()
                row["number_value"] != null -> if (row["number_value"].asDouble() != 0.0) "1" else "0"
                row["text_value"] != null -> row["text_value"].asStr()
                else -> {
                    unsetTotal += total
                    unsetCount += count
                    continue
                }
            }
            val prev = byKey[key] ?: (0.0 to 0)
            byKey[key] = (prev.first + total) to (prev.second + count)
        }

        val out = mutableListOf<FieldBreakdownSlice>()
        fun append(key: String, label: String, color: String?) {
            val b = byKey[key] ?: (0.0 to 0)
            out += FieldBreakdownSlice(fieldId, key, label, color, b.first, b.second)
            byKey.remove(key)
        }
        when (kind) {
            "choice" -> for (o in st.query(
                """SELECT id, label, color FROM tracker_field_options WHERE field_id = ?
        ORDER BY sort_order ASC, id ASC""",
                fieldId,
            )) {
                append(o["id"].asStr(), o["label"].asStr(), o["color"].asNullStr())
            }
            "flag" -> {
                append("1", "Yes", null)
                append("0", "No", null)
            }
            "text" -> {
                val keys = byKey.keys.sortedWith(
                    compareByDescending<String> { byKey.getValue(it).first }.thenBy { it },
                )
                for (k in keys) append(k, k, null)
            }
        }
        if (unsetCount > 0) out += FieldBreakdownSlice(fieldId, "", "Not set", null, unsetTotal, unsetCount)
        return out
    }

    private fun slices(rows: List<Row>) = rows.map {
        CompositionSlice(
            sourceId = it["source_id"].asStr(),
            name = it["name"].asStr(),
            color = it["color"].asStr(),
            coefficient = it["coefficient"].asDouble(),
            total = it["total"].asDouble(),
            count = it["count"].asInt(),
        )
    }

    internal companion object {
        val RESET_TO_PERIOD = mapOf(
            "daily" to BucketPeriod.DAY,
            "weekly" to BucketPeriod.WEEK,
            "monthly" to BucketPeriod.MONTH,
            "yearly" to BucketPeriod.YEAR,
        )

        fun ratioFor(target: Double?, current: Double): Double? {
            if (target == null || target == 0.0) return null
            return (current / target).coerceIn(0.0, 1.0)
        }

        fun minuteModifier(n: Int) = "-$n minutes"

        /** The day an ISO timestamp falls on once its own wall clock steps back [minutes]. */
        fun shiftBackDays(iso: String, minutes: Int): String {
            val t = TimeUtil.parseInstant(iso) ?: return iso.take(10)
            return t.minusMinutes(minutes.toLong()).toLocalDate().toString()
        }

        fun addDays(day: String, delta: Int): String =
            try { LocalDate.parse(day).plusDays(delta.toLong()).toString() } catch (_: Exception) { day }
    }
}
