package io.github.chinmay28.countroster.core.backup

import io.github.chinmay28.countroster.core.db.Storage
import io.github.chinmay28.countroster.core.domain.Clock
import io.github.chinmay28.countroster.core.domain.Issue
import io.github.chinmay28.countroster.core.domain.ValidationError
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A bundle that can't be restored, with the server's own message. */
class BundleError(message: String) : RuntimeException(message)

data class ImportResult(val importedRows: Map<String, Int>, val schemaVersion: Int) {
    val total: Int get() = importedRows.values.sum()
}

/**
 * The `.countroster.zip` backup bundle — a port of server/internal/backup.
 * The same files (manifest.json, all.json, exports/<table>.csv, stored
 * uncompressed), the same manifest, and the same checksum: SHA-256 over the
 * JavaScript-canonical JSON of the tables. A bundle exported here restores on
 * a CountRoster server, and one exported there restores here; `BundleTest`
 * proves it against the server's own golden fixture.
 */
class BackupService(private val st: Storage, private val clock: Clock) {

    /** Every bundle table, rows as ordered objects in SELECT * column order. */
    internal fun readAllTables(): JsObj {
        val tables = JsObj()
        for (t in BACKUP_TABLES) {
            tables[t.name] = st.query("SELECT * FROM ${t.name}").map { r ->
                JsObj().also { o -> r.columns.forEachIndexed { i, c -> o[c] = jsValue(r.values[i]) } }
            }
        }
        return tables
    }

    private fun schemaVersion(): Int {
        val rows = st.query("SELECT value FROM app_meta WHERE key = ?", "schema_version")
        return (rows.firstOrNull()?.get("value") as? String)?.toIntOrNull() ?: 0
    }

    fun buildManifest(appVersion: String): JsObj = manifestFor(readAllTables(), appVersion)

    private fun manifestFor(tables: JsObj, appVersion: String): JsObj {
        val rowCounts = JsObj()
        for (t in BACKUP_TABLES) rowCounts[t.name] = ((tables[t.name] as? List<*>)?.size ?: 0).toDouble()
        val checksums = JsObj().also { it["tables"] = checksumTables(tables) }
        return JsObj().also {
            it["format_version"] = FORMAT_VERSION.toDouble()
            it["app_version"] = appVersion
            it["schema_version"] = schemaVersion().toDouble()
            it["exported_at"] = clock.nowISO()
            it["row_counts"] = rowCounts
            it["checksums"] = checksums
        }
    }

