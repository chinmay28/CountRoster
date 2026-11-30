package io.github.chinmay28.countroster.core

import io.github.chinmay28.countroster.core.db.MigrationRunner
import io.github.chinmay28.countroster.core.db.Row
import io.github.chinmay28.countroster.core.db.Storage
import io.github.chinmay28.countroster.core.domain.CoreApp
import io.github.chinmay28.countroster.core.domain.Entry
import io.github.chinmay28.countroster.core.domain.FixedClock
import io.github.chinmay28.countroster.core.domain.Tracker
import io.github.chinmay28.countroster.core.domain.TimeUtil
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDateTime
import java.time.ZoneId

/** [Storage] over sqlite-jdbc: a real SQLite on the JVM, like `:memory:` in the Go suites. */
class JdbcStorage(url: String = "jdbc:sqlite::memory:") : Storage, AutoCloseable {
    private val conn: Connection = DriverManager.getConnection(url).also {
        it.createStatement().use { s -> s.execute("PRAGMA foreign_keys = ON") }
    }
    private var depth = 0

    private fun bind(sql: String, params: Array<out Any?>) = conn.prepareStatement(sql).also { ps ->
        params.forEachIndexed { i, p ->
            when (p) {
                null -> ps.setNull(i + 1, java.sql.Types.NULL)
                is Boolean -> ps.setLong(i + 1, if (p) 1 else 0)
                is Int -> ps.setLong(i + 1, p.toLong())
                is Long -> ps.setLong(i + 1, p)
                is Double -> ps.setDouble(i + 1, p)
                is String -> ps.setString(i + 1, p)
                else -> error("unsupported parameter ${p::class}")
            }
        }
    }

    override fun exec(sql: String, vararg params: Any?) {
        bind(sql, params).use { it.execute() }
    }

    override fun query(sql: String, vararg params: Any?): List<Row> = bind(sql, params).use { ps ->
        ps.executeQuery().use { rs ->
            val md = rs.metaData
            val cols = (1..md.columnCount).map { md.getColumnLabel(it) }
            val out = mutableListOf<Row>()
            while (rs.next()) {
                out += Row(cols, cols.indices.map { i ->
                    when (val v = rs.getObject(i + 1)) {
                        is Int -> v.toLong()
                        is Float -> v.toDouble()
                        else -> v
                    }
                })
            }
            out
        }
    }

    override fun <T> transaction(block: (Storage) -> T): T {
        if (depth > 0) return block(this)
        conn.autoCommit = false
        depth++
        try {
            val r = block(this)
            conn.commit()
            return r
        } catch (t: Throwable) {
            conn.rollback()
            throw t
        } finally {
            depth--
            conn.autoCommit = true
        }
    }

    override fun close() = conn.close()
}

const val DEFAULT_TEST_TIME = "2026-05-25T12:00:00.000-07:00"
val LA: ZoneId = ZoneId.of("America/Los_Angeles")

/** newTestApp: a fresh migrated in-memory database, a fixed clock, Los Angeles time. */
class TestApp(zone: ZoneId = LA) {
    val storage = JdbcStorage()
    val clock = FixedClock(DEFAULT_TEST_TIME)
    val app = CoreApp(storage, clock) { zone }

    init {
        MigrationRunner.run(storage)
    }

    fun setTime(iso: String) {
        clock.iso = iso
    }

    fun create(vararg pairs: Pair<String, Any?>): Tracker = app.trackers.create(mapOf(*pairs))
    fun log(trackerId: String, vararg pairs: Pair<String, Any?>): Entry = app.entries.log(trackerId, mapOf(*pairs))
}

fun obj(vararg pairs: Pair<String, Any?>): Map<String, Any?> = mapOf(*pairs)

fun mayDay(d: String, h: Int) = "2026-05-%sT%02d:00:00.000-07:00".format(d, h)

fun localISO(y: Int, m: Int, d: Int, h: Int, min: Int, zone: ZoneId = LA): String =
    TimeUtil.toLocalISO(LocalDateTime.of(y, m, d, h, min).atZone(zone))

fun values(entries: List<Entry>) = entries.map { it.value }

/** The repository checkout, for tests that read the Go sources and fixtures they mirror. */
val repoRoot: File = File(System.getProperty("countroster.repoRoot") ?: "../../..")

inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
    try {
        block()
    } catch (t: Throwable) {
        if (t is T) return t
        throw AssertionError("expected ${T::class.simpleName}, got $t", t)
    }
    throw AssertionError("expected ${T::class.simpleName}, nothing thrown")
}
