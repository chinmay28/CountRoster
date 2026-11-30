package io.github.chinmay28.countroster.core.backup

/**
 * The bundle's tables, columns in a fixed order — server/internal/backup/tables.go
 * verbatim (`BundleTablesTest` checks it against the Go source). Parents before
 * children so foreign keys resolve on import; new tables go at the end so the
 * checksum's table order, and every bundle written before them, stays stable.
 * The cloud-backup tables (migrations 009/010) are deliberately absent: they
 * hold credentials, and an export must not carry them.
 */
internal class BundleTable(val name: String, val columns: List<String>)

internal val BACKUP_TABLES = listOf(
    BundleTable("app_meta", listOf("key", "value")),
    BundleTable("trackers", listOf("id", "name", "description", "color", "icon", "kind", "unit", "secondary_unit", "secondary_factor", "target", "reset_period", "week_start", "day_start_minute", "month_start_day", "year_start_month", "default_value", "archived_at", "sort_order", "is_derived", "is_hidden", "is_snapshot", "section_order", "created_at", "updated_at")),
    BundleTable("tracker_groups", listOf("id", "name", "color", "sort_order", "created_at", "updated_at")),
    BundleTable("tracker_options", listOf("id", "tracker_id", "label", "value", "color", "sort_order")),
    BundleTable("entries", listOf("id", "tracker_id", "value", "occurred_at", "created_at", "updated_at")),
    BundleTable("notes", listOf("id", "tracker_id", "entry_id", "body", "occurred_at", "created_at", "updated_at")),
    BundleTable("note_edits", listOf("id", "note_id", "prev_body", "edited_at")),
    BundleTable("tracker_group_memberships", listOf("tracker_id", "group_id", "sort_order")),
    BundleTable("tracker_links", listOf("id", "tracker_id", "source_id", "coefficient", "sort_order", "created_at")),
    BundleTable("reminders", listOf("id", "tracker_id", "time_minute", "days_mask", "enabled", "created_at", "updated_at")),
    BundleTable("category_rules", listOf("id", "merchant", "tracker_id", "created_at", "updated_at")),
    BundleTable("card_transactions", listOf("id", "posted_at", "amount", "name", "raw_description", "account", "category", "dedupe_key", "status", "tracker_id", "entry_id", "created_at", "updated_at")),
    BundleTable("tracker_fields", listOf("id", "tracker_id", "name", "kind", "unit", "sort_order", "created_at", "updated_at")),
    BundleTable("tracker_field_options", listOf("id", "field_id", "label", "color", "sort_order")),
    BundleTable("entry_field_values", listOf("id", "entry_id", "field_id", "option_id", "number_value", "text_value")),
)

/** For the contract test that compares this list with the Go source. */
internal fun backupTablesForTest(): List<Pair<String, List<String>>> = BACKUP_TABLES.map { it.name to it.columns }
