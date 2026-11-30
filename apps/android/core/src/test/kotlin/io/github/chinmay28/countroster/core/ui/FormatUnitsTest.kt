package io.github.chinmay28.countroster.core.ui

import io.github.chinmay28.countroster.core.LA
import io.github.chinmay28.countroster.core.TestApp
import io.github.chinmay28.countroster.core.domain.Entry
import io.github.chinmay28.countroster.core.domain.EntryFieldValue
import io.github.chinmay28.countroster.core.domain.TrackerField
import io.github.chinmay28.countroster.core.domain.TrackerFieldOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.util.Locale

/** Ports of apps/web/src/lib/{format,units,color,fields,quick}.test.ts and HiddenMode's rule. */
class FormatUnitsTest {
    private fun tracker(vararg pairs: Pair<String, Any?>) = TestApp().create("name" to "T", *pairs)

    @Test fun formatDuration() {
        assertEquals("0s", Format.formatDuration(0.0))
        assertEquals("1m 3s", Format.formatDuration(63.0))
        assertEquals("1h 1m 1s", Format.formatDuration(3661.0))
        assertEquals("1h", Format.formatDuration(3600.0))
    }

    @Test fun formatNumber() {
        assertEquals("5", Format.formatNumber(5.0))
        assertEquals("2.5 cups", Format.formatNumber(2.5, "cups"))
        assertEquals("$5", Format.formatNumber(5.0, "$"))
        assertEquals("€12.5", Format.formatNumber(12.5, "€"))
        assertEquals("£3", Format.formatNumber(3.0, "£"))
        assertEquals("-$5", Format.formatNumber(-5.0, "$"))
        assertEquals("$1,981,284", Format.formatNumber(1981284.0, "$"))
        assertEquals("$403,612.5", Format.formatNumber(403612.5, "$"))
        assertEquals("-$55,000", Format.formatNumber(-55000.0, "$"))
        assertEquals("1234567", Format.formatNumber(1234567.0))
        assertEquals("1234567 steps", Format.formatNumber(1234567.0, "steps"))
        assertEquals("0.33", Format.formatNumber(1.0 / 3))
    }

    @Test fun formatValueByKind() {
        assertEquals("1m 30s", Format.formatValue(tracker("kind" to "duration"), 90.0))
        assertEquals("Yes", Format.formatValue(tracker("kind" to "boolean"), 1.0))
        assertEquals("No", Format.formatValue(tracker("kind" to "boolean"), 0.0))
        assertEquals("200 mg", Format.formatValue(tracker("kind" to "number", "unit" to "mg"), 200.0))
    }

    @Test fun formatRelativeTime() {
        val now = OffsetDateTime.parse("2026-05-25T12:00:00-07:00").toInstant()
        fun ago(minutes: Long) = Format.formatRelativeTime(now.minusSeconds(minutes * 60).toString(), now, LA, Locale.US)
        assertEquals("just now", ago(0))
        assertEquals("12m ago", ago(12))
        assertEquals("3h ago", ago(180))
        assertEquals("Yesterday", ago(60 * 24))
        assertEquals("3d ago", ago(60 * 24 * 3))
        assertEquals("May 16, 2026", ago(60 * 24 * 9))
        assertEquals("just now", ago(-30))
    }

    @Test fun datetimeLocalRoundTrip() {
        val iso = Format.fromDatetimeLocalValue("2026-05-25T14:32", LA)
        assertEquals("2026-05-25T14:32:00.000-07:00", iso)
        assertEquals("2026-05-25T14:32", Format.toDatetimeLocalValue(iso, LA))
    }

