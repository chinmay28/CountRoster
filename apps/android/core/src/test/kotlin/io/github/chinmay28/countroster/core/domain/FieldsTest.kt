package io.github.chinmay28.countroster.core.domain

import io.github.chinmay28.countroster.core.TestApp
import io.github.chinmay28.countroster.core.assertThrows
import io.github.chinmay28.countroster.core.obj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Port of server/internal/core/fields_test.go. The running example is a
 * milk-feeding tracker carrying "Feed type" (choice) and "Wet diaper" (flag).
 */
class FieldsTest {
    private fun setFields(a: TestApp, trackerId: String, spec: List<Any?>) = a.app.fields.replace(trackerId, spec)

    private class Feeding(val tracker: Tracker, val feedType: TrackerField, val wetDiaper: TrackerField)

    private fun feedingTracker(a: TestApp): Feeding {
        val tracker = a.create("name" to "Milk", "kind" to "number", "unit" to "ml")
        val fields = setFields(
            a, tracker.id,
            listOf(
                obj(
                    "name" to "Feed type", "kind" to "choice",
                    "options" to listOf(obj("label" to "Bottle", "color" to "#4ECDC4"), obj("label" to "Formula"), obj("label" to "Breast")),
                ),
                obj("name" to "Wet diaper", "kind" to "flag"),
            ),
        )
        assertEquals(2, fields.size)
        return Feeding(tracker, fields[0], fields[1])
    }

    @Test fun fieldsReplaceAndList() {
        val a = TestApp()
        val f = feedingTracker(a)
        assertEquals("Feed type", f.feedType.name)
        assertEquals("choice", f.feedType.kind)
        assertEquals(listOf("Bottle", "Formula", "Breast"), f.feedType.options.map { it.label })
        assertEquals("#4ECDC4", f.feedType.options[0].color)
        assertNull(f.feedType.options[1].color)
        assertEquals("flag", f.wetDiaper.kind)
        assertTrue(f.wetDiaper.options.isEmpty())
        assertEquals(0, f.feedType.sortOrder)
        assertEquals(1, f.wetDiaper.sortOrder)
        val listed = a.app.fields.list(f.tracker.id)
        assertEquals(2, listed.size)
        assertEquals(f.feedType.id, listed[0].id)
    }

    @Test fun fieldsChoiceNeedsOptions() {
        assertThrows<ValidationError> { Validate.trackerFieldsInput(listOf(obj("name" to "Feed type", "kind" to "choice"))) }
        assertThrows<ValidationError> {
            Validate.trackerFieldsInput(listOf(obj("name" to "Wet diaper", "kind" to "flag", "options" to listOf(obj("label" to "Yes")))))
        }
        assertThrows<ValidationError> { Validate.trackerFieldsInput(listOf(obj("name" to "Feed type", "kind" to "colour"))) }
    }

    @Test fun fieldsRejectedOnDerivedTracker() {
        val a = TestApp()
        val source = a.create("name" to "Milk")
        val derived = a.create("name" to "Total", "links" to listOf(obj("source_id" to source.id)))
        val spec = listOf(obj("name" to "Note", "kind" to "text"))
        assertThrows<DerivedTrackerError> { setFields(a, derived.id, spec) }
        assertThrows<NotFoundError> { setFields(a, "missing", spec) }
    }

    @Test fun entryCarriesFieldAnswers() {
        val a = TestApp()
        val f = feedingTracker(a)
        val entry = a.log(f.tracker.id, "value" to 120, "fields" to obj(f.feedType.id to f.feedType.options[0].id, f.wetDiaper.id to true))
        assertEquals(2, entry.fields.size)
        assertEquals(f.feedType.id, entry.fields[0].fieldId)
        assertEquals(f.feedType.options[0].id, entry.fields[0].optionId)
        assertNull(entry.fields[0].numberValue)
        assertNull(entry.fields[0].textValue)
        assertEquals(1.0, entry.fields[1].numberValue!!, 0.0)
        assertEquals(2, a.app.entries.get(entry.id)!!.fields.size)
        val list = a.app.entries.forTracker(f.tracker.id)
        assertEquals(1, list.size)
        assertEquals(2, list[0].fields.size)
        assertTrue(a.log(f.tracker.id, "value" to 60).fields.isEmpty())
    }

    @Test fun entryFieldAnswerValidation() {
        val a = TestApp()
        val f = feedingTracker(a)
        assertThrows<ValidationError> { a.log(f.tracker.id, "fields" to obj("nope" to "x")) }
        assertThrows<ValidationError> { a.log(f.tracker.id, "fields" to obj(f.feedType.id to "not-an-option")) }
        assertThrows<ValidationError> { a.log(f.tracker.id, "fields" to obj(f.wetDiaper.id to 2)) }
        for (raw in listOf<Any>(false, 0)) {
            val entry = a.log(f.tracker.id, "fields" to obj(f.wetDiaper.id to raw))
            assertEquals(1, entry.fields.size)
            assertEquals(0.0, entry.fields[0].numberValue!!, 0.0)
        }
        val before = a.app.entries.forTracker(f.tracker.id).size
        assertThrows<ValidationError> { a.log(f.tracker.id, "value" to 99, "fields" to obj(f.feedType.id to "bogus")) }
        assertEquals(before, a.app.entries.forTracker(f.tracker.id).size)
    }

