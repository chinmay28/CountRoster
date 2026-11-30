package io.github.chinmay28.countroster.core.domain

/** Port of server/internal/core/errors.go. Messages match the server's word for word. */
open class CoreException(message: String) : RuntimeException(message)

/** "Tracker not found: …" — the server's 404. */
class NotFoundError(val kind: String, val id: String) : CoreException("$kind not found: $id")

/** An invalid derivation (logging on a derived tracker, a bad source…) — the server's 400. */
class DerivedTrackerError(message: String) : CoreException(message)

/** Archiving/deleting a tracker a derivation still uses — the server's 409. */
class TrackerInUseError(
    val trackerId: String,
    val dependents: List<Pair<String, String>>,
    val action: String,
) : CoreException(describe(dependents, action)) {
    private companion object {
        fun describe(dependents: List<Pair<String, String>>, action: String): String {
            val names = dependents.joinToString(", ") { "\"${it.second}\"" }
            val (plural, them) = if (dependents.size != 1) "s" to "them" else "" to "it"
            return "Cannot $action this tracker: it is a source for derived tracker$plural $names. " +
                "Delete or unlink $them first."
        }
    }
}

/** One validation failure, in the server's (Zod-like) shape. */
data class Issue(val code: String, val path: List<Any>, val message: String)

/** The server's 400 "Validation failed". */
class ValidationError(val issues: List<Issue>) : CoreException(
    if (issues.isEmpty()) "Validation failed" else "Validation failed: ${issues[0].message}",
)
