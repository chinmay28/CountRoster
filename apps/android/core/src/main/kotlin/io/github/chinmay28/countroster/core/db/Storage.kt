package io.github.chinmay28.countroster.core.db

/**
 * The contract between the domain layer and SQLite — a Kotlin twin of the
 * server's `storage.Storage` (server/internal/storage): Exec, Query,
 * Transaction. The domain services write raw parameterized SQL against it,
 * the same SQL the Go services run, so SQL *is* the contract here too.
 *
 * Parameters are `null`, [String], [Long]/[Int], [Double] or [Boolean]
 * (bound as 1/0). Row values come back as `null`, [String], [Long],
 * [Double] or [ByteArray] — SQLite's storage classes, exactly what the Go
 * driver hands the server.
 *
 * Implementations: `AndroidStorage` in :app (the framework SQLite), and the
 * sqlite-jdbc one the JVM tests use.
 */
interface Storage {
    fun exec(sql: String, vararg params: Any?)
    fun query(sql: String, vararg params: Any?): List<Row>

    /** Runs [block] atomically; a thrown exception rolls back. Nested calls join the outer transaction. */
    fun <T> transaction(block: (Storage) -> T): T
}

/** One result row, columns in the statement's order (the backup checksum depends on it). */
class Row(val columns: List<String>, val values: List<Any?>) {
    operator fun get(name: String): Any? {
        val i = columns.indexOf(name)
        return if (i < 0) null else values[i]
    }
}

/** SQLite hands back Long, Double, String or null; these coerce like the Go scan helpers. */
fun Any?.asStr(): String = this as? String ?: ""
fun Any?.asNullStr(): String? = if (this == null) null else asStr()
fun Any?.asDouble(): Double = when (this) {
    is Double -> this
    is Long -> this.toDouble()
    is Int -> this.toDouble()
    is Float -> this.toDouble()
    else -> 0.0
}
fun Any?.asNullDouble(): Double? = if (this == null) null else asDouble()
fun Any?.asInt(): Int = asDouble().toInt()

/** Splits a migration script into statements (the framework's execSQL runs only one). */
fun splitStatements(script: String): List<String> =
    script.split(';').map { it.trim() }.filter { it.isNotEmpty() }
