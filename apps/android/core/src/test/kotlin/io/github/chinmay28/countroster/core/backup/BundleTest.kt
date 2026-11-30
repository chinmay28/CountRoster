package io.github.chinmay28.countroster.core.backup

import io.github.chinmay28.countroster.core.TestApp
import io.github.chinmay28.countroster.core.assertThrows
import io.github.chinmay28.countroster.core.obj
import io.github.chinmay28.countroster.core.repoRoot
import io.github.chinmay28.countroster.core.domain.Tracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Port of server/internal/backup/bundle_test.go, plus the cross-implementation
 * guarantees in both directions that matter to the phone: the TS core's
 * golden bundle (server/internal/backup/testdata) and a bundle the Go server
 * exported (go-bundle.zip, with its manifest checksum) both import here with
 * the checksum verifying, and re-hash to exactly the checksum they carry.
 */
class BundleTest {
    private class Fixture {
        val t = TestApp()
        val backup = BackupService(t.storage, t.clock)

        fun seed(): Tracker {
            val tracker = t.create("name" to "Coffee", "target" to 3)
            t.log(tracker.id, "value" to 1)
            t.log(tracker.id, "value" to 2)
            val note = t.app.notes.create(obj("tracker_id" to tracker.id, "body" to "first"))
            t.app.notes.update(note.id, obj("body" to "second"))
            val group = t.app.groups.create(obj("name" to "Morning"))
            t.app.groups.addTracker(group.id, tracker.id)
            return tracker
        }
    }

    private val checksumRe = Regex("^sha256:[0-9a-f]{64}$")

    @Test fun buildManifest() {
        val f = Fixture()
        f.seed()
        val m = f.backup.buildManifest("1.2.3")
        assertEquals("1.2.3", m["app_version"])
        val counts = m["row_counts"] as JsObj
        assertEquals(listOf(1.0, 2.0, 1.0), listOf(counts["trackers"], counts["entries"], counts["note_edits"]))
        assertTrue(checksumRe.matches((m["checksums"] as JsObj)["tables"] as String))
        assertEquals(11.0, m["schema_version"])
        assertEquals(1.0, m["format_version"])
    }

    @Test fun exportBundleZipContents() {
        val f = Fixture()
        f.seed()
        val file = File.createTempFile("bundle", ".zip").apply { writeBytes(f.backup.exportBundle("1.0.0")) }
        ZipFile(file).use { zip ->
            val names = zip.entries().toList().map { it.name }
            for (want in listOf("manifest.json", "all.json", "exports/trackers.csv", "exports/entries.csv")) {
                assertTrue("missing $want", want in names)
            }
            assertTrue(zip.entries().toList().all { it.method == ZipEntry.STORED })
            val csv = zip.getInputStream(zip.getEntry("exports/trackers.csv")).readBytes().decodeToString()
            assertTrue(csv.split("\r\n")[0].contains("name"))
            assertTrue(csv.contains("Coffee"))
        }
        file.delete()
    }

    @Test fun roundTripExportImport() {
        val src = Fixture()
        src.seed()
        val data = src.backup.exportBundle("1.0.0")
        val dest = Fixture()
        val result = dest.backup.importBundle(data, false)
        assertEquals(1, result.importedRows["trackers"])
        assertEquals(2, result.importedRows["entries"])
        val trackers = dest.t.app.trackers.list()
        assertEquals(listOf("Coffee"), trackers.map { it.name })
        assertEquals(2, dest.t.app.entries.forTracker(trackers[0].id).size)
        assertEquals(listOf("second"), dest.t.app.notes.forTracker(trackers[0].id).map { it.body })
    }

    @Test fun refusesOverwriteWithoutConfirm() {
        val f = Fixture()
        f.seed()
        val data = f.backup.exportBundle("1.0.0")
        val err = assertThrows<BundleError> { f.backup.importBundle(data, false) }
        assertTrue(err.message!!.contains("non-empty"))
        assertEquals(1, f.backup.importBundle(data, true).importedRows["trackers"])
    }

    @Test fun checksumDetectsTampering() {
        val f = Fixture()
        f.seed()
        val data = f.backup.exportBundle("1.0.0")
        val tampered = String(data, Charsets.ISO_8859_1).replace("Coffee", "Teaaaa").toByteArray(Charsets.ISO_8859_1)
        val err = assertThrows<BundleError> { Fixture().backup.importBundle(tampered, false) }
        assertEquals("Bundle integrity check failed: tables checksum mismatch", err.message)
    }

    @Test fun rejectsWhatIsNotABundle() {
        val f = Fixture()
        assertEquals(
            "Not a ZIP archive: end-of-central-directory not found",
            assertThrows<BundleError> { f.backup.importBundle("hello".toByteArray(), false) }.message,
        )
    }

