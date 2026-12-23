package com.eightbee.app

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import com.eightbee.app.features.AppAction
import com.eightbee.app.features.AppPicker
import com.eightbee.app.features.PrefsTweakStore
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakError
import com.eightbee.app.features.TweakException
import com.eightbee.app.features.appStep
import com.eightbee.app.features.readAppActions
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Gives this test's own package, which asks for every special permission, each of them and takes it away again. */
class AppPermissionsDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("tweak_undo_test", Context.MODE_PRIVATE)
    private val connection = FakeConnectionManager(shellResponder = ::deviceShell)
    private val engine = TweakEngine(PrefsTweakStore(context, "tweak_undo_test"))
    private val app = "${BuildConfig.APPLICATION_ID}.test"

    @Before
    fun forgetChanges() = prefs.edit(commit = true) { clear() }

    @After
    fun undoAll() = runBlocking {
        assertEquals(emptyList<Any>(), engine.undo(connection, engine.list(connection).map { it.setting }.toSet()).failed)
    }

    private fun read(name: String = app) = runBlocking { readAppActions(connection, name) }

    private fun change(actions: Collection<AppAction>, turnOn: Boolean, name: String = app) =
        runBlocking { engine.apply(connection, appStep(Tool.APP_PERMISSIONS, name, "Test", actions, turnOn)) }

    @Test
    fun everyActionTurnsOnAndOffAndGoesBack() {
        val before = read()
        assertEquals(AppAction.entries.filter { Build.VERSION.SDK_INT >= it.minSdk }, before.keys.toList())
        for ((action, wasOn) in before) {
            for (turnOn in listOf(!wasOn, wasOn, !wasOn)) {
                assertTrue(change(listOf(action), turnOn))
                assertEquals("$action", before + (action to turnOn), read())
            }
            undoAll()
            assertEquals("$action", before, read())
        }
    }

    @Test
    fun everythingAtOnceIsOneStep() {
        val before = read()
        assertTrue(change(before.keys, turnOn = true))
        assertTrue("${read()}", read().values.all { it })
        assertEquals(1, runBlocking { engine.list(connection) }.map { it.time }.distinct().size)
        undoAll()
        assertEquals(before, read())
    }

    @Test
    fun anAppThatDoesNotAskOrIsNotThereGetsNothing() {
        fun failure(name: String, action: AppAction) =
            (runCatching { change(listOf(action), turnOn = true, name) }.exceptionOrNull() as? TweakException)?.error
        // 80bee itself asks for none of them. Android 16 says nothing about it, older versions say why.
        val refusals = setOf(TweakError.REFUSED, TweakError.NOT_REQUESTED)
        assertTrue(failure(BuildConfig.APPLICATION_ID, AppAction.SYSTEM_REPORTS) in refusals)
        assertEquals(TweakError.UNSUPPORTED, failure("com.example.nope", AppAction.SYSTEM_REPORTS))
        assertEquals(TweakError.REFUSED, failure("com.example.nope", AppAction.BATTERY))
    }

    @Test
    fun thePickerListsThisPhonesApps() {
        fun list(system: Boolean) = runBlocking {
            lateinit var picker: AppPicker
            coroutineScope { // returns once the list is read
                picker = AppPicker(this, { connection }, { PackageDatabase.loadUltimateDb(context) })
                picker.includeSystem(system)
            }
            checkNotNull(picker.state.value.apps) { picker.state.value.problem.orEmpty() }.associate { it.packageName to it.name }
        }
        val added = list(system = false)
        assertTrue(app in added && BuildConfig.APPLICATION_ID in added && "com.android.settings" !in added)
        val all = list(system = true)
        assertTrue(all.keys.containsAll(added.keys) && "com.android.settings" in all)
        assertEquals(emptyMap<String, String>(), all.filterValues { it.isBlank() })
    }
}
