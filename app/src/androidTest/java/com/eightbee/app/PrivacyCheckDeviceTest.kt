package com.eightbee.app

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import com.eightbee.app.features.AccessKind
import com.eightbee.app.features.AppAccess
import com.eightbee.app.features.CheckResult
import com.eightbee.app.features.PRIVACY_CHECKS
import com.eightbee.app.features.PhoneSetting
import com.eightbee.app.features.PrefsTweakStore
import com.eightbee.app.features.SettingChange
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakStep
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PrivacyCheckDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val connection = FakeConnectionManager(shellResponder = ::deviceShell)
    private val phone = ConnectedPhone(brand = Build.MANUFACTURER, sdk = Build.VERSION.SDK_INT)

    /** Gets this device ready for a test, and back to how it was. */
    private val setup = TweakEngine(PrefsTweakStore(context, SETUP_PREFS))
    private val engine = TweakEngine(PrefsTweakStore(context, PREFS))

    @Before
    fun forgetChanges() {
        for (name in listOf(SETUP_PREFS, PREFS)) context.getSharedPreferences(name, Context.MODE_PRIVATE).edit(commit = true) { clear() }
    }

    @After
    fun putBack() = undoAll(setup)

    private fun undoAll(engine: TweakEngine) = runBlocking {
        assertEquals(emptyList<Any>(), engine.undo(connection, engine.list(connection).map { it.setting }.toSet()).failed)
    }

    private fun read(setting: PhoneSetting) = runBlocking { setting.read(connection) }

    @Test
    fun everyCheckUnderstandsThisDevice() {
        // An answer that makes no sense would throw here
        val findings = runBlocking { PRIVACY_CHECKS.filter { phone.sdk >= it.minSdk }.associate { it.titleRes to it.run(connection, phone) } }

        // This test's own package has no icon, and adb installed it and 80bee
        val hidden = findings.getValue(R.string.privacy_hidden_title)
        assertEquals(CheckResult.WARN, hidden.result)
        assertTrue("$hidden", hidden.details.any { it.args.first() == TEST_PACKAGE })
        val sideloaded = findings.getValue(R.string.privacy_sideloaded_title).details.map { it.args }
        for (name in listOf(TEST_PACKAGE, BuildConfig.APPLICATION_ID)) {
            val (time) = sideloaded.single { it[1] == name }
            assertTrue("$time", Regex("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d").matches("$time"))
        }
    }

    /** Sets [setting] to [on], turns it off with the button [label] on the card [titleRes], and puts it back. */
    private fun turnsOffAndGoesBack(setting: PhoneSetting, on: String, off: String, titleRes: Int, label: TextRes) = runBlocking {
        val check = PRIVACY_CHECKS.single { it.titleRes == titleRes }
        suspend fun button() = check.run(connection, phone).actions.find { it.label == label }

        assertTrue(setup.apply(connection, TweakStep(Tool.PRIVACY_CHECK, "Test", listOf(SettingChange(setting, on)))))
        checkNotNull(button()) { "$setting isn't found" }.run(connection, engine)
        assertEquals(off, read(setting))
        assertNull("$setting is still found", button())
        undoAll(engine)
        assertEquals(on, read(setting))
    }

    @Test
    fun screenAccessTurnsOffAndGoesBack() = turnsOffAndGoesBack(
        AppAccess(AccessKind.SCREEN, "$TEST_PACKAGE/${TestScreenReader::class.java.name}"), AppAccess.ON, AppAccess.OFF,
        R.string.privacy_screen_title, TextRes(R.string.privacy_access_off_format, listOf(TEST_PACKAGE))
    )

    @Test
    fun notificationAccessTurnsOffAndGoesBack() = turnsOffAndGoesBack(
        AppAccess(AccessKind.NOTIFICATIONS, "$TEST_PACKAGE/${TestNotificationReader::class.java.name}"), AppAccess.ON, AppAccess.OFF,
        R.string.privacy_notifications_title, TextRes(R.string.privacy_access_off_format, listOf(TEST_PACKAGE))
    )

    @Test
    fun phoneWideProxyTurnsOffAndGoesBack() = try {
        turnsOffAndGoesBack(
            PhoneSetting.global("http_proxy"), "192.0.2.1:8080", ":0", R.string.privacy_proxy_title, TextRes(R.string.privacy_proxy_off)
        )
    } finally {
        // Only deleting the setting, which is how it goes back, would leave the proxy on
        deviceShell("settings put global http_proxy :0")
    }

    private companion object {
        const val TEST_PACKAGE = "${BuildConfig.APPLICATION_ID}.test"
        const val SETUP_PREFS = "tweak_undo_test_setup"
        const val PREFS = "tweak_undo_test"
    }
}
