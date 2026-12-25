package com.eightbee.app

import com.eightbee.app.features.AppAction
import com.eightbee.app.features.AppOp
import com.eightbee.app.features.AppOpKind
import com.eightbee.app.features.AppPermission
import com.eightbee.app.features.AppPermissions
import com.eightbee.app.features.AppPermissionsController
import com.eightbee.app.features.AppPermissionsState
import com.eightbee.app.features.BatteryExemption
import com.eightbee.app.features.KNOWN_APPS
import com.eightbee.app.features.PhoneApp
import com.eightbee.app.features.PhoneSetting
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakError
import com.eightbee.app.features.TweakException
import com.eightbee.app.features.appStep
import com.eightbee.app.features.guessedAppName
import com.eightbee.app.features.readAppActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules are the site's: see 80bee-web/scripts/test-app-permissions.js. */
class AppPermissionsTest {
    private val engine = TweakEngine(FakeTweakStore())
    private val tasker = PhoneApp("net.dinglisch.android.taskerm", "Tasker", TextRes(R.string.known_app_tasker))
    private val names = listOf("WRITE_SECURE_SETTINGS", "READ_LOGS", "DUMP", "BATTERY_STATS", "PACKAGE_USAGE_STATS", "SYSTEM_ALERT_WINDOW")

    private fun permissions(vararg names: String) = names.map { "android.permission.$it" }.toSet()

    /** A phone that answers with captured output only. */
    private fun captured(capture: Capture) = FakePhone().apply { intercept = capture::reply }

    private fun FakePhone.read(setting: PhoneSetting) = runBlocking { setting.read(connection) }
    private fun FakePhone.actions(app: String) = runBlocking { readAppActions(connection, app) }
    private fun error(block: () -> Unit) = (runCatching(block).exceptionOrNull() as? TweakException)?.error

    /** Runs [action], waits for everything it starts, and returns the console text it ends with. */
    private fun FakePhone.use(action: AppPermissionsController.() -> Unit): Pair<AppPermissionsController, String> {
        lateinit var controller: AppPermissionsController
        val output = runJobs { scope, runner ->
            controller = AppPermissionsController(scope, { connection }, runner, engine, { emptyMap() }, Dispatchers.Unconfined)
            controller.action()
        }
        return controller to output
    }

    @Test
    fun permissionsAreReadFromRealOutput() {
        for (capture in listOf(android16Apps, android8Apps)) {
            fun parse(app: String) = AppPermissions.parse(capture.reply(AppPermissions.command(app)).output)
            val power = checkNotNull(parse("com.example.power"))
            assertEquals(permissions(*names.toTypedArray()), power.requested)
            assertEquals(permissions("DUMP"), power.granted)
            assertEquals(emptySet<String>(), checkNotNull(parse("com.example.plain")).requested)
            // Its permissions belong to the owner it shares with other apps
            assertTrue("android.permission.DUMP" in checkNotNull(parse("com.android.phone")).granted)
            assertNull(parse("com.nope"))
        }
        val updated = checkNotNull(AppPermissions.parse(android16Apps.reply(AppPermissions.command("com.google.android.gms")).output))
        assertEquals(permissions("PACKAGE_USAGE_STATS", "WRITE_SECURE_SETTINGS", "READ_LOGS", "DUMP"), updated.granted)
    }

    @Test
    fun anotherUsersPermissionsAndTheVersionBeforeAnUpdateDoNotCount() {
        val output = """
            |  Package [a.b] (1):
            |    requested permissions:
            |      android.permission.DUMP
            |    User 0: installed=true
            |      runtime permissions:
            |    User 10: installed=true
            |      runtime permissions:
            |        android.permission.DUMP: granted=true
            |Hidden system packages:
            |  Package [a.b] (2):
            |    requested permissions:
            |      android.permission.READ_LOGS
            |    install permissions:
            |      android.permission.READ_LOGS: granted=true
        """.trimMargin()
        val found = checkNotNull(AppPermissions.parse(output))
        assertEquals(permissions("DUMP") to emptySet<String>(), found.requested to found.granted)
    }

