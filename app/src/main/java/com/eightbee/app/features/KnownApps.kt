package com.eightbee.app.features

import androidx.annotation.StringRes
import com.eightbee.app.R
import com.eightbee.app.features.AppAction.APP_USAGE
import com.eightbee.app.features.AppAction.BATTERY_STATISTICS
import com.eightbee.app.features.AppAction.ON_TOP
import com.eightbee.app.features.AppAction.PROTECTED_SETTINGS
import com.eightbee.app.features.AppAction.SYSTEM_LOG
import com.eightbee.app.features.AppAction.SYSTEM_REPORTS

/** An app whose own guide says to give it permissions with an adb command. [noteRes] says what for. */
class KnownApp(val name: String, @param:StringRes val noteRes: Int, vararg needs: AppAction) {
    val needs: Set<AppAction> = needs.toSet()
}

/** By package name. The same list as the site's (80bee-web/src/js/features/app-permissions.js). */
val KNOWN_APPS: Map<String, KnownApp> = mapOf(
    "net.dinglisch.android.taskerm" to KnownApp("Tasker", R.string.known_app_tasker, PROTECTED_SETTINGS, SYSTEM_REPORTS),
    "com.arlosoft.macrodroid" to
        KnownApp("MacroDroid", R.string.known_app_macrodroid, PROTECTED_SETTINGS, SYSTEM_LOG, SYSTEM_REPORTS),
    "com.llamalab.automate" to KnownApp("Automate", R.string.known_app_automate, PROTECTED_SETTINGS, SYSTEM_LOG, SYSTEM_REPORTS),
    "com.joaomgcd.autotools" to KnownApp("AutoTools", R.string.known_app_autotools, PROTECTED_SETTINGS),
    "com.joaomgcd.join" to KnownApp("Join", R.string.known_app_clipboard, SYSTEM_LOG, ON_TOP, PROTECTED_SETTINGS),
    "com.zacharee1.systemuituner" to
        KnownApp("SystemUI Tuner", R.string.known_app_systemui_tuner, PROTECTED_SETTINGS, APP_USAGE, SYSTEM_REPORTS),
    "io.github.sds100.keymapper" to KnownApp("Key Mapper", R.string.known_app_key_mapper, PROTECTED_SETTINGS),
    "org.kde.kdeconnect_tp" to KnownApp("KDE Connect", R.string.known_app_clipboard, SYSTEM_LOG, ON_TOP),
    "com.clipcascade" to KnownApp("ClipCascade", R.string.known_app_clipboard, SYSTEM_LOG, ON_TOP),
    "com.pittvandewitt.wavelet" to KnownApp("Wavelet", R.string.known_app_music, SYSTEM_REPORTS),
    "me.timschneeberger.rootlessjamesdsp" to KnownApp("RootlessJamesDSP", R.string.known_app_jamesdsp, SYSTEM_REPORTS),
    "com.maxmpz.equalizer" to KnownApp("Poweramp Equalizer", R.string.known_app_music, SYSTEM_REPORTS),
    "com.gsamlabs.bbm" to KnownApp("GSam Battery Monitor", R.string.known_app_battery_use, BATTERY_STATISTICS),
    "com.gsamlabs.bbm.pro" to KnownApp("GSam Battery Monitor Pro", R.string.known_app_battery_use, BATTERY_STATISTICS),
    "com.asksven.bbsreloaded" to
        KnownApp("BBS Reloaded", R.string.known_app_awake, BATTERY_STATISTICS, SYSTEM_REPORTS, APP_USAGE),
    "com.oasisfeng.greenify" to KnownApp("Greenify", R.string.known_app_greenify, PROTECTED_SETTINGS),
    "de.nulide.findmydevice" to KnownApp("FMD (Find My Device)", R.string.known_app_fmd, PROTECTED_SETTINGS),
    "com.dp.logcatapp" to KnownApp("LogcatReader", R.string.known_app_logcat, SYSTEM_LOG),
    "cu.axel.smartdock" to KnownApp("Smart Dock", R.string.known_app_smart_dock, PROTECTED_SETTINGS),
    "ru.karasevm.privatednstoggle" to KnownApp("Private DNS Quick Toggle", R.string.known_app_dns_toggle, PROTECTED_SETTINGS)
)
