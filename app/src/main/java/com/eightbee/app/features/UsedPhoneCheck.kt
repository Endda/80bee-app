package com.eightbee.app.features

import androidx.annotation.StringRes
import com.eightbee.app.ConnectedPhone
import com.eightbee.app.R
import com.eightbee.app.TextRes
import com.eightbee.app.ToolState
import com.eightbee.app.connection.ConnectionManager
import org.json.JSONException
import org.json.JSONObject

/**
 * What a buyer or seller should know before a phone changes hands. Reads only.
 * The commands, rules and wording match the site's (80bee-web/src/js/features/used-phone-check.js).
 * Names and account addresses are filtered out on the phone.
 */
val USED_PHONE_CHECKS = listOf(
    PhoneCheck(R.string.used_phone_accounts_title) { conn, _ -> checkAccounts(conn) },
    PhoneCheck(R.string.used_phone_owner_title) { conn, _ -> checkOwner(conn) },
    PhoneCheck(R.string.used_phone_payment_title, run = ::checkPayments),
    PhoneCheck(R.string.used_phone_root_title) { conn, _ -> checkRoot(conn) },
    // No emulator can enter trade-in mode, so this waits for a real phone
    PhoneCheck(R.string.used_phone_trade_title, minSdk = 36, ToolState.UNTESTED) { conn, _ -> checkTradeIn(conn) }
)

/** Accounts that can keep a phone locked after a reset. */
private val LOCKING_ACCOUNTS = mapOf("com.google" to "Google", "com.osp.app.signin" to "Samsung", "com.xiaomi" to "Xiaomi")

/** Only apps whose maker says they are for phones on credit. */
private val PAYMENT_APPS = mapOf(
    "com.google.android.apps.devicelock" to "Device Lock (Google)",
    "com.trustonic.telecoms.standard.dlc" to "Device Lock (Trustonic)",
    "com.trustonic.telecoms.standard.dpc" to "Device Lock (Trustonic)",
    "com.payjoy.access" to "PayJoy"
)

private val ROOT_APPS = mapOf(
    "com.topjohnwu.magisk" to "Magisk",
    "me.weishu.kernelsu" to "KernelSU",
    "com.rifsxd.ksunext" to "KernelSU Next",
    "com.sukisu.nova" to "SukiSU Ultra",
    "me.bmax.apatch" to "APatch"
)

private val BOOT_PROPS = listOf(
    "ro.boot.verifiedbootstate", "ro.boot.flash.locked", "ro.boot.vbmeta.device_state",
    "ro.boot.warranty_bit", "ro.build.tags", "ro.build.type"
).associateWith { "getprop $it" }

// --checkin lists types and counts without addresses; sed drops the phone user's name
private const val LIST_ACCOUNTS = """dumpsys account --checkin | sed 's/^User UserInfo{\([0-9]*\).*/User \1/'"""
private const val LIST_OWNERS = "dumpsys device_policy | grep -E '^Current Device Policy|^ *(Device|Profile) Owner ?(\\(.*\\))?: *$|" +
    "^ *Enabled Device Admins|^    package=|^    [^ ]+/[^ ]+:$'"

private val USER_LINE = Regex("^User \\d+$", RegexOption.MULTILINE)
private val ACCOUNT_LINE = Regex("^\\s*(\\S+),(\\d+)\\s*$", RegexOption.MULTILINE)
private val OWNER_HEADING = Regex("^(?:(Device|Profile) Owner|Enabled Device Admins)")
private val PACKAGE_NAME = Regex("[\\w.]+")

private suspend fun ConnectionManager.read(command: String) = runShellExact(command).output.trim()

private fun named(@StringRes format: Int, name: Any) = TextRes(format, listOf(name))

/** The names of the listed [apps] that are installed. Also asks for `android`, which every phone has, to tell "none" from "no answer". */
private suspend fun installedNames(conn: ConnectionManager, apps: Map<String, String>): List<String> {
    val packages = (listOf("android") + apps.keys).joinToString("|")
    val found = parsePmListPackages(conn.read("pm list packages | grep -E '^package:($packages)$'"))
    if ("android" !in found) throw UnusableAnswerException(R.string.check_no_app_list)
    return found.mapNotNull(apps::get).distinct()
}

