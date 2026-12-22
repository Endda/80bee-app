package com.eightbee.app

import android.os.Build
import com.eightbee.app.features.CheckResult
import com.eightbee.app.features.PRIVACY_CHECKS
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyCheckDeviceTest {
    @Test
    fun everyCheckUnderstandsThisDevice() {
        val connection = FakeConnectionManager(shellResponder = ::deviceShell)
        val phone = ConnectedPhone(brand = Build.MANUFACTURER, sdk = Build.VERSION.SDK_INT)
        // An answer that makes no sense would throw here
        val findings = runBlocking { PRIVACY_CHECKS.associate { it.titleRes to it.run(connection, phone) } }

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

    private companion object {
        const val TEST_PACKAGE = "${BuildConfig.APPLICATION_ID}.test"
    }
}
