package io.github.chinmay28.countroster.core.db

import io.github.chinmay28.countroster.core.JdbcStorage
import io.github.chinmay28.countroster.core.backup.JsJson
import io.github.chinmay28.countroster.core.repoRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The phone database must be the server's. These read the Go sources the
 * Kotlin copies were taken from and fail on any drift — a migration added on
 * the server and not here, a bundle table reordered.
 */
class MigrationsTest {
    private val goMigrations = File(repoRoot, "server/internal/migrate/migrations.go").readText()

    @Test fun migrationsAreTheServersVerbatim() {
        val bodies = Regex("const (m\\d+\\w+) = `(.*?)`", RegexOption.DOT_MATCHES_ALL).findAll(goMigrations)
            .associate { it.groupValues[1] to it.groupValues[2] }
        val list = Regex("""\{Version: (\d+), Name: "(\w+)", Up: (m\w+)\}""").findAll(goMigrations).toList()
        assertEquals("migration count", list.size, Migrations.all.size)
        list.forEachIndexed { i, m ->
            val k = Migrations.all[i]
            assertEquals(m.groupValues[1].toInt(), k.version)
            assertEquals(m.groupValues[2], k.name)
            assertEquals("migration ${k.name} differs from the server's", bodies.getValue(m.groupValues[3]), k.up)
        }
    }

    @Test fun bundleTablesAreTheServers() {
        val go = File(repoRoot, "server/internal/backup/tables.go").readText()
        val tables = Regex("""\{Name: "(\w+)", Columns: \[\]string\{(.*?)\}\}""", RegexOption.DOT_MATCHES_ALL).findAll(go)
            .map { m -> m.groupValues[1] to Regex("\"(\\w+)\"").findAll(m.groupValues[2]).map { it.groupValues[1] }.toList() }
            .toList()
        val kotlin = io.github.chinmay28.countroster.core.backup.backupTablesForTest()
        assertEquals(tables, kotlin)
    }

    @Test fun runIsIdempotentAndReachesTheLatestVersion() {
        JdbcStorage().use { st ->
            assertEquals(0, MigrationRunner.currentVersion(st))
            assertEquals(Migrations.latestVersion, MigrationRunner.run(st))
            assertEquals(Migrations.latestVersion, MigrationRunner.run(st))
            assertEquals(Migrations.latestVersion, MigrationRunner.currentVersion(st))
            val cloud = st.query("SELECT id, frequency FROM cloud_backup_settings")
            assertEquals("singleton", cloud.single()["id"])
        }
    }

    @Test fun upgradesAnOlderDatabase() {
        JdbcStorage().use { st ->
            // A database as the engine of an older app left it: schema v4.
            st.transaction { tx ->
                for (m in Migrations.all.take(4)) for (s in splitStatements(m.up)) tx.exec(s)
                tx.exec("INSERT INTO app_meta (key, value) VALUES ('schema_version', '4')")
            }
            st.exec(
                "INSERT INTO trackers (id, name, kind, created_at, updated_at) VALUES ('t1', 'Old', 'count', 'x', 'x')",
            )
            assertEquals(Migrations.latestVersion, MigrationRunner.run(st))
            val t = st.query("SELECT month_start_day, year_start_month, section_order FROM trackers").single()
            assertEquals(listOf<Any?>(1L, 1L, null), t.values)
        }
    }

    @Test fun columnOrderMatchesTheBundle() {
        JdbcStorage().use { st ->
            MigrationRunner.run(st)
            val cols = st.query("PRAGMA table_info(trackers)").map { it["name"] }
            assertTrue(JsJson.stringify(cols), cols.first() == "id" && cols.last() == "secondary_factor")
        }
    }
}
