package io.github.chinmay28.countroster.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DevFlashTest {
    private fun near(want: Float, got: Float) = assertEquals(want, got, 0.0001f)

    @Test
    fun followsTheWebKeyframes() {
        near(0f, DevFlash.at(0f).veil)
        near(0.82f, DevFlash.at(0f).scale)
        near(1f, DevFlash.at(0.07f).veil)
        near(1.02f, DevFlash.at(0.14f).scale)
        near(1f, DevFlash.at(0.22f).scale)
        near(1f, DevFlash.at(0.5f).veil)
        near(1f, DevFlash.at(0.82f).veil)
        near(0f, DevFlash.at(1f).veil)
        near(1.06f, DevFlash.at(1f).scale)
    }

    @Test
    fun overshootsOnTheWayIn() {
        assertTrue(DevFlash.at(0.17f).scale > 1f)
        assertTrue(DevFlash.at(0.90f).veil in 0f..1f)
    }

    @Test
    fun outOfRangeIsClamped() {
        assertEquals(DevFlash.at(0f), DevFlash.at(-1f))
        assertEquals(DevFlash.at(1f), DevFlash.at(2f))
    }

    /** The keyframes and duration are read out of the web client, so the two cannot drift. */
    @Test
    fun matchesTheWebClientsSource() {
        val css = File("../../web/src/styles.css").readText()
        fun keyframes(name: String, prop: String): List<Pair<Float, Float>> {
            val body = Regex("@keyframes $name \\{(.*?)\\n\\}", RegexOption.DOT_MATCHES_ALL).find(css)!!.groupValues[1]
            val value = if (prop == "opacity") "opacity: ([0-9.]+)" else "transform: scale\\(([0-9.]+)\\)"
            return Regex("(\\d+)% \\{ $value; \\}").findAll(body)
                .map { it.groupValues[1].toFloat() / 100f to it.groupValues[2].toFloat() }.toList()
        }
        val veil = keyframes("dev-flash-veil", "opacity")
        val badge = keyframes("dev-flash-badge", "scale")
        assertEquals(4, veil.size)
        assertEquals(5, badge.size)
        veil.forEach { (t, v) -> near(v, DevFlash.at(t).veil) }
        badge.forEach { (t, v) -> near(v, DevFlash.at(t).scale) }

        val layout = File("../../web/src/app/AppLayout.tsx").readText()
        assertTrue(layout.contains("const DEV_FLASH_MS = ${DevFlash.DURATION_MS};"))
    }
}
