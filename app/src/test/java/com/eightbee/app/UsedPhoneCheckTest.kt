package com.eightbee.app

import com.eightbee.app.connection.ConnectionState
import com.eightbee.app.features.CheckFinding
import com.eightbee.app.features.CheckResult
import com.eightbee.app.features.CheckResult.BAD
import com.eightbee.app.features.CheckResult.GOOD
import com.eightbee.app.features.CheckResult.UNKNOWN
import com.eightbee.app.features.CheckResult.WARN
import com.eightbee.app.features.CommandRunner
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PhoneCheckState
import com.eightbee.app.features.USED_PHONE_CHECKS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The same cases as the site's (80bee-web/scripts/test-used-phone-check.js), on the same captured output.
 * The trade-in report needs Android's JSON reader, so it's in UsedPhoneCheckDeviceTest.
 */
class UsedPhoneCheckTest {
    /** A captured phone. Commands that start with a key of [replies] get that reply instead of the capture's. */
    private fun phone(name: String, vararg replies: Pair<String, String>) = FakePhone().also { phone ->
        val capture = Capture("checks/$name")
        // The site reads these several at a time
        val identity = capture.reply("getprop ro.product.manufacturer; getprop ro.build.version.sdk").output.lines()
        val props = capture.reply(BOOT_PROPS).output.lines().associate { it.substringBefore('=') to it.substringAfter('=') }
        phone.intercept = { command ->
            val reply = replies.firstOrNull { (start) -> command.startsWith(start) }?.second
            when {
                reply != null -> Reply(reply)
                command.startsWith("echo ") -> null // queryKeyValues, which asks for each value again
                command == "getprop ro.product.manufacturer" -> Reply(identity[0])
                command == "getprop ro.build.version.sdk" -> Reply(identity[1])
                command.startsWith("getprop ") -> Reply(props.getValue(command.removePrefix("getprop ")))
                else -> capture.reply(command)
            }
        }
    }

    private fun controller(phone: FakePhone, runner: CommandRunner) =
        PhoneCheckController({ phone.connection }, runner, USED_PHONE_CHECKS, showUntested = false)

    private fun FakePhone.check(): PhoneCheckState {
        lateinit var state: PhoneCheckState
        val output = runJobs { _, runner -> state = controller(this, runner).also { it.start() }.state.value }
        if (state.findings.isNotEmpty()) assertEquals(state.status, output)
        return state
    }

    private fun PhoneCheckState.results() = findings.map { it.second.result }

    private fun PhoneCheckState.finding(titleRes: Int): CheckFinding = findings.single { it.first.titleRes == titleRes }.second

    private fun result(titleRes: Int, vararg replies: Pair<String, String>): CheckResult =
        phone(CLEAN, *replies).check().finding(titleRes).result

    private fun line(res: Int, vararg args: Any) = TextRes(res, args.toList())

    @Test
    fun aCleanAndroid16Phone() {
        val state = phone(CLEAN).check()
        assertEquals(listOf(GOOD, GOOD, GOOD, UNKNOWN), state.results())
        assertEquals("Done: 1 couldn't be checked, 3 with nothing found.", state.status)
    }

    @Test
    fun accountsAManagingAppAndALender() {
        val state = phone("sdk36-managed").check()
        assertEquals(listOf(WARN, BAD, BAD, UNKNOWN), state.results())
        assertEquals("Done: 2 problems, 1 to look into, 1 couldn't be checked.", state.status)
        assertEquals(listOf(line(R.string.check_named_format, "t.dummy.type", "2")), state.finding(ACCOUNTS).details)
        assertEquals(listOf(line(R.string.used_phone_owner_device_format, "t.dummy")), state.finding(OWNER).details)
        assertEquals(listOf(line(R.string.used_phone_payment_lender_format, "t.dummy")), state.finding(PAYMENT).details)
    }

    @Test
    fun aWorkProfileWithAccountsInBothProfilesAddedUp() {
        val state = phone("sdk36-work-profile").check()
        assertEquals(WARN, state.finding(OWNER).result)
        assertEquals(listOf(line(R.string.used_phone_owner_profile_format, "t.dummy")), state.finding(OWNER).details)
        assertEquals(listOf(line(R.string.check_named_format, "t.dummy.type", "4")), state.finding(ACCOUNTS).details)
    }

    @Test
    fun android8IsNeverAskedForWhatItLacks() {
        val state = phone("sdk26").check() // the capture fails on commands it doesn't have
        assertEquals(listOf(GOOD, GOOD, GOOD, WARN), state.results())
        assertTrue(line(R.string.used_phone_root_su) in state.finding(ROOT).details)
        assertEquals("Find My Device is on every phone", emptyList<TextRes>(), state.finding(OWNER).details)
        assertEquals(BAD, phone("sdk26-managed").check().finding(OWNER).result)
    }

    @Test
    fun onlyReadsAndNeverAsksForAddresses() {
        val phone = phone("sdk36-managed").also { it.check() }
        val writes = Regex("\\b(put|delete|evaluate|reboot|poweroff|testing|wait-until-ready|set-\\w+|add-role-holder)\\b")
        phone.commands.forEach { assertFalse(it, writes.containsMatchIn(it)) }
        assertTrue(phone.commands.single { "dumpsys account" in it }.startsWith("dumpsys account --checkin | sed "))
    }

