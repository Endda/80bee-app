package com.eightbee.app

import com.eightbee.app.features.AppInternet
import com.eightbee.app.features.BlockedApp
import com.eightbee.app.features.InternetBlockController
import com.eightbee.app.features.PhoneApp
import com.eightbee.app.features.PhoneSetting
import com.eightbee.app.features.TweakEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules are the site's: see 80bee-web/scripts/test-internet-block.js. */
class InternetBlockTest {
    private val game = PhoneApp("org.example.game", "Game")
    private val news = PhoneApp("org.example.news", "News")
    private val system = PhoneApp("com.android.settings", "Settings")
    private val store = FakeTweakStore()
    private val engine = TweakEngine(store)

    private fun phone() = FakePhone().apply { uids += mapOf(game.packageName to 10200, news.packageName to 10201, system.packageName to 1000) }

    /** Runs [action] on a page that has read the phone, and returns the page and the last message. */
    private fun FakePhone.use(action: InternetBlockController.() -> Unit = {}): Pair<InternetBlockController, String> {
        lateinit var controller: InternetBlockController
        val output = runJobs { scope, runner ->
            controller = InternetBlockController(scope, { connection }, runner, engine, { emptyMap() }, Dispatchers.Unconfined)
            controller.refresh()
            controller.action()
        }
        return controller to output
    }

    private fun FakePhone.block(vararg apps: PhoneApp) = use {
        for (app in apps) {
            pick(app)
            block()
        }
    }

    private fun InternetBlockController.shown() = state.value.content.orEmpty()
    private fun FakePhone.isBlocked(app: PhoneApp) = blockListIsOn && app.packageName in blockedApps
    private fun InternetBlockController.listed() = shown().map { it.packageName to it.isOn }

    @Test
    fun theFakePhoneAnswersLikeTheEmulatorsDo() {
        val chrome = AppInternet("com.android.chrome")
        val settings = AppInternet("com.android.settings")
        val missing = AppInternet("no.such.app")
        val phone = FakePhone().apply { uids += mapOf(chrome.app to 10150, settings.app to 1000) }
        val real = Capture("tweaks/internet-sdk36")
        for (command in listOf(
            chrome.readCommand, chrome.writeCommand("blocked"), settings.readCommand, missing.readCommand, missing.writeCommand("blocked"),
            chrome.writeCommand("allowed")
        )) assertEquals(command, real.reply(command), phone.answer(command))
        phone.sdk = 26
        assertEquals(Capture("tweaks/internet-sdk26").reply(chrome.readCommand), phone.answer(chrome.readCommand))
        assertEquals(chrome, PhoneSetting.fromId(chrome.id))
        assertNull(PhoneSetting.fromId("app_internet/a b"))
    }

    @Test
    fun openingThePageChangesNothing() {
        val phone = phone()
        val (page) = phone.use()
        assertEquals(emptyList<BlockedApp>(), page.state.value.content)
        assertTrue(phone.commands.none { it.startsWith("cmd connectivity") })
    }

    @Test
    fun anAppIsBlockedAfterAQuestionAndUnblockedAgain() {
        val phone = phone()
        phone.use {
            pick(game)
            assertEquals(game, question.value?.app)
            assertEquals(emptyList<String>(), question.value?.sharing)
            dismissQuestion()
            block()
        }
        assertFalse("not without a yes", phone.isBlocked(game))
        val (page) = phone.block(game)
        assertTrue(phone.isBlocked(game) && !phone.isBlocked(news))
        assertEquals(listOf(game.packageName to true), page.listed())
        assertEquals("Game: internet blocked.", page.state.value.status)
        val (again, message) = phone.use { pick(game) }
        assertNull(again.question.value)
        assertEquals("Game is already blocked.", message)
        val (after) = phone.use { unblock(shown()) }
        assertFalse(phone.isBlocked(game))
        assertEquals(emptyList<Any>(), after.listed())
        assertEquals(emptyList<Any>(), runBlocking { engine.list(phone.connection) })
    }

