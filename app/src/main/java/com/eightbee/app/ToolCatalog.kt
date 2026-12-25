package com.eightbee.app

import android.os.Build
import androidx.annotation.StringRes

/** Sections of the Home tab, in order. Names match the site's (80bee-web/src/js/tools.js). */
enum class ToolGroup(@param:StringRes val nameRes: Int, @param:StringRes val warningRes: Int? = null) {
    CHECK(R.string.group_check),
    APPS(R.string.group_apps),
    LOOK(R.string.group_look),
    NETWORK(R.string.group_network),
    BOOT(R.string.group_boot, R.string.group_boot_warning)
}

enum class ToolState {
    /** Hidden in release builds. */
    UNTESTED,

    /** Passed on an emulator. */
    BETA,

    /** Passed on a real phone. */
    STABLE
}

/** What a tool can't do without. */
data class ToolNeeds(
    /** Fastboot over a USB cable. These tools also work while the phone is in Fastboot mode. */
    val usbFastboot: Boolean = false,
    val brand: String? = null,
    val minSdk: Int = 0,
    /** [minSdk] as people know it, e.g. "9". */
    val minAndroid: String = ""
)

/**
 * The app's one list of tools; Home and its search are built from it.
 * Names, groups, search words and states match the site's list where both have the tool.
 * [screen] is null for tools that don't open a [Screen].
 */