    @Test
    fun appSettingsAreReadFromRealOutput() {
        val phone = captured(android16Apps)
        assertEquals("allow", phone.read(AppOp("com.example.power", AppOpKind.RUN_ANY_IN_BACKGROUND)))
        assertEquals("default", phone.read(AppOp("com.example.power", AppOpKind.SYSTEM_ALERT_WINDOW)))
        assertEquals("on", phone.read(BatteryExemption("com.android.shell")))
        assertEquals("only exempt while the phone isn't asleep", "off", phone.read(BatteryExemption("com.android.vending")))
        assertEquals("granted", phone.read(AppPermission("com.example.power", "android.permission.DUMP")))
        assertEquals(TweakError.UNSUPPORTED, error { phone.read(AppPermission("com.nope", "android.permission.DUMP")) })
        assertEquals(TweakError.REFUSED, error { phone.read(AppOp("com.nope", AppOpKind.GET_USAGE_STATS)) })
        val old = captured(android8Apps)
        assertEquals(TweakError.UNSUPPORTED, error { old.read(AppOp("com.example.power", AppOpKind.RUN_ANY_IN_BACKGROUND)) })

        phone.intercept = { Reply("Uid mode: GET_USAGE_STATS: ignore\nGET_USAGE_STATS: allow; time=+1d ago") }
        assertEquals("the owner's mode wins", "ignore", phone.read(AppOp("a.b", AppOpKind.GET_USAGE_STATS)))
    }

    @Test
    fun onlyWhatThePhoneAndTheAppSupportIsOffered() {
        val phone = FakePhone().apply { requested["a.b"] = listOf("DUMP") }
        fun offered(sdk: Int) = phone.apply { this.sdk = sdk }.actions("a.b").keys.toList()
        assertEquals(listOf(AppAction.BATTERY, AppAction.SYSTEM_REPORTS), offered(26))
        assertEquals(listOf(AppAction.BATTERY, AppAction.BACKGROUND, AppAction.SYSTEM_REPORTS), offered(28))
        assertEquals(listOf(AppAction.BATTERY, AppAction.BACKGROUND, AppAction.KEEP_PERMISSIONS, AppAction.SYSTEM_REPORTS), offered(30))
    }

    @Test
    fun aPermissionGivenWithAnAdbCommandCountsUntilTheSwitchIsUsed() {
        val phone = FakePhone("app_permission/a.b/android.permission.PACKAGE_USAGE_STATS" to "granted")
        phone.requested["a.b"] = listOf("PACKAGE_USAGE_STATS")
        assertEquals(true, phone.actions("a.b")[AppAction.APP_USAGE])
        phone.values["app_op/a.b/GET_USAGE_STATS"] = "ignore"
        assertEquals(false, phone.actions("a.b")[AppAction.APP_USAGE])
    }

    @Test
    fun everyActionTurnsOnAndOffAndGoesBackExactly() {
        for (action in AppAction.entries) for (turnOn in listOf(true, false)) {
            val phone = FakePhone().apply { requested["a.b"] = names }
            val step = appStep(Tool.APP_PERMISSIONS, "a.b", "Test", listOf(action), turnOn)
            if (!turnOn) runBlocking { engine.apply(phone.connection, step.copy(changes = listOf(action.change("a.b", true)))) }
            assertTrue(runBlocking { engine.apply(phone.connection, step) })
            assertEquals("$action", turnOn, phone.actions("a.b")[action])
            phone.undoAll(engine)
            assertEquals("$action", emptyMap<String, String>(), phone.values)
        }
    }

    @Test
    fun aChangeShowsWhatThePhoneHasNow() {
        val phone = FakePhone().apply { requested[tasker.packageName] = names }
        val (controller, output) = phone.use {
            open(tasker)
            assertEquals(setOf(AppAction.PROTECTED_SETTINGS, AppAction.SYSTEM_REPORTS), state.value.needed)
            change(state.value.needed, true)
        }
        assertEquals("Tasker: Change protected settings, Read system reports, on.", output)
        assertEquals(output, controller.state.value.status)
        val on = controller.state.value.actions.orEmpty().filterValues { it }.keys
        assertEquals(setOf(AppAction.BACKGROUND, AppAction.PROTECTED_SETTINGS, AppAction.SYSTEM_REPORTS), on)
        assertEquals(1, runBlocking { engine.list(phone.connection) }.map { it.time }.distinct().size)
        phone.undoAll(engine)
        assertEquals(emptyMap<String, String>(), phone.values)
    }

    @Test
    fun aRefusedChangeSaysWhyAndShowsTheRealState() {
        val phone = FakePhone().apply { requested[tasker.packageName] = names }
        val refused = android8Apps.reply("pm grant --user 0 com.example.plain android.permission.DUMP")
        phone.intercept = { if (it.startsWith("pm grant") && it.endsWith("DUMP")) refused else null }
        val (controller, output) = phone.use {
            open(tasker)
            change(listOf(AppAction.PROTECTED_SETTINGS, AppAction.SYSTEM_REPORTS), true)
        }
        assertEquals("Error: This app doesn't ask for that permission.", output)
        assertEquals("This app doesn't ask for that permission.", controller.state.value.status)
        assertEquals("all or nothing", false, controller.state.value.actions?.get(AppAction.PROTECTED_SETTINGS))
        assertEquals(emptyMap<String, String>(), phone.values)
    }

