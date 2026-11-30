package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.db.Row
import io.github.chinmay28.countroster.core.db.Storage
import io.github.chinmay28.countroster.core.db.asInt
import io.github.chinmay28.countroster.core.db.asStr

/** Port of server/internal/core/trackers.go — same SQL, same rules, same messages. */
class TrackerService internal constructor(private val st: Storage, private val clock: Clock) {

    fun create(raw: Any?): Tracker {
        val input = Validate.trackerInput(raw)
        val id = Ids.new()
        val now = clock.nowISO()
        val isDerived = if (input.links.isNotEmpty()) 1 else 0
        // A snapshot stat has no reset window — normalize to 'never'.
        val resetPeriod = if (input.isSnapshot.value == 1) "never" else input.resetPeriod.value
        st.transaction { tx ->
            tx.exec(
                """INSERT INTO trackers (
          id, name, description, color, icon, kind, unit,
          secondary_unit, secondary_factor, target,
          reset_period, week_start, day_start_minute, month_start_day,
          year_start_month, default_value,
          archived_at, sort_order, is_derived, is_hidden, is_snapshot,
          section_order, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?, ?)""",
                id, input.name.value, input.description.nullable(), input.color.value,
                input.icon.nullable(), input.kind.value, input.unit.nullable(),
                input.secondaryUnit.nullable(), input.secondaryFactor.nullableNum(),
                input.target.nullableNum(), resetPeriod, input.weekStart.value,
                input.dayStartMinute.value, input.monthStartDay.value, input.yearStartMonth.value,
                input.defaultValue.value, input.sortOrder.value, isDerived, input.isHidden.value,
                input.isSnapshot.value, input.sectionOrder.nullable(), now, now,
            )
            if (input.links.isNotEmpty()) replaceLinks(tx, id, input.links, now, input.isHidden.value!!)
        }
        return get(id) ?: error("tracker insert succeeded but row not found: $id")
    }

    fun update(id: String, raw: Any?): Tracker {
        val patch = Validate.trackerPatch(raw)
        val existing = get(id) ?: throw NotFoundError("Tracker", id)

        val sets = mutableListOf<String>()
        val params = mutableListOf<Any?>()
        fun assignStr(o: Opt<String>, column: String) {
            if (o.present) { sets += "$column = ?"; params += o.nullable() }
        }
        fun assignNum(o: Opt<Double>, column: String) {
            if (o.present) { sets += "$column = ?"; params += o.nullableNum() }
        }
        fun assignInt(o: Opt<Int>, column: String) {
            if (o.present) { sets += "$column = ?"; params += o.value }
        }

        val nextSnapshot = if (patch.isSnapshot.present) patch.isSnapshot.value!! else existing.isSnapshot

        assignStr(patch.name, "name")
        assignStr(patch.description, "description")
        assignStr(patch.color, "color")
        assignStr(patch.icon, "icon")
        assignStr(patch.kind, "kind")
        assignStr(patch.unit, "unit")
        assignStr(patch.secondaryUnit, "secondary_unit")
        assignNum(patch.secondaryFactor, "secondary_factor")
        assignNum(patch.target, "target")
        if (nextSnapshot != 1) assignStr(patch.resetPeriod, "reset_period")
        assignInt(patch.weekStart, "week_start")
        assignInt(patch.dayStartMinute, "day_start_minute")
        assignInt(patch.monthStartDay, "month_start_day")
        assignInt(patch.yearStartMonth, "year_start_month")
        assignNum(patch.defaultValue, "default_value")
        assignInt(patch.sortOrder, "sort_order")
        assignInt(patch.isHidden, "is_hidden")
        assignInt(patch.isSnapshot, "is_snapshot")
        assignStr(patch.sectionOrder, "section_order")

        if (nextSnapshot == 1 && existing.resetPeriod != "never") sets += "reset_period = 'never'"

        val replacingLinks = patch.hasLinks
        if (replacingLinks) {
            sets += "is_derived = ?"
            params += if (patch.links.isNotEmpty()) 1 else 0
        }
        if (sets.isEmpty()) return existing

        val nextHidden = if (patch.isHidden.present) patch.isHidden.value!! else existing.isHidden
        if (nextHidden != existing.isHidden) {
            assertHiddenMatchesDerivations(id, nextHidden, !replacingLinks)
        }

        val now = clock.nowISO()
        sets += "updated_at = ?"
        params += now
        params += id
        st.transaction { tx ->
            tx.exec("UPDATE trackers SET " + sets.joinToString(", ") + " WHERE id = ?", *params.toTypedArray())
            if (replacingLinks) replaceLinks(tx, id, patch.links, now, nextHidden)
        }
        return get(id) ?: throw NotFoundError("Tracker", id)
    }

    fun archive(id: String) {
        assertNotUsedAsSource(id, "archive")
        val now = clock.nowISO()
        st.exec("UPDATE trackers SET archived_at = ?, updated_at = ? WHERE id = ?", now, now, id)
    }

    fun unarchive(id: String) {
        st.exec("UPDATE trackers SET archived_at = NULL, updated_at = ? WHERE id = ?", clock.nowISO(), id)
    }

    fun delete(id: String) {
        assertNotUsedAsSource(id, "delete")
        st.exec("DELETE FROM trackers WHERE id = ?", id)
    }

