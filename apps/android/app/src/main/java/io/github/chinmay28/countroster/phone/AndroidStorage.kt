package io.github.chinmay28.countroster.phone

import android.database.Cursor
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteQuery
import io.github.chinmay28.countroster.core.db.Row
import io.github.chinmay28.countroster.core.db.Storage

/**
 * :core's [Storage] over the framework's SQLite. Queries bind their
 * parameters by type (rawQuery would bind everything as text), so a number
 * compares as a number exactly as it does on the server.
 */
class AndroidStorage(val db: SQLiteDatabase) : Storage {

    override fun exec(sql: String, vararg params: Any?) {
        if (params.isEmpty()) db.execSQL(sql) else db.execSQL(sql, params.map(::normalize).toTypedArray())
    }

    override fun query(sql: String, vararg params: Any?): List<Row> {
        val args = params.map(::normalize)
        val cursor = db.rawQueryWithFactory(
            { _, driver, table, query: SQLiteQuery ->
                args.forEachIndexed { i, p ->
                    when (p) {
                        null -> query.bindNull(i + 1)
                        is Long -> query.bindLong(i + 1, p)
                        is Double -> query.bindDouble(i + 1, p)
                        is String -> query.bindString(i + 1, p)
                        is ByteArray -> query.bindBlob(i + 1, p)
                        else -> query.bindString(i + 1, p.toString())
                    }
                }
                SQLiteCursor(driver, table, query)
            },
            sql, null, "",
        )
        return cursor.use { c ->
            val cols = c.columnNames.toList()
            val out = ArrayList<Row>(c.count)
            while (c.moveToNext()) {
                out += Row(cols, cols.indices.map { i ->
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        Cursor.FIELD_TYPE_BLOB -> c.getBlob(i)
                        else -> c.getString(i)
                    }
                })
            }
            out
        }
    }

    override fun <T> transaction(block: (Storage) -> T): T {
        if (db.inTransaction()) return block(this)
        db.beginTransaction()
        try {
            val r = block(this)
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
        }
    }

    private fun normalize(p: Any?): Any? = when (p) {
        is Boolean -> if (p) 1L else 0L
        is Int -> p.toLong()
        is Short -> p.toLong()
        is Float -> p.toDouble()
        else -> p
    }
}
