package com.eightbee.app

import com.eightbee.app.features.AppRole
import com.eightbee.app.features.DefaultRole
import com.eightbee.app.features.RoleState
import com.eightbee.app.features.SettingPageController
import com.eightbee.app.features.SettingPageState
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakError
import com.eightbee.app.features.TweakException
import com.eightbee.app.features.readDefaultApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules are the site's: see 80bee-web/scripts/test-default-apps.js. */
class DefaultAppsTest {
    private val engine = TweakEngine(FakeTweakStore())

    private companion object {
        const val TEST_APP = "com.example.defaults"
        const val CHROME = "com.android.chrome"
        const val MESSAGES = "com.google.android.apps.messaging"
        const val LAUNCHER = "com.google.android.apps.nexuslauncher"
        const val REFUSED = "Error: see logcat for details.\njava.util.concurrent.ExecutionException: java.lang.RuntimeException: Failed"
        val captures = mapOf(29 to Capture("apps/roles-sdk29"), 36 to Capture("apps/roles-sdk36"))
        val CHANGE = Regex("cmd role (add-role-holder|clear-role-holders) --user 0 android\\.app\\.role\\.(\\w+)(?: (\\S+))?")
    }

    /** A phone that keeps its roles, with the apps of a real one. */
    private class RolePhone(sdk: Int = 36) {
        val roles = mutableMapOf<String, String?>("HOME" to LAUNCHER, "BROWSER" to CHROME, "SMS" to MESSAGES, "CALL_SCREENING" to null)
        val phone = FakePhone().apply { intercept = { command -> answerRole(command) ?: captured(command, sdk) } }

        private fun captured(command: String, sdk: Int) =
            if (command.startsWith("cmd package query-")) captures.getValue(sdk).reply(command) else null

        private fun answerRole(command: String): Reply? {
            if (command.startsWith("dumpsys role")) return Reply(
                "    user_id=0\n" + roles.map { (name, app) ->
                    "        name=android.app.role.$name" + app?.let { "\n        holders=$it" }.orEmpty()
                }.joinToString("\n")
            )
            val (verb, role, app) = CHANGE.matchEntire(command)?.destructured ?: return null
            if (app in phone.missingApps) return Reply(REFUSED, 255)
            roles[role] = if (verb == "add-role-holder") app else null
            return Reply()
        }
    }

    private fun RolePhone.use(action: SettingPageController<List<RoleState>>.() -> Unit): Pair<SettingPageState<List<RoleState>>, String> {
        lateinit var controller: SettingPageController<List<RoleState>>
        val output = phone.runJobs { scope, runner ->
            controller = SettingPageController(scope, { phone.connection }, runner, engine, "the default apps", Dispatchers.Unconfined) {
                readDefaultApps(it, emptyMap())
            }
            controller.refresh()
            controller.action()
        }
        return controller.state.value to output
    }

    private fun RolePhone.choose(role: DefaultRole, app: String?) = use {
        val shown = state.value.role(role)
        change(shown.step(app?.let { name -> shown.apps.first { it.packageName == name } }))
    }

    private fun SettingPageState<List<RoleState>>.role(role: DefaultRole) = content.orEmpty().single { it.role == role }

    /** A role's choices, with the current one marked by a star. */
    private fun SettingPageState<List<RoleState>>.choices(role: DefaultRole) = role(role).let { shown ->
        shown.choices.map { (it?.packageName ?: "none") + if (it == shown.current) "*" else "" }.toSet()
    }

    @Test
    fun rolesAreReadFromRealOutput() {
        for ((sdk, capture) in captures) {
            val phone = FakePhone().apply { intercept = capture::reply }
            fun read(role: DefaultRole) = runBlocking { AppRole(role).read(phone.connection) }
            assertEquals(CHROME, read(DefaultRole.BROWSER))
            assertEquals(TEST_APP, read(DefaultRole.DIALER))
            assertNull("$sdk: none, not the next role's app", read(DefaultRole.CALL_SCREENING))
        }
    }

