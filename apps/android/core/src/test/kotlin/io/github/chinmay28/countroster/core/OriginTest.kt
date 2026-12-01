package io.github.chinmay28.countroster.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginTest {
    private fun ok(input: String) = Origin.parse(input).getOrThrow()
    private fun err(input: String) = Origin.parse(input).exceptionOrNull()!!.message!!

    @Test
    fun aBareHostMeansCountRostersOwnPort() {
        assertEquals(Origin("http", "pi.local", 8787), ok("pi.local"))
        assertEquals("http://pi.local:8787", ok("  pi.local ").toString())
        assertEquals(Origin("http", "192.168.1.20", 9000), ok("192.168.1.20:9000"))
    }

    @Test
    fun aSpelledOutSchemeKeepsItsDefaultPort() {
        assertEquals(Origin("http", "pi.local", 80), ok("http://pi.local"))
        assertEquals(Origin("https", "cr.example.com", 443), ok("https://cr.example.com"))
        assertEquals("https://cr.example.com", ok("HTTPS://CR.example.com/trackers?x=1#y").toString())
    }

    @Test
    fun ipv6LiteralsKeepTheirBrackets() {
        val o = ok("http://[fd00::1]:8787")
        assertEquals("fd00::1", o.host)
        assertEquals("http://[fd00::1]:8787", o.toString())
        assertEquals("http://[fd00::1]:8787/api/health", o.url("api/health"))
    }

    @Test
    fun refusesWhatIsNotAServerAddress() {
        assertTrue(err("").contains("Enter"))
        assertTrue(err("ftp://pi.local").contains("http"))
        assertTrue(err("http://me:secret@pi.local").contains("password"))
        assertTrue(err("pi local").contains("spaces"))
        assertTrue(Origin.parse("http://").isFailure)
    }

    @Test
    fun containsIsSchemeHostAndPort() {
        val o = ok("pi.local")
        assertTrue(o.contains("http://pi.local:8787/trackers/1"))
        assertTrue(o.contains("http://PI.local:8787"))
        assertFalse(o.contains("https://pi.local:8787/"))
        assertFalse(o.contains("http://pi.local/"))
        assertFalse(o.contains("http://evil.example/?u=http://pi.local:8787"))
        assertFalse(o.contains("javascript:alert(1)"))
        assertNull(Origin.of("mailto:x@y"))
    }

    @Test
    fun sameOriginPathsOnly() {
        assertTrue(Origin.isSameOriginPath("/api/backup/bundle"))
        assertFalse(Origin.isSameOriginPath("//evil.example/x"))
        assertFalse(Origin.isSameOriginPath("/\\evil.example"))
        assertFalse(Origin.isSameOriginPath("https://evil.example/"))
        assertFalse(Origin.isSameOriginPath(null))
    }
}
