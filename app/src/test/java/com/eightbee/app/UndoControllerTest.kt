package com.eightbee.app

import com.eightbee.app.features.PhoneSetting
import com.eightbee.app.features.SettingChange
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakStep
import com.eightbee.app.features.UndoController
import com.eightbee.app.features.UndoState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoControllerTest {
    private val phone = FakePhone("settings/global/a" to "own")
    private val engine = TweakEngine(FakeTweakStore())
    private var connection: FakeConnectionManager? = phone.connection
    private var timesUndone = 0

    private fun change(label: String, vararg keys: String) = runBlocking {
        engine.apply(phone.connection, TweakStep(Tool.UI_ADJUSTMENTS, label, keys.map { SettingChange(PhoneSetting.global(it), "1") }))
    }

    /** Runs [action] on a controller that has read the list. Everything it starts is done right away. */
    private fun undoing(action: UndoController.() -> Unit): String = phone.runJobs { scope, runner ->
        UndoController(scope, { connection }, runner, engine, { timesUndone++ }, Dispatchers.Unconfined).run {
            refresh()
            action()
        }
    }

    private val UndoController.steps get() = checkNotNull(state.value.steps)
    private val UndoController.labels get() = steps.map { it.label }

    private fun refuse(command: String) {
        phone.intercept = { if (it.startsWith(command)) android16.reply("settings put system font_scale abc") else null }
    }

    @Test
    fun changesMadeTogetherAreOneStepNewestFirst() {
        change("First", "a", "b")
        change("Second", "c")
        undoing {
            assertEquals(listOf("Second", "First"), labels)
            assertEquals(listOf("settings/global/a", "settings/global/b"), steps[1].tweaks.map { it.setting.id })
            assertEquals(Tool.UI_ADJUSTMENTS, steps[1].tool)
        }
    }

    @Test
    fun undoPutsBackOneStepAndLeavesTheOthers() {
        change("First", "a", "b")
        change("Second", "c")
        val output = undoing {
            undo(listOf(steps[1]))
            assertEquals(listOf("Second"), labels)
            assertEquals("Put back: First", state.value.result)
        }
        assertEquals("Put back: First", output)
        assertEquals(mapOf("settings/global/a" to "own", "settings/global/c" to "1"), phone.values)
        assertEquals(1, timesUndone)
    }

    @Test
    fun undoAllReportsHowManyWentBack() {
        change("First", "a")
        change("Second", "b")
        undoing {
            undo(steps)
            assertEquals(UndoState(steps = emptyList(), result = "All 2 changes were put back."), state.value)
        }
        assertEquals(mapOf("settings/global/a" to "own"), phone.values)
    }

    @Test
    fun aStepThatCantBePutBackStaysAndSaysWhy() {
        change("First", "a")
        change("Second", "b")
        refuse("settings put global a")
        undoing {
            undo(steps)
            assertEquals(listOf("First"), labels)
            assertEquals("Couldn't put back \"First\". The phone doesn't accept that value.", state.value.result)
        }
    }

    @Test
    fun losingThePhoneDuringAnUndoIsReportedAndKeepsTheList() {
        change("First", "a")
        val output = undoing {
            phone.connected = false
            undo(steps)
            assertEquals(listOf("First"), labels)
            assertEquals("The phone disconnected before this was finished.", state.value.result)
        }
        assertTrue(output, output.startsWith("Error: The phone disconnected"))
        assertEquals(1, timesUndone)
    }

    @Test
    fun theLastResultGoesAwayOnceTheListChanges() {
        change("First", "a")
        undoing {
            undo(steps)
            refresh()
            assertEquals("Put back: First", state.value.result)
            change("Second", "b")
            refresh()
            assertEquals(listOf("Second"), labels)
            assertNull(state.value.result)
        }
    }

    @Test
    fun anotherPhoneGetsItsOwnListAndNoPhoneGetsAHint() {
        change("First", "a")
        undoing {
            phone.serial = "SERIAL-B"
            onConnectionChanged()
            assertEquals(emptyList<String>(), labels)
            connection = null
            onConnectionChanged()
            assertEquals(UndoState(problem = "Connect your phone to see what 80bee changed on it."), state.value)
        }
    }
}
