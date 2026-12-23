package com.eightbee.app.features

import android.os.Build
import androidx.annotation.StringRes
import com.eightbee.app.R
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager

/**
 * The icons that can be hidden, the same as on the site (80bee-web/src/js/features/status-bar-icons.js).
 * [label] names one in the undo list. [slots] are Android's names for it.
 */
enum class StatusBarIcon(
    val label: String,
    @param:StringRes val titleRes: Int,
    vararg val slots: String,
    /** The Android version that shows it anyway. */
    val ignoredBy: Int? = null
) {
    ALARM("Alarm", R.string.status_icon_alarm, "alarm_clock"),
    BLUETOOTH("Bluetooth", R.string.status_icon_bluetooth, "bluetooth"),
    NFC("NFC", R.string.status_icon_nfc, "nfc"),
    LOCATION("Location", R.string.status_icon_location, "location"),
    VPN("VPN", R.string.status_icon_vpn, "vpn"),
    CAST("Screen casting", R.string.status_icon_cast, "cast"),
    HOTSPOT("Hotspot", R.string.status_icon_hotspot, "hotspot"),
    DATA_SAVER("Data Saver", R.string.status_icon_data_saver, "data_saver"),
    DO_NOT_DISTURB("Do Not Disturb", R.string.status_icon_zen, "zen"),
    VOLUME("Vibrate or silent", R.string.status_icon_volume, "volume", "mute"),
    HEADSET("Headphones", R.string.status_icon_headset, "headset"),
    ROTATE("Screen rotation", R.string.status_icon_rotate, "rotate"),
    WORK("Work profile", R.string.status_icon_work, "managed_profile"),
    AIRPLANE("Airplane mode", R.string.status_icon_airplane, "airplane"),
    WIFI("Wi-Fi", R.string.status_icon_wifi, "wifi"),
    MOBILE("Mobile signal", R.string.status_icon_mobile, "mobile", "stacked_mobile"),
    BATTERY("Battery", R.string.status_icon_battery, "battery", ignoredBy = Build.VERSION_CODES.Q),
    CLOCK("Clock", R.string.status_icon_clock, "clock")
}

/** The [hidden] slots, in Android's order. Names that 80bee doesn't know stay on the list. */
data class StatusBarIcons(val hidden: List<String>, private val sdk: Int) {
    val offered: List<StatusBarIcon> get() = StatusBarIcon.entries.filter { it.ignoredBy != sdk }

    fun isShown(icon: StatusBarIcon): Boolean = icon.slots.first() !in hidden

    fun step(icon: StatusBarIcon, show: Boolean): TweakStep {
        val others = hidden - icon.slots.toSet()
        val slots = if (show) others else others + icon.slots
        val label = "${icon.label} icon: ${if (show) "shown" else "hidden"}"
        return TweakStep(Tool.STATUS_BAR_ICONS, label, listOf(SettingChange(HIDDEN, slots.joinToString(","))))
    }

    companion object {
        private val HIDDEN = PhoneSetting.secure("icon_blacklist")

        /** What Android 8 to 16 hide while nothing is set. */
        private const val HIDDEN_BY_ANDROID = "rotate,headset"

        suspend fun read(conn: ConnectionManager): StatusBarIcons {
            val list = HIDDEN.readIfSet(conn) ?: HIDDEN_BY_ANDROID
            return StatusBarIcons(list.split(',').map { it.trim() }.filter { it.isNotEmpty() }, conn.sdkInt())
        }
    }
}
