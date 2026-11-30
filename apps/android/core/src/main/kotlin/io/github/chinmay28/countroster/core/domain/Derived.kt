package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.db.Storage
import io.github.chinmay28.countroster.core.db.asInt

/**
 * A parenthesized subquery yielding a tracker's *effective* entries plus its
 * bound parameters — server/internal/core/derived.go, SQL unchanged. For a
 * derived tracker it is a virtual stream of its sources' entries (each × its
 * coefficient); a derived snapshot combines levels, one settled point per
 * local day. See the Go file for the reasoning behind each clause.
 */
internal class EntrySource(val sql: String, val params: List<Any?>)

internal fun effectiveEntrySource(st: Storage, trackerId: String): EntrySource {
    val rows = st.query("SELECT is_derived, is_snapshot FROM trackers WHERE id = ?", trackerId)
    val isDerived = rows.firstOrNull()?.get("is_derived").asInt()
    val isSnapshot = rows.firstOrNull()?.get("is_snapshot").asInt()
    if (isDerived != 1) {
        return EntrySource(
            """(SELECT id, tracker_id, value, occurred_at, created_at, updated_at
               FROM entries WHERE tracker_id = ?)""",
            listOf(trackerId),
        )
    }
    if (isSnapshot == 1) {
        return EntrySource(
            """(SELECT e.id AS id, ? AS tracker_id,
                    (SELECT SUM(l2.coefficient * (
                       SELECT e2.value FROM entries e2
                        WHERE e2.tracker_id = l2.source_id
                          AND (julianday(e2.occurred_at) < julianday(e.occurred_at)
                               OR (julianday(e2.occurred_at) = julianday(e.occurred_at)
                                   AND e2.id <= e.id))
                        ORDER BY julianday(e2.occurred_at) DESC, e2.id DESC
                        LIMIT 1))
                       FROM tracker_links l2
                      WHERE l2.tracker_id = ?) AS value,
                    e.occurred_at AS occurred_at,
                    e.created_at AS created_at,
                    e.updated_at AS updated_at
               FROM tracker_links l
               JOIN entries e ON e.tracker_id = l.source_id
              WHERE l.tracker_id = ?
                AND NOT EXISTS (
                      SELECT 1 FROM tracker_links l3
                       JOIN entries e3 ON e3.tracker_id = l3.source_id
                      WHERE l3.tracker_id = ?
                        AND substr(e3.occurred_at, 1, 10) = substr(e.occurred_at, 1, 10)
                        AND (julianday(e3.occurred_at) > julianday(e.occurred_at)
                             OR (julianday(e3.occurred_at) = julianday(e.occurred_at)
                                 AND e3.id > e.id))))""",
            listOf(trackerId, trackerId, trackerId, trackerId),
        )
    }
    return EntrySource(
        """(SELECT e.id AS id, ? AS tracker_id,
                  e.value * l.coefficient AS value,
                  e.occurred_at AS occurred_at,
                  e.created_at AS created_at,
                  e.updated_at AS updated_at
             FROM tracker_links l
             JOIN entries e ON e.tracker_id = l.source_id
            WHERE l.tracker_id = ?)""",
        listOf(trackerId, trackerId),
    )
}