    @Test
    fun aWorkProfilesDefaultsDoNotCount() {
        fun role(app: String) = "        name=android.app.role.BROWSER\n        holders=$app"
        val phone = FakePhone().apply { intercept = { Reply("    user_id=10\n${role("work.app")}\n    user_id=0\n${role("main.app")}") } }
        assertEquals("main.app", runBlocking { AppRole(DefaultRole.BROWSER).read(phone.connection) })
        val error = runCatching { runBlocking { AppRole(DefaultRole.SMS).read(phone.connection) } }.exceptionOrNull()
        assertEquals("a tablet without texts", TweakError.UNSUPPORTED, (error as TweakException).error)
    }

    @Test
    fun everyAppThatCanDoTheJobIsOffered() {
        for (sdk in captures.keys) {
            val (state) = RolePhone(sdk).use {}
            assertEquals("without the stand-in of Settings", setOf(TEST_APP, "$LAUNCHER*"), state.choices(DefaultRole.HOME))
            assertEquals(setOf("$CHROME*", TEST_APP), state.choices(DefaultRole.BROWSER))
            assertEquals(setOf(TEST_APP, "$MESSAGES*"), state.choices(DefaultRole.SMS))
            assertTrue("no such role on this phone", state.content.orEmpty().none { it.role == DefaultRole.DIALER })
            assertEquals("", state.status)
        }
        assertEquals(setOf("none*", TEST_APP, "com.google.android.dialer"), RolePhone().use {}.first.choices(DefaultRole.CALL_SCREENING))
    }

    @Test
    fun aChoiceIsMadeAndUndone() {
        val phone = RolePhone()
        val (state, output) = phone.choose(DefaultRole.BROWSER, TEST_APP)
        assertEquals(TEST_APP, phone.roles["BROWSER"])
        assertEquals(setOf(CHROME, "$TEST_APP*"), state.choices(DefaultRole.BROWSER))
        assertTrue(state.status, state.status.startsWith("Browser: "))
        assertEquals(state.status, output)
        phone.phone.undoAll(engine)
        assertEquals(CHROME, phone.roles["BROWSER"])
    }

    @Test
    fun callerIdCanGoBackToNone() {
        val phone = RolePhone().apply { roles["CALL_SCREENING"] = TEST_APP }
        assertEquals("Caller ID and spam: none.", phone.choose(DefaultRole.CALL_SCREENING, null).second)
        assertNull(phone.roles["CALL_SCREENING"])
        phone.phone.undoAll(engine)
        assertEquals(TEST_APP, phone.roles["CALL_SCREENING"])
    }

    @Test
    fun anAppThePhoneRefusesChangesNothing() {
        val phone = RolePhone().apply { phone.missingApps += TEST_APP }
        val (state, output) = phone.choose(DefaultRole.BROWSER, TEST_APP)
        assertTrue(output, output.contains("doesn't accept this app"))
        assertTrue(state.status, state.status.contains("doesn't accept this app"))
        assertEquals(setOf("$CHROME*", TEST_APP), state.choices(DefaultRole.BROWSER))
        assertEquals(emptyList<Any>(), runBlocking { engine.list(phone.phone.connection) })
    }

    @Test
    fun undoForgetsAnOldAppThatWasRemoved() {
        val phone = RolePhone()
        phone.choose(DefaultRole.BROWSER, TEST_APP)
        phone.phone.missingApps += CHROME
        phone.phone.undoAll(engine)
        assertEquals(TEST_APP, phone.roles["BROWSER"])
        assertEquals(emptyList<Any>(), runBlocking { engine.list(phone.phone.connection) })
    }

    @Test
    fun aPhoneWithoutRolesSaysSo() {
        val phone = RolePhone().apply { phone.intercept = { if (it.startsWith("dumpsys role")) Reply(exitCode = 1) else null } }
        val (state) = phone.use {}
        assertNull(state.content)
        assertTrue(state.status, state.status.contains("Android 10 or newer"))
    }

    @Test
    fun aChoiceMadeForAnotherPhoneIsDropped() {
        val phone = RolePhone()
        phone.use {
            val shown = state.value.role(DefaultRole.BROWSER)
            onConnectionChanged()
            change(shown.step(shown.apps.first { it.packageName == TEST_APP }))
        }
        assertEquals(CHROME, phone.roles["BROWSER"])
        assertTrue(phone.phone.commands.none { it.startsWith("cmd role") })
    }
}