    /** The whole bundle, ready to write to a file. */
    fun exportBundle(appVersion: String): ByteArray {
        val tables = readAllTables()
        val manifest = manifestFor(tables, appVersion)
        val all = JsObj().also {
            it["manifest"] = manifest
            it["tables"] = tables
        }
        val buf = ByteArrayOutputStream()
        ZipOutputStream(buf).use { zip ->
            fun stored(name: String, data: ByteArray) {
                val crc = CRC32().also { it.update(data) }
                val entry = ZipEntry(name).apply {
                    method = ZipEntry.STORED
                    size = data.size.toLong()
                    compressedSize = data.size.toLong()
                    this.crc = crc.value
                }
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
            stored("manifest.json", JsJson.stringifyIndent(manifest, 2).toByteArray())
            stored("all.json", JsJson.stringifyIndent(all, 2).toByteArray())
            for (t in BACKUP_TABLES) {
                @Suppress("UNCHECKED_CAST")
                val rows = (tables[t.name] as? List<JsObj>).orEmpty()
                stored("exports/${t.name}.csv", rowsToCsv(t.columns, rows).toByteArray())
            }
        }
        return buf.toByteArray()
    }

    /** Whether the database holds any tracker (a restore then needs confirmOverwrite). */
    fun hasData(): Boolean = (st.query("SELECT COUNT(*) AS n FROM trackers").firstOrNull()?.get("n") as? Long ?: 0L) > 0

    /** Replaces the database's contents with a bundle's rows (ImportBundle). */
    fun importBundle(data: ByteArray, confirmOverwrite: Boolean): ImportResult {
        val allJson = readAllJson(data)
        val doc = try {
            JsJson.parse(allJson.toString(Charsets.UTF_8)) as? JsObj
        } catch (_: IllegalArgumentException) {
            null
        } ?: throw BundleError("Invalid all.json: missing manifest or tables")
        val manifest = doc["manifest"] as? JsObj
        val tables = doc["tables"] as? JsObj
        if (manifest == null || tables == null) throw BundleError("Invalid all.json: missing manifest or tables")
        validateManifest(manifest)

        val bundleSchema = manifest["schema_version"] as Double
        val current = schemaVersion()
        if (bundleSchema > current) {
            throw BundleError(
                "Bundle schema_version ${JsJson.numberString(bundleSchema)} is newer than this app " +
                    "(${JsJson.numberString(current.toDouble())}); upgrade the app to restore it.",
            )
        }
        val expected = (manifest["checksums"] as JsObj)["tables"] as String
        if (checksumTables(tables) != expected) {
            throw BundleError("Bundle integrity check failed: tables checksum mismatch")
        }
        if (!confirmOverwrite && hasData()) {
            throw BundleError("Refusing to overwrite a non-empty database; pass confirmOverwrite.")
        }

        val imported = LinkedHashMap<String, Int>()
        st.transaction { tx ->
            for (t in BACKUP_TABLES.asReversed()) tx.exec("DELETE FROM ${t.name}")
            for (t in BACKUP_TABLES) {
                val rows = (tables[t.name] as? List<*>).orEmpty().filterIsInstance<JsObj>()
                if (rows.isNotEmpty()) {
                    // Only the columns the bundle carries: older bundles predate
                    // later ALTER TABLEs, whose SQL defaults then apply.
                    val present = t.columns.filter { rows[0].has(it) }
                    val sql = "INSERT INTO ${t.name} (${present.joinToString(", ")}) VALUES (" +
                        present.joinToString(", ") { "?" } + ")"
                    for (row in rows) tx.exec(sql, *present.map { normalizeParam(row[it]) }.toTypedArray())
                }
                imported[t.name] = rows.size
            }
        }
        return ImportResult(imported, bundleSchema.toInt())
    }

    private fun readAllJson(data: ByteArray): ByteArray {
        val found = try {
            ZipReader.read(data, "all.json")
        } catch (_: Exception) {
            throw BundleError("Not a ZIP archive: end-of-central-directory not found")
        }
        return found ?: throw BundleError("Invalid bundle: all.json is missing")
    }

    internal companion object {
        const val FORMAT_VERSION = 1
        private val checksumRe = Regex("^sha256:[0-9a-f]{64}$")
        private val datetimeRe = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?(Z|[+-]\d{2}:\d{2})$""")

        /** SQLite INTEGER becomes a JS number, exactly as node:sqlite hands rows to JSON.stringify. */
        fun jsValue(v: Any?): Any? = when (v) {
            null, is String, is Boolean, is Double -> v
            is Long -> v.toDouble()
            is Int -> v.toDouble()
            is ByteArray -> String(v, Charsets.UTF_8)
            else -> v.toString()
        }

        fun normalizeParam(v: Any?): Any? = when (v) {
            null -> null
            is Boolean -> if (v) 1L else 0L
            is Double, is String -> v
            else -> v.toString()
        }

        /** "sha256:<hex>" over the compact canonical JSON of the tables, in BACKUP_TABLES order. */
        fun checksumTables(tables: JsObj): String {
            val ordered = JsObj()
            for (t in BACKUP_TABLES) {
                if (!tables.has(t.name)) continue
                ordered[t.name] = tables[t.name] ?: emptyList<Any?>()
            }
            val sum = MessageDigest.getInstance("SHA-256").digest(JsJson.stringify(ordered).toByteArray(Charsets.UTF_8))
            return "sha256:" + sum.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }

        fun validateManifest(m: JsObj) {
            fun fail(path: String, msg: String): Nothing =
                throw ValidationError(listOf(Issue("invalid_type", listOf(path), msg)))
            val fv = m["format_version"] as? Double
            if (fv == null || fv != FORMAT_VERSION.toDouble()) fail("format_version", "Invalid literal value, expected 1")
            if (m["app_version"] !is String) fail("app_version", "Expected string")
            val sv = m["schema_version"] as? Double
            if (sv == null || sv != Math.floor(sv) || sv <= 0) fail("schema_version", "Expected positive integer")
            val ea = m["exported_at"] as? String
            if (ea == null || !datetimeRe.matches(ea)) fail("exported_at", "Invalid datetime")
            val rc = m["row_counts"] as? JsObj ?: fail("row_counts", "Expected object")
            for (k in rc.keys) {
                val n = rc[k] as? Double
                if (n == null || n != Math.floor(n) || n < 0) fail("row_counts", "Expected nonnegative integer")
            }
            val cs = m["checksums"] as? JsObj ?: fail("checksums", "Expected object")
            val t = cs["tables"] as? String
            if (t == null || !checksumRe.matches(t)) fail("checksums", "Invalid checksum")
        }

        /** RFC 4180 as the TS exporter writes it: CRLF rows, null empty, JS number formatting. */
        fun rowsToCsv(columns: List<String>, rows: List<JsObj>): String {
            val lines = mutableListOf(columns.joinToString(",") { csvField(it) })
            for (row in rows) lines += columns.joinToString(",") { csvField(row[it]) }
            return lines.joinToString("\r\n")
        }

        private fun csvField(value: Any?): String {
            val s = when (value) {
                null -> return ""
                is String -> value
                is Double -> JsJson.numberString(value)
                is Boolean -> if (value) "true" else "false"
                else -> return ""
            }
            return if (s.any { it == '"' || it == ',' || it == '\r' || it == '\n' }) {
                "\"" + s.replace("\"", "\"\"") + "\""
            } else {
                s
            }
        }
    }
}