    @Test fun periodWindowFormatting() {
        assertEquals(
            listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "28th"),
            listOf(1, 2, 3, 4, 11, 12, 13, 21, 22, 28).map(Format::ordinal),
        )
        assertEquals("00:00", Format.minuteToTimeInput(0))
        assertEquals("07:00", Format.minuteToTimeInput(420))
        assertEquals("23:59", Format.minuteToTimeInput(1439))
        assertEquals(420, Format.timeInputFromValue("07:00"))
        assertEquals(0, Format.timeInputFromValue(""))
        assertEquals("Calendar days, weeks, months and years", Format.describePeriodWindow(0, 1, 1, 1))
        val s = Format.describePeriodWindow(420, 0, 8, 4)
        assertTrue(s.contains("6:59"))
        assertTrue(s.contains("Weeks from Sunday"))
        assertTrue(s.contains("Months from the 8th"))
        assertTrue(s.contains("Years from April"))
        assertEquals("Days 7:00 AM–6:59 AM · Weeks from Sunday · Months from the 8th · Years from April", s)
    }

    // --- units.test.ts ---

    private val gToLb = 0.002204622621848776
    private fun sec(unit: String?, factor: Double?, value: Double, kind: String = "number") = Units.formatSecondary(kind, unit, factor, value)

    @Test fun formatSecondary() {
        assertEquals("7 lb 6.17 oz", sec("lb+16oz", gToLb, 3350.0))
        assertEquals("7.39 lb", sec("lb", gToLb, 3350.0))
        assertEquals("3.35 kg", sec("kg", 0.001, 3350.0))
        assertEquals("$1,080", sec("$", 1.08, 1000.0))
        assertEquals("7 lb", sec("lb+16oz", 1.0, 7.0))
        assertEquals("8 oz", sec("lb+16oz", 1.0, 0.5))
        assertEquals("0 lb", sec("lb+16oz", gToLb, 0.0))
        assertEquals("8 lb", sec("lb+16oz", 1.0, 7.9999))
        assertEquals("-7 lb 8 oz", sec("lb+16oz", 1.0, -7.5))
        assertEquals("15 st 10 lb 7.4 oz", sec("st+14lb+16oz", 0.15747304441777, 100.0))
        assertEquals("7 lb 8 oz", sec("lb + 16 oz", 1.0, 7.5))
        assertNull(sec(null, null, 100.0))
        assertNull(sec("lb", null, 100.0))
        assertNull(sec(null, 2.0, 100.0))
        assertNull(sec("", 2.0, 100.0))
        assertNull(sec("lb+oz", 1.0, 100.0))
        assertNull(sec("lb", 1.0, 100.0, "duration"))
        assertNull(sec("lb", 1.0, 100.0, "boolean"))
        assertEquals("100 lb", sec("lb", 1.0, 100.0, "count"))
    }

    @Test fun presetsFor() {
        assertTrue(Units.presetsFor("g").any { it.unit == "lb+16oz" })
        assertTrue(Units.presetsFor(" Grams ").any { it.unit == "lb+16oz" })
        assertTrue(Units.presetsFor("widgets").isEmpty())
        assertTrue(Units.presetsFor(null).isEmpty())
        assertTrue(Units.presetsFor("").isEmpty())
        val lbOz = Units.presetsFor("kg").first { it.unit == "lb+16oz" }
        assertEquals("7 lb 6.17 oz", sec(lbOz.unit, lbOz.factor, 3.35))
    }

    // --- color / fields / quick / hidden mode ---

    @Test fun readableInk() {
        assertEquals("#0b0f12", Colors.readableInk("#F5F7F7"))
        assertEquals("#ffffff", Colors.readableInk("#1F2933"))
        assertEquals("#ffffff", Colors.readableInk("nope"))
        assertEquals("#0b0f12", Colors.readableInk("#fff"))
    }

    @Test fun answerChips() {
        val options = listOf(TrackerFieldOption("o1", "f1", "Bottle", null, 0), TrackerFieldOption("o2", "f1", "Breast", "#123456", 1))
        val choice = TrackerField("f1", "t", "Feed", "choice", null, 0, "", "", options)
        val flag = TrackerField("f2", "t", "Wet", "flag", null, 1, "", "", emptyList())
        val num = TrackerField("f3", "t", "Temp", "number", "°C", 2, "", "", emptyList())
        val entry = Entry(
            "e", "t", 1.0, "", "", "",
            listOf(
                EntryFieldValue("v1", "e", "f1", "o1", null, null),
                EntryFieldValue("v2", "e", "f2", null, 0.0, null),
                EntryFieldValue("v3", "e", "f3", null, 37.5, null),
            ),
        )
        assertEquals(
            listOf("Bottle" to "#4ECDC4", "✗ Wet" to null, "Temp 37.5 °C" to null),
            FieldAnswers.entryChips(entry, listOf(choice, flag, num)).map { it.label to it.color },
        )
        assertEquals(mapOf("f1" to "o1", "f2" to 0.0, "f3" to 37.5), FieldAnswers.answersFromEntry(entry, listOf(choice, flag, num)))
        assertFalse(FieldAnswers.hasAnyAnswer(FieldAnswers.emptyAnswers(listOf(choice))))
        assertEquals("#123456", FieldAnswers.sliceColor("#123456", 1))
        assertEquals("#F4A261", FieldAnswers.sliceColor(null, 9))
    }

    @Test fun quickMode() {
        assertEquals(Quick.Mode.TAP, Quick.mode(tracker("kind" to "count")))
        assertEquals(Quick.Mode.TAP, Quick.mode(tracker("kind" to "boolean")))
        assertEquals(Quick.Mode.KEYPAD, Quick.mode(tracker("kind" to "number")))
        assertEquals(Quick.Mode.KEYPAD, Quick.mode(tracker("kind" to "count", "is_snapshot" to 1)))
        assertEquals(-0.2, Quick.readingDelta(179.0, 179.2), 0.0)
        assertEquals(1.25, Quick.readingDelta(3.5, 2.25), 0.0)
    }

    @Test fun hiddenModeUnlocksWithTheYearsDigitSum() {
        assertEquals(10, HiddenMode.unlockTapCount(2026))
        val h = HiddenMode()
        repeat(9) { assertFalse(h.registerTap(1_000L + it * 100, 2026)) }
        assertTrue(h.registerTap(2_000, 2026))
        assertTrue(h.enabled)
        assertFalse(h.registerTap(3_000, 2026))
        assertFalse(h.registerTap(3_100, 2026))
        assertTrue(h.registerTap(3_200, 2026))
        assertFalse(h.enabled)
        // Too slow: taps older than the window don't count.
        val slow = HiddenMode()
        repeat(10) { assertFalse(slow.registerTap(it * 2_000L, 2026)) }
    }
}
