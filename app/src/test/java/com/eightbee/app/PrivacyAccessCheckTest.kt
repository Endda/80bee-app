package com.eightbee.app

import com.eightbee.app.features.CheckResult.GOOD
import com.eightbee.app.features.CheckResult.UNKNOWN
import com.eightbee.app.features.CheckResult.WARN
import com.eightbee.app.features.PRIVACY_CHECKS
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PhoneCheckState
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Privacy Check's cards about access and the network. The same cases as the site's (80bee-web/scripts/test-privacy-check.js), on
 * the same captured output, with a test app (t.spy) that has every kind of access and a phone-wide proxy.
 */
class PrivacyAccessCheckTest {
    private fun check(capture: String, vararg replies: Pair<String, String>) =
        capturedPhone(capture, *replies).runChecks(PRIVACY_CHECKS.drop(4))

    private fun PhoneCheckState.details(titleRes: Int) = finding(titleRes).details
    private fun PhoneCheckState.buttons() = findings.flatMap { (_, finding) -> finding.actions.map { it.label } }

    @Test
    fun findsWhoCanReadTheScreenNotificationsAndTrafficOnAndroid16And8() {
        for (sdk in listOf(36, 26)) {
            val state = check("sdk$sdk-access")
            val dns = if (sdk == 36) listOf(DNS) else emptyList() // Android 8 has no Private DNS
            assertEquals(listOf(SCREEN, NOTIFICATIONS, VPN, PROXY) + dns + CERTIFICATES, state.findings.map { it.first.titleRes })
            assertEquals(List(4 + dns.size) { WARN } + UNKNOWN, state.results())

            val spy = line(R.string.privacy_app_format, "t.spy", TextRes(R.string.privacy_source_unknown))
            assertEquals("once, though it has two services", listOf(spy), state.details(SCREEN))
            assertEquals(spy, state.details(NOTIFICATIONS).first())
            assertEquals(1, state.details(NOTIFICATIONS).count { it == line(R.string.privacy_access_other_format, "com.google.android.apps.nexuslauncher") })
            // Android 8 doesn't name the running one
            assertEquals(listOf(if (sdk == 36) vpn("t.spy", R.string.privacy_vpn_app_running) else vpn("t.spy")), state.details(VPN))
            assertEquals(named(R.string.privacy_vpn_running), state.finding(VPN).summary.args)
            val network = if (sdk == 36) listOf(line(R.string.privacy_proxy_network_format, "10.9.9.9:8888")) else emptyList()
            assertEquals(listOf(line(R.string.privacy_proxy_phone_format, "1.2.3.4:8080")) + network, state.details(PROXY))
            if (sdk == 36) assertEquals(listOf(line(R.string.check_name_only, "dns.example.net")), state.details(DNS))
            assertEquals(listOf(OFF_FOR_SPY, OFF_FOR_SPY, PROXY_OFF, SHOW_CERTIFICATES), state.buttons())
        }
    }

    @Test
    fun aPhoneWithoutAnyOfThese() {
        for (capture in listOf(CLEAN, "sdk26-apps")) {
            val state = check(capture)
            assertEquals(List(state.findings.size - 1) { GOOD } + UNKNOWN, state.results())
            assertEquals(listOf(SHOW_CERTIFICATES), state.buttons())
        }
    }

    @Test
    fun anAnswerItDoesNotRecognizeIsNeverGood() {
        val state = check(CLEAN, "settings" to "Error: boom", "dumpsys connectivity" to "", "appops query-op" to "Error")
        assertEquals(List(6) { UNKNOWN }, state.results())
        assertEquals(UNKNOWN, check(CLEAN, "settings list global" to "").finding(PROXY).result)
        assertEquals(UNKNOWN, check(CLEAN, "settings --user 0 get secure always_on_vpn_app" to "Error: boom").finding(VPN).result)
    }

