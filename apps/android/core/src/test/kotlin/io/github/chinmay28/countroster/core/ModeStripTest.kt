package io.github.chinmay28.countroster.core

import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class ModeStripTest {
    @Test
    fun staysOutOfTheWayOfAPageThatShowsTheMode() {
        assertFalse(ModeStrip.visible(pageShowsMode = true, errorShown = false, settled = false))
        assertFalse(ModeStrip.visible(pageShowsMode = true, errorShown = false, settled = true))
    }

    @Test
    fun givesALoadingPageTimeToAsk() {
        assertFalse(ModeStrip.visible(pageShowsMode = false, errorShown = false, settled = false))
    }

    @Test
    fun stepsInForAPageThatNeverAsks() {
        // An older server's web client: no controls of its own.
        assertTrue(ModeStrip.visible(pageShowsMode = false, errorShown = false, settled = true))
    }

    @Test
    fun alwaysShowsOverTheErrorScreen() {
        // The way back to the phone when the server cannot be reached.
        for (shows in listOf(true, false)) for (settled in listOf(true, false)) {
            assertTrue(ModeStrip.visible(pageShowsMode = shows, errorShown = true, settled = settled))
        }
    }
}