enum class Tool(
    val group: ToolGroup,
    @param:StringRes val nameRes: Int,
    @param:StringRes val descriptionRes: Int,
    @param:StringRes val wordsRes: Int,
    val state: ToolState,
    val screen: Screen? = null,
    val needs: ToolNeeds = ToolNeeds()
) {
    BATTERY_DIAGNOSTIC(
        ToolGroup.CHECK, R.string.tool_battery_diagnostic_name, R.string.tool_battery_diagnostic_desc,
        R.string.tool_battery_diagnostic_words, ToolState.BETA, Screen.BatteryDiagnostic
    ),
    BLUETOOTH_REPAIR(
        ToolGroup.CHECK, R.string.tool_bluetooth_repair_name, R.string.tool_bluetooth_repair_desc,
        R.string.tool_bluetooth_repair_words, ToolState.BETA, Screen.BluetoothRepair
    ),
    USED_PHONE_CHECK(
        ToolGroup.CHECK, R.string.tool_used_phone_check_name, R.string.tool_used_phone_check_desc,
        R.string.tool_used_phone_check_words, ToolState.BETA, Screen.UsedPhoneCheck
    ),
    PLAY_REPAIR(
        ToolGroup.CHECK, R.string.tool_play_repair_name, R.string.tool_play_repair_desc,
        R.string.tool_play_repair_words, ToolState.BETA, Screen.PlayRepair
    ),
    CLEAR_CACHES(
        ToolGroup.CHECK, R.string.tool_clear_caches_name, R.string.tool_clear_caches_desc,
        R.string.tool_clear_caches_words, ToolState.STABLE, Screen.ClearCaches
    ),
    WHY_APPS_CLOSE(
        ToolGroup.CHECK, R.string.tool_why_apps_close_name, R.string.tool_why_apps_close_desc,
        R.string.tool_why_apps_close_words, ToolState.BETA, Screen.WhyAppsClose,
        ToolNeeds(minSdk = Build.VERSION_CODES.R, minAndroid = "11")
    ),
    DEVELOPER_CHECK(
        ToolGroup.CHECK, R.string.tool_developer_check_name, R.string.tool_developer_check_desc,
        R.string.tool_developer_check_words, ToolState.STABLE, Screen.DeveloperCheck
    ),
    DEBLOATER(
        ToolGroup.APPS, R.string.tool_debloater_name, R.string.tool_debloater_desc,
        R.string.tool_debloater_words, ToolState.STABLE, Screen.Debloater
    ),
    APP_PERMISSIONS(
        ToolGroup.APPS, R.string.tool_app_permissions_name, R.string.tool_app_permissions_desc,
        R.string.tool_app_permissions_words, ToolState.STABLE, Screen.AppPermissions
    ),
    DEFAULT_APPS(
        ToolGroup.APPS, R.string.tool_default_apps_name, R.string.tool_default_apps_desc,
        R.string.tool_default_apps_words, ToolState.BETA, Screen.DefaultApps,
        ToolNeeds(minSdk = Build.VERSION_CODES.Q, minAndroid = "10")
    ),
    SAVE_APP(
        ToolGroup.APPS, R.string.tool_save_app_name, R.string.tool_save_app_desc,
        R.string.tool_save_app_words, ToolState.STABLE, Screen.SaveApp
    ),
    SIDELOAD(
        ToolGroup.APPS, R.string.tool_sideload_name, R.string.tool_sideload_desc,
        R.string.tool_sideload_words, ToolState.STABLE
    ),
    BATTERY_OPTIMIZER(
        ToolGroup.APPS, R.string.tool_battery_optimizer_name, R.string.tool_battery_optimizer_desc,
        R.string.tool_battery_optimizer_words, ToolState.STABLE, Screen.BatteryOptimizer
    ),
    HOME_ASSISTANT(
        ToolGroup.APPS, R.string.tool_home_assistant_name, R.string.tool_home_assistant_desc,
        R.string.tool_home_assistant_words, ToolState.BETA, Screen.HaInstaller
    ),
    UI_ADJUSTMENTS(
        ToolGroup.LOOK, R.string.tool_ui_adjustments_name, R.string.tool_ui_adjustments_desc,
        R.string.tool_ui_adjustments_words, ToolState.STABLE, Screen.UiAdjustments
    ),
    VISION_COMFORT(
        ToolGroup.LOOK, R.string.tool_vision_comfort_name, R.string.tool_vision_comfort_desc,
        R.string.tool_vision_comfort_words, ToolState.STABLE, Screen.VisionComfort
    ),
    STATUS_BAR_ICONS(
        ToolGroup.LOOK, R.string.tool_status_bar_icons_name, R.string.tool_status_bar_icons_desc,
        R.string.tool_status_bar_icons_words, ToolState.STABLE, Screen.StatusBarIcons
    ),
    CUSTOM_COLORS(
        ToolGroup.LOOK, R.string.tool_custom_colors_name, R.string.tool_custom_colors_desc,
        R.string.tool_custom_colors_words, ToolState.STABLE, Screen.CustomColors,
        ToolNeeds(minSdk = Build.VERSION_CODES.S, minAndroid = "12")
    ),
    FORCE_ROTATION(
        ToolGroup.LOOK, R.string.tool_force_rotation_name, R.string.tool_force_rotation_desc,
        R.string.tool_force_rotation_words, ToolState.STABLE, Screen.ForceRotation
    ),
    AUDIO_MODS(
        ToolGroup.LOOK, R.string.tool_audio_mods_name, R.string.tool_audio_mods_desc,
        R.string.tool_audio_mods_words, ToolState.STABLE, Screen.AudioMods
    ),
    PRIVACY_CHECK(
        ToolGroup.NETWORK, R.string.tool_privacy_check_name, R.string.tool_privacy_check_desc,
        R.string.tool_privacy_check_words, ToolState.BETA, Screen.PrivacyCheck
    ),
    PRIVATE_DNS(
        ToolGroup.NETWORK, R.string.tool_private_dns_name, R.string.tool_private_dns_desc,
        R.string.tool_private_dns_words, ToolState.STABLE, Screen.DnsToggle,
        ToolNeeds(minSdk = Build.VERSION_CODES.P, minAndroid = "9")
    ),
    INTERNET_BLOCK(
        ToolGroup.NETWORK, R.string.tool_internet_block_name, R.string.tool_internet_block_desc,
        R.string.tool_internet_block_words, ToolState.STABLE, Screen.InternetBlock,
        ToolNeeds(minSdk = Build.VERSION_CODES.TIRAMISU, minAndroid = "13")
    ),
    BOOT_MANAGER(
        ToolGroup.BOOT, R.string.tool_boot_manager_name, R.string.tool_boot_manager_desc,
        R.string.tool_boot_manager_words, ToolState.STABLE, Screen.BootManager
    ),
    BOOTLOADER(
        ToolGroup.BOOT, R.string.tool_bootloader_name, R.string.tool_bootloader_desc,
        R.string.tool_bootloader_words, ToolState.STABLE, Screen.BootloaderUtilities,
        ToolNeeds(usbFastboot = true)
    ),
    MAGISK_PATCHER(
        ToolGroup.BOOT, R.string.tool_magisk_patcher_name, R.string.tool_magisk_patcher_desc,
        R.string.tool_magisk_patcher_words, ToolState.BETA,
        needs = ToolNeeds(usbFastboot = true, brand = "Google")
    )
}

