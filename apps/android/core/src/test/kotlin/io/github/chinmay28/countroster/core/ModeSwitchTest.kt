package io.github.chinmay28.countroster.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModeSwitchTest {
    private val server = Origin("http", "pi.local", 8787)
    private val phone = AppConfig(mode = AppMode.ON_PHONE)
    private val remote = AppConfig(mode = AppMode.REMOTE, serverAddress = server.toString())

    @Test
    fun aFreshInstallSeesTheFirstScreen() {
        assertEquals(Start.Setup, ModeSwitch.start(AppConfig(), hasPhoneData = false, canRunHere = true))
    }

    @Test
    fun anExistingInstallWithEngineDataSkipsItAndStaysOnThePhone() {
        assertEquals(Start.Phone(remember = true), ModeSwitch.start(AppConfig(), hasPhoneData = true, canRunHere = true))
        // Once remembered, it is just the phone mode.
        assertEquals(Start.Phone(), ModeSwitch.start(phone, hasPhoneData = true, canRunHere = true))
    }

    @Test
    fun aChosenModeOpensDirectly() {
        assertEquals(Start.Server(server), ModeSwitch.start(remote, hasPhoneData = true, canRunHere = true))
        assertEquals(Start.Phone(), ModeSwitch.start(phone, hasPhoneData = false, canRunHere = true))
    }

    @Test
    fun aModeThatCannotOpenGoesBackToTheFirstScreen() {
        assertEquals(Start.Setup, ModeSwitch.start(AppConfig(mode = AppMode.REMOTE), hasPhoneData = false, canRunHere = true))
        assertEquals(Start.Setup, ModeSwitch.start(phone, hasPhoneData = true, canRunHere = false))
        assertEquals(Start.Setup, ModeSwitch.start(AppConfig(), hasPhoneData = true, canRunHere = false))
    }

    @Test
    fun oneTapFromThePhoneGoesToTheRememberedServer() {
        val withAddress = phone.copy(serverAddress = server.toString())
        assertEquals(SwitchTarget.Server(server), ModeSwitch.target(withAddress, canRunHere = true))
        assertEquals(ModeChange.Apply, ModeSwitch.check(AppMode.REMOTE, withAddress, canRunHere = true))
    }

    @Test
    fun withNoAddressTheSwitchAsksForOneFirst() {
        assertEquals(SwitchTarget.NewServer, ModeSwitch.target(phone, canRunHere = true))
        assertEquals(ModeChange.NeedsAddress, ModeSwitch.check(AppMode.REMOTE, phone, canRunHere = true))
        assertEquals(ModeChange.NeedsAddress, ModeSwitch.check(AppMode.REMOTE, phone.copy(serverAddress = "not an address"), true))
    }

    @Test
    fun oneTapFromAServerGoesToThePhone() {
        assertEquals(SwitchTarget.Phone, ModeSwitch.target(remote, canRunHere = true))
        assertEquals(ModeChange.Apply, ModeSwitch.check(AppMode.ON_PHONE, remote, canRunHere = true))
    }

    @Test
    fun aPhoneWithoutTheEngineOffersNoSwitch() {
        assertNull(ModeSwitch.target(remote, canRunHere = false))
        assertEquals(ModeChange.Unavailable, ModeSwitch.check(AppMode.ON_PHONE, remote, canRunHere = false))
    }

    @Test
    fun beforeTheFirstScreenThereIsNothingToSwitch() {
        assertNull(ModeSwitch.target(AppConfig(), canRunHere = true))
    }

    @Test
    fun aStaleShortcutNeverFlipsTheAppBack() {
        assertNull(ModeSwitch.request(AppMode.ON_PHONE, phone, canRunHere = true))
        assertNull(ModeSwitch.request(AppMode.REMOTE, remote, canRunHere = true))
        assertEquals(ModeChange.Apply, ModeSwitch.request(AppMode.ON_PHONE, remote, canRunHere = true))
        assertEquals(ModeChange.NeedsAddress, ModeSwitch.request(AppMode.REMOTE, phone, canRunHere = true))
    }

    @Test
    fun theOtherModeIsTheOtherMode() {
        assertEquals(AppMode.REMOTE, ModeSwitch.other(AppMode.ON_PHONE))
        assertEquals(AppMode.ON_PHONE, ModeSwitch.other(AppMode.REMOTE))
    }

    @Test
    fun serversAreNamedByHostWithAnUnusualPort() {
        assertEquals("pi.local", ModeSwitch.serverName(server))
        assertEquals("pi.local", ModeSwitch.serverName(Origin("http", "pi.local", 80)))
        assertEquals("cr.example.com", ModeSwitch.serverName(Origin("https", "cr.example.com", 443)))
        assertEquals("pi.local:9000", ModeSwitch.serverName(Origin("http", "pi.local", 9000)))
        assertEquals("cr.example.com:80", ModeSwitch.serverName(Origin("https", "cr.example.com", 80)))
        assertEquals("[fd00::1]", ModeSwitch.serverName(Origin("http", "fd00::1", 8787)))
    }
}