    @Test
    fun accountsThatCanLockThePhoneAfterAReset() {
        for ((type, name) in mapOf("com.google" to "Google", "com.osp.app.signin" to "Samsung", "com.xiaomi" to "Xiaomi")) {
            val finding = phone(CLEAN, "dumpsys account" to "User 0\n  $type,1").check().finding(ACCOUNTS)
            assertEquals(BAD, finding.result)
            assertEquals(listOf(line(R.string.check_named_format, name, "1")), finding.details)
        }
        assertEquals(BAD, result(ACCOUNTS, "settings get global secure_frp_mode" to "1"))
        assertEquals(UNKNOWN, result(ACCOUNTS, "settings get secure user_setup_complete" to "0"))
    }

    @Test
    fun anAnswerItDoesNotRecognizeIsNeverGood() {
        val state = phone(
            CLEAN, "dumpsys account" to "Permission Denial", "dumpsys device_policy" to "", "pm list packages" to "Error",
            "getprop ro.bo" to "", "getprop ro.build.ty" to ""
        ).check()
        assertEquals(List(4) { UNKNOWN }, state.results())
        assertEquals(
            line(R.string.check_no_answer_format, TextRes(R.string.used_phone_accounts_unreadable)),
            state.finding(ACCOUNTS).summary
        )
        assertEquals(UNKNOWN, result(PAYMENT, "cmd role" to "Unknown command: get-role-holders"))
        val unread = phone(CLEAN, "getprop ro.build.version" to "").check()
        assertEquals("Couldn't read the phone's Android version. Try again.", unread.status)
        assertEquals(emptyList<CheckResult>(), unread.results())
    }

    @Test
    fun paymentAppsAndSamsungWithoutAClearAnswer() {
        val finding = phone(CLEAN, "pm list packages" to "package:android\npackage:com.payjoy.access").check().finding(PAYMENT)
        assertEquals(WARN, finding.result)
        assertEquals(listOf(line(R.string.check_name_only, "PayJoy")), finding.details)
        assertEquals(UNKNOWN, result(PAYMENT, "getprop ro.product" to "samsung"))
    }

    @Test
    fun bootloaderWarrantySealAndRootApps() {
        assertEquals(GOOD, result(ROOT, "getprop ro.boot.verifiedbootstate" to "green", "getprop ro.boot.flash.locked" to "1"))
        val signs = listOf(
            "verifiedbootstate" to "orange", "verifiedbootstate" to "yellow", "verifiedbootstate" to "red",
            "flash.locked" to "0", "vbmeta.device_state" to "unlocked", "warranty_bit" to "1"
        )
        for ((prop, value) in signs) assertEquals("$prop=$value", WARN, result(ROOT, "getprop ro.boot.$prop" to value))
        val magisk = "pm list packages" to "package:android\npackage:com.topjohnwu.magisk"
        assertEquals(WARN, result(ROOT, "getprop ro.boot.flash.locked" to "1", magisk))
    }

    @Test
    fun theTradeInReportShowsOnlyInDebugBuildsAndIsNeverReadInLocalMode() {
        val phone = phone(CLEAN)
        for (isLocal in listOf(false, true)) {
            val connection = FakeConnectionManager(shellResponder = { runBlocking { phone.connection.runShellCommand(it) } }, isLocal = isLocal)
            phone.commands.clear()
            runBlocking {
                val controller = PhoneCheckController({ connection }, eagerRunner(this, connection), USED_PHONE_CHECKS, showUntested = true)
                controller.start()
                val finding = controller.state.value.finding(R.string.used_phone_trade_title)
                assertEquals(CheckFinding(UNKNOWN, R.string.used_phone_trade_not_reset), finding)
            }
            assertEquals(!isLocal, "tradeinmode getstatus" in phone.commands)
        }
    }

    @Test
    fun unpluggedHalfwayThereAreNoPartialResults() {
        val phone = phone(CLEAN)
        val answer = phone.intercept
        phone.intercept = { command ->
            if (command.startsWith("dumpsys device_policy")) {
                phone.connected = false
                (phone.connection.connectionState as MutableStateFlow).value = ConnectionState.Disconnected
            }
            answer(command)
        }
        val state = phone.check()
        assertEquals("The phone was disconnected before the check finished.", state.status)
        assertEquals(emptyList<CheckResult>(), state.results())
    }

    @Test
    fun resultsGoAwayWithThePhone() {
        val phone = phone(CLEAN)
        phone.runJobs { _, runner ->
            val controller = controller(phone, runner)
            controller.start()
            controller.onConnectionChanged()
            assertEquals("", controller.state.value.status)
            assertEquals(emptyList<CheckResult>(), controller.state.value.results())

            // Another phone is plugged in while the check runs
            val answer = phone.intercept
            phone.intercept = { command ->
                if (command.startsWith("dumpsys device_policy")) controller.onConnectionChanged()
                answer(command)
            }
            controller.start()
            assertEquals("", controller.state.value.status)
            assertEquals(emptyList<CheckResult>(), controller.state.value.results())
        }
    }

    private companion object {
        const val CLEAN = "sdk36"
        const val BOOT_PROPS = "for p in ro.boot.verifiedbootstate ro.boot.flash.locked ro.boot.vbmeta.device_state " +
            "ro.boot.warranty_bit ro.build.tags ro.build.type; do echo \"\$p=\$(getprop \$p)\"; done"
        val ACCOUNTS = R.string.used_phone_accounts_title
        val OWNER = R.string.used_phone_owner_title
        val PAYMENT = R.string.used_phone_payment_title
        val ROOT = R.string.used_phone_root_title
    }
}
