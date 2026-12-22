package com.eightbee.app

import com.eightbee.app.features.CheckFinding
import com.eightbee.app.features.CheckResult.GOOD
import com.eightbee.app.features.CheckResult.UNKNOWN
import com.eightbee.app.features.CheckResult.WARN
import com.eightbee.app.features.PRIVACY_CHECKS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The same cases as the site's (80bee-web/scripts/test-privacy-check.js), on the same captured output, with three test apps:
 * t.game (has an icon, shows an ad inside itself), t.hidden.service (no icon, pops up an ad, may show on top)
 * and t.store.addon (no icon, from Google Play).
 */
class PrivacyCheckTest {
    /** Only the first four cards, about apps. The others are in PrivacyAccessCheckTest. */
    private fun check(capture: String, vararg replies: Pair<String, String>) = capturedPhone(capture, *replies).runChecks(PRIVACY_CHECKS.take(4))

    /** Usage output with these app and screen pairs, a minute apart. */
    private fun usage(vararg screens: Pair<String, String>) = "user=0 \n" + screens.withIndex().joinToString("\n") { (i, opened) ->
        "    time=\"2026-12-22 15:0$i:00\" type=ACTIVITY_RESUMED package=${opened.first} class=${opened.second} flags=0x0 "
    }

    private fun popups(vararg screens: Pair<String, String>): CheckFinding =
        check(ANDROID_16, "dumpsys usagestats" to usage(*screens)).finding(POPUPS)

    @Test
    fun findsTheTestAppsOnAndroid16And8() {
        for (capture in CAPTURES) {
            val state = check(capture)
            assertEquals(capture, List(4) { WARN }, state.results())
            // Not from a store comes first, and an app with an icon isn't listed
            assertEquals(
                listOf(
                    line(R.string.privacy_app_format, "t.hidden.service", NOT_RECORDED),
                    line(R.string.privacy_app_format, "t.store.addon", line(R.string.privacy_source_store_format, "Google Play"))
                ),
                state.finding(HIDDEN).details
            )
            assertEquals(
                setOf("t.game", "t.hidden.service").map { line(R.string.privacy_dated_app_format, "2026-12-22 15:21", it, NOT_RECORDED) }.toSet(),
                state.finding(SIDELOADED).details.toSet()
            )
            val popup = state.finding(POPUPS).details.single()
            assertEquals(R.string.privacy_popup_format, popup.messageRes)
            assertEquals("t.hidden.service", popup.args.first())
            assertTrue("$popup", "2026" in popup.args.last() as String)
            // The phone's own apps are left out
            assertEquals(listOf(line(R.string.check_name_only, "t.hidden.service")), state.finding(OVERLAYS).details)
        }
    }

    @Test
    fun onlyReads() {
        val reads = Regex("(echo|getprop|am get-current-user$|pm list packages|cmd package query-activities|" +
            "dumpsys (package|usagestats|connectivity|vpn_management)|appops query-op|settings (--user 0 )?(get|list)) ?.*")
        for (capture in CAPTURES + listOf("sdk36-access", "sdk26-access")) {
            val phone = capturedPhone(capture).also { it.runChecks(PRIVACY_CHECKS) }
            phone.commands.forEach { assertTrue(it, reads.matches(it)) }
        }
    }

    @Test
    fun nothingToReport() {
        val state = check(
            ANDROID_16, "pm list packages" to "package:t.game  installer=com.android.vending\ndone",
            "dumpsys usagestats" to usage("t.game" to "t.Main")
        )
        assertEquals(List(4) { GOOD }, state.results())
        assertEquals(GOOD, check(ANDROID_16, "pm list packages" to "done").finding(HIDDEN).result)
    }

    @Test
    fun anAnswerItDoesNotRecognizeIsNeverGood() {
        val unknown = List(4) { UNKNOWN }
        assertEquals(unknown, check(ANDROID_16, "pm list packages" to "Error", "dumpsys usagestats" to "").results())
        assertEquals(unknown, check(ANDROID_16, "am get-current-user" to "Error").results())
        val state = check(
            ANDROID_16, "cmd package query-activities" to "No activities found", "appops query-op" to "Error: Unknown operation"
        )
        assertEquals(UNKNOWN, state.finding(HIDDEN).result)
        assertEquals(UNKNOWN, state.finding(OVERLAYS).result)
    }