    private fun assertNotUsedAsSource(id: String, action: String) {
        val rows = st.query(
            """SELECT DISTINCT t.id, t.name
         FROM tracker_links l
         JOIN trackers t ON t.id = l.tracker_id
        WHERE l.source_id = ?
        ORDER BY t.name ASC""",
            id,
        )
        if (rows.isNotEmpty()) {
            throw TrackerInUseError(id, rows.map { it["id"].asStr() to it["name"].asStr() }, action)
        }
    }

    fun reorder(orderedIds: List<String>) {
        val now = clock.nowISO()
        st.transaction { tx ->
            orderedIds.forEachIndexed { i, id ->
                tx.exec("UPDATE trackers SET sort_order = ?, updated_at = ? WHERE id = ?", i, now, id)
            }
        }
    }

    fun get(id: String): Tracker? =
        st.query("SELECT * FROM trackers WHERE id = ?", id).firstOrNull()?.let(::trackerFromRow)

    fun list(includeArchived: Boolean = false, includeHidden: Boolean = false): List<Tracker> {
        val where = mutableListOf<String>()
        if (!includeArchived) where += "archived_at IS NULL"
        if (!includeHidden) where += "is_hidden = 0"
        var sql = "SELECT * FROM trackers"
        if (where.isNotEmpty()) sql += " WHERE " + where.joinToString(" AND ")
        sql += " ORDER BY sort_order ASC, created_at ASC"
        return st.query(sql).map(::trackerFromRow)
    }

    fun links(trackerId: String): List<TrackerLink> = st.query(
        """SELECT * FROM tracker_links WHERE tracker_id = ?
        ORDER BY sort_order ASC, created_at ASC""",
        trackerId,
    ).map(::trackerLinkFromRow)

    fun setLinks(trackerId: String, links: List<TrackerLinkInput>): List<TrackerLink> {
        val existing = get(trackerId) ?: throw NotFoundError("Tracker", trackerId)
        val now = clock.nowISO()
        st.transaction { tx ->
            tx.exec(
                "UPDATE trackers SET is_derived = ?, updated_at = ? WHERE id = ?",
                if (links.isNotEmpty()) 1 else 0, now, trackerId,
            )
            replaceLinks(tx, trackerId, links, now, existing.isHidden)
        }
        return links(trackerId)
    }

    private fun assertHiddenMatchesDerivations(id: String, hidden: Int, checkSources: Boolean) {
        val dependents = st.query(
            """SELECT DISTINCT t.name
         FROM tracker_links l
         JOIN trackers t ON t.id = l.tracker_id
        WHERE l.source_id = ? AND t.is_hidden != ?""",
            id, hidden,
        )
        if (dependents.isNotEmpty()) {
            throw DerivedTrackerError(
                "Hidden and visible trackers cannot share a derivation: " +
                    "this tracker is a source for " + quotedNames(dependents) + ".",
            )
        }
        if (checkSources) {
            val sources = st.query(
                """SELECT DISTINCT s.name
           FROM tracker_links l
           JOIN trackers s ON s.id = l.source_id
          WHERE l.tracker_id = ? AND s.is_hidden != ?""",
                id, hidden,
            )
            if (sources.isNotEmpty()) {
                throw DerivedTrackerError(
                    "Hidden and visible trackers cannot share a derivation: " +
                        "this tracker is derived from " + quotedNames(sources) + ".",
                )
            }
        }
    }

    private fun quotedNames(rows: List<Row>) = rows.joinToString(", ") { "\"" + it["name"].asStr() + "\"" }

    private fun replaceLinks(tx: Storage, trackerId: String, links: List<TrackerLinkInput>, now: String, trackerHidden: Int) {
        tx.exec("DELETE FROM tracker_links WHERE tracker_id = ?", trackerId)
        if (links.isEmpty()) return

        val seen = HashSet<String>()
        for (link in links) {
            if (link.sourceId == trackerId) throw DerivedTrackerError("A derived tracker cannot reference itself.")
            if (!seen.add(link.sourceId)) {
                throw DerivedTrackerError("Duplicate source tracker in derivation: ${link.sourceId}")
            }
        }
        val sources = tx.query(
            "SELECT id, name, is_derived, is_hidden FROM trackers\n        WHERE id IN (${placeholders(links.size)})",
            *links.map { it.sourceId }.toTypedArray(),
        )
        val byId = sources.associateBy { it["id"].asStr() }
        for (link in links) {
            val source = byId[link.sourceId] ?: throw DerivedTrackerError("Source tracker not found: ${link.sourceId}")
            if (source["is_derived"].asInt() == 1) {
                throw DerivedTrackerError(
                    "A derived tracker cannot be a source of another derived tracker: ${link.sourceId}",
                )
            }
            if (source["is_hidden"].asInt() != trackerHidden) {
                fun vis(hidden: Int) = if (hidden != 0) "hidden" else "visible"
                throw DerivedTrackerError(
                    "Hidden and visible trackers cannot share a derivation: source " +
                        "\"" + source["name"].asStr() + "\" is " + vis(source["is_hidden"].asInt()) +
                        " but the derived tracker is " + vis(trackerHidden) + ".",
                )
            }
        }
        links.forEachIndexed { i, link ->
            tx.exec(
                """INSERT INTO tracker_links
           (id, tracker_id, source_id, coefficient, sort_order, created_at)
         VALUES (?, ?, ?, ?, ?, ?)""",
                Ids.new(), trackerId, link.sourceId, link.coefficient, i, now,
            )
        }
    }
}
