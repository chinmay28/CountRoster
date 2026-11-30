package io.github.chinmay28.countroster.phone

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.github.chinmay28.countroster.core.backup.BackupService
import io.github.chinmay28.countroster.core.backup.ImportResult
import io.github.chinmay28.countroster.core.db.MigrationRunner
import io.github.chinmay28.countroster.core.domain.CoreApp
import io.github.chinmay28.countroster.core.domain.SystemClock
import io.github.chinmay28.countroster.core.mode.LegacyMigration
import io.github.chinmay28.countroster.countRoster
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * "Run on this phone"'s data: one SQLite file in private storage, created by
 * the server's own migrations (so it *is* a CountRoster database), with the
 * domain from :core over it. Every read and write runs on one background
 * thread ([run]) — the same single connection the server uses.
 */
class PhoneData(context: Context) {
    private val app = context.applicationContext
    private val file = File(app.filesDir, "phone/countroster.sqlite").apply { parentFile?.mkdirs() }
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "phone-db") }
    private val dispatcher = executor.asCoroutineDispatcher()

    private val db: SQLiteDatabase = SQLiteDatabase.openOrCreateDatabase(file, null).apply {
        setForeignKeyConstraintsEnabled(true)
        enableWriteAheadLogging()
    }
    val storage = AndroidStorage(db)
    val core: CoreApp
    val backup: BackupService

    init {
        MigrationRunner.run(storage)
        val clock = SystemClock()
        core = CoreApp(storage, clock)
        backup = BackupService(storage, clock)
    }

    /** Runs [block] on the database thread. */
    suspend fun <T> run(block: PhoneData.() -> T): T = withContext(dispatcher) { block() }

    val appVersion: String get() = io.github.chinmay28.countroster.displayVersion

    /** The one-time offer to bring the old engine's data over (see LegacyMigration). */
    fun legacyOffer(): LegacyMigration.Offer {
        val modes = app.countRoster.modes
        return LegacyMigration.offer(modes.legacyDatabase.exists(), modes.legacyMigrationAnswered, backup.hasData())
    }

    /**
     * Copies the engine database's rows into this one through the backup
     * bundle path — the same export → checksum → import a server restore
     * takes, so nothing but the bundle tables comes across (not the old
     * engine's cloud-backup credentials). The old file is left where it is.
     */
    fun migrateLegacy(): ImportResult {
        val modes = app.countRoster.modes
        val old = SQLiteDatabase.openDatabase(modes.legacyDatabase.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            val oldStorage = AndroidStorage(old)
            MigrationRunner.run(oldStorage) // an older engine's schema: bring it level first
            val bundle = BackupService(oldStorage, SystemClock()).exportBundle(appVersion)
            return backup.importBundle(bundle, confirmOverwrite = true)
        } finally {
            old.close()
            modes.legacyMigrationAnswered = true
        }
    }

    fun declineLegacy() {
        app.countRoster.modes.legacyMigrationAnswered = true
    }
}