    @Test
    fun installDatesNewestFirstForTheUserOnScreen() {
        val state = check(
            ANDROID_16,
            "am get-current-user" to "10",
            "pm list packages" to "package:a.old  installer=null\npackage:a.none  installer=a.shop\n" +
                "package:a.new  installer=com.google.android.packageinstaller\ndone",
            "dumpsys package" to """
                |  Package [a.old] (1):
                |    User 0: ceDataInode=1
                |      firstInstallTime=2026-12-01 10:00:00
                |    User 10: ceDataInode=1
                |      firstInstallTime=2026-01-01 10:00:00
                |  Package [a.new] (2):
                |    User 10: ceDataInode=1
                |      firstInstallTime=2026-06-01 10:00:00
            """.trimMargin()
        )
        val expected = listOf(
            listOf("2026-06-01 10:00", "a.new", TextRes(R.string.privacy_source_file)),
            listOf("2026-01-01 10:00", "a.old", NOT_RECORDED),
            listOf(TextRes(R.string.privacy_date_unknown), "a.none", line(R.string.privacy_source_other_format, "a.shop"))
        ).map { TextRes(R.string.privacy_dated_app_format, it) }
        assertEquals(expected, state.finding(SIDELOADED).details)
    }

    @Test
    fun popupsAreToldApartFromAdsInsideAnApp() {
        val home = "com.launcher" to "Home"
        val game = "t.game" to "t.Main"
        val ad = "t.game" to AD
        val inside = popups(home, game, ad, "com.android.vending" to "Store", ad) // back from the store page the ad opened
        val expected = listOf(
            line(R.string.privacy_app_with_ad_format, "t.game", "2026-12-22 15:04:00"),
            line(R.string.privacy_app_format, "com.android.vending", "2026-12-22 15:03:00")
        )
        assertEquals(CheckFinding(GOOD, R.string.privacy_popups_inside, expected), inside)

        val popup = popups(home, game, home, ad)
        assertEquals(WARN, popup.result)
        assertEquals(listOf(line(R.string.privacy_popup_format, "t.game", "2026-12-22 15:03:00")), popup.details)
        assertEquals("nothing recorded yet", UNKNOWN, popups().result)
    }

    @Test
    fun severalPopupsTheLatestOneFirst() {
        val finding = popups("t.a" to AD, "t.b" to AD, "t.a" to "Main", "com.launcher" to "Home", "t.a" to AD)
        val expected = listOf("t.a" to "2026-12-22 15:04:00", "t.b" to "2026-12-22 15:01:00")
        assertEquals(expected.map { (app, time) -> line(R.string.privacy_popup_format, app, time) }, finding.details)
    }

    @Test
    fun onlyTheUserOnScreenIsCheckedForPopups() {
        val output = usage("t.game" to "t.Main") + "\n" + usage("t.work" to AD).replace("user=0", "user=10")
        val results = listOf("0", "10", "1").map {
            check(ANDROID_16, "am get-current-user" to it, "dumpsys usagestats" to output, "pm list" to "", "cmd" to "", "appops" to "")
                .finding(POPUPS).result
        }
        assertEquals(listOf(GOOD, WARN, UNKNOWN), results)
    }

    @Test
    fun theLastOpenedAppsNewestFirstAtMostFive() {
        val finding = popups(*listOf("a", "b", "c", "d", "e", "f", "a").map { "app.$it" to "Main" }.toTypedArray())
        assertEquals(listOf("app.a", "app.f", "app.e", "app.d", "app.c"), finding.details.map { it.args.first() })
    }

    private companion object {
        const val ANDROID_16 = "sdk36-apps"
        val CAPTURES = listOf(ANDROID_16, "sdk26-apps")
        const val AD = "com.google.android.gms.ads.AdActivity"
        val NOT_RECORDED = TextRes(R.string.privacy_source_unknown)
        val HIDDEN = R.string.privacy_hidden_title
        val SIDELOADED = R.string.privacy_sideloaded_title
        val POPUPS = R.string.privacy_popups_title
        val OVERLAYS = R.string.privacy_overlays_title
    }
}
