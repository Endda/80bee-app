package com.eightbee.app.features

import com.eightbee.app.Tool

/** The [value] a switch gives a setting, and Android's [default] for when the old value is unknown (null means "not set"). */
class OptimizerValue(val setting: PhoneSetting, val value: String, val default: String? = null) {
    /** The phone may report a value in another form, such as 60 for 60.0. */
    fun isIn(read: String?): Boolean =
        read.equals(value, ignoreCase = true) || (read?.toFloatOrNull() != null && read.toFloatOrNull() == value.toFloatOrNull())
}

/** Doze's alarm window, set by two switches: it goes back only when neither is on. */
private val LONG_ALARM_WINDOW = OptimizerValue(PhoneSetting.deviceConfig("device_idle", "min_time_to_alarm"), "+365d0h0m0s0ms")

private fun deviceIdle(vararg keys: String) = keys.map { OptimizerValue(PhoneSetting.deviceConfig("device_idle", it), "0") }

/**
 * A battery optimizer switch. It counts as on when the phone has all of its [values].
 * [shared] ones are changed as well, but other switches use them too.
 */
enum class OptimizerTweak(
    private val label: String,
    private val onState: String,
    val values: List<OptimizerValue>,
    val shared: List<OptimizerValue> = emptyList()
) {
    MAX_HIBERNATION(
        "Maximum Hibernation",
        "on",
        deviceIdle("light_after_inactive_to", "inactive_to", "sensing_to", "locating_to", "motion_inactive_to"),
        listOf(LONG_ALARM_WINDOW)
    ),
    DOZE_ZERO(
        "Zero Maintenance Standby",
        "on",
        deviceIdle("light_idle_maintenance_min_budget", "light_idle_maintenance_max_budget", "min_deep_maintenance_time"),
        listOf(LONG_ALARM_WINDOW)
    ),
    BACKGROUND_DRAIN_MONITOR(
        "Background drain monitor",
        "on",
        listOf(
            OptimizerValue(PhoneSetting.deviceConfig("background_install_control", "bg_current_drain_monitor_enable"), "true")
        )
    ),
    LOCK_REFRESH_RATE_60(
        "Refresh rate",
        "60 Hz",
        listOf("peak_refresh_rate", "min_refresh_rate").map { OptimizerValue(PhoneSetting.system(it), "60.0") }
    ),
    DISABLE_WINDOW_BLURS(
        "Window blurs",
        "off",
        listOf(OptimizerValue(PhoneSetting.global("disable_window_blurs"), "1", default = "0"))
    ),
    SUPER_DIM(
        "Super Dim",
        "on",
        listOf(
            OptimizerValue(PhoneSetting.secure("accessibility_display_color_matrix"), "0.5,0,0,0,0,0,0.5,0,0,0,0,0,0.5,0,0,0,0,0,1,0")
        )
    ),

    /** On means Samsung's enhanced CPU responsiveness is turned off. */
    SAMSUNG_CPU_BOOSTER_OFF(
        "Samsung CPU responsiveness",
        "off",
        listOf(OptimizerValue(PhoneSetting.global("sem_enhanced_cpu_responsiveness"), "0", default = "1"))
    ),
    SAMSUNG_RAM_PLUS_OFF(
        "Samsung RAM Plus",
        "off",
        listOf(OptimizerValue(PhoneSetting.global("ram_expand_size_list"), "0"))
    ),
    SAMSUNG_MOTION_ENGINE_OFF(
        "Samsung Motion Engine",
        "off",
        listOf(OptimizerValue(PhoneSetting.system("motion_engine"), "0"))
    );

    fun turnOn() = step(onState) { it.value }

    /** Android's defaults, for [TweakEngine.restore]. Leaves alone what the [stillOn] switches share with this one. */
    fun turnOff(stillOn: Set<OptimizerTweak>): TweakStep {
        val inUse = (stillOn - this).flatMap { it.shared }
        return step("reset", except = inUse) { it.default }
    }

    private fun step(state: String, except: List<OptimizerValue> = emptyList(), value: (OptimizerValue) -> String?) =
        TweakStep(Tool.BATTERY_OPTIMIZER, "$label: $state", (values + shared - except.toSet()).map { SettingChange(it.setting, value(it)) })
}
