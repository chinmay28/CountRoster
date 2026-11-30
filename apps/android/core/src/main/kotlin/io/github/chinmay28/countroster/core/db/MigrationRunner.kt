package io.github.chinmay28.countroster.core.db

/**
 * Port of server/internal/migrate/runner.go: reads `schema_version` from
 * `app_meta`, applies pending migrations in one transaction, idempotent.
 *
 * One deliberate difference: the version row is written with
 * `INSERT OR REPLACE` rather than `ON CONFLICT … DO UPDATE` — the upsert
 * clause needs SQLite 3.24, and Android 8–10 ship older. `app_meta` has no
 * other columns, so the two statements leave the same row.
 */
object MigrationRunner {
    private const val SCHEMA_VERSION_KEY = "schema_version"

    fun currentVersion(st: Storage): Int {
        val tables = st.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'app_meta'",
        )
        if (tables.isEmpty()) return 0
        val rows = st.query("SELECT value FROM app_meta WHERE key = ?", SCHEMA_VERSION_KEY)
        if (rows.isEmpty()) return 0
        return (rows[0]["value"] as? String)?.toIntOrNull() ?: 0
    }

    /** Applies pending migrations; returns the schema version afterwards. */
    fun run(st: Storage): Int {
        val current = currentVersion(st)
        val pending = Migrations.all.filter { it.version > current }
        if (pending.isEmpty()) return current
        val newVersion = pending.last().version
        st.transaction { tx ->
            for (m in pending) {
                for (statement in splitStatements(m.up)) tx.exec(statement)
            }
            tx.exec(
                "INSERT OR REPLACE INTO app_meta (key, value) VALUES (?, ?)",
                SCHEMA_VERSION_KEY, newVersion.toString(),
            )
        }
        return newVersion
    }
}
