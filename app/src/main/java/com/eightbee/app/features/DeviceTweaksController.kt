package com.eightbee.app.features

import androidx.annotation.StringRes
import android.app.Application
import android.content.Intent
import android.os.Build
import com.eightbee.app.BackgroundOperationService
import com.eightbee.app.R
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.connection.ConnectionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DeviceSettings(
    val privateDnsMode: String = "unknown",
    val privateDnsHostname: String = "",
    val windowAnimationScale: String = "1.0",
    val transitionAnimationScale: String = "1.0",
    val animatorDurationScale: String = "1.0",
    val adaptiveBatteryEnabled: Boolean = true,
    val brand: String = "",
    /** API level, or 0 when unknown. */
    val sdk: Int = 0
)

enum class BootMode(val shellCommand: String, val label: String) {
    SYSTEM("reboot", "Rebooting to system..."),
    RECOVERY("reboot recovery", "Rebooting to recovery..."),
    BOOTLOADER("reboot bootloader", "Rebooting to bootloader..."),
    FASTBOOTD("reboot fastboot", "Rebooting to fastbootd...")
}

/** The servers with their own button in the Private DNS tool. */
enum class PrivateDnsServer(val host: String, @param:StringRes val labelRes: Int) {
    ADGUARD("dns.adguard.com", R.string.dns_adguard),
    CLOUDFLARE("1dot1dot1dot1.cloudflare-dns.com", R.string.dns_cloudflare)
}

