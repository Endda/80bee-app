package com.eightbee.app.features

import com.eightbee.app.PackageDatabase
import com.eightbee.app.R
import com.eightbee.app.TextRes
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager

/**
 * VPN apps, proxies, Private DNS and certificates, each of which can let someone else see what the phone does online.
 * The commands, rules and wording match the site's (80bee-web/src/js/features/privacy-network-checks.js).
 */
internal val PRIVACY_NETWORK_CHECKS = listOf(
    PhoneCheck(R.string.privacy_vpn_title) { conn, _ -> checkVpn(conn) },
    PhoneCheck(R.string.privacy_proxy_title) { conn, _ -> checkProxy(conn) },
    PhoneCheck(R.string.tool_private_dns_name, minSdk = 28) { conn, _ -> checkDns(conn) },
    PhoneCheck(R.string.privacy_certificates_title) { _, _ -> CERTIFICATES }
)

private const val DEFAULT_NETWORK = "Active default network"

/** Only networks that exist: other lines name apps that wait for a VPN. */
private const val LIST_NETWORKS = "dumpsys connectivity | grep -E '^$DEFAULT_NETWORK|NetworkAgentInfo' " +
    "| grep -oE '^$DEFAULT_NETWORK|Transports: [A-Z_|]+|HttpProxy: (\\[[^]]*\\] [0-9]+|PAC Script: [^ ]+)' | sort -u"

/** `adb_enabled` is always there over USB debugging, to tell "none" from "no answer". */
private const val LIST_PROXY_SETTINGS = "settings list global | " +
    "grep -E '^(adb_enabled|http_proxy|global_http_proxy_host|global_http_proxy_port|global_proxy_pac_url)='"

private const val ACTIVE_VPN = "Active package name:"
private const val PROXY = "HttpProxy: "
private const val LISTED = "listed"
private const val NO_PROXY = ":0"

private val VPN_NETWORK = Regex("^Transports:.*\\bVPN\\b")
private val HOST_AND_PORT = Regex("^\\[(.*)] (\\d+)$")

private suspend fun readNetworks(conn: ConnectionManager): List<String> = conn.readLines(LIST_NETWORKS).also {
    if (DEFAULT_NETWORK !in it) throw UnusableAnswerException(R.string.privacy_networks_unreadable)
}

private fun isApp(name: String) = name != "null" && PackageDatabase.isValidPackageName(name)

private suspend fun checkVpn(conn: ConnectionManager): CheckFinding {
    val user = readCurrentUser(conn)
    val running = readNetworks(conn).any(VPN_NETWORK::containsMatchIn)
    val named = conn.readLines("dumpsys vpn_management 2>/dev/null | grep '$ACTIVE_VPN'") // Android 12+
    // It keeps naming the last VPN app after that one has stopped
    val active = if (running) named.map { it.removePrefix(ACTIVE_VPN).trim() }.filter(::isApp) else emptyList()
    val alwaysOn = conn.read("settings --user $user get secure always_on_vpn_app").takeUnless { it.isEmpty() || it == "null" }
    // `appops` prints "No operations." if there are none
    val allowed = conn.readLines("appops query-op --user $user ACTIVATE_VPN allow && echo $LISTED")
    if (allowed.last() != LISTED || alwaysOn?.let(::isApp) == false) throw UnusableAnswerException(R.string.privacy_vpn_unreadable)

    val apps = (active + listOfNotNull(alwaysOn) + allowed.dropLast(1).filter(::isApp)).distinct()
    if (!running && apps.isEmpty()) return CheckFinding(CheckResult.GOOD, R.string.privacy_vpn_none)
    val state = TextRes(if (running) R.string.privacy_vpn_running else R.string.privacy_vpn_allowed)
    return CheckFinding(
        CheckResult.WARN, named(R.string.privacy_vpn_found_format, state),
        apps.map { app ->
            val notes = listOfNotNull(
                R.string.privacy_vpn_app_running.takeIf { app in active },
                R.string.privacy_vpn_app_always_on.takeIf { app == alwaysOn }
            )
            notes.fold(named(R.string.check_name_only, app)) { line, note -> TextRes(R.string.privacy_app_format, listOf(line, TextRes(note))) }
        }
    )
}