    @Test
    fun android16SaysNothingWhenItIgnoresAPermission() {
        val phone = FakePhone() // the app asks for nothing
        val step = appStep(Tool.APP_PERMISSIONS, "a.b", "Test", listOf(AppAction.SYSTEM_REPORTS))
        assertEquals(TweakError.REFUSED, error { runBlocking { engine.apply(phone.connection, step) } })
    }

    @Test
    fun nothingChangesOnceTheAppIsClosed() {
        val phone = FakePhone()
        val (controller, _) = phone.use {
            open(tasker)
            close()
            change(listOf(AppAction.BATTERY), true)
        }
        assertEquals(AppPermissionsState(), controller.state.value)
        assertEquals(emptyMap<String, String>(), phone.values)
    }

    @Test
    fun aRemovedAppIsReportedAndItsChangesAreForgotten() {
        val phone = FakePhone()
        phone.use {
            open(tasker)
            change(listOf(AppAction.BATTERY, AppAction.BACKGROUND), true)
        }
        phone.missingApps += tasker.packageName
        val (controller, _) = phone.use { open(tasker) }
        assertNull(controller.state.value.actions)
        assertEquals("This app isn't on the phone any more, or its permissions couldn't be read.", controller.state.value.status)
        phone.values.clear() // Android drops them with the app
        phone.undoAll(engine)
        assertEquals(0, runBlocking { engine.list(phone.connection) }.size)
    }

    @Test
    fun knownAppsComeFirstAndTheRestAreSortedByName() {
        val phone = FakePhone()
        phone.intercept = {
            when (it) {
                "pm list packages --user 0 -3" -> Reply("package:com.zebra\npackage:com.apple.reader\npackage:${tasker.packageName}")
                "pm list packages --user 0" -> Reply("package:android\npackage:com.zebra")
                else -> null
            }
        }
        val (controller, _) = phone.use { refresh() }
        val shown = controller.picker.state.value
        assertEquals(listOf("Tasker", "Apple Reader", "Zebra"), shown.apps?.map { it.name })
        assertEquals(tasker, shown.apps?.first())
        assertTrue(tasker.matches("TASK") && tasker.matches(" dinglisch ") && !tasker.matches("zebra"))

        val (withSystem, _) = phone.use { picker.includeSystem(true) }
        assertEquals(listOf("Android", "Zebra"), withSystem.picker.state.value.apps?.map { it.name })

        // In Local mode Android knows most names; one without a label comes back as its package name.
        phone.connection.appLabels = mapOf("android" to "android", "com.zebra" to " Aardvark\n")
        val (local, _) = phone.use { picker.includeSystem(true) }
        assertEquals(listOf("Aardvark", "Android"), local.picker.state.value.apps?.map { it.name })

        phone.intercept = { Reply("Error: java.lang.SecurityException: no", 255) }
        val (failed, _) = phone.use { refresh() }
        assertNull(failed.picker.state.value.apps)
        assertTrue("${failed.picker.state.value.problem}", "couldn't be read" in failed.picker.state.value.problem.orEmpty())
    }

    @Test
    fun appsGetReadableNames() {
        fun info(label: String, description: String = "") = BloatInfo("x", label, description, "", emptyList())
        assertEquals("a known name wins", "Gmail", guessedAppName("com.google.android.gm", info("Gm")))
        assertEquals("Google Home", guessedAppName("com.x", info("App", "[Play]: Google Home (https://play.google.com/store/apps/details?id=x)")))
        assertEquals("Calculator", guessedAppName("com.x", info("Calculator")))
        assertEquals("Camerafun", guessedAppName("com.camerafun.android", info("Android")))
        assertEquals("Courier", guessedAppName("com.ab.courier", null))
        assertEquals("My Great App", guessedAppName("org.example_x.MyGreatApp", null).removePrefix("Example X "))
        assertEquals("Android", guessedAppName("android", null))
    }

    @Test
    fun knownAppsHaveSafeNamesAndNeedOnlySpecialPermissions() {
        for ((packageName, app) in KNOWN_APPS) {
            assertTrue(packageName, PackageDatabase.isValidPackageName(packageName))
            assertTrue(packageName, app.needs.isNotEmpty() && app.needs.all { it.isSpecial })
        }
        assertTrue(AppAction.entries.all { it.isSpecial == (it.questionRes != null) })
    }
}