private suspend fun checkAccounts(conn: ConnectionManager): CheckFinding {
    val output = conn.read(LIST_ACCOUNTS)
    if (!USER_LINE.containsMatchIn(output)) throw UnusableAnswerException(R.string.used_phone_accounts_unreadable)
    val counts = ACCOUNT_LINE.findAll(output)
        .map { it.destructured }
        .groupingBy { (type) -> type }
        .fold(0) { sum, (_, count) -> sum + count.toInt() }
        .filterValues { it > 0 }
    val details = counts.map { (type, count) -> TextRes(R.string.check_named_format, listOf(LOCKING_ACCOUNTS[type] ?: type, count.toString())) }

    return when {
        conn.read("settings get global secure_frp_mode") == "1" -> CheckFinding(CheckResult.BAD, R.string.used_phone_reset_locked, details)
        counts.keys.any { it in LOCKING_ACCOUNTS } -> CheckFinding(CheckResult.BAD, R.string.used_phone_accounts_locking, details)
        counts.isNotEmpty() -> CheckFinding(CheckResult.WARN, R.string.used_phone_accounts_other, details)
        conn.read("settings get secure user_setup_complete") != "1" ->
            CheckFinding(CheckResult.UNKNOWN, R.string.used_phone_accounts_not_set_up)
        else -> CheckFinding(CheckResult.GOOD, R.string.used_phone_accounts_none)
    }
}

private suspend fun checkOwner(conn: ConnectionManager): CheckFinding {
    val output = conn.read(LIST_OWNERS)
    // The admins heading is there even when nothing manages the phone
    if ("Enabled Device Admins" !in output) throw UnusableAnswerException(R.string.used_phone_owner_unreadable)
    val device = mutableListOf<Any>()
    val profile = mutableListOf<Any>()
    val admins = mutableSetOf<String>()
    var owners: MutableList<Any>? = null // the list the current heading is about, or null for admins
    for (line in output.lines().map { it.trim() }) {
        val heading = OWNER_HEADING.find(line)
        val current = owners
        when {
            heading != null -> {
                owners = when (heading.groupValues[1]) {
                    "Device" -> device
                    "Profile" -> profile
                    else -> null
                }
                owners?.add(TextRes(R.string.used_phone_owner_unnamed))
            }
            current == null -> if ('/' in line) admins += line.substringBefore('/')
            line.startsWith("package=") -> current[current.lastIndex] = line.removePrefix("package=")
        }
    }
    // Google Play services is an ordinary admin on Android 8, for Find My Device
    val otherAdmins = admins - "com.google.android.gms" - (device + profile).filterIsInstance<String>().toSet()
    val details = device.map { named(R.string.used_phone_owner_device_format, it) } +
        profile.map { named(R.string.used_phone_owner_profile_format, it) } +
        otherAdmins.map { named(R.string.used_phone_owner_admin_format, it) }
    return when {
        device.isNotEmpty() -> CheckFinding(CheckResult.BAD, R.string.used_phone_owner_device, details)
        profile.isNotEmpty() -> CheckFinding(CheckResult.WARN, R.string.used_phone_owner_profile, details)
        else -> CheckFinding(CheckResult.GOOD, R.string.used_phone_owner_none, details)
    }
}

private suspend fun checkPayments(conn: ConnectionManager, phone: ConnectedPhone): CheckFinding {
    // Android's own Device Lock app is on ordinary phones too. Only this role shows that a lender uses it.
    val lender = if (phone.sdk >= 34) conn.read("cmd role get-role-holders android.app.role.FINANCED_DEVICE_KIOSK") else ""
    if (PACKAGE_NAME.matches(lender)) {
        return CheckFinding(
            CheckResult.BAD, R.string.used_phone_payment_lender, listOf(named(R.string.used_phone_payment_lender_format, lender))
        )
    }
    if (lender.isNotEmpty()) throw UnusableAnswerException(R.string.used_phone_payment_unreadable)

    val apps = installedNames(conn, PAYMENT_APPS)
    return when {
        apps.isNotEmpty() -> CheckFinding(
            CheckResult.WARN, R.string.used_phone_payment_app, apps.map { named(R.string.check_name_only, it) }
        )
        phone.brand.equals("samsung", ignoreCase = true) -> CheckFinding(CheckResult.UNKNOWN, R.string.used_phone_payment_samsung)
        else -> CheckFinding(CheckResult.GOOD, R.string.used_phone_payment_none)
    }
}