/** The phone the tools act on. [brand] is blank and [sdk] is 0 until they've been read. */
data class ConnectedPhone(
    val inFastboot: Boolean = false,
    val supportsFastboot: Boolean = false,
    val brand: String = "",
    val sdk: Int = 0
)

/** A string resource and its arguments, which can be other [TextRes]es. Shown with `text()`. */
data class TextRes(@param:StringRes val messageRes: Int, val args: List<Any> = emptyList())

object ToolCatalog {
    // Left out of searches, so "make my phone faster" finds the same as "faster"
    private val FILLER = ("a an the my i it is on in of to for and or with how do does can cant make get " +
        "stop fix change turn phone android device").split(' ').toSet()
    private val IGNORED_MARKS = Regex("['\u2019-]")
    private val WORD_BREAK = Regex("[^\\p{L}\\p{N}]+")

    fun isVisible(state: ToolState, showUntested: Boolean): Boolean = showUntested || state != ToolState.UNTESTED

    /** The tools to list for [query] (all of them when it's blank), by group; groups without any are left out. */
    fun find(query: String, showUntested: Boolean, text: (Int) -> String): Map<ToolGroup, List<Tool>> =
        Tool.entries
            .filter { isVisible(it.state, showUntested) && matches(it, query, text) }
            .groupBy { it.group }
            .toSortedMap()

    /** Whether every word of [query] starts a word in the tool's name, description, group or search words. */
    private fun matches(tool: Tool, query: String, text: (Int) -> String): Boolean {
        val all = splitWords(query)
        val wanted = all.filter { it !in FILLER }.ifEmpty { all }
        val known = listOf(tool.nameRes, tool.descriptionRes, tool.wordsRes, tool.group.nameRes)
            .flatMap { splitWords(text(it)) }
        return wanted.all { word -> known.any { it.startsWith(word) } }
    }

    private fun splitWords(text: String): List<String> =
        text.lowercase().replace(IGNORED_MARKS, "").split(WORD_BREAK).filter { it.isNotEmpty() }

    /** Why a tool with these [needs] can't run on [phone], or null if it can. */
    fun unavailableReason(needs: ToolNeeds, phone: ConnectedPhone): TextRes? = when {
        needs.usbFastboot && !phone.supportsFastboot -> TextRes(R.string.reason_needs_usb)
        // Brand and version can't be read in Fastboot mode, so any we have may be from another phone.
        phone.inFastboot -> if (needs.usbFastboot) null else TextRes(R.string.reason_in_fastboot)
        needs.brand != null && phone.brand.isNotBlank() && !phone.brand.equals(needs.brand, ignoreCase = true) ->
            TextRes(R.string.reason_brand, listOf(needs.brand, phone.brand.replaceFirstChar(Char::uppercase)))
        phone.sdk in 1 until needs.minSdk -> TextRes(R.string.reason_android, listOf(needs.minAndroid))
        else -> null
    }
}
