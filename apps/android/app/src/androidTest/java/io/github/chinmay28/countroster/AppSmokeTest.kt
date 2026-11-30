package io.github.chinmay28.countroster

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.chinmay28.countroster.core.backup.JsObj
import io.github.chinmay28.countroster.core.mode.AppMode
import io.github.chinmay28.countroster.core.mode.ModeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * What only a device can prove: the phone database opens through the
 * framework's SQLite with the server's schema, stamps the device's timezone,
 * round-trips a backup bundle; the launcher routes each mode to its screen;
 * and the server mode's web view comes up locked to its origin with the
 * bridge in place.
 */
@RunWith(AndroidJUnit4::class)
class AppSmokeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app get() = context.applicationContext as CountRosterApp

    @Before
    fun reset() {
        app.modes.save(ModeState())
    }

    @Test
    fun thePhoneDatabaseIsACountRosterDatabaseInTheDevicesZone() {
        val core = app.phone.core
        val tracker = core.trackers.create(mapOf("name" to "Smoke", "kind" to "count"))
        val entry = core.entries.log(tracker.id, mapOf("value" to 2))
        val offset = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("xxx")) // e.g. -07:00
        assertTrue("created_at ${tracker.createdAt} should carry $offset", tracker.createdAt.endsWith(offset))
        assertEquals(2.0, core.entries.get(entry.id)!!.value, 0.0)
        // The server's typed comparisons hold on the framework's SQLite too.
        assertEquals(2.0, core.stats.targetProgressFor(tracker.id).current, 0.0)
        val version = app.phone.storage.query("SELECT value FROM app_meta WHERE key = 'schema_version'").single()["value"]
        assertEquals("11", version)
        core.trackers.delete(tracker.id)
    }

    @Test
    fun aBundleRoundTripsOnTheDevice() {
        val phone = app.phone
        val t = phone.core.trackers.create(mapOf("name" to "Bundle smoke"))
        phone.core.entries.log(t.id, mapOf("value" to 1.5))
        fun checksum() = (phone.backup.buildManifest("smoke")["checksums"] as JsObj)["tables"]
        val before = checksum()
        val bytes = phone.backup.exportBundle("smoke")
        val result = phone.backup.importBundle(bytes, confirmOverwrite = true)
        assertTrue(result.importedRows.getValue("trackers") >= 1)
        assertNotNull(phone.core.trackers.list().firstOrNull { it.name == "Bundle smoke" })
        assertEquals("a restore reproduces the exported rows exactly", before, checksum())
        phone.core.trackers.delete(t.id)
    }

    @Test
    fun aFirstLaunchShowsTheTwoCards() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor { resumedActivity() is SetupActivity }
        }
    }

    @Test
    fun thePhoneModeOpensTheNativeApp() {
        app.modes.save(ModeState(AppMode.PHONE, null))
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor { resumedActivity() is PhoneActivity }
        }
    }

    @Test
    fun theServerModeOpensTheWebViewOnItsOrigin() {
        app.modes.save(ModeState(AppMode.SERVER, "http://127.0.0.1:9"))
        val intent = Intent(context, ServerActivity::class.java).putExtra(ServerActivity.EXTRA_ORIGIN, "http://127.0.0.1:9")
        ActivityScenario.launch<ServerActivity>(intent).use { scenario ->
            var url: String? = null
            var bridge = ""
            waitFor {
                scenario.onActivity { url = it.webViewForTest.url }
                url != null
            }
            assertTrue("loaded $url", url!!.startsWith("http://127.0.0.1:9"))
            val latch = java.util.concurrent.CountDownLatch(1)
            scenario.onActivity {
                it.webViewForTest.evaluateJavascript("typeof window.CountRosterNative") { r -> bridge = r; latch.countDown() }
            }
            latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals("\"object\"", bridge)
        }
    }

    @Test
    fun theSwitchShortcutKeepsBothModesState() {
        app.modes.save(ModeState(AppMode.PHONE, "http://pi.local:8787"))
        MainActivity.route(context, Intent(MainActivity.ACTION_SWITCH_TO_SERVER))
        assertEquals(ModeState(AppMode.SERVER, "http://pi.local:8787"), app.modes.load())
        MainActivity.route(context, Intent(MainActivity.ACTION_SWITCH_TO_PHONE))
        assertEquals(ModeState(AppMode.PHONE, "http://pi.local:8787"), app.modes.load())
    }

    private fun resumedActivity(): android.app.Activity? {
        var found: android.app.Activity? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            found = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).firstOrNull()
        }
        return found
    }

    private fun waitFor(timeoutMs: Long = 15_000, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (check()) return
            Thread.sleep(200)
        }
        throw AssertionError("timed out waiting")
    }
}