/** Handles device tweaks, settings refresh, service triggers, and Termux HA deployment. */
class DeviceTweaksController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    private val engine: TweakEngine,
    /** Whether anything shows [settings], so they're read again after each change. */
    private val showsSettings: Boolean = true
) {
    private val _settings = MutableStateFlow(DeviceSettings())
    val settings: StateFlow<DeviceSettings> = _settings.asStateFlow()
    private var refreshSettingsJob: Job? = null

    /** Reads the phone's settings once it's ready, and forgets which phone it was when it goes away. */
    fun onConnectionStateChanged(state: ConnectionState) {
        when (state) {
            ConnectionState.AdbConnected, ConnectionState.LocalConnected -> refreshSettings()
            ConnectionState.Disconnected -> forgetDevice()
            else -> {}
        }
    }

    /** Clears the brand and Android version, so the next phone isn't mistaken for this one. */
    fun forgetDevice() {
        refreshSettingsJob?.cancel()
        engine.dismissQuestions()
        _settings.update { it.copy(brand = "", sdk = 0) }
    }

    fun refreshSettings() {
        val connection = connectionProvider() ?: return
        if (!connection.isAvailable()) return
        if (connection.connectionState.value == ConnectionState.FastbootConnected) return

        refreshSettingsJob?.cancel()
        refreshSettingsJob = scope.launch(Dispatchers.IO) {
            try {
                refreshSettingsInternal(connection)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun refreshSettingsInternal(connection: ConnectionManager) {
        if (!connection.isAvailable()) return
        if (connection.connectionState.value == ConnectionState.FastbootConnected) return

        val values = connection.queryKeyValues(SETTINGS_QUERIES)
        val phone = phoneFrom(values)

        _settings.value = DeviceSettings(
            // Never set means automatic.
            privateDnsMode = values["dns_mode"].orEmpty().let { if (it == "null") DNS_AUTOMATIC else it },
            privateDnsHostname = values["dns_host"].orEmpty(),
            windowAnimationScale = values["win_scale"].orEmpty(),
            transitionAnimationScale = values["trans_scale"].orEmpty(),
            animatorDurationScale = values["anim_scale"].orEmpty(),
            adaptiveBatteryEnabled = values["adaptive_battery"] == "1",
            brand = phone.brand,
            sdk = phone.sdk
        )
    }

    /** Makes a change that can be undone, then reads what the phone has now if it's shown. */
    private fun applyTweak(status: String, step: TweakStep, doneMessage: String) {
        runner.run(status, afterSuccess = { if (showsSettings) refreshSettingsInternal(it) }) { conn ->
            if (engine.apply(conn, step)) doneMessage else TweakEngine.NOT_CHANGED
        }
    }

    // --- Private DNS ---
    /** Turns Private DNS off, or back on with the server in [host] if there is one. */
    fun switchPrivateDns(mode: String?, host: String?) = when {
        mode != DNS_OFF -> setPrivateDnsOff()
        host != null && isValidPrivateDnsHost(host) -> setPrivateDnsHostname(host)
        else -> setPrivateDnsAuto()
    }

    fun setPrivateDnsOff() = applyTweak(
        "Disabling Private DNS...",
        TweakStep(Tool.PRIVATE_DNS, "Private DNS: off", listOf(SettingChange(DNS_MODE, DNS_OFF))),
        "Private DNS turned off."
    )

    fun setPrivateDnsAuto() = applyTweak(
        "Setting Private DNS to automatic...",
        TweakStep(Tool.PRIVATE_DNS, "Private DNS: automatic", listOf(SettingChange(DNS_MODE, DNS_AUTOMATIC))),
        "Private DNS set to Automatic."
    )

    fun setPrivateDnsHostname(rawHost: String) {
        val host = rawHost.trim()
        if (!isValidPrivateDnsHost(host)) {
            runner.report("Invalid Private DNS hostname.")
            return
        }
        applyTweak(
            "Applying Private DNS ($host)...",
            // The hostname goes first: hostname mode without one leaves the phone with no DNS.
            TweakStep(
                Tool.PRIVATE_DNS,
                "Private DNS: $host",
                listOf(SettingChange(PhoneSetting.global(DNS_HOST_KEY), host), SettingChange(DNS_MODE, DNS_HOSTNAME))
            ),
            "Private DNS set to $host."
        )
    }

    // --- UI Adjustments ---
    fun setAnimationScale(scale: Float) {
        if (scale !in listOf(0.0f, 0.5f, 1.0f)) return
        val label = "${scale}x"
        applyTweak(
            "Setting animation scales to $label...",
            TweakStep(Tool.UI_ADJUSTMENTS, "Animation speed: $label", ANIMATION_SCALES.map { SettingChange(it, scale.toString()) }),
            "Animation scales set to $label."
        )
    }

    fun setDisplayDensity(dpi: Int) {
        if (dpi !in 120..800) {
            runner.report("DPI must be between 120 and 800.")
            return
        }
        applyTweak(
            "Applying display density $dpi...",
            TweakStep(Tool.UI_ADJUSTMENTS, "Display density: $dpi", listOf(SettingChange(ScreenDensity, dpi.toString())), askToKeep = true),
            "Display density set to $dpi."
        )
    }

    fun resetDisplayDensity() = applyTweak(
        "Resetting display density...",
        TweakStep(Tool.UI_ADJUSTMENTS, "Display density: reset", listOf(SettingChange(ScreenDensity, null))),
        "Display density reset to stock."
    )

    // --- Boot Manager ---
    fun rebootDevice(mode: BootMode) {
        runner.run(mode.label) { conn ->
            val out = conn.runShellCommand(mode.shellCommand)
            out.ifBlank { "${mode.label} command sent." }
        }
    }

    // --- Battery Diagnostics & Doze ---
    fun setForceDoze(enabled: Boolean) {
        val status = if (enabled) "Forcing Doze standby..." else "Unforcing Doze standby..."
        val cmd = if (enabled) "dumpsys deviceidle force-idle" else "dumpsys deviceidle unforce"
        runner.run(status) { conn ->
            conn.runShellCommand(cmd).ifBlank {
                if (enabled) "Forced Doze standby." else "Disabled forced Doze."
            }
        }
    }

    fun setAdaptiveBattery(enabled: Boolean) {
        val change = SettingChange(PhoneSetting.global("adaptive_battery_management_enabled"), if (enabled) "1" else "0")
        applyTweak(
            if (enabled) "Enabling Adaptive Battery..." else "Disabling Adaptive Battery...",
            TweakStep(Tool.BATTERY_OPTIMIZER, "Adaptive Battery: ${if (enabled) "on" else "off"}", listOf(change)),
            if (enabled) "Adaptive Battery enabled." else "Adaptive Battery disabled."
        )
    }

    fun simulateBatteryUnplug() {
        runner.run("Simulating battery unplug...") { conn ->
            conn.runShellCommand("dumpsys battery unplug").ifBlank { "Battery unplug simulation active." }
        }
    }

    fun resetBatterySimulation() {
        runner.run("Resetting battery state...") { conn ->
            conn.runShellCommand("dumpsys battery reset").ifBlank { "Battery state reset to hardware reporting." }
        }
    }

    // --- Bluetooth Repair ---
    fun executeBluetoothRepair(oem: BluetoothOem, isAdvanced: Boolean) {
        runner.run("Starting Bluetooth Repair...") { conn ->
            runner.show("Disabling Bluetooth...")
            conn.runShellCommand("cmd bluetooth_manager disable || svc bluetooth disable")
            delay(2000)

            val packages = STOCK_BLUETOOTH_PACKAGES +
                (if (isAdvanced) listOf("com.android.networkstack") else emptyList()) +
                oem.repairPackages

            for (pkg in packages) {
                if (isAdvanced) {
                    runner.show("Clearing data for $pkg...")
                    conn.runShellCommand("pm clear $pkg")
                } else {
                    runner.show("Restarting $pkg...")
                    conn.runShellCommand("am force-stop $pkg")
                }
            }

            if (isAdvanced) {
                val sdkInt = conn.sdkInt()
                if (sdkInt >= Build.VERSION_CODES.R) {
                    runner.show("Cycling radios via Airplane Mode...")
                    val originalApState = conn.runShellCommand("settings get global airplane_mode_on").trim().toIntOrNull() ?: 0
                    if (originalApState == 1) {
                        conn.runShellCommand("cmd connectivity airplane-mode disable")
                        delay(4000)
                        conn.runShellCommand("cmd connectivity airplane-mode enable")
                        delay(4000)
                    } else {
                        conn.runShellCommand("cmd connectivity airplane-mode enable")
                        delay(4000)
                        conn.runShellCommand("cmd connectivity airplane-mode disable")
                        delay(4000)
                    }
                } else {
                    runner.show("Skipping Airplane Mode radio cycle (cmd connectivity requires Android 11+; target SDK is $sdkInt).")
                }
            }

            runner.show("Enabling Bluetooth...")
            conn.runShellCommand("cmd bluetooth_manager enable || svc bluetooth enable")
            delay(3000)

            runner.show("Checking Bluetooth state...")
            val dump = conn.runShellCommand("dumpsys bluetooth_manager")
            "Repair complete!\n\n$dump"
        }
    }

    fun applyBluetoothQuirk(oem: BluetoothOem) {
        val quirk = oem.quirk ?: return
        runner.run("Applying ${oem.name} Bluetooth Doze & background exemptions...") { conn ->
            val sdk = conn.sdkInt()
            val limits = listOf(AppAction.BATTERY, AppAction.BACKGROUND).filter { sdk >= it.minSdk }
            val installed = quirk.packages.filter { conn.isInstalled(it) }
            val problems = applyEach(conn, installed.map { appStep(Tool.BLUETOOTH_REPAIR, it, it, limits) })
            when {
                installed.isEmpty() -> "No matching Bluetooth packages found for ${oem.name}."
                problems.isEmpty() -> "Exempted ${installed.size} Bluetooth package(s):\n${installed.joinToString("\n")}"
                else -> "Exempted ${installed.size - problems.size} of ${installed.size} Bluetooth packages.\n${problems.joinToString("\n")}"
            }
        }
    }

    private suspend fun ConnectionManager.isInstalled(app: String): Boolean = runShellCommand("pm path $app").contains("package:")

    /** Makes each step on its own, so one that fails doesn't stop the others. Returns what couldn't be changed and why. */
    private suspend fun applyEach(conn: ConnectionManager, steps: List<TweakStep>): List<String> = steps.mapNotNull { step ->
        try {
            if (engine.apply(conn, step)) null else "${step.label}: not changed"
        } catch (e: TweakException) {
            "${step.label}: ${e.message}"
        }
    }

    // --- Audio Mods ---
    fun executeAudioBypass() {
        runner.run("Applying Audio Safety Bypass...") { conn ->
            val changes = audioSafetyChanges(conn.sdkInt(), csdWarning = "999999.0", limitEnabled = "0", state = "3")
            if (engine.apply(conn, TweakStep(Tool.AUDIO_MODS, "Volume safety limit: off", changes))) {
                "Bypass applied successfully! Rebooting the device is highly recommended."
            } else {
                TweakEngine.NOT_CHANGED
            }
        }
    }

    fun restoreAudioDefaults() {
        runner.run("Restoring Audio Safety Defaults...") { conn ->
            val defaults = audioSafetyChanges(conn.sdkInt(), csdWarning = null, limitEnabled = "1", state = "1")
            if (engine.restore(conn, TweakStep(Tool.AUDIO_MODS, "Volume safety limit: reset", defaults))) {
                "Volume safety settings restored! Reboot recommended."
            } else {
                TweakEngine.NOT_CHANGED
            }
        }
    }

    /** Android 14 added a sound dose warning on top of the older volume limit. */
    private fun audioSafetyChanges(sdk: Int, csdWarning: String?, limitEnabled: String, state: String) = listOfNotNull(
        SettingChange(PhoneSetting.global("audio_safe_csd_next_warning"), csdWarning).takeIf { sdk >= 34 },
        SettingChange(PhoneSetting.global("safe_media_volume_enabled"), limitEnabled),
        SettingChange(PhoneSetting.global("audio_safe_volume_state"), state)
    )

    // --- Foreground Service Controls ---
    fun startArtCompilation() = sendServiceAction(BackgroundOperationService.ACTION_START_COMPILE, foreground = true)
    fun stopArtCompilation() = sendServiceAction(BackgroundOperationService.ACTION_STOP_COMPILE, foreground = false)
    fun startBatteryMonitoring() = sendServiceAction(BackgroundOperationService.ACTION_START_BATTERY_MONITOR, foreground = true)
    fun stopBatteryMonitoring() = sendServiceAction(BackgroundOperationService.ACTION_STOP_BATTERY_MONITOR, foreground = false)

    private fun sendServiceAction(action: String, foreground: Boolean) {
        val intent = Intent(application, BackgroundOperationService::class.java).apply {
            this.action = action
        }
        if (foreground) {
            application.startForegroundService(intent)
        } else {
            application.startService(intent)
        }
    }

    // --- Home Assistant Installer ---
    fun prepareHaSystem() {
        runner.run("Preparing system for Home Assistant...") { conn ->
            if (!conn.isInstalled(TERMUX)) return@run TERMUX_MISSING
            val termuxSteps = listOf(AppAction.ON_TOP, AppAction.BATTERY).map { appStep(Tool.HOME_ASSISTANT, TERMUX, "Termux", listOf(it)) }
            val problems = applyEach(conn, phantomProcessKillerOff(conn.sdkInt()) + termuxSteps)
            if (problems.isEmpty()) {
                "System preparation complete. Termux can keep running in the background."
            } else {
                "Some of this didn't work, so Android may still close Termux.\n${problems.joinToString("\n")}"
            }
        }
    }

    /**
     * Steps that turn off Android's phantom process killer, which kills apps such as Termux when they run many child processes.
     *
     * Android 12L and later honour a setting. Plain Android 12 only honours a device_config value that Google's servers
     * would overwrite, so on that version their updates are paused as well. Android 11 and older don't have the killer.
     */
    private fun phantomProcessKillerOff(sdk: Int): List<TweakStep> {
        if (sdk < Build.VERSION_CODES.S) return emptyList()
        val pausesSync = sdk == Build.VERSION_CODES.S
        return listOf(
            TweakStep(
                Tool.HOME_ASSISTANT,
                "Phantom process limit: none" + if (pausesSync) ", config updates paused" else "",
                listOfNotNull(
                    SettingChange(ConfigSyncPause, "persistent").takeIf { pausesSync },
                    SettingChange(PhoneSetting.deviceConfig("activity_manager", "max_phantom_processes"), "2147483647")
                )
            ),
            TweakStep(
                Tool.HOME_ASSISTANT,
                "Phantom process monitor: off",
                listOf(SettingChange(PhoneSetting.global("settings_enable_monitor_phantom_procs"), "false"))
            )
        )
    }

    /** Ends a pause of Google's config updates. Versions up to 1.6.1 left one behind on every Android version that has it. */
    fun resumeConfigUpdates() {
        runner.run("Turning Google's settings updates back on...") { conn ->
            if (conn.sdkInt() < Build.VERSION_CODES.S) return@run "Nothing to turn back on: 80bee can only pause these on Android 12 or newer."
            val step = TweakStep(Tool.HOME_ASSISTANT, "Google's settings updates: on", listOf(SettingChange(ConfigSyncPause, "none")))
            if (engine.apply(conn, step)) "Google's settings updates are on." else TweakEngine.NOT_CHANGED
        }
    }

    fun deployHomeAssistant() {
        runner.run("Checking Termux installation...") { conn ->
            if (!conn.isInstalled(TERMUX)) return@run TERMUX_MISSING

            val isShizuku = conn.isLocal
            runner.show("Generating installation script...")
            val setupScript = """
                #!/data/data/com.termux/files/usr/bin/bash
                echo "=== Starting Home Assistant Core installation ==="
                pkg update -y && pkg upgrade -y
                pkg install python rust libjpeg-turbo libffi binutils openssl -y
                pip install --upgrade pip
                pip install homeassistant
                echo "=== Home Assistant Core installation finished ==="
                echo "Run 'hass' command to start server."
            """.trimIndent()

            val scriptBytes = setupScript.toByteArray()
            conn.pushFile(scriptBytes.inputStream(), scriptBytes.size.toLong(), HA_SCRIPT_PATH)

            val verifyOut = conn.runShellCommand("chmod 644 $HA_SCRIPT_PATH && test -s $HA_SCRIPT_PATH && echo OK").trim()
            if (verifyOut != "OK") {
                return@run "Error: Failed to stage $HA_SCRIPT_PATH on target device."
            }

            runner.show("Launching Termux and running installer...")
            conn.runShellCommand("am start -n com.termux/com.termux.app.TermuxActivity")
            delay(2000)

            if (isShizuku) {
                runner.show("[Shizuku Guard] Keystroke injection may fail depending on OEM security settings. If it fails, open Termux and run: bash $HA_SCRIPT_PATH")
            }
            repeat(TERMUX_FOCUS_ATTEMPTS) {
                val typeOut = conn.runShellCommand(TYPE_HA_COMMAND_IF_TERMUX_FOCUSED).trim()
                if (typeOut.endsWith("TYPED")) {
                    return@run "Deployment commands sent! Check Termux on your device."
                }
                // No retry here: the text may already be in Termux even though Enter failed.
                if (typeOut.endsWith("REFUSED")) {
                    val reason = typeOut.removeSuffix("REFUSED").trim()
                    return@run "Error: Typing into Termux failed. Open Termux and run: bash $HA_SCRIPT_PATH\n\n$reason".trim()
                }
                delay(500)
            }
            "Error: Termux didn't come to the front, so nothing was typed. Open Termux and run: bash $HA_SCRIPT_PATH"
        }
    }

    companion object {
        const val DNS_MODE_KEY = "private_dns_mode"
        const val DNS_HOST_KEY = "private_dns_specifier"
        const val DNS_OFF = "off"
        const val DNS_AUTOMATIC = "opportunistic"
        const val DNS_HOSTNAME = "hostname"
        private val DNS_MODE = PhoneSetting.global(DNS_MODE_KEY)

        private val ANIMATION_SCALES =
            listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale").map(PhoneSetting::global)

        private const val TERMUX = "com.termux"
        private const val TERMUX_MISSING = "Error: Termux ($TERMUX) is not installed on the target device."

        // Termux can read this directory, but only the shell user can write to it, so no other app can swap the script.
        private const val HA_SCRIPT_PATH = "/data/local/tmp/setup_ha.sh"

        private const val TERMUX_FOCUS_ATTEMPTS = 10

        // Checks focus and types in one command, to leave as little time as possible for another window to take focus.
        private const val TYPE_HA_COMMAND_IF_TERMUX_FOCUSED =
            "if dumpsys window 2>/dev/null | grep -q 'mCurrentFocus=.* com\\.termux/'; then " +
                "{ input text 'bash%s$HA_SCRIPT_PATH' && input keyevent 66; } 2>&1 && echo TYPED || echo REFUSED; fi"

        private val STOCK_BLUETOOTH_PACKAGES = listOf(
            "com.android.bluetooth",
            "com.android.bluetoothmidiservice",
            "com.google.android.bluetooth"
        )

        private val SETTINGS_QUERIES = linkedMapOf(
            "dns_mode" to "settings get global $DNS_MODE_KEY",
            "dns_host" to "settings get global $DNS_HOST_KEY",
            "win_scale" to "settings get global window_animation_scale",
            "trans_scale" to "settings get global transition_animation_scale",
            "anim_scale" to "settings get global animator_duration_scale",
            "adaptive_battery" to "settings get global adaptive_battery_management_enabled"
        ) + PHONE_QUERIES

        // Dot-separated labels of letters, digits and hyphens, e.g. dns.quad9.net.
        private val PRIVATE_DNS_HOST_REGEX =
            Regex("^(?=.{1,253}$)([a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$")

        fun isValidPrivateDnsHost(host: String): Boolean = PRIVATE_DNS_HOST_REGEX.matches(host.trim())
    }
}
