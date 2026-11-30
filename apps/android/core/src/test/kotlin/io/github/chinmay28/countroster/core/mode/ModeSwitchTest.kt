package io.github.chinmay28.countroster.core.mode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeSwitchTest {
    private val server = ModeState(AppMode.SERVER, "http://pi.local:8787")
    private val phoneWithServer = ModeState(AppMode.PHONE, "http://pi.local:8787")
    private val phoneOnly = ModeState(AppMode.PHONE, null)

    @Test fun firstLaunchShowsTheSetupScreen() {
        assertEquals(Destination.Setup(null, null, null), ModeSwitch.onLaunch(ModeState()))
    }

    @Test fun anUpgradeFromTheEngineAppPreselectsItsMode() {
        val remote = LegacyHint.fromEngineJson("""{"mode": "remote", "remote_url": "https://counts.example.com"}""")
        assertEquals(LegacyHint(AppMode.SERVER, "https://counts.example.com"), remote)
        assertEquals(Destination.Setup(AppMode.SERVER, "https://counts.example.com", null), ModeSwitch.onLaunch(ModeState(), remote))
        val local = LegacyHint.fromEngineJson("""{"mode":"local"}""")
        assertEquals(Destination.Setup(AppMode.PHONE, null, null), ModeSwitch.onLaunch(ModeState(), local))
        assertNull(LegacyHint.fromEngineJson("garbage"))
        assertNull(LegacyHint.fromEngineJson(null))
    }

    @Test fun laterLaunchesGoStraightToTheChosenMode() {
        assertEquals(Destination.Phone, ModeSwitch.onLaunch(phoneOnly))
        assertEquals(Destination.Server(Origin("http", "pi.local", 8787)), ModeSwitch.onLaunch(server))
        // A server mode whose address no longer parses asks for one again.
        assertEquals(Destination.Setup(AppMode.SERVER, "::bad", null), ModeSwitch.onLaunch(ModeState(AppMode.SERVER, "::bad")))
    }

    @Test fun switchingIsLosslessBothWays() {
        val (toPhone, d1) = ModeSwitch.switchTo(server, AppMode.PHONE)
        assertEquals(Destination.Phone, d1)
        assertEquals("http://pi.local:8787", toPhone.serverAddress) // the address survives
        val (back, d2) = ModeSwitch.switchTo(toPhone, AppMode.SERVER)
        assertEquals(server, back)
        assertEquals(Destination.Server(Origin("http", "pi.local", 8787)), d2)
    }

    @Test fun switchingToAServerWithNoAddressAsksForOneAndBackReturns() {
        val (state, dest) = ModeSwitch.switchTo(phoneOnly, AppMode.SERVER)
        assertEquals(phoneOnly, state) // nothing changes until an address is given
        val setup = dest as Destination.Setup
        assertEquals(AppMode.SERVER, setup.preselect)
        assertEquals(AppMode.PHONE, setup.returnTo)
        assertEquals(Destination.Phone, ModeSwitch.backFromSetup(setup, state))
        // First launch: Back leaves the app.
        assertNull(ModeSwitch.backFromSetup(Destination.Setup(null, null, null), ModeState()))
    }

    @Test fun choosingOnTheSetupScreen() {
        val ok = ModeSwitch.choose(phoneOnly, AppMode.SERVER, "192.168.1.20", "http").getOrThrow()
        assertEquals(ModeState(AppMode.SERVER, "http://192.168.1.20:8787"), ok.first)
        assertTrue(ModeSwitch.choose(phoneOnly, AppMode.SERVER, "", "http").isFailure)
        val phone = ModeSwitch.choose(server, AppMode.PHONE, null, "http").getOrThrow()
        assertEquals(phoneWithServer, phone.first)
    }

    @Test fun theModeIsAlwaysNamed() {
        assertEquals("On this phone", ModeSwitch.badge(phoneOnly))
        assertEquals("pi.local:8787", ModeSwitch.badge(server))
        assertEquals("Use a server · pi.local:8787", ModeSwitch.switchLabel(phoneWithServer, AppMode.PHONE))
        assertEquals("Use a server…", ModeSwitch.switchLabel(phoneOnly, AppMode.PHONE))
        assertEquals("Use on this phone", ModeSwitch.switchLabel(server, AppMode.SERVER))
    }

    @Test fun originParsing() {
        fun p(s: String, scheme: String = "http") = Origin.parse(s, scheme).getOrNull()?.toString()
        assertEquals("http://192.168.1.20:8787", p("192.168.1.20"))
        assertEquals("http://pi.local:9000", p("pi.local:9000"))
        assertEquals("https://counts.example.com", p("counts.example.com", "https"))
        assertEquals("https://counts.example.com", p("https://counts.example.com/"))
        assertEquals("http://counts.example.com", p("http://counts.example.com"))
        assertEquals("http://[fd00::1]:8787", p("[fd00::1]"))
        assertNull(p(""))
        assertNull(p("ftp://x"))
        assertNull(p("https://x/app"))
        assertNull(p("https://u:p@x"))
    }

    @Test fun originOwnsOnlyItself() {
        val o = Origin("https", "counts.example.com", 443)
        assertTrue(o.owns("https://counts.example.com/trackers/1"))
        assertTrue(o.owns("https://COUNTS.example.com:443/"))
        assertTrue(!o.owns("http://counts.example.com/"))
        assertTrue(!o.owns("https://counts.example.com:8443/"))
        assertTrue(!o.owns("https://evil.example.com/"))
        assertTrue(!o.owns("javascript:alert(1)"))
    }

    @Test fun legacyMigrationIsOfferedOnceAndNeverOverData() {
        assertEquals(LegacyMigration.Offer.OFFER, LegacyMigration.offer(oldDbExists = true, answered = false, nativeHasTrackers = false))
        assertEquals(LegacyMigration.Offer.NONE, LegacyMigration.offer(true, answered = true, nativeHasTrackers = false))
        assertEquals(LegacyMigration.Offer.NONE, LegacyMigration.offer(true, false, nativeHasTrackers = true))
        assertEquals(LegacyMigration.Offer.NONE, LegacyMigration.offer(false, false, false))
    }
}