    @Test fun unansweredIsAlwaysLegitimate() {
        val a = TestApp()
        val f = feedingTracker(a)
        val bare = a.log(f.tracker.id, "value" to 120)
        assertTrue(bare.fields.isEmpty())
        a.log(f.tracker.id, "value" to 60, "fields" to obj())
        val partial = a.log(f.tracker.id, "value" to 90, "fields" to obj(f.feedType.id to f.feedType.options[0].id))
        assertEquals(1, partial.fields.size)
        val full = a.log(f.tracker.id, "value" to 30, "fields" to obj(f.feedType.id to f.feedType.options[0].id, f.wetDiaper.id to true))
        val cleared = a.app.entries.update(full.id, obj("fields" to obj(f.feedType.id to null, f.wetDiaper.id to null)))
        assertTrue(cleared.fields.isEmpty())

        val fields = setFields(
            a, f.tracker.id,
            listOf(
                obj(
                    "id" to f.feedType.id, "name" to "Feed type", "kind" to "choice",
                    "options" to listOf(obj("id" to f.feedType.options[0].id, "label" to "Bottle")),
                ),
                obj("id" to f.wetDiaper.id, "name" to "Wet diaper", "kind" to "flag"),
                obj("name" to "Side", "kind" to "choice", "options" to listOf(obj("label" to "Left"))),
            ),
        )
        assertEquals(3, fields.size)
        a.app.entries.update(bare.id, obj("value" to 125))
        val unset = a.app.stats.fieldBreakdown(f.tracker.id, fields[2].id).last()
        assertEquals("", unset.key)
        assertEquals("Not set", unset.label)
        assertEquals(4, unset.count)
    }

    @Test fun entryUpdateRewritesAnswers() {
        val a = TestApp()
        val f = feedingTracker(a)
        val entry = a.log(f.tracker.id, "value" to 120, "fields" to obj(f.feedType.id to f.feedType.options[0].id, f.wetDiaper.id to 1))
        val updated = a.app.entries.update(entry.id, obj("value" to 150, "fields" to obj(f.feedType.id to f.feedType.options[2].id)))
        assertEquals(150.0, updated.value, 0.0)
        assertEquals(2, updated.fields.size)
        assertEquals(f.feedType.options[2].id, updated.fields[0].optionId)
        val cleared = a.app.entries.update(entry.id, obj("fields" to obj(f.wetDiaper.id to null)))
        assertEquals(listOf(f.feedType.id), cleared.fields.map { it.fieldId })
    }

    @Test fun entryDeleteCascadesAnswers() {
        val a = TestApp()
        val f = feedingTracker(a)
        val entry = a.log(f.tracker.id, "fields" to obj(f.feedType.id to f.feedType.options[0].id))
        a.app.entries.delete(entry.id)
        assertTrue(a.storage.query("SELECT id FROM entry_field_values WHERE entry_id = ?", entry.id).isEmpty())
    }

    @Test fun fieldsReplacePreservesAndPrunes() {
        val a = TestApp()
        val f = feedingTracker(a)
        val entry = a.log(f.tracker.id, "value" to 120, "fields" to obj(f.feedType.id to f.feedType.options[0].id, f.wetDiaper.id to true))
        val after = setFields(
            a, f.tracker.id,
            listOf(
                obj(
                    "id" to f.feedType.id, "name" to "How fed", "kind" to "choice",
                    "options" to listOf(
                        obj("id" to f.feedType.options[0].id, "label" to "Bottle"),
                        obj("id" to f.feedType.options[1].id, "label" to "Formula"),
                    ),
                ),
            ),
        )
        assertEquals(1, after.size)
        assertEquals(f.feedType.id, after[0].id)
        assertEquals("How fed", after[0].name)
        assertEquals(2, after[0].options.size)
        val got = a.app.entries.get(entry.id)!!
        assertEquals(1, got.fields.size)
        assertEquals(f.feedType.options[0].id, got.fields[0].optionId)
    }

    @Test fun fieldsChangingKindClearsAnswers() {
        val a = TestApp()
        val f = feedingTracker(a)
        val entry = a.log(f.tracker.id, "fields" to obj(f.feedType.id to f.feedType.options[0].id))
        setFields(a, f.tracker.id, listOf(obj("id" to f.feedType.id, "name" to "Feed type", "kind" to "text")))
        assertTrue(a.app.entries.get(entry.id)!!.fields.isEmpty())
    }

