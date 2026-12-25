package com.eightbee.app

import com.eightbee.app.features.AccessKind
import com.eightbee.app.features.AppAccess
import com.eightbee.app.features.ConfigSyncPause
import com.eightbee.app.features.PhoneSetting
import com.eightbee.app.features.SavedTweak
import com.eightbee.app.features.ScreenDensity
import com.eightbee.app.features.SettingChange
import com.eightbee.app.features.SettingValue
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakError
import com.eightbee.app.features.TweakException
import com.eightbee.app.features.TweakStep
import com.eightbee.app.features.UndoResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/** The rules are the site's: see 80bee-web/scripts/test-tweak-engine.js. */
class TweakEngineTest {
    private val store = FakeTweakStore()
    private val engine = TweakEngine(store, now = { 1000 })

    private fun global(key: String, value: String?) = SettingChange(PhoneSetting.global(key), value)
    private fun flag(key: String, value: String?) = SettingChange(PhoneSetting.deviceConfig("activity_manager", key), value)
    private fun step(vararg changes: SettingChange, label: String = "Test change") =
        TweakStep(Tool.UI_ADJUSTMENTS, label, changes.toList())

    private fun FakePhone.apply(vararg changes: SettingChange, label: String = "Test change") =
        runBlocking { engine.apply(connection, step(*changes, label = label)) }

    private fun FakePhone.list(): List<SavedTweak> = runBlocking { engine.list(connection) }
    private fun FakePhone.undoAll(): UndoResult =
        runBlocking { engine.undo(connection, engine.list(connection).map { it.setting }.toSet()) }

    private fun FakePhone.refuse(prefix: String, reply: Reply = android16.reply("settings put system font_scale abc")) {
        intercept = { if (it.startsWith(prefix)) reply else null }
    }

    private fun failure(block: () -> Unit): TweakException {
        try {
            block()
        } catch (e: TweakException) {
            return e
        }
        fail("Nothing was thrown")
        throw AssertionError()
    }

    @Test
    fun whereNobodyCanAnswerAChangeThatCantBeUndoneIsNotMade() = runBlocking {
        val quiet = TweakEngine(FakeTweakStore(), canAsk = false)
        val phone = FakePhone().apply { serial = "" } // no serial number, so nowhere to save the old value
        val step = TweakStep(Tool.PRIVATE_DNS, "Test change", listOf(SettingChange(PhoneSetting.global("private_dns_mode"), "off")))
        assertFalse(quiet.apply(phone.connection, step))
        assertEquals(emptyList<String>(), phone.writes)
    }