    @Test
    fun anAlwaysOnVpnIsNamedAndOneThatStoppedIsNotCalledRunning() {
        val always = check(CLEAN, "settings --user 0 get secure always_on_vpn_app" to "a.vpn")
        assertEquals(listOf(vpn("a.vpn", R.string.privacy_vpn_app_always_on)), always.details(VPN))
        assertEquals(named(R.string.privacy_vpn_allowed), always.finding(VPN).summary.args)
        assertEquals(GOOD, check(CLEAN, "dumpsys vpn_management" to "    Active package name: t.old").finding(VPN).result)
    }

    @Test
    fun aManagersProxyHasNoButtonAndAutomaticOnesAreFound() {
        fun proxy(rows: String) = check(CLEAN, "settings list global" to "adb_enabled=1\n$rows")
        val managed = proxy("global_http_proxy_host=proxy.work\nglobal_http_proxy_port=80")
        assertEquals(listOf(line(R.string.privacy_proxy_phone_format, "proxy.work:80")), managed.details(PROXY))
        assertEquals(listOf(SHOW_CERTIFICATES), managed.buttons())
        val automatic = proxy("global_proxy_pac_url=http://a.b/p.pac?x=1")
        assertEquals(listOf(line(R.string.privacy_proxy_phone_format, "http://a.b/p.pac?x=1")), automatic.details(PROXY))
        assertEquals(GOOD, proxy("http_proxy=:0\nglobal_http_proxy_host=\nglobal_http_proxy_port=0").finding(PROXY).result)
    }

    @Test
    fun aPrivateDnsServerFromOurOwnToolIsFine() {
        fun dns(host: String) = check(
            CLEAN, "settings get global private_dns_mode" to "hostname", "settings get global private_dns_specifier" to host
        ).finding(DNS).result
        assertEquals(listOf(GOOD, WARN, UNKNOWN), listOf("dns.adguard.com", "dns.other.net", "null").map(::dns))
    }

    @Test
    fun anotherUserOnScreenGetsNoTurnOffButtons() {
        val state = check(
            CLEAN, "am get-current-user" to "10", "pm list packages" to "package:t.spy  installer=null\ndone",
            "settings --user 10 get secure enabled_accessibility_services" to "t.spy/.Acc", "settings --user 10" to "null",
            "appops query-op --user 10" to "listed"
        )
        assertEquals(WARN, state.finding(SCREEN).result)
        assertEquals(listOf(SHOW_CERTIFICATES), state.buttons())
    }

    private val engine = TweakEngine(FakeTweakStore())

    /** A phone that keeps its settings, with an accessibility app and a proxy. */
    private fun livePhone() = FakePhone(
        ACCESSIBILITY to "com.reader/.Reader:t.spy/t.spy.Acc:t.spy/.Inner\$Acc2", HTTP_PROXY to "1.2.3.4:8080"
    ).also { phone ->
        phone.intercept = { command ->
            when {
                command == "am get-current-user" -> Reply("0")
                command.startsWith("pm list packages") -> Reply("package:t.spy  installer=null\ndone")
                command.startsWith("dumpsys connectivity") -> Reply("Active default network")
                command.startsWith("appops query-op") -> Reply("listed\ndone")
                command.startsWith("settings list global | grep -E") -> Reply("adb_enabled=1\nhttp_proxy=${phone.values[HTTP_PROXY]}")
                else -> null
            }
        }
    }

    /** Runs the checks, then the button [label] on the card [titleRes]. Returns the page before and after, and the console text. */
    private fun FakePhone.press(titleRes: Int, label: TextRes, thenDisconnect: Boolean = false): Pair<PhoneCheckState, String> {
        lateinit var controller: PhoneCheckController
        val output = runJobs { _, runner ->
            controller = checkController(PRIVACY_CHECKS, runner, engine)
            controller.start()
            val (check, action) = controller.state.value.button(titleRes, label)
            // While another job runs, so this one has to wait
            runner.run("Busy") {
                controller.perform(check, action)
                if (thenDisconnect) controller.onConnectionChanged()
                "Done"
            }
        }
        return controller.state.value to output
    }

    private fun PhoneCheckState.button(titleRes: Int, label: TextRes) =
        findings.single { it.first.titleRes == titleRes }.let { (check, finding) -> check to finding.actions.single { it.label == label } }