    @Test fun fieldBreakdown() {
        val a = TestApp()
        val f = feedingTracker(a)
        val (bottle, formula, breast) = f.feedType.options
        a.log(f.tracker.id, "value" to 120, "fields" to obj(f.feedType.id to bottle.id, f.wetDiaper.id to true))
        a.log(f.tracker.id, "value" to 80, "fields" to obj(f.feedType.id to bottle.id, f.wetDiaper.id to false))
        a.log(f.tracker.id, "value" to 50, "fields" to obj(f.feedType.id to breast.id))
        a.log(f.tracker.id, "value" to 30)

        val slices = a.app.stats.fieldBreakdown(f.tracker.id, f.feedType.id)
        assertEquals(
            listOf(
                listOf(bottle.id, "Bottle", 200.0, 2),
                listOf(formula.id, "Formula", 0.0, 0),
                listOf(breast.id, "Breast", 50.0, 1),
                listOf("", "Not set", 30.0, 1),
            ),
            slices.map { listOf(it.key, it.label, it.total, it.count) },
        )
        assertTrue(slices.all { it.fieldId == f.feedType.id })
        assertEquals("#4ECDC4", slices[0].color)

        val flags = a.app.stats.fieldBreakdown(f.tracker.id, f.wetDiaper.id)
        assertEquals(
            listOf(listOf("Yes", 120.0, 1), listOf("No", 80.0, 1), listOf("Not set", 80.0, 2)),
            flags.map { listOf(it.label, it.total, it.count) },
        )
    }

    @Test fun fieldBreakdownRangeAndErrors() {
        val a = TestApp()
        val f = feedingTracker(a)
        val bottle = f.feedType.options[0]
        a.log(f.tracker.id, "value" to 100, "occurred_at" to "2026-05-24T09:00:00.000-07:00", "fields" to obj(f.feedType.id to bottle.id))
        a.log(f.tracker.id, "value" to 40, "occurred_at" to "2026-05-25T09:00:00.000-07:00", "fields" to obj(f.feedType.id to bottle.id))
        val slices = a.app.stats.fieldBreakdown(
            f.tracker.id, f.feedType.id, TimeRange("2026-05-25T00:00:00.000-07:00", "2026-05-26T00:00:00.000-07:00"),
        )
        assertEquals(40.0, slices[0].total, 0.0)
        assertEquals(1, slices[0].count)
        assertThrows<NotFoundError> { a.app.stats.fieldBreakdown(f.tracker.id, "nope") }
        val other = a.create("name" to "Sleep")
        val otherFields = setFields(a, other.id, listOf(obj("name" to "Where", "kind" to "text")))
        assertThrows<NotFoundError> { a.app.stats.fieldBreakdown(f.tracker.id, otherFields[0].id) }
        val numeric = setFields(a, other.id, listOf(obj("name" to "Minutes", "kind" to "number")))
        assertThrows<ValidationError> { a.app.stats.fieldBreakdown(other.id, numeric[0].id) }
    }

    @Test fun fieldBreakdownText() {
        val a = TestApp()
        val tracker = a.create("name" to "Sleep", "kind" to "duration")
        val where = setFields(a, tracker.id, listOf(obj("name" to "Where", "kind" to "text")))[0]
        a.log(tracker.id, "value" to 30, "fields" to obj(where.id to "crib"))
        a.log(tracker.id, "value" to 90, "fields" to obj(where.id to "stroller"))
        a.log(tracker.id, "value" to 20, "fields" to obj(where.id to "crib"))
        a.log(tracker.id, "value" to 5, "fields" to obj(where.id to "   "))
        val slices = a.app.stats.fieldBreakdown(tracker.id, where.id)
        assertEquals(3, slices.size)
        assertEquals("stroller" to 90.0, slices[0].label to slices[0].total)
        assertEquals(listOf("crib", 50.0, 2), listOf(slices[1].label, slices[1].total, slices[1].count))
        assertEquals("Not set" to 1, slices[2].label to slices[2].count)
    }

    @Test fun logManyCarriesFieldAnswers() {
        val a = TestApp()
        val f = feedingTracker(a)
        val entries = a.app.entries.logMany(
            listOf(
                obj("tracker_id" to f.tracker.id, "value" to 120, "fields" to obj(f.feedType.id to f.feedType.options[0].id)),
                obj("tracker_id" to f.tracker.id, "value" to 60, "fields" to obj(f.wetDiaper.id to true)),
            ),
        )
        assertEquals(2, entries.size)
        assertEquals(f.feedType.options[0].id, entries[0].fields.single().optionId)
        assertEquals(1.0, entries[1].fields.single().numberValue!!, 0.0)
        val before = a.app.entries.forTracker(f.tracker.id).size
        assertThrows<ValidationError> {
            a.app.entries.logMany(
                listOf(
                    obj("tracker_id" to f.tracker.id, "value" to 10),
                    obj("tracker_id" to f.tracker.id, "value" to 20, "fields" to obj(f.feedType.id to "bogus")),
                ),
            )
        }
        assertEquals(before, a.app.entries.forTracker(f.tracker.id).size)
    }
}