    /** The TS core's bundle: imports, verifies, and re-hashes to the Node checksum. */
    @Test fun importsNodeBundle() {
        val data = File(repoRoot, "server/internal/backup/testdata/node-bundle.zip").readBytes()
        val nodeManifest = JsJson.parse(File(repoRoot, "server/internal/backup/testdata/node-manifest.json").readText()) as JsObj
        val f = Fixture()
        val result = f.backup.importBundle(data, false)
        val rowCounts = nodeManifest["row_counts"] as JsObj
        for (table in rowCounts.keys) assertEquals(table, (rowCounts[table] as Double).toInt(), result.importedRows[table])

        val shared = projectOnto(bundleTables(data), f.backup.readAllTables())
        assertEquals((nodeManifest["checksums"] as JsObj)["tables"], BackupService.checksumTables(shared))

        val byName = f.t.app.trackers.list(includeArchived = true, includeHidden = true).associateBy { it.name }
        val profit = byName.getValue("Profit")
        assertEquals(1, profit.isDerived)
        assertEquals(100.25 - 30.125, f.t.app.entries.forTracker(profit.id).sumOf { it.value }, 0.0)
        assertEquals(1, byName.getValue("Secret").isHidden)
        assertNotNull(byName.getValue("Old habit").archivedAt)
        assertEquals(1, byName.getValue("Weight").isSnapshot)
    }

    /** Node bundle → phone → export → phone again, checksums stable. */
    @Test fun bundleMatchesChecksumAfterReimport() {
        val first = Fixture()
        first.backup.importBundle(File(repoRoot, "server/internal/backup/testdata/node-bundle.zip").readBytes(), false)
        val second = Fixture()
        second.backup.importBundle(first.backup.exportBundle("0.1.0"), false)
        assertEquals(
            (first.backup.buildManifest("x")["checksums"] as JsObj)["tables"],
            (second.backup.buildManifest("x")["checksums"] as JsObj)["tables"],
        )
    }

    /**
     * A bundle the Go server exported (stored entries with data descriptors,
     * custom fields, a snapshot with a secondary unit and period window):
     * every table and column at today's schema, so the whole re-hash must
     * equal the server's own checksum — the phone's database is the server's.
     */
    @Test fun importsGoServerBundleByteForByte() {
        val data = javaClass.getResourceAsStream("/go-bundle.zip")!!.readBytes()
        val goChecksum = javaClass.getResourceAsStream("/go-bundle.checksum")!!.readBytes().decodeToString().trim()
        val f = Fixture()
        f.backup.importBundle(data, false)
        assertEquals(goChecksum, BackupService.checksumTables(f.backup.readAllTables()))
        // …and what the phone exports from it carries the same checksum.
        val again = f.backup.exportBundle("phone")
        val manifest = (JsJson.parse(ZipReader.read(again, "manifest.json")!!.decodeToString()) as JsObj)
        assertEquals(goChecksum, (manifest["checksums"] as JsObj)["tables"])

        val coffee = f.t.app.trackers.list().first { it.name == "Coffee" }
        val fields = f.t.app.fields.list(coffee.id)
        assertEquals(listOf("Kind", "Decaf", "Where"), fields.map { it.name })
        val answered = f.t.app.entries.forTracker(coffee.id).first() // logged the day before the others
        assertEquals(3, answered.fields.size)
        assertEquals("with \"quotes\", commas\nand ☕", answered.fields[2].textValue)
        val weight = f.t.app.trackers.list().first { it.name == "Weight" }
        assertEquals(listOf(420, 8), listOf(weight.dayStartMinute, weight.monthStartDay))
        assertEquals("lb+16oz", weight.secondaryUnit)
    }

    @Test fun refusesANewerSchema() {
        val src = Fixture()
        src.seed()
        src.t.storage.exec("UPDATE app_meta SET value = '99' WHERE key = 'schema_version'")
        val data = src.backup.exportBundle("future")
        val err = assertThrows<BundleError> { Fixture().backup.importBundle(data, false) }
        assertEquals("Bundle schema_version 99 is newer than this app (11); upgrade the app to restore it.", err.message)
    }

    private fun bundleTables(data: ByteArray): JsObj =
        (JsJson.parse(ZipReader.read(data, "all.json")!!.decodeToString()) as JsObj)["tables"] as JsObj

    private fun projectOnto(want: JsObj, have: JsObj): JsObj {
        val out = JsObj()
        for (table in want.keys) {
            val wantRows = want[table] as? List<*> ?: emptyList<Any?>()
            val haveRows = have[table] as? List<*> ?: emptyList<Any?>()
            val columns = (wantRows.firstOrNull() as? JsObj)?.keys ?: emptyList()
            out[table] = haveRows.map { item ->
                val row = item as? JsObj ?: return@map item
                JsObj().also { n -> for (c in columns) n[c] = row[c] }
            }
        }
        return out
    }
}