    @Test
    fun turningAccessOffCanBeUndoneAndShowsTheNewResult() {
        val phone = livePhone()
        val (state, output) = phone.press(SCREEN, OFF_FOR_SPY)
        assertEquals("t.spy can't read the screen any more.", state.status)
        assertEquals(state.status, output)
        assertEquals(GOOD, state.finding(SCREEN).result)
        assertEquals("the other cards stay", WARN, state.finding(PROXY).result)
        assertEquals("the phone's own app stays", "com.reader/.Reader", phone.values[ACCESSIBILITY])
        val saved = runBlocking { engine.list(phone.connection) }
        assertEquals(List(2) { "t.spy can't read the screen" to Tool.PRIVACY_CHECK }, saved.map { it.label to it.tool })
        assertEquals("one step", 1, saved.distinctBy { it.time }.size)

        phone.undoAll(engine)
        assertEquals(
            setOf("com.reader/.Reader", "t.spy/t.spy.Acc", "t.spy/t.spy.Inner\$Acc2"), phone.values[ACCESSIBILITY]?.split(':')?.toSet()
        )
    }

    @Test
    fun thePhoneWideProxyCanBeTurnedOffAndPutBack() {
        val phone = livePhone()
        val (state) = phone.press(PROXY, PROXY_OFF)
        assertEquals("The phone-wide proxy is off.", state.status)
        assertEquals(":0", phone.values[HTTP_PROXY])
        assertEquals(GOOD, state.finding(PROXY).result)
        phone.undoAll(engine)
        assertEquals("1.2.3.4:8080", phone.values[HTTP_PROXY])
    }

    @Test
    fun aRefusedChangeSaysWhyAndKeepsTheResults() {
        val phone = livePhone()
        val normal = phone.intercept
        phone.intercept = { if ("put secure" in it) Reply("java.lang.SecurityException: Permission denial", 255) else normal(it) }
        val (state, output) = phone.press(SCREEN, OFF_FOR_SPY)
        assertEquals(TweakError.BLOCKED.text, state.status)
        assertEquals("Error: ${state.status}", output)
        assertEquals(WARN, state.finding(SCREEN).result)
        assertEquals(1, state.finding(SCREEN).actions.size)
    }

    @Test
    fun aButtonFromAnotherPhonesResultsDoesNothing() {
        val phone = livePhone()
        val (state, output) = phone.press(SCREEN, OFF_FOR_SPY, thenDisconnect = true)
        assertEquals("", state.status)
        assertEquals("Error: The phone was disconnected before the check finished.", output)
        assertEquals(emptyList<String>(), phone.writes)
    }

    @Test
    fun onlyChangesAskFirst() {
        val state = livePhone().runChecks(PRIVACY_CHECKS)
        assertNotNull(state.button(SCREEN, OFF_FOR_SPY).second.question)
        assertNotNull(state.button(PROXY, PROXY_OFF).second.question)
        assertNull(state.button(CERTIFICATES, SHOW_CERTIFICATES).second.question)
    }

    private fun named(res: Int) = listOf(TextRes(res))

    private fun vpn(app: String, noteRes: Int? = null): TextRes =
        line(R.string.check_name_only, app).let { if (noteRes == null) it else line(R.string.privacy_app_format, it, TextRes(noteRes)) }

    private companion object {
        const val CLEAN = "sdk36-apps"
        const val ACCESSIBILITY = "settings/secure/enabled_accessibility_services"
        const val HTTP_PROXY = "settings/global/http_proxy"
        val SCREEN = R.string.privacy_screen_title
        val NOTIFICATIONS = R.string.privacy_notifications_title
        val VPN = R.string.privacy_vpn_title
        val PROXY = R.string.privacy_proxy_title
        val DNS = R.string.tool_private_dns_name
        val CERTIFICATES = R.string.privacy_certificates_title
        val OFF_FOR_SPY = TextRes(R.string.privacy_access_off_format, listOf("t.spy"))
        val PROXY_OFF = TextRes(R.string.privacy_proxy_off)
        val SHOW_CERTIFICATES = TextRes(R.string.privacy_certificates_show)
    }
}
