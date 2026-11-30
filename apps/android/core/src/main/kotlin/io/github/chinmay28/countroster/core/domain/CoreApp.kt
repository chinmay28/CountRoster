package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.db.Storage
import java.time.ZoneId

/**
 * The composed domain layer — server/internal/core/app.go's `App`, over a
 * [Storage] the caller has already migrated ([io.github.chinmay28.countroster.core.db.MigrationRunner]).
 * [zone] is where periods are bucketed: the device's zone, read on each call
 * so a zone change applies without a restart.
 */
class CoreApp(
    val storage: Storage,
    val clock: Clock = SystemClock(),
    val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    val trackers = TrackerService(storage, clock)
    val fields = FieldService(storage, clock)
    val entries = EntryService(storage, clock)
    val notes = NoteService(storage, clock)
    val groups = GroupService(storage, clock)
    val stats = StatsService(storage, clock, zone)
}