    /** Runs [block], giving [reply] to every question. Returns how many there were and the last one's `canRead`. */
    private fun answering(reply: Boolean, block: suspend () -> Unit): Pair<Int, Boolean?> = runBlocking {
        var count = 0
        var canRead: Boolean? = null
        val answers = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) {
            engine.question.collect { question ->
                if (question == null) return@collect
                count++
                canRead = question.canRead
                assertEquals("Test change", question.label)
                question.answer(reply)
            }
        }
        try {
            block()
        } finally {
            answers.cancel()
        }
        count to canRead
    }

    private val x = "settings/global/x"
    private val refusedRead = Reply("java.lang.SecurityException: Not readable", 255)

    @Test
    fun neverSetIsDeletedAgainAndNullTextAndEmptyAreWrittenBack() {
        for ((old, command) in listOf(
            null to "settings delete global x",
            "null" to "settings put global x 'null'",
            "" to "settings put global x ''"
        )) {
            val phone = FakePhone()
            old?.let { phone.values[x] = it }
            assertTrue(phone.apply(global("x", "1")))
            assertEquals("1", phone.values[x])
            assertEquals(SettingValue(old), phone.list().single().old)
            assertEquals(1, phone.undoAll().undone)
            assertEquals(old, phone.values[x])
            assertEquals(command, phone.writes.last())
            assertTrue(store.saved.isEmpty())
        }
    }

    @Test
    fun unusualCharactersSurviveAChangeAndAnUndo() {
        val odd = "  it's \"a\"  \$HOME `id` \$(id) \\ ; & | * \n cafÃ© ðŸ�� 80bee-exit:0  "
        val phone = FakePhone(x to odd)
        phone.apply(global("x", "new $odd"))
        assertEquals("new $odd", phone.values[x])
        phone.undoAll()
        assertEquals(odd, phone.values[x])
    }

    @Test
    fun oldValueIsSavedBeforeTheWrite() {
        val phone = FakePhone(x to "old")
        var savedFirst: SavedTweak? = null
        phone.intercept = { if (" put " in it) savedFirst = store.saved.values.single().single(); null }
        phone.apply(global("x", "new"))
        assertEquals(Triple(SettingValue("old"), "new", true), savedFirst?.run { Triple(old, value, pending) })
        assertFalse(phone.list().single().pending)
    }

    @Test
    fun secondChangeKeepsTheFirstOldValueUnlessSomethingElseChangedIt() {
        val phone = FakePhone(x to "1")
        fun entry() = phone.list().single().run { old?.text to value }
        phone.apply(global("x", "0.5"))
        phone.apply(global("x", "0.25"))
        assertEquals("1" to "0.25", entry())
        phone.apply(global("x", "1"))
        assertEquals(emptyList<SavedTweak>(), phone.list())

        phone.apply(global("x", "0.5"))
        phone.values[x] = "2"
        phone.apply(global("x", "0.25"))
        assertEquals("2" to "0.25", entry())
    }

    @Test
    fun valueItAlreadyHasWritesAndSavesNothing() {
        val phone = FakePhone(x to "1")
        assertTrue(phone.apply(global("x", "1"), global("never-set", null)))
        assertEquals(emptyList<String>(), phone.writes)
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun refusedWriteSaysWhyInPlainWordsAndSavesNothing() {
        val refusals = listOf(
            android16.reply("device_config put activity_manager bee_probe 'a b'") to TweakError.LOCKED,
            android16.reply("settings put system font_scale abc") to TweakError.INVALID,
            android8.reply("settings put system font_scale abc") to TweakError.INVALID,
            Reply("java.lang.SecurityException: Permission denial: writing to settings requires:android.permission.WRITE_SECURE_SETTINGS", 255)
                to TweakError.BLOCKED,
            Reply() to TweakError.REFUSED // ignored without a word
        )
        for ((reply, error) in refusals) {
            val phone = FakePhone()
            phone.refuse("device_config put", reply)
            val thrown = failure { phone.apply(flag("x", "1")) }
            assertEquals(error to error.text, thrown.error to thrown.message)
            assertTrue(store.saved.isEmpty())
        }
    }

    @Test
    fun errorWithExitCodeZeroStillCounts() {
        val phone = FakePhone()
        phone.refuse("wm density 440", android8.reply("wm density abc"))
        assertEquals(TweakError.INVALID, failure { phone.apply(SettingChange(ScreenDensity, "440")) }.error)
    }

    @Test
    fun ifOneChangeFailsTheEarlierOnesGoBackAndLaterOnesNeverRun() {
        val phone = FakePhone("settings/global/a" to "old")
        phone.apply(global("a", "first"))
        val before = phone.list()
        phone.refuse("settings put global b")
        val thrown = failure { phone.apply(global("a", "second"), global("b", "x"), global("c", "y")) }
        assertEquals(TweakError.INVALID.text, thrown.message)
        assertEquals(mapOf("settings/global/a" to "first"), phone.values)
        assertEquals(before, phone.list())
        assertFalse(phone.writes.any { " c " in it })
    }

    @Test
    fun failedStepNeverLosesAnOldValueSavedEarlier() {
        val phone = FakePhone("settings/global/a" to "1")
        phone.apply(global("a", "0.5"))
        phone.refuse("settings put global b")
        failure { phone.apply(global("a", "1"), global("b", "x")) }
        assertEquals("0.5", phone.values["settings/global/a"])
        assertEquals("1" to "0.5", phone.list().single().run { old?.text to value })
    }

    @Test
    fun oldValueThatDoesNotComeBackExactlyStaysInTheList() {
        val phone = FakePhone("settings/global/a" to "old")
        phone.apply(global("a", "new"), global("b", "1"))
        phone.intercept = {
            when {
                it.startsWith("settings put global a") -> phone.answer("settings put global a other")
                it == "settings delete global b" -> phone.answer("settings put global b default")
                else -> null
            }
        }
        val result = phone.undoAll()
        assertEquals("the phone filling in its own default counts as not set", 1, result.undone)
        assertEquals(TweakError.REFUSED, result.failed.single().second.error)
        assertEquals("settings/global/a", phone.list().single().setting.id)
    }

    @Test
    fun undoIsOnlyPromisedWhenThereIsASavedOldValue() {
        for (canSave in listOf(true, false)) {
            store.canSave = canSave
            val phone = FakePhone()
            phone.intercept = { if (" put " in it) phone.connected = false; null }
            lateinit var thrown: TweakException
            answering(true) { thrown = failure { phone.apply(global("x", "1")) } }
            assertTrue("still be in place" in thrown.message!!)
            assertEquals(canSave, "you can undo it" in thrown.message!!)
        }
    }

    @Test
    fun disconnectHalfwayKeepsTheOldValuesAndUndoWorksAfterReconnecting() {
        for (reachedPhone in listOf(true, false)) {
            val phone = FakePhone("settings/global/a" to "1", "settings/global/b" to "2")
            phone.intercept = {
                if (it.startsWith("settings put global b")) {
                    if (reachedPhone) phone.answer(it)
                    phone.connected = false
                }
                null
            }
            assertEquals(TweakError.DISCONNECTED, failure { phone.apply(global("a", "10"), global("b", "20")) }.error)
            assertEquals(TweakError.DISCONNECTED, failure { phone.undoAll() }.error)

            phone.connected = true
            phone.intercept = { null }
            assertEquals(listOf("1", "2"), phone.list().map { it.old?.text })
            // A retry before undoing must not mistake the half-made change for the old value.
            phone.apply(global("b", "30"))
            assertEquals(2, phone.undoAll().undone)
            assertEquals(mapOf("settings/global/a" to "1", "settings/global/b" to "2"), phone.values)
            assertTrue(store.saved.isEmpty())
        }
    }

    @Test
    fun unreadableOldValueAsksFirst() {
        val phone = FakePhone(x to "old")
        phone.intercept = { if (" get " in it) refusedRead else null }
        assertEquals(1 to false, answering(false) { assertFalse(phone.apply(global("ok", "1"), global("x", "new"))) })
        assertEquals(emptyList<String>(), phone.writes)
        assertTrue(store.saved.isEmpty())

        answering(true) { assertTrue(phone.apply(global("x", "new"))) }
        assertEquals("new", phone.values[x])
        assertNull(phone.list().single().old)
        assertNull("the question is gone once it's answered", engine.question.value)
        val result = phone.undoAll()
        assertEquals(0 to TweakError.NO_OLD_VALUE, result.undone to result.failed.single().second.error)
        assertEquals("new", phone.values[x])
    }

    @Test
    fun asksFirstWhenTheOldValueCannotBeSaved() {
        store.canSave = false
        val phone = FakePhone()
        assertEquals(1 to true, answering(false) { assertFalse(phone.apply(global("x", "1"))) })
        assertEquals(emptyList<String>(), phone.writes)
        answering(true) { assertTrue(phone.apply(global("x", "1"))) }
        assertEquals("1", phone.values[x])

        // Without a serial number there is nothing to save it under.
        store.canSave = true
        phone.serial = ""
        assertEquals(1 to true, answering(false) { assertFalse(phone.apply(global("x", "2"))) })
    }

    @Test
    fun aChangeThatCouldNotBeSavedLeavesEarlierOldValuesAlone() {
        val phone = FakePhone(x to "1")
        phone.apply(global("x", "0.5"))
        val before = phone.list()
        store.canSave = false
        answering(false) { assertFalse(phone.apply(global("x", "0.25"))) }
        assertEquals(before, phone.list())
        answering(true) { assertTrue(phone.apply(global("x", "0.25"))) }
        assertEquals(before, phone.list())
    }

    @Test
    fun missingSettingIsAnErrorNotAQuestion() {
        val phone = FakePhone()
        phone.refuse("device_config", android8.reply("device_config get activity_manager bee_probe"))
        assertEquals(TweakError.UNSUPPORTED, failure { phone.apply(flag("x", "1")) }.error)
    }

    @Test
    fun densityResetsOrGoesBackToAnEarlierOverride() {
        val phone = FakePhone()
        fun density(value: String?) = SettingChange(ScreenDensity, value)
        phone.apply(density("440"))
        phone.undoAll()
        assertEquals("wm density reset", phone.writes.last())

        // The screen's own density is the same as no override.
        phone.apply(density("420"))
        assertEquals(emptyList<SavedTweak>(), phone.list())
        phone.apply(density("440"))
        phone.apply(density("420"))
        assertNull(phone.values[FakePhone.DENSITY])
        assertEquals(emptyList<SavedTweak>(), phone.list())

        // Samsung's own display size setting is an override too, so "reset" would not bring it back.
        val samsung = FakePhone(FakePhone.DENSITY to "450")
        samsung.apply(density(null))
        assertNull(samsung.values[FakePhone.DENSITY])
        samsung.undoAll()
        assertEquals("450", samsung.values[FakePhone.DENSITY])

        assertEquals(TweakError.INVALID, failure { phone.apply(density("1; reboot")) }.error)
    }

    @Test
    fun eachPhoneHasItsOwnListAndItsSerialIsNeverStored() {
        val a = FakePhone()
        val b = FakePhone().apply { serial = "SERIAL-B" }
        a.apply(global("x", "1"))
        assertEquals(emptyList<SavedTweak>(), b.list())
        b.apply(global("y", "2"))
        assertEquals("settings/global/x", a.list().single().setting.id)
        assertEquals(2, store.saved.size)
        assertFalse("SERIAL" in store.saved.toString())
    }

    @Test
    fun undoTakesChosenSettingsAndOneFailureDoesNotStopTheRest() {
        val phone = FakePhone()
        for ((key, value) in listOf("a" to "1", "b" to "2", "c" to "3")) phone.apply(global(key, value))
        fun keys() = phone.list().map { it.setting.id.substringAfterLast('/') }
        runBlocking { engine.undo(phone.connection, setOf(PhoneSetting.global("b"))) }
        assertEquals(listOf("a", "c"), keys())
        phone.refuse("settings delete global c")
        val result = phone.undoAll()
        assertEquals(1 to 1, result.undone to result.failed.size)
        assertEquals("it can be tried again", listOf("c"), keys())
    }

    @Test
    fun ifPartOfAStepCannotBePutBackTheRestOfItStaysToo() {
        val phone = FakePhone("settings/global/mode" to "off")
        phone.apply(global("host", "one"), global("mode", "host"))
        phone.refuse("settings put global mode")
        assertEquals(0, phone.undoAll().undone)
        assertEquals("one", phone.values["settings/global/host"])
        phone.intercept = { null }
        assertEquals(2, phone.undoAll().undone)
    }

    @Test
    fun partThatAlreadyHasItsValueJoinsTheNewerStep() {
        val phone = FakePhone("settings/global/mode" to "auto")
        phone.apply(global("host", "one"), global("mode", "host"), label = "First")
        phone.apply(global("host", "two"), global("mode", "host"), label = "Second")
        val entries = phone.list()
        assertEquals(listOf("Second" to null, "Second" to "auto"), entries.map { it.label to it.old?.text })
        assertEquals(1, entries.map { it.time }.distinct().size)

        phone.refuse("settings put global host")
        failure { phone.apply(global("host", "three"), global("mode", "host"), label = "Third") }
        assertEquals("a failed step leaves both as they were", entries, phone.list())
    }

    @Test
    fun partThatJoinsAStepIsSavedWithTheValueItHasNow() {
        val phone = FakePhone("settings/global/a" to "old", "settings/global/b" to "old")
        phone.apply(global("a", "1"), global("b", "1"))
        phone.values["settings/global/b"] = "2" // changed outside 80bee
        phone.apply(global("a", "3"), global("b", "2"))
        assertEquals("b keeps the outside value", "old" to "3", phone.list().single().run { old?.text to value })
    }

    @Test
    fun configUpdatesPauseIsReadOnEachAndroidVersion() {
        for ((sdk, pause) in listOf(31 to "none", 31 to "persistent", 31 to "until_reboot", 33 to "none", 36 to "until_reboot")) {
            val phone = FakePhone("settings/global/device_config_sync_disabled" to if (pause == "persistent") "1" else "0")
            phone.sdk = sdk
            phone.syncPause = pause
            assertEquals("$sdk $pause", pause, runBlocking { ConfigSyncPause.read(phone.connection) })
        }
        val android11 = FakePhone().apply { sdk = 30 }
        assertEquals(TweakError.UNSUPPORTED, failure { android11.apply(SettingChange(ConfigSyncPause, "none")) }.error)
        assertEquals(TweakError.INVALID, failure { android11.apply(SettingChange(ConfigSyncPause, null)) }.error)
    }

    @Test
    fun restorePutsBackWhatWasSavedAndSetsDefaultsOnlyIfNothingIsSaved() {
        val phone = FakePhone("settings/global/a" to "own", "settings/global/b" to "0")
        val defaults = step(global("a", "1"), global("b", null))
        fun restore() = runBlocking { engine.restore(phone.connection, defaults) }
        phone.apply(global("a", "0"), global("b", "0")) // b already was 0, so it isn't saved
        assertTrue(restore())
        assertEquals(mapOf("settings/global/a" to "own", "settings/global/b" to "0"), phone.values)
        assertTrue(store.saved.isEmpty())

        assertTrue(restore())
        assertEquals(mapOf("settings/global/a" to "1"), phone.values)
    }

    @Test
    fun restoreSetsTheDefaultForASettingWhoseOldValueCouldNotBeRead() {
        val phone = FakePhone("settings/global/a" to "own", "settings/global/b" to "hidden")
        phone.intercept = { if (it == "settings get global b") refusedRead else null }
        answering(true) { phone.apply(global("a", "0"), global("b", "0")) }
        phone.intercept = { null }
        assertTrue(runBlocking { engine.restore(phone.connection, step(global("a", "1"), global("b", "1"))) })
        assertEquals(mapOf("settings/global/a" to "own", "settings/global/b" to "1"), phone.values)
    }

    @Test
    fun onlySafeIdsBecomeSettings() {
        val good = listOf(
            "settings/global/x", "device_config/activity_manager/x", "wm/density", "config_sync/config_sync_pause",
            "app_access/accessibility/t.spy/t.spy.Inner\$Acc", "app_access/notifications/t.spy/.Notif",
            "app_permission/a.b/android.permission.DUMP", "app_op/a.b/GET_USAGE_STATS", "battery_exempt/a.b",
            "app_role/BROWSER"
        )
        for (id in good) {
            assertEquals(id, PhoneSetting.fromId(id)?.id)
        }
        val bad = listOf(
            "", "settings/global", "settings/global/x; reboot", "settings/a b/x", "wm/size", "reboot/a/b", "settings/global/x/y",
            "app_access", "app_access/accessibility", "app_access/accessibility/a.b", "app_access/other/a.b/a.b.C",
            "app_access/accessibility/a.b/c'; reboot", "app_access/accessibility/a.b/c/d", "app_access/accessibility/.b/c",
            "app_permission/a.b", "app_permission/a.b/DUMP", "app_permission/a.b/android.permission.DUMP; reboot",
            "app_permission/a b/android.permission.DUMP", "app_op/a.b/CAMERA", "app_op/a;b/GET_USAGE_STATS", "app_op/a.b",
            "battery_exempt", "battery_exempt/a.b; reboot", "battery_exempt/a.b/c",
            "app_role", "app_role/SYSTEM_SHELL", "app_role/HOME/x"
        )
        for (id in bad) {
            assertNull(id, PhoneSetting.fromId(id))
        }
        assertNotNull(runCatching { PhoneSetting.global("x y") }.exceptionOrNull())
    }

    @Test
    fun noOtherSourceFileWritesASetting() {
        val write = Regex("\\b(settings (put|delete|reset)|device_config (put|delete|reset|set_\\w+)|wm (size|density) \\S|" +
            "appops set|deviceidle whitelist [+-]|pm (grant|revoke))")
        val files = File("src/main/java").walk().filter { it.extension == "kt" }.toList()
        assertTrue(files.size > 30)
        val writers = files.filter { it.name !in setOf("PhoneSetting.kt", "AppSetting.kt") && write.containsMatchIn(it.readText()) }
        assertEquals(emptyList<File>(), writers)
    }

    private fun access(value: String?, service: String = "t.spy/t.spy.Notif") =
        SettingChange(AppAccess(AccessKind.NOTIFICATIONS, service), value)

    @Test
    fun onlyTheNamedServiceLosesItsAccessInEitherSpelling() = runTest {
        val phone = FakePhone(LISTENERS to "a.b/.One:t.spy/.Notif:t.spy/.Notif2")
        phone.slowReads = 2 // Android updates the list a moment later
        assertTrue(engine.apply(phone.connection, TweakStep(Tool.PRIVACY_CHECK, "Off", listOf(access(AppAccess.OFF)))))
        assertEquals("a.b/.One:t.spy/.Notif2", phone.values[LISTENERS])
        assertEquals(listOf("on" to "off"), engine.list(phone.connection).map { it.old?.text to it.value })
        assertEquals(1, engine.undo(phone.connection, setOf(access(null).setting)).undone)
        assertEquals("a.b/.One:t.spy/.Notif2:t.spy/t.spy.Notif", phone.values[LISTENERS])
        assertEquals(emptyList<SavedTweak>(), engine.list(phone.connection))
    }

    @Test
    fun aRemovedAppDoesNotGetItsAccessBack() {
        val phone = FakePhone(LISTENERS to "t.spy/.Notif")
        phone.apply(access(AppAccess.OFF))
        phone.missingApps += "t.spy"
        assertEquals(UndoResult(undone = 1, failed = emptyList()), phone.undoAll())
        assertEquals("", phone.values[LISTENERS])
        assertEquals("nothing left to undo", emptyList<SavedTweak>(), phone.list())
    }

    @Test
    fun accessIsOnlyOnOrOffAndOnlyForAService() {
        val phone = FakePhone()
        assertEquals(TweakError.INVALID, failure { phone.apply(access(null)) }.error)
        assertEquals(emptyList<String>(), phone.commands)
        for (bad in listOf("a.b/c'; reboot", "a.b", "")) assertNotNull(bad, runCatching { access(AppAccess.OFF, bad) }.exceptionOrNull())
    }

    private fun toKeep(density: String?) =
        TweakStep(Tool.UI_ADJUSTMENTS, "Test change", listOf(SettingChange(ScreenDensity, density)), askToKeep = true)

    @Test
    fun aChangeGoesBackUnlessKeptInTime() = runTest {
        val phone = FakePhone(FakePhone.DENSITY to "450")
        engine.apply(phone.connection, toKeep("440").copy(askToKeep = false))
        val saved = phone.list()

        var kept: Boolean? = null
        launch { kept = engine.apply(phone.connection, toKeep("300")) }
        advanceTimeBy(14_500)
        assertEquals("300", phone.values[FakePhone.DENSITY])
        assertEquals(1, engine.keepQuestion.value?.secondsLeft?.value)
        advanceTimeBy(1_000)
        assertEquals(false, kept)
        assertNull(engine.keepQuestion.value)
        assertEquals("440", phone.values[FakePhone.DENSITY])
        assertEquals("the undo entry from before is back too", saved, phone.list())

        launch { kept = engine.apply(phone.connection, toKeep("300")) }
        advanceTimeBy(5_000)
        engine.keepQuestion.value?.answer(keep = true)
        advanceUntilIdle()
        assertEquals(true, kept)
        assertEquals("300", phone.values[FakePhone.DENSITY])
        assertEquals(SettingValue("450"), phone.list().single().old)
    }

    @Test
    fun closingTheAppWhileAskingPutsTheChangeBack() = runTest {
        val phone = FakePhone()
        val job = launch { engine.apply(phone.connection, toKeep("300")) }
        advanceTimeBy(3_000)
        job.cancelAndJoin()
        assertEquals(emptyMap<String, String>(), phone.values)
        assertEquals(emptyList<SavedTweak>(), phone.list())
    }

    @Test
    fun aChangeThatCantGoBackIsReportedAndStaysInTheUndoList() = runTest {
        val phone = FakePhone(FakePhone.DENSITY to "450")
        var error: TweakException? = null
        launch { error = runCatching { engine.apply(phone.connection, toKeep("300")) }.exceptionOrNull() as? TweakException }
        advanceTimeBy(3_000)
        phone.connected = false
        engine.dismissQuestions()
        advanceUntilIdle()
        assertEquals(
            "80bee couldn't put this back. Part of the change may still be in place. If so, you can undo it in the Activity tab.",
            error?.message
        )
        phone.connected = true
        assertEquals(SettingValue("450"), phone.list().single().old)
    }

    /** Starts a change that needs an answer, then loses the phone, so the change stays without one. */
    private fun leaveUnconfirmed(phone: FakePhone, density: String?) = runTest {
        launch { runCatching { engine.apply(phone.connection, toKeep(density)) } }
        advanceTimeBy(3_000)
        phone.connected = false
        engine.dismissQuestions()
        advanceUntilIdle()
        phone.connected = true
        assertEquals(density, phone.values[FakePhone.DENSITY])
    }

    private fun FakePhone.putBackUnconfirmed() = runBlocking { engine.putBackUnconfirmed(connection) }

    @Test
    fun aChangeNobodyConfirmedGoesBackLater() {
        val phone = FakePhone(FakePhone.DENSITY to "450")
        runBlocking { engine.apply(phone.connection, toKeep("440").copy(askToKeep = false)) }
        val saved = phone.list()
        leaveUnconfirmed(phone, "300")
        leaveUnconfirmed(phone, "200") // goes back to before the first of the two
        assertEquals(listOf("Test change"), phone.putBackUnconfirmed())
        assertEquals("440", phone.values[FakePhone.DENSITY])
        assertEquals("the undo entry from before is back too", saved, phone.list())
        assertEquals(emptyList<String>(), phone.putBackUnconfirmed())
    }

    @Test
    fun aSettingChangedElsewhereSinceIsNotPutBack() {
        val phone = FakePhone(FakePhone.DENSITY to "450")
        leaveUnconfirmed(phone, "300")
        phone.values[FakePhone.DENSITY] = "420"
        assertEquals(emptyList<String>(), phone.putBackUnconfirmed())
        phone.values[FakePhone.DENSITY] = "300"
        assertEquals("not later either", emptyList<String>(), phone.putBackUnconfirmed())
        assertEquals("300", phone.values[FakePhone.DENSITY])
        assertEquals(SettingValue("450"), phone.list().single().old)
    }

    @Test
    fun aKeptChangeIsNotPutBackLater() = runTest {
        val phone = FakePhone(FakePhone.DENSITY to "450")
        launch { engine.apply(phone.connection, toKeep("300")) }
        advanceTimeBy(3_000)
        engine.keepQuestion.value?.answer(keep = true)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), phone.putBackUnconfirmed())
        assertEquals("300", phone.values[FakePhone.DENSITY])
    }

    @Test
    fun choosingTheUnconfirmedValueAgainKeepsIt() {
        val phone = FakePhone(FakePhone.DENSITY to "450")
        leaveUnconfirmed(phone, "300")
        assertTrue(runBlocking { engine.apply(phone.connection, toKeep("300")) })
        assertEquals(emptyList<String>(), phone.putBackUnconfirmed())
        assertEquals("300", phone.values[FakePhone.DENSITY])
        assertEquals(SettingValue("450"), phone.list().single().old)
    }

    @Test
    fun anUnconfirmedChangeThatCantGoBackIsTriedAgainNextTime() {
        val phone = FakePhone(FakePhone.DENSITY to "450")
        leaveUnconfirmed(phone, "300")
        phone.refuse("wm density 450")
        assertEquals(
            "80bee couldn't put back \"Test change\". Part of the change may still be in place. If so, you can undo it in the Activity tab.",
            failure { phone.putBackUnconfirmed() }.message
        )
        phone.intercept = { null }
        assertEquals(listOf("Test change"), phone.putBackUnconfirmed())
        assertEquals("450", phone.values[FakePhone.DENSITY])
    }

    private companion object {
        const val LISTENERS = "settings/secure/enabled_notification_listeners"
    }
}
