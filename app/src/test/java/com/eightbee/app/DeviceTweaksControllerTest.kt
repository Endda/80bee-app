package com.eightbee.app

import android.app.Application
import com.eightbee.app.connection.ConnectionState
import com.eightbee.app.features.BluetoothOem
import com.eightbee.app.features.CommandRunner
import com.eightbee.app.features.DeviceTweaksController
import com.eightbee.app.features.TweakEngine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceTweaksControllerTest {

    @Test
    fun isValidPrivateDnsHost_acceptsHostnamesAndRejectsShellInjection() {
        assertTrue(DeviceTweaksController.isValidPrivateDnsHost("dns.adguard.com"))
        assertTrue(DeviceTweaksController.isValidPrivateDnsHost(" 1dot1dot1dot1.cloudflare-dns.com "))
        assertFalse(DeviceTweaksController.isValidPrivateDnsHost(""))
        assertFalse(DeviceTweaksController.isValidPrivateDnsHost("localhost"))
        assertFalse(DeviceTweaksController.isValidPrivateDnsHost("dns.quad9.net; id"))
        assertFalse(DeviceTweaksController.isValidPrivateDnsHost("dns.quad9.net' && whoami"))
    }

    /** What a [DeviceTweaksController] job did: commands interleaved with "> console" lines, final output, virtual ms. */
    private data class TweakRun(val transcript: List<String>, val output: String, val elapsedMs: Long)

    private fun TestScope.runTweak(
        sdk: Int = 33,
        airplaneMode: String = "0",
        installed: Set<String> = emptySet(),
        termuxFocusedOnAttempt: Int = 1,
        typingOutput: String = "TYPED\n",
        action: DeviceTweaksController.() -> Unit
    ): TweakRun {
        val transcript = mutableListOf<String>()
        var focusChecks = 0
        val conn = FakeConnectionManager(shellResponder = { cmd ->
            transcript += cmd
            when {
                cmd == "getprop ro.build.version.sdk" -> "$sdk\n"
                cmd == "settings get global airplane_mode_on" -> "$airplaneMode\n"
                cmd == "dumpsys bluetooth_manager" -> "BT_DUMP"
                cmd.endsWith("&& echo OK") -> "OK\n"
                cmd.contains("mCurrentFocus") -> if (++focusChecks >= termuxFocusedOnAttempt) typingOutput else ""
                cmd.startsWith("pm path ") ->
                    if (cmd.removePrefix("pm path ") in installed) "package:/data/app/base.apk" else ""
                else -> ""
            }
        })
        val runner = CommandRunner(this, connectionProvider = { conn }, dispatcher = StandardTestDispatcher(testScheduler))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            runner.output.drop(1).collect { transcript += "> $it" }
        }
        val controller = DeviceTweaksController(
            application = Application(),
            scope = this,
            connectionProvider = { conn },
            runner = runner,
            engine = TweakEngine(FakeTweakStore())
        )
        val start = testScheduler.currentTime
        controller.action()
        advanceUntilIdle()
        return TweakRun(transcript, runner.output.value, testScheduler.currentTime - start)
    }

    @Test
    fun deviceTweaks_standardBluetoothRepairRestartsBaseAndOemPackages() = runTest {
        val base = listOf("com.android.bluetooth", "com.android.bluetoothmidiservice", "com.google.android.bluetooth")
        val oemExtras = mapOf(
            BluetoothOem.AOSP to emptyList(),
            BluetoothOem.SAMSUNG to listOf("com.samsung.android.bluetooth"),
            BluetoothOem.XIAOMI to listOf("com.miui.bluetooth", "com.xiaomi.bluetooth", "com.xiaomi.bluetooth.overlay"),
            BluetoothOem.ONEPLUS to listOf("com.oplus.bluetooth", "com.coloros.bluetooth", "com.nearme.bluetooth"),
            BluetoothOem.MOTOROLA to listOf("com.motorola.bluetooth", "com.motorola.bt")
        )
        for ((oem, extras) in oemExtras) {
            val run = runTweak { executeBluetoothRepair(oem, isAdvanced = false) }
            val restarts = (base + extras).flatMap { listOf("> Restarting $it...", "am force-stop $it") }
            assertEquals(
                oem.name,
                listOf(
                    "> Starting Bluetooth Repair...",
                    "> Disabling Bluetooth...", "cmd bluetooth_manager disable || svc bluetooth disable"
                ) +
                    restarts +
                    listOf(
                        "> Enabling Bluetooth...", "cmd bluetooth_manager enable || svc bluetooth enable",
                        "> Checking Bluetooth state...", "dumpsys bluetooth_manager",
                        "> Repair complete!\n\nBT_DUMP"
                    ),
                run.transcript
            )
            assertEquals("Repair complete!\n\nBT_DUMP", run.output)
            assertEquals(5000L, run.elapsedMs)
        }
    }

    @Test
    fun deviceTweaks_advancedBluetoothRepairClearsDataAndCyclesAirplaneModeOnAndroid11Plus() = runTest {
        val clears = listOf(
            "com.android.bluetooth", "com.android.bluetoothmidiservice", "com.google.android.bluetooth",
            "com.android.networkstack", "com.samsung.android.bluetooth"
        ).flatMap { listOf("> Clearing data for $it...", "pm clear $it") }
        val prefix = listOf(
            "> Starting Bluetooth Repair...",
            "> Disabling Bluetooth...", "cmd bluetooth_manager disable || svc bluetooth disable"
        ) +
            clears + "getprop ro.build.version.sdk"
        val suffix = listOf(
            "> Enabling Bluetooth...", "cmd bluetooth_manager enable || svc bluetooth enable",
            "> Checking Bluetooth state...", "dumpsys bluetooth_manager",
            "> Repair complete!\n\nBT_DUMP"
        )

        val airplaneOff = runTweak(sdk = 30, airplaneMode = "0") { executeBluetoothRepair(BluetoothOem.SAMSUNG, isAdvanced = true) }
        assertEquals(
            prefix + listOf(
                "> Cycling radios via Airplane Mode...", "settings get global airplane_mode_on",
                "cmd connectivity airplane-mode enable", "cmd connectivity airplane-mode disable"
            ) + suffix,
            airplaneOff.transcript
        )
        assertEquals(13000L, airplaneOff.elapsedMs)

        val airplaneOn = runTweak(sdk = 34, airplaneMode = "1") { executeBluetoothRepair(BluetoothOem.SAMSUNG, isAdvanced = true) }
        assertEquals(
            prefix + listOf(
                "> Cycling radios via Airplane Mode...", "settings get global airplane_mode_on",
                "cmd connectivity airplane-mode disable", "cmd connectivity airplane-mode enable"
            ) + suffix,
            airplaneOn.transcript
        )

        val oldSdk = runTweak(sdk = 29) { executeBluetoothRepair(BluetoothOem.SAMSUNG, isAdvanced = true) }
        assertEquals(
            prefix + listOf(
                "> Skipping Airplane Mode radio cycle (cmd connectivity requires Android 11+; target SDK is 29)."
            ) + suffix,
            oldSdk.transcript
        )
        assertEquals(5000L, oldSdk.elapsedMs)
        assertEquals("Repair complete!\n\nBT_DUMP", oldSdk.output)
    }

    private fun bluetoothPhone(vararg installed: String) = FakePhone().apply {
        missingApps += BluetoothOem.entries.flatMap { it.quirk?.packages.orEmpty() } - installed.toSet()
    }

    @Test
    fun bluetoothQuirkLiftsTheBatteryLimitsOfInstalledPackagesAndCanBeUndone() {
        val phone = bluetoothPhone("com.android.bluetooth", "com.miui.bluetooth")
        phone.values["app_op/com.miui.bluetooth/RUN_ANY_IN_BACKGROUND"] = "ignore"
        val original = phone.values.toMap()
        val engine = TweakEngine(FakeTweakStore())
        assertEquals(
            "Exempted 2 Bluetooth package(s):\ncom.android.bluetooth\ncom.miui.bluetooth",
            phone.tweak(engine) { applyBluetoothQuirk(BluetoothOem.XIAOMI) }
        )
        assertEquals(mapOf("battery_exempt/com.android.bluetooth" to "on", "battery_exempt/com.miui.bluetooth" to "on"), phone.values)
        phone.undoAll(engine)
        assertEquals(original, phone.values)
    }

    @Test
    fun bluetoothQuirkSaysWhichPackagesItCouldNotChange() {
        val phone = bluetoothPhone("com.android.bluetooth", "com.oplus.bluetooth")
        phone.intercept = { if (it == "dumpsys deviceidle whitelist +com.oplus.bluetooth") Reply() else null }
        assertEquals(
            "Exempted 1 of 2 Bluetooth packages.\n" +
                "com.oplus.bluetooth: No battery limits, Run in the background, on: The phone didn't make this change.",
            phone.tweak(TweakEngine(FakeTweakStore())) { applyBluetoothQuirk(BluetoothOem.ONEPLUS) }
        )
        assertEquals(mapOf("battery_exempt/com.android.bluetooth" to "on"), phone.values)
    }

    @Test
    fun bluetoothQuirkLeavesOtherPhonesAlone() {
        val phone = bluetoothPhone()
        val engine = TweakEngine(FakeTweakStore())
        assertEquals("No matching Bluetooth packages found for ONEPLUS.", phone.tweak(engine) { applyBluetoothQuirk(BluetoothOem.ONEPLUS) })
        phone.commands.clear()
        for (oem in listOf(BluetoothOem.AOSP, BluetoothOem.SAMSUNG, BluetoothOem.MOTOROLA)) {
            assertEquals(oem.name, "Ready.", phone.tweak(engine) { applyBluetoothQuirk(oem) })
        }
        assertEquals(emptyList<String>(), phone.commands)
    }

    @Test
    fun prepareHaSystem_changesNothingWithoutTermux() {
        val phone = FakePhone().apply { missingApps += "com.termux" }
        val output = phone.tweak(TweakEngine(FakeTweakStore())) { prepareHaSystem() }
        assertEquals("Error: Termux (com.termux) is not installed on the target device.", output)
        assertEquals(emptyMap<String, String>(), phone.values)
    }

    /** Runs [action] against [phone] and returns the console text it ends with. */
    private fun FakePhone.tweak(engine: TweakEngine, keep: Boolean = true, action: DeviceTweaksController.() -> Unit): String =
        runJobs { scope, runner ->
            val answers = scope.answerKeepQuestions(engine, keep = keep)
            DeviceTweaksController(Application(), scope, { connection }, runner, engine).action()
            answers.cancel()
        }

    @Test
    fun aDisplayDensityThatIsntKeptGoesBack() {
        val phone = FakePhone(FakePhone.DENSITY to "450")
        assertEquals(TweakEngine.NOT_CHANGED, phone.tweak(TweakEngine(FakeTweakStore()), keep = false) { setDisplayDensity(200) })
        assertEquals(listOf("wm density 200", "wm density 450"), phone.writes)
    }

    @Test
    fun everySettingTheToolsChangeCanBeUndone() {
        val actions = mapOf<String, DeviceTweaksController.() -> Unit>(
            "Private DNS turned off." to { setPrivateDnsOff() },
            "Private DNS set to Automatic." to { setPrivateDnsAuto() },
            "Private DNS set to dns.quad9.net." to { setPrivateDnsHostname(" dns.quad9.net ") },
            "Animation scales set to 0.5x." to { setAnimationScale(0.5f) },
            "Display density set to 440." to { setDisplayDensity(440) },
            "Display density reset to stock." to { resetDisplayDensity() },
            "Adaptive Battery disabled." to { setAdaptiveBattery(false) },
            "Bypass applied successfully! Rebooting the device is highly recommended." to { executeAudioBypass() },
            "System preparation complete. Termux can keep running in the background." to { prepareHaSystem() }
        )
        val original = mapOf(
            "settings/global/private_dns_mode" to "hostname",
            "settings/global/private_dns_specifier" to "dns.example.com",
            "settings/global/window_animation_scale" to "1.5",
            "settings/global/safe_media_volume_enabled" to "1",
            FakePhone.DENSITY to "450"
        )
        for ((message, action) in actions) {
            val phone = FakePhone(*original.toList().toTypedArray())
            val engine = TweakEngine(FakeTweakStore())
            assertEquals(message, phone.tweak(engine, action = action))
            assertTrue(message, phone.values != original)
            phone.undoAll(engine)
            assertEquals(message, original, phone.values)
        }
    }

    @Test
    fun theTileTurnsPrivateDnsOffAndBackToTheLastServer() {
        val mode = "settings/global/private_dns_mode"
        val host = "settings/global/private_dns_specifier"
        fun tap(phone: FakePhone) = phone.tweak(TweakEngine(FakeTweakStore(), canAsk = false)) {
            switchPrivateDns(phone.values[mode], phone.values[host])
        }
        val withServer = FakePhone(mode to "hostname", host to "dns.quad9.net")
        tap(withServer)
        assertEquals(mapOf(mode to "off", host to "dns.quad9.net"), withServer.values)
        tap(withServer)
        assertEquals(mapOf(mode to "hostname", host to "dns.quad9.net"), withServer.values)

        for (unusable in listOf(null, "", "null", "dns.quad9.net; id")) {
            val phone = FakePhone(*listOfNotNull(unusable?.let { host to it }).toTypedArray())
            tap(phone)
            assertEquals("never set counts as on", "off", phone.values[mode])
            tap(phone)
            assertEquals("$unusable", "opportunistic", phone.values[mode])
        }
    }

    @Test
    fun privateDnsHostnameIsWrittenBeforeTheMode() {
        val phone = FakePhone()
        phone.tweak(TweakEngine(FakeTweakStore())) { setPrivateDnsHostname("dns.quad9.net") }
        assertEquals(
            listOf("settings put global private_dns_specifier 'dns.quad9.net'", "settings put global private_dns_mode 'hostname'"),
            phone.writes
        )
    }

    @Test
    fun aRefusedChangeIsReportedInsteadOfSuccess() {
        val phone = FakePhone()
        phone.intercept = { if (" put " in it) Reply("java.lang.SecurityException: Permission denial", 255) else null }
        val output = phone.tweak(TweakEngine(FakeTweakStore())) { setAnimationScale(0f) }
        assertTrue(output, output.startsWith("Error: The phone blocked this change."))
    }

    @Test
    fun leavingThePhoneAnswersAnOpenQuestionWithNo() {
        val phone = FakePhone()
        phone.serial = ""
        val engine = TweakEngine(FakeTweakStore())
        val output = phone.tweak(engine) {
            setAnimationScale(0f)
            assertEquals("Animation speed: 0.0x", engine.question.value?.label)
            onConnectionStateChanged(ConnectionState.Disconnected)
        }
        assertEquals("Nothing was changed.", output)
        assertEquals(emptyList<String>(), phone.writes)
    }

    @Test
    fun audioSafetyIncludesTheSoundDoseWarningOnlyOnAndroid14PlusAndRestoresOwnValues() {
        val warning = "settings/global/audio_safe_csd_next_warning"
        val limit = "settings/global/safe_media_volume_enabled"
        val state = "settings/global/audio_safe_volume_state"
        for ((sdk, bypassed) in listOf(
            34 to mapOf(limit to "0", state to "3", warning to "999999.0"),
            33 to mapOf(limit to "0", state to "3")
        )) {
            val phone = FakePhone(state to "2").apply { this.sdk = sdk }
            val engine = TweakEngine(FakeTweakStore())
            phone.tweak(engine) { executeAudioBypass() }
            assertEquals(bypassed, phone.values)
            assertEquals("Volume safety settings restored! Reboot recommended.", phone.tweak(engine) { restoreAudioDefaults() })
            assertEquals(mapOf(state to "2"), phone.values)
            phone.tweak(engine) { restoreAudioDefaults() }
            assertEquals("nothing saved, so Android's defaults", mapOf(limit to "1", state to "1"), phone.values)
        }
    }

    @Test
    fun prepareHaSystem_pausesConfigUpdatesOnlyOnAndroid12AndLeavesOlderVersionsAlone() {
        fun prepare(sdk: Int) = FakePhone().apply { this.sdk = sdk }.also { it.tweak(TweakEngine(FakeTweakStore())) { prepareHaSystem() } }
        assertEquals("persistent", prepare(31).syncPause)
        assertEquals("none", prepare(32).syncPause)
        assertEquals("2147483647", prepare(36).values["device_config/activity_manager/max_phantom_processes"])
        val android11 = prepare(30)
        assertEquals(mapOf("app_op/com.termux/SYSTEM_ALERT_WINDOW" to "allow", "battery_exempt/com.termux" to "on"), android11.values)
    }

    @Test
    fun resumeConfigUpdates_endsAPauseLeftByOlderVersions() {
        for (sdk in listOf(31, 33, 36)) {
            val phone = FakePhone().apply { this.sdk = sdk }
            phone.answer("device_config set_sync_disabled_for_tests persistent")
            val engine = TweakEngine(FakeTweakStore())
            repeat(2) { assertEquals("Google's settings updates are on.", phone.tweak(engine) { resumeConfigUpdates() }) }
            assertEquals("none", phone.syncPause)
            phone.undoAll(engine)
            assertEquals("persistent", phone.syncPause)
        }
        val android11 = FakePhone().apply { sdk = 30 }
        android11.tweak(TweakEngine(FakeTweakStore())) { resumeConfigUpdates() }
        assertEquals(listOf("getprop ro.build.version.sdk"), android11.commands)
    }

    @Test
    fun prepareHaSystem_liftsTermuxsLimitsEvenIfThePhantomLimitIsRefused() {
        val phone = FakePhone()
        phone.intercept = { if (it.startsWith("device_config put")) android16.reply("device_config put activity_manager bee_probe 'a b'") else null }
        val output = phone.tweak(TweakEngine(FakeTweakStore())) { prepareHaSystem() }
        assertTrue(output, "Phantom process limit: none: This Android version doesn't let 80bee change this setting." in output)
        assertEquals("false", phone.values["settings/global/settings_enable_monitor_phantom_procs"])
        assertEquals("on", phone.values["battery_exempt/com.termux"])
    }

    @Test
    fun aPrivateDnsThatWasNeverSetIsAutomatic() = runBlocking {
        val conn = FakeConnectionManager(shellResponder = { "__K_dns_mode__=null\n" })
        lateinit var controller: DeviceTweaksController
        coroutineScope { // returns once the refresh it starts is done
            controller = DeviceTweaksController(Application(), this, { conn }, eagerRunner(this, conn), TweakEngine(FakeTweakStore()))
            controller.onConnectionStateChanged(ConnectionState.AdbConnected)
        }
        assertEquals("opportunistic", controller.settings.value.privateDnsMode)
    }

    @Test
    fun settingsAreReadAfterAChangeOnlyIfTheyAreShown() {
        for (shown in listOf(true, false)) {
            val phone = FakePhone()
            phone.runJobs { scope, runner ->
                val engine = TweakEngine(FakeTweakStore())
                DeviceTweaksController(Application(), scope, { phone.connection }, runner, engine, showsSettings = shown).setPrivateDnsOff()
            }
            assertEquals("off", phone.values["settings/global/private_dns_mode"])
            assertEquals(shown, phone.commands.any { "__K_dns_mode__" in it })
        }
    }

    @Test
    fun brandAndVersionAreReadWhenThePhoneIsReadyAndForgottenWhenItLeaves() = runBlocking {
        val conn = FakeConnectionManager(shellResponder = { "__K_brand__=samsung\n__K_sdk__=26\n__K_dns_mode__=off\n" })
        lateinit var controller: DeviceTweaksController
        coroutineScope { // returns once the refresh it starts is done
            controller = DeviceTweaksController(Application(), this, { conn }, eagerRunner(this, conn), TweakEngine(FakeTweakStore()))
            controller.onConnectionStateChanged(ConnectionState.Connecting)
            assertEquals(emptyList<String>(), conn.executedShellCommands)
            controller.onConnectionStateChanged(ConnectionState.AdbConnected)
        }
        assertEquals("samsung" to 26, controller.settings.value.run { brand to sdk })

        controller.onConnectionStateChanged(ConnectionState.Disconnected)
        assertEquals("" to 0, controller.settings.value.run { brand to sdk })
        assertEquals("off", controller.settings.value.privateDnsMode)
    }

    @Test
    fun deployHomeAssistant_stagesScriptOutsideSharedStorageAndTypesOnlyIntoTermux() = runTest {
        val run = runTweak(installed = setOf("com.termux"), termuxFocusedOnAttempt = 3) { deployHomeAssistant() }

        assertEquals("Deployment commands sent! Check Termux on your device.", run.output)
        assertFalse(run.transcript.any { "/sdcard" in it })
        val typing = run.transcript.filter { "input " in it }
        assertEquals(3, typing.size)
        assertTrue(typing.all { it.startsWith("if dumpsys window") && "bash%s/data/local/tmp/setup_ha.sh" in it })
    }

    @Test
    fun deployHomeAssistant_givesUpWithManualCommandWhenTermuxNeverGetsFocus() = runTest {
        val run = runTweak(installed = setOf("com.termux"), termuxFocusedOnAttempt = Int.MAX_VALUE) { deployHomeAssistant() }

        assertTrue(run.output.startsWith("Error: Termux didn't come to the front"))
        assertTrue(run.output.endsWith("bash /data/local/tmp/setup_ha.sh"))
    }

    @Test
    fun deployHomeAssistant_showsInputErrorAndDoesNotRetypeWhenTypingFails() = runTest {
        val error = "java.lang.SecurityException: Injecting input events requires the INJECT_EVENTS permission."
        val run = runTweak(installed = setOf("com.termux"), typingOutput = "$error\nREFUSED\n") { deployHomeAssistant() }

        assertEquals(
            "Error: Typing into Termux failed. Open Termux and run: bash /data/local/tmp/setup_ha.sh\n\n$error",
            run.output
        )
        assertEquals(1, run.transcript.count { "input text" in it })
    }
}
