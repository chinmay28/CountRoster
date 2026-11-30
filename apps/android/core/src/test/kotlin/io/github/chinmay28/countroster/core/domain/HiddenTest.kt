package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.TestApp
import io.github.chinmay28.countroster.core.assertThrows
import io.github.chinmay28.countroster.core.obj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of server/internal/core/hidden_test.go. */
class HiddenTest {
    @Test fun hiddenDefaults() {
        val a = TestApp()
        assertEquals(0, a.create("name" to "Water").isHidden)
        assertEquals(1, a.create("name" to "Secret", "is_hidden" to 1).isHidden)
    }

    @Test fun listExcludesHidden() {
        val a = TestApp()
        val visible = a.create("name" to "Visible")
        a.create("name" to "Hidden", "is_hidden" to 1)
        assertEquals(listOf(visible.id), a.app.trackers.list().map { it.id })
        assertEquals(2, a.app.trackers.list(includeHidden = true).size)
    }

    @Test fun includeHiddenComposesWithIncludeArchived() {
        val a = TestApp()
        val hidden = a.create("name" to "Hidden", "is_hidden" to 1)
        a.app.trackers.archive(hidden.id)
        assertTrue(a.app.trackers.list(includeArchived = true).isEmpty())
        assertTrue(a.app.trackers.list(includeHidden = true).isEmpty())
        assertEquals(listOf(hidden.id), a.app.trackers.list(includeArchived = true, includeHidden = true).map { it.id })
    }

    @Test fun hideUnhideViaUpdate() {
        val a = TestApp()
        val tr = a.create("name" to "Coffee")
        assertEquals(1, a.app.trackers.update(tr.id, obj("is_hidden" to 1)).isHidden)
        assertTrue(a.app.trackers.list().none { it.id == tr.id })
        assertEquals(0, a.app.trackers.update(tr.id, obj("is_hidden" to 0)).isHidden)
    }

    @Test fun derivationsCannotMixVisibility() {
        val a = TestApp()
        val visSource = a.create("name" to "Revenue", "kind" to "number")
        assertThrows<DerivedTrackerError> {
            a.create("name" to "Secret profit", "kind" to "number", "is_hidden" to 1, "links" to listOf(obj("source_id" to visSource.id, "coefficient" to 1)))
        }
        val hidSource = a.create("name" to "Secret revenue", "kind" to "number", "is_hidden" to 1)
        assertThrows<DerivedTrackerError> {
            a.create("name" to "Profit", "kind" to "number", "links" to listOf(obj("source_id" to hidSource.id, "coefficient" to 1)))
        }
        // The rejected creates rolled back with their links.
        assertEquals(2, a.app.trackers.list(includeHidden = true).size)
    }

    @Test fun hiddenDerivationOverHiddenSources() {
        val a = TestApp()
        val trA = a.create("name" to "A", "kind" to "number", "is_hidden" to 1)
        val trB = a.create("name" to "B", "kind" to "number", "is_hidden" to 1)
        val derived = a.create(
            "name" to "A minus B", "kind" to "number", "is_hidden" to 1,
            "links" to listOf(obj("source_id" to trA.id, "coefficient" to 1), obj("source_id" to trB.id, "coefficient" to -1)),
        )
        assertEquals(1, derived.isDerived)
        assertEquals(1, derived.isHidden)
        a.log(trA.id, "value" to 5)
        a.log(trB.id, "value" to 2)
        assertEquals(3.0, a.app.entries.forTracker(derived.id).sumOf { it.value }, 0.0)
    }

    @Test fun setLinksRejectsOtherVisibility() {
        val a = TestApp()
        val hiddenSource = a.create("name" to "H", "is_hidden" to 1)
        val derived = a.create("name" to "D", "kind" to "number")
        val err = assertThrows<DerivedTrackerError> {
            a.app.trackers.setLinks(derived.id, listOf(TrackerLinkInput(hiddenSource.id, 1.0)))
        }
        assertEquals(
            "Hidden and visible trackers cannot share a derivation: source \"H\" is hidden but the derived tracker is visible.",
            err.message,
        )
    }

    @Test fun rejectsVisibilityFlipsSplittingDerivation() {
        val a = TestApp()
        val source = a.create("name" to "Revenue", "kind" to "number")
        a.create("name" to "Profit", "kind" to "number", "links" to listOf(obj("source_id" to source.id, "coefficient" to 1)))
        assertThrows<DerivedTrackerError> { a.app.trackers.update(source.id, obj("is_hidden" to 1)) }
        val hSource = a.create("name" to "H", "kind" to "number", "is_hidden" to 1)
        val hDerived = a.create(
            "name" to "D", "kind" to "number", "is_hidden" to 1,
            "links" to listOf(obj("source_id" to hSource.id, "coefficient" to 1)),
        )
        assertThrows<DerivedTrackerError> { a.app.trackers.update(hDerived.id, obj("is_hidden" to 0)) }
    }

    @Test fun unhideWithReplacementLinks() {
        val a = TestApp()
        val hiddenSource = a.create("name" to "H", "kind" to "number", "is_hidden" to 1)
        val visibleSource = a.create("name" to "V", "kind" to "number")
        val derived = a.create(
            "name" to "D", "kind" to "number", "is_hidden" to 1,
            "links" to listOf(obj("source_id" to hiddenSource.id, "coefficient" to 1)),
        )
        val updated = a.app.trackers.update(
            derived.id, obj("is_hidden" to 0, "links" to listOf(obj("source_id" to visibleSource.id, "coefficient" to 1))),
        )
        assertEquals(0, updated.isHidden)
        assertEquals(listOf(visibleSource.id), a.app.trackers.links(derived.id).map { it.sourceId })
    }
}