    @Test
    fun undoingInActivityUnblocksToo() {
        val phone = phone()
        phone.block(game)
        phone.undoAll(engine)
        assertFalse(phone.isBlocked(game))
        assertEquals(emptyList<Any>(), phone.use().first.listed())
    }

    @Test
    fun partsOfAndroidAreRefusedAndAppsThatShareANumberAreNamed() {
        val phone = phone().apply { uids[news.packageName] = 10200 }
        val (page, message) = phone.use { pick(system) }
        assertNull(page.question.value)
        assertTrue(message, message.startsWith("Settings is part of Android itself."))
        assertEquals(listOf(news.packageName), phone.use { pick(game) }.first.question.value?.sharing)
        phone.uids -= game.packageName
        assertNull("gone", phone.use { pick(game) }.first.question.value)
    }

    @Test
    fun android12SaysWhatIsWrong() {
        val phone = phone().apply { sdk = 31 }
        val (page, message) = phone.use { pick(game) }
        assertNull(page.question.value)
        assertEquals("This phone doesn't have this setting.", message)
    }

    @Test
    fun afterARestartAppsCanBeBlockedAgainEachItsOwnStep() {
        val phone = phone()
        phone.block(game, news)
        phone.restart()
        val (ended) = phone.use()
        assertEquals(listOf(game.packageName to false, news.packageName to false), ended.listed())
        val (page) = phone.use { blockAgain() }
        assertTrue(phone.isBlocked(game) && phone.isBlocked(news))
        assertEquals(listOf(true, true), page.shown().map { it.isOn })
        assertTrue(page.state.value.status, page.state.value.status.startsWith("Blocked again: "))
        phone.use { unblock(shown().filter { it.packageName == news.packageName }) }
        assertTrue(phone.isBlocked(game) && !phone.isBlocked(news))
        phone.undoAll(engine)
        assertFalse("the old value is still the one from before the first block", phone.isBlocked(game))
    }

    @Test
    fun afterARestartAppsCanBeLeftUnblockedForGood() {
        val phone = phone()
        phone.block(game)
        phone.restart()
        phone.use { unblock(shown()) }
        assertFalse(phone.isBlocked(game))
        assertEquals(emptyList<Any>(), phone.use().first.listed())
    }

    @Test
    fun oneAppThatCannotBeBlockedAgainDoesNotStopTheRest() {
        val phone = phone()
        phone.block(game, news)
        phone.restart()
        val (page) = phone.use {
            phone.intercept = { command ->
                if ("enabled false ${game.packageName}" in command) Reply("java.lang.SecurityException: no", 255) else null
            }
            blockAgain()
        }
        assertTrue(!phone.isBlocked(game) && phone.isBlocked(news))
        val status = page.state.value.status
        assertTrue(status, status.startsWith("Blocked again: ") && "Couldn't block " in status)
    }

    @Test
    fun blockingAgainLeavesOutWhatWasUndoneMeanwhile() {
        val phone = phone()
        phone.block(game)
        phone.restart()
        val (page) = phone.use {
            phone.undoAll(engine)
            blockAgain()
        }
        assertFalse(phone.isBlocked(game))
        assertEquals("Nothing was changed.", page.state.value.status)
    }

    @Test
    fun aRemovedAppIsNotOfferedAndAnotherPhoneHasItsOwnList() {
        val phone = phone()
        phone.block(game)
        assertEquals(emptyList<Any>(), phone().apply { serial = "SERIAL-B" }.use().first.listed())
        phone.uids -= game.packageName
        phone.restart()
        assertEquals(emptyList<Any>(), phone.use().first.listed())
    }

    @Test
    fun aNewConnectionDropsTheQuestionAndReadsTheBlocks() {
        val phone = phone()
        phone.block(game)
        phone.restart()
        val (page) = phone.use {
            pick(news)
            onConnectionChanged()
        }
        assertNull(page.question.value)
        assertEquals(listOf(game.packageName to false), page.listed())
    }
}