private suspend fun checkRoot(conn: ConnectionManager): CheckFinding {
    val props = conn.queryKeyValues(BOOT_PROPS)
    if (props["ro.build.type"].isNullOrEmpty()) throw UnusableAnswerException(R.string.used_phone_root_unreadable)
    val bootState = props["ro.boot.verifiedbootstate"].orEmpty()
    val locked = props["ro.boot.flash.locked"].orEmpty()
    val deviceState = props["ro.boot.vbmeta.device_state"].orEmpty()

    val signs = buildList {
        if (bootState == "orange" || locked == "0" || deviceState == "unlocked") add(TextRes(R.string.used_phone_root_unlocked))
        if (bootState == "yellow") add(TextRes(R.string.used_phone_root_own_system))
        if (bootState == "red") add(TextRes(R.string.used_phone_root_failed_check))
        if (props["ro.boot.warranty_bit"] == "1") add(TextRes(R.string.used_phone_root_knox))
        if (props["ro.build.type"] != "user" || props["ro.build.tags"] != "release-keys") add(TextRes(R.string.used_phone_root_custom))
        if (conn.read("command -v su").isNotEmpty()) add(TextRes(R.string.used_phone_root_su))
        installedNames(conn, ROOT_APPS).forEach { add(named(R.string.used_phone_root_app_format, it)) }
    }
    return when {
        signs.isNotEmpty() -> CheckFinding(CheckResult.WARN, R.string.used_phone_root_modified, signs)
        bootState.isEmpty() && locked.isEmpty() && deviceState.isEmpty() ->
            CheckFinding(CheckResult.UNKNOWN, R.string.used_phone_root_unknown)
        else -> CheckFinding(CheckResult.GOOD, R.string.used_phone_root_none)
    }
}

private suspend fun checkTradeIn(conn: ConnectionManager): CheckFinding {
    // In Local mode the phone is always set up, and Android blocks this command's output to anything but ADB
    val output = if (conn.isLocal) "Command not available" else conn.read("tradeinmode getstatus")
    if ("Command not available" in output) return CheckFinding(CheckResult.UNKNOWN, R.string.used_phone_trade_not_reset)
    val report = try {
        JSONObject(output)
    } catch (_: JSONException) { // its message could quote the IMEI
        throw UnusableAnswerException(R.string.used_phone_trade_unreadable)
    }
    fun part(name: String) = report.optJSONObject(name) ?: JSONObject()
    if (part("locks").optBoolean("factory_reset_protection")) return CheckFinding(CheckResult.BAD, R.string.used_phone_reset_locked)

    fun isReplaced(status: String) = status.equals("replaced", ignoreCase = true)
    val health = part("battery").optInt("health")
    val cycles = part("battery").optInt("cycle_count")
    val batteryPart = part("battery").optString("part_status")
    val storageLeft = part("storage").optInt("useful_lifetime_remaining", -1)
    val screens = part("screen").optJSONArray("screens")
        ?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("part_status") } }
        .orEmpty().filter { it.isNotEmpty() }
    val sensors = part("sensors")
    val isWet = sensors.optBoolean("moisture_intrusion")

    val facts = buildList {
        if (health > 0) add(named(R.string.used_phone_trade_health_format, health.toString()))
        if (cycles > 0) add(named(R.string.used_phone_trade_cycles_format, cycles.toString()))
        if (batteryPart.isNotEmpty()) add(named(R.string.used_phone_trade_battery_format, batteryPart))
        if (storageLeft >= 0) add(named(R.string.used_phone_trade_storage_format, storageLeft.toString()))
        if (screens.isNotEmpty()) add(named(R.string.used_phone_trade_screen_format, screens.joinToString()))
        if (sensors.has("moisture_intrusion")) {
            add(TextRes(if (isWet) R.string.used_phone_trade_water else R.string.used_phone_trade_no_water))
        }
    }
    if (facts.isEmpty()) throw UnusableAnswerException(R.string.used_phone_trade_empty)
    val isWorn = health in 1 until 80 || isReplaced(batteryPart) || storageLeft in 0 until 20 || screens.any(::isReplaced) || isWet
    return if (isWorn) {
        CheckFinding(CheckResult.WARN, R.string.used_phone_trade_worn, facts)
    } else {
        CheckFinding(CheckResult.GOOD, R.string.used_phone_trade_fine, facts)
    }
}
