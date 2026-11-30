package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.db.Storage
import io.github.chinmay28.countroster.core.db.asInt

/** Port of server/internal/core/groups.go. */
class GroupService internal constructor(private val st: Storage, private val clock: Clock) {

    fun create(raw: Any?): TrackerGroup {
        val input = Validate.groupInput(raw)
        val id = Ids.new()
        val now = clock.nowISO()
        st.exec(
            """INSERT INTO tracker_groups (id, name, color, sort_order, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?)""",
            id, input.name.value, input.color.nullable(), input.sortOrder.value, now, now,
        )
        return get(id) ?: error("group insert succeeded but row not found: $id")
    }

    fun update(id: String, raw: Any?): TrackerGroup {
        val patch = Validate.groupPatch(raw)
        val existing = get(id) ?: throw NotFoundError("Group", id)
        val sets = mutableListOf<String>()
        val params = mutableListOf<Any?>()
        if (patch.name.isSet) { sets += "name = ?"; params += patch.name.value }
        if (patch.color.present) { sets += "color = ?"; params += patch.color.nullable() }
        if (patch.sortOrder.isSet) { sets += "sort_order = ?"; params += patch.sortOrder.value }
        if (sets.isEmpty()) return existing
        sets += "updated_at = ?"
        params += clock.nowISO()
        params += id
        st.exec("UPDATE tracker_groups SET " + sets.joinToString(", ") + " WHERE id = ?", *params.toTypedArray())
        return get(id) ?: throw NotFoundError("Group", id)
    }

    fun delete(id: String) = st.exec("DELETE FROM tracker_groups WHERE id = ?", id)

    fun get(id: String): TrackerGroup? =
        st.query("SELECT * FROM tracker_groups WHERE id = ?", id).firstOrNull()?.let(::groupFromRow)

    fun list(): List<TrackerGroup> =
        st.query("SELECT * FROM tracker_groups ORDER BY sort_order ASC, created_at ASC").map(::groupFromRow)

    fun reorder(orderedGroupIds: List<String>) {
        val now = clock.nowISO()
        st.transaction { tx ->
            orderedGroupIds.forEachIndexed { i, id ->
                tx.exec("UPDATE tracker_groups SET sort_order = ?, updated_at = ? WHERE id = ?", i, now, id)
            }
        }
    }

    fun trackersIn(groupId: String): List<Tracker> = st.query(
        """SELECT t.* FROM trackers t
         JOIN tracker_group_memberships m ON m.tracker_id = t.id
        WHERE m.group_id = ?
        ORDER BY m.sort_order ASC, t.created_at ASC""",
        groupId,
    ).map(::trackerFromRow)

    /**
     * Appends to the group's order. `INSERT OR IGNORE` stands in for the
     * server's `ON CONFLICT(tracker_id, group_id) DO NOTHING` (that upsert
     * syntax needs SQLite 3.24; Android 8–10 ship older). The primary key is
     * the only uniqueness constraint, so the two are the same statement.
     */
    fun addTracker(groupId: String, trackerId: String) {
        val rows = st.query(
            """SELECT COALESCE(MAX(sort_order) + 1, 0) AS next
         FROM tracker_group_memberships WHERE group_id = ?""",
            groupId,
        )
        val next = rows.firstOrNull()?.get("next").asInt()
        st.exec(
            """INSERT OR IGNORE INTO tracker_group_memberships (tracker_id, group_id, sort_order)
       VALUES (?, ?, ?)""",
            trackerId, groupId, next,
        )
    }

    fun removeTracker(groupId: String, trackerId: String) = st.exec(
        "DELETE FROM tracker_group_memberships WHERE group_id = ? AND tracker_id = ?",
        groupId, trackerId,
    )

    fun reorderMembers(groupId: String, orderedTrackerIds: List<String>) {
        st.transaction { tx ->
            orderedTrackerIds.forEachIndexed { i, id ->
                tx.exec(
                    """UPDATE tracker_group_memberships SET sort_order = ?
            WHERE group_id = ? AND tracker_id = ?""",
                    i, groupId, id,
                )
            }
        }
    }
}