private suspend fun checkProxy(conn: ConnectionManager): CheckFinding {
    val settings = conn.readLines(LIST_PROXY_SETTINGS).associate { it.substringBefore('=') to it.substringAfter('=', "") }
    if ("adb_enabled" !in settings) throw UnusableAnswerException(R.string.privacy_proxy_unreadable)
    fun setting(key: String) = settings[key]?.takeUnless { it.isEmpty() || it == "null" || it == NO_PROXY }

    val own = setting("http_proxy")
    val phoneWide = own ?: setting("global_proxy_pac_url")
        ?: setting("global_http_proxy_host")?.let { "$it:${settings["global_http_proxy_port"].orEmpty()}" }
    // A Wi-Fi network or VPN can have its own
    val perNetwork = readNetworks(conn).filter { it.startsWith(PROXY) }.map { it.removePrefix(PROXY).replace(HOST_AND_PORT, "$1:$2") }
    if (phoneWide == null && perNetwork.isEmpty()) return CheckFinding(CheckResult.GOOD, R.string.privacy_proxy_none)
    return CheckFinding(
        CheckResult.WARN, R.string.privacy_proxy_found,
        listOfNotNull(phoneWide?.let { named(R.string.privacy_proxy_phone_format, it) }) +
            perNetwork.map { named(R.string.privacy_proxy_network_format, it) },
        // Without this setting it comes from whoever manages the phone, who would only set it again
        if (own != null) listOf(TURN_OFF_PROXY) else emptyList()
    )
}

private val TURN_OFF_PROXY = CheckAction(
    label = TextRes(R.string.privacy_proxy_off),
    question = CheckQuestion(TextRes(R.string.privacy_proxy_off_title), TextRes(R.string.privacy_proxy_off_message))
) { conn, engine ->
    val step = TweakStep(Tool.PRIVACY_CHECK, "Phone-wide proxy off", listOf(SettingChange(PhoneSetting.global("http_proxy"), NO_PROXY)))
    if (engine.apply(conn, step)) "The phone-wide proxy is off." else TweakEngine.NOT_CHANGED
}

private suspend fun checkDns(conn: ConnectionManager): CheckFinding {
    val mode = conn.read("settings get global ${DeviceTweaksController.DNS_MODE_KEY}")
    if (mode == DeviceTweaksController.DNS_OFF) return CheckFinding(CheckResult.GOOD, R.string.privacy_dns_off)
    if (mode == "null" || mode == DeviceTweaksController.DNS_AUTOMATIC) return CheckFinding(CheckResult.GOOD, R.string.privacy_dns_automatic)
    val host = conn.read("settings get global ${DeviceTweaksController.DNS_HOST_KEY}")
    if (mode != DeviceTweaksController.DNS_HOSTNAME || host.isEmpty() || host == "null") throw UnusableAnswerException(R.string.privacy_dns_unreadable)
    if (PrivateDnsServer.entries.any { it.host == host }) return CheckFinding(CheckResult.GOOD, named(R.string.privacy_dns_known_format, host))
    return CheckFinding(CheckResult.WARN, R.string.privacy_dns_found, listOf(named(R.string.check_name_only, host)))
}

/** The list isn't readable over ADB, so it's always up to the user. */
private val CERTIFICATES = CheckFinding(
    CheckResult.UNKNOWN, R.string.privacy_certificates_unknown,
    actions = listOf(
        CheckAction(TextRes(R.string.privacy_certificates_show)) { conn, _ ->
            conn.read("am start -a com.android.settings.TRUSTED_CREDENTIALS_USER")
            "Look at the phone: it should show the User tab of its trusted certificates. " +
                "If it doesn't, search its Settings for \"certificates\"."
        }
    )
)
