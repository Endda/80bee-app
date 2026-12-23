package com.eightbee.app.features

import android.os.Build
import androidx.annotation.StringRes
import com.eightbee.app.R
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager

/**
 * What 80bee can turn on or off for a single app. The first ones stop Android from closing an app or taking its
 * permissions away. Those with a [permission] are the special ones that apps tell their users to give with an adb command.
 * Names and rules match the site's (80bee-web/src/js/app-actions.js). [label] names one in the undo list.
 */
enum class AppAction(
    val label: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
    private val setting: (String) -> PhoneSetting,
    private val on: String,
    private val off: String,
    val minSdk: Int = 0,
    /** It's only offered to apps that ask for this. */
    val permission: String? = null,
    /** Asked before it's turned on, with the app's name. */
    @param:StringRes val questionRes: Int? = null
) {
    BATTERY(
        "No battery limits", R.string.app_action_battery_title, R.string.app_action_battery_desc,
        ::BatteryExemption, BatteryExemption.ON, BatteryExemption.OFF
    ),
    BACKGROUND(
        "Run in the background", R.string.app_action_background_title, R.string.app_action_background_desc,
        { AppOp(it, AppOpKind.RUN_ANY_IN_BACKGROUND) }, AppOp.ALLOW, AppOp.IGNORE, minSdk = Build.VERSION_CODES.P
    ),
    KEEP_PERMISSIONS(
        "Keep its permissions", R.string.app_action_unused_title, R.string.app_action_unused_desc,
        { AppOp(it, AppOpKind.AUTO_REVOKE_PERMISSIONS_IF_UNUSED) }, AppOp.IGNORE, AppOp.ALLOW, minSdk = Build.VERSION_CODES.R
    ),
    PROTECTED_SETTINGS(
        "Change protected settings", R.string.app_action_settings_title, R.string.app_action_settings_desc,
        "android.permission.WRITE_SECURE_SETTINGS", R.string.app_action_settings_question_format
    ),
    SYSTEM_LOG(
        "Read the system log", R.string.app_action_logs_title, R.string.app_action_logs_desc,
        "android.permission.READ_LOGS", R.string.app_action_logs_question_format
    ),
    SYSTEM_REPORTS(
        "Read system reports", R.string.app_action_dump_title, R.string.app_action_dump_desc,
        "android.permission.DUMP", R.string.app_action_dump_question_format
    ),
    BATTERY_STATISTICS(
        "Read battery statistics", R.string.app_action_stats_title, R.string.app_action_stats_desc,
        "android.permission.BATTERY_STATS", R.string.app_action_stats_question_format
    ),
    APP_USAGE(
        "See which apps you use", R.string.app_action_usage_title, R.string.app_action_usage_desc,
        "android.permission.PACKAGE_USAGE_STATS", R.string.app_action_usage_question_format, AppOpKind.GET_USAGE_STATS
    ),
    ON_TOP(
        "Show on top of other apps", R.string.app_action_top_title, R.string.app_action_top_desc,
        "android.permission.SYSTEM_ALERT_WINDOW", R.string.app_action_top_question_format, AppOpKind.SYSTEM_ALERT_WINDOW
    );

    /** A permission that only adb can give. */
    constructor(label: String, titleRes: Int, descriptionRes: Int, permission: String, questionRes: Int) : this(
        label, titleRes, descriptionRes, { AppPermission(it, permission) }, AppPermission.GRANTED, AppPermission.DENIED,
        permission = permission, questionRes = questionRes
    )

    /** A permission that Android switches with an app op, like its own settings do. */
    constructor(label: String, titleRes: Int, descriptionRes: Int, permission: String, questionRes: Int, op: AppOpKind) : this(
        label, titleRes, descriptionRes, { AppOp(it, op) }, AppOp.ALLOW, AppOp.IGNORE,
        permission = permission, questionRes = questionRes
    )

    val isSpecial: Boolean get() = permission != null

    fun change(app: String, turnOn: Boolean) = SettingChange(setting(app), if (turnOn) on else off)

    internal suspend fun isOn(conn: ConnectionManager, app: String, granted: Set<String>): Boolean {
        val (setting, wanted) = change(app, turnOn = true)
        if (setting is AppPermission) return permission in granted
        val value = setting.read(conn)
        // "default" leaves it to the permission, which an adb command may have given.
        return value == wanted || (value == AppOp.DEFAULT && permission in granted)
    }
}

/** Turns [actions] on or off for [app], as one step in the undo list. [name] is the app's name there. */
fun appStep(tool: Tool, app: String, name: String, actions: Collection<AppAction>, turnOn: Boolean = true) = TweakStep(
    tool,
    "$name: ${actions.joinToString { it.label }}, ${if (turnOn) "on" else "off"}",
    actions.map { it.change(app, turnOn) }
)

/** What this phone and this [app] support, and whether each is on. */
internal suspend fun readAppActions(conn: ConnectionManager, app: String): Map<AppAction, Boolean> {
    val sdk = conn.sdkInt()
    val permissions = AppPermissions.read(conn, app)
    return AppAction.entries
        .filter { sdk >= it.minSdk && (it.permission == null || it.permission in permissions.requested) }
        .associateWith { it.isOn(conn, app, permissions.granted) }
}
