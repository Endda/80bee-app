package com.eightbee.app

import com.eightbee.app.features.BatteryOptimizerController
import com.eightbee.app.features.OptimizerTweak
import com.eightbee.app.features.TweakEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryOptimizerControllerTest {
    private val engine = TweakEngine(FakeTweakStore())

    /** Runs [action] and returns the console text it ends with. Switches change right away; a refresh is done when this returns. */
    private fun FakePhone.optimize(action: BatteryOptimizerController.() -> Unit): String =
        runJobs { scope, runner -> BatteryOptimizerController(scope, { connection }, runner, engine).action() }

    /** The switches that are on, read from the phone. */
    private fun FakePhone.readState(): Set<OptimizerTweak> {
        lateinit var controller: BatteryOptimizerController
        optimize {
            controller = this
            refreshState()
        }
        return controller.state.value
    }

    private val hibernation = listOf("light_after_inactive_to", "inactive_to", "sensing_to", "locating_to", "motion_inactive_to")
        .associate { "device_config/device_idle/$it" to "0" }
    private val zeroMaintenance =
        listOf("light_idle_maintenance_min_budget", "light_idle_maintenance_max_budget", "min_deep_maintenance_time")
            .associate { "device_config/device_idle/$it" to "0" }
    private val longAlarmWindow = mapOf("device_config/device_idle/min_time_to_alarm" to "+365d0h0m0s0ms")

    /** What each switch sets, by setting id. */
    private val settings = mapOf(
        OptimizerTweak.MAX_HIBERNATION to hibernation + longAlarmWindow,
        OptimizerTweak.DOZE_ZERO to zeroMaintenance + longAlarmWindow,
        OptimizerTweak.BACKGROUND_DRAIN_MONITOR to
            mapOf("device_config/background_install_control/bg_current_drain_monitor_enable" to "true"),
        OptimizerTweak.LOCK_REFRESH_RATE_60 to
            mapOf("settings/system/peak_refresh_rate" to "60.0", "settings/system/min_refresh_rate" to "60.0"),
        OptimizerTweak.DISABLE_WINDOW_BLURS to mapOf("settings/global/disable_window_blurs" to "1"),
        OptimizerTweak.SUPER_DIM to
            mapOf("settings/secure/accessibility_display_color_matrix" to "0.5,0,0,0,0,0,0.5,0,0,0,0,0,0.5,0,0,0,0,0,1,0"),
        OptimizerTweak.SAMSUNG_CPU_BOOSTER_OFF to mapOf("settings/global/sem_enhanced_cpu_responsiveness" to "0"),
        OptimizerTweak.SAMSUNG_RAM_PLUS_OFF to mapOf("settings/global/ram_expand_size_list" to "0"),
        OptimizerTweak.SAMSUNG_MOTION_ENGINE_OFF to mapOf("settings/system/motion_engine" to "0")
    )

    @Test
    fun eachSwitchPutsBackThePhonesOwnValues() {
        assertEquals(OptimizerTweak.entries.toSet(), settings.keys)
        for ((tweak, changed) in settings) {
            val own = mapOf(changed.keys.first() to "7")
            val phone = FakePhone(*own.toList().toTypedArray())
            val output = phone.optimize {
                setTweak(tweak, true)
                assertEquals("$tweak on", changed, phone.values)
                assertEquals(setOf(tweak), state.value)
                assertEquals(tweak.turnOn().label, runBlocking { engine.list(phone.connection) }.map { it.label }.distinct().single())
                setTweak(tweak, false)
                assertEquals("$tweak off", emptySet<OptimizerTweak>(), state.value)
            }
            assertEquals("$tweak off", own, phone.values)
            assertTrue(output, output.endsWith(": reset."))
        }
    }

    @Test
    fun withNothingSavedASwitchSetsAndroidsDefaults() {
        // As left by versions that didn't save old values.
        for ((tweak, changed) in settings) {
            val phone = FakePhone(*changed.toList().toTypedArray())
            phone.optimize { setTweak(tweak, false) }
            val default = when (tweak) {
                OptimizerTweak.DISABLE_WINDOW_BLURS -> changed.mapValues { "0" }
                OptimizerTweak.SAMSUNG_CPU_BOOSTER_OFF -> changed.mapValues { "1" }
                else -> emptyMap()
            }
            assertEquals("$tweak", default, phone.values)
            phone.undoAll(engine)
            assertEquals("$tweak", changed, phone.values)
        }
    }

    @Test
    fun theSharedAlarmWindowStaysUntilBothDozeSwitchesAreOff() {
        val dozeSwitches = listOf(OptimizerTweak.MAX_HIBERNATION, OptimizerTweak.DOZE_ZERO)
        for ((first, second) in listOf(dozeSwitches, dozeSwitches.reversed())) {
            for ((off, stillOn) in listOf(first to second, second to first)) {
                val own = mapOf(longAlarmWindow.keys.single() to "+1h0m0s0ms")
                val phone = FakePhone(*own.toList().toTypedArray())
                phone.optimize {
                    setTweak(first, true)
                    setTweak(second, true)
                    setTweak(off, false)
                    assertEquals("$first, $second, $off off", settings[stillOn], phone.values)
                    assertEquals(setOf(stillOn), state.value)
                    setTweak(stillOn, false)
                }
                assertEquals("$first, $second, $off off", own, phone.values)
            }
        }
    }

    @Test
    fun aRefusedChangeSaysWhyAndLeavesTheSwitchOff() {
        val phone = FakePhone()
        phone.intercept = { if (it.startsWith("device_config put")) android16.reply("device_config put activity_manager bee_probe 'a b'") else null }
        val output = phone.optimize {
            setTweak(OptimizerTweak.MAX_HIBERNATION, true)
            assertEquals(emptySet<OptimizerTweak>(), state.value)
        }
        assertEquals("Error: This Android version doesn't let 80bee change this setting.", output)
        assertEquals(emptyMap<String, String>(), phone.values)
    }

    @Test
    fun aSwitchThatIsOnlyPartlyPutBackShowsWhatThePhoneHas() {
        val phone = FakePhone()
        lateinit var controller: BatteryOptimizerController
        val output = phone.optimize {
            controller = this
            setTweak(OptimizerTweak.LOCK_REFRESH_RATE_60, true)
            phone.intercept = { if (it == "settings delete system peak_refresh_rate") Reply("Error: no", 1) else null }
            setTweak(OptimizerTweak.LOCK_REFRESH_RATE_60, false)
        }
        assertTrue(output, output.startsWith("Error: "))
        assertEquals(mapOf("settings/system/peak_refresh_rate" to "60.0"), phone.values)
        assertEquals(emptySet<OptimizerTweak>(), controller.state.value)
    }

    @Test
    fun refreshReadsEverySwitchWithOneCommand() {
        val phone = FakePhone(*settings.values.flatMap { it.toList() }.toTypedArray())
        phone.values += mapOf(
            "device_config/background_install_control/bg_current_drain_monitor_enable" to "TRUE",
            "settings/system/peak_refresh_rate" to "60"
        )
        assertEquals(OptimizerTweak.entries.toSet(), phone.readState())
        assertEquals(1, phone.commands.size)

        phone.values += "settings/system/min_refresh_rate" to "120.0"
        phone.values += "settings/system/motion_engine" to ""
        phone.values -= "device_config/device_idle/sensing_to"
        assertEquals(
            OptimizerTweak.entries.toSet() -
                setOf(OptimizerTweak.LOCK_REFRESH_RATE_60, OptimizerTweak.SAMSUNG_MOTION_ENGINE_OFF, OptimizerTweak.MAX_HIBERNATION),
            phone.readState()
        )
    }
}
