package com.eightbee.app

import android.os.Build
import com.eightbee.app.features.CheckFinding
import com.eightbee.app.features.CheckResult
import com.eightbee.app.features.USED_PHONE_CHECKS
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The checks on this device, and the trade-in report, which needs Android's JSON reader. */
class UsedPhoneCheckDeviceTest {
    private fun run(titleRes: Int, shell: (String) -> String): Result<CheckFinding> = runCatching {
        val phone = ConnectedPhone(brand = Build.MANUFACTURER, sdk = Build.VERSION.SDK_INT)
        runBlocking { USED_PHONE_CHECKS.single { it.titleRes == titleRes }.run(FakeConnectionManager(shellResponder = shell), phone) }
    }

    private fun tradeIn(report: String) =
        run(R.string.used_phone_trade_title) { "80bee-start\n$report\n80bee-exit:0" }

    private fun tradeInResult(report: String) = tradeIn(report).getOrThrow().result

    @Test
    fun everyCheckUnderstandsThisDevice() {
        // Android blocks the trade-in command's output to a test
        val usable = USED_PHONE_CHECKS.filter { it.titleRes != R.string.used_phone_trade_title }
        val results = usable.associate { it.titleRes to run(it.titleRes, ::deviceShell).getOrThrow().result }
        if (Build.HARDWARE != "ranchu") return // what a real phone answers depends on its owner
        assertEquals(CheckResult.GOOD, results[R.string.used_phone_accounts_title])
        assertEquals(CheckResult.GOOD, results[R.string.used_phone_owner_title])
        assertEquals(CheckResult.GOOD, results[R.string.used_phone_payment_title])
        assertNotEquals("no emulator has a locked bootloader", CheckResult.GOOD, results[R.string.used_phone_root_title])
    }

    /** Based on the sample in Android's documentation; no emulator can produce one. */
    @Test
    fun tradeInReport() {
        val finding = tradeIn(
            """{"battery":{"cycle_count":16,"health":100,"serial":"BATTERY-ID"},"storage":{"useful_lifetime_remaining":99},
            "locks":{"factory_reset_protection":false},"imeis":["IMEI-ID"],"serial":"PHONE-ID"}"""
        ).getOrThrow()
        val expected = listOf(
            R.string.used_phone_trade_health_format to "100",
            R.string.used_phone_trade_cycles_format to "16",
            R.string.used_phone_trade_storage_format to "99"
        ).map { (res, value) -> TextRes(res, listOf(value)) }
        assertEquals(CheckFinding(CheckResult.GOOD, R.string.used_phone_trade_fine, expected), finding)

        assertEquals(CheckResult.WARN, tradeInResult("""{"battery":{"health":70}}"""))
        assertEquals(CheckResult.WARN, tradeInResult("""{"storage":{"useful_lifetime_remaining":5}}"""))
        assertEquals(CheckResult.WARN, tradeInResult("""{"screen":{"screens":[{"part_status":"replaced"}]}}"""))
        assertEquals(CheckResult.WARN, tradeInResult("""{"sensors":{"moisture_intrusion":true}}"""))
        assertEquals(CheckResult.BAD, tradeInResult("""{"locks":{"factory_reset_protection":true}}"""))
    }

    @Test
    fun anUnreadableTradeInReportIsAnErrorWithoutTheImei() {
        for (report in listOf("{}", "IMEI-ID {")) {
            val error = checkNotNull(tradeIn(report).exceptionOrNull())
            assertFalse("$error", "IMEI-ID" in "$error")
        }
    }
}
