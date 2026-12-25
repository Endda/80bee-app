package com.eightbee.app

import android.app.Application
import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsToggleable
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.eightbee.app.connection.ConnectionState
import com.eightbee.app.features.ApkPart
import com.eightbee.app.features.AppAction
import com.eightbee.app.features.AppFiles
import com.eightbee.app.features.AppPermissionsState
import com.eightbee.app.features.AppPickerState
import com.eightbee.app.features.BackgroundOperationCoordinator
import com.eightbee.app.features.BootloaderWizardController
import com.eightbee.app.features.CheckAction
import com.eightbee.app.features.CheckFinding
import com.eightbee.app.features.CheckQuestion
import com.eightbee.app.features.CheckResult
import com.eightbee.app.features.ClearCachesState
import com.eightbee.app.features.ConfigSyncPause
import com.eightbee.app.features.DebloaterController
import com.eightbee.app.features.CustomColors
import com.eightbee.app.features.DefaultRole
import com.eightbee.app.features.FastbootCommandPolicy
import com.eightbee.app.features.KeepQuestion
import com.eightbee.app.features.NamedColor
import com.eightbee.app.features.NoUndoQuestion
import com.eightbee.app.features.PLAY_REPAIR_CHECKS
import com.eightbee.app.features.PRIVACY_CHECKS
import com.eightbee.app.features.PhoneApp
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PhoneCheckState
import com.eightbee.app.features.PhoneSetting
import com.eightbee.app.features.PrefsTweakStore
import com.eightbee.app.features.RoleState
import com.eightbee.app.features.SaveAppState
import com.eightbee.app.features.SavedTweak
import com.eightbee.app.features.ScreenDensity
import com.eightbee.app.features.PaletteStyle
import com.eightbee.app.features.ScreenRotation
import com.eightbee.app.features.SettingPageState
import com.eightbee.app.features.SettingValue
import com.eightbee.app.features.StatusBarIcon
import com.eightbee.app.features.StatusBarIcons
import com.eightbee.app.features.TweakStep
import com.eightbee.app.features.StorageSpace
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.USED_PHONE_CHECKS
import com.eightbee.app.features.UndoState
import com.eightbee.app.features.UndoStep
import com.eightbee.app.features.VisionControl
import com.eightbee.app.features.VisionOption
import com.eightbee.app.features.VisionReading
import com.eightbee.app.features.VisionState
import com.eightbee.app.features.queryKeyValues
import com.eightbee.app.ui.AboutTab
import com.eightbee.app.ui.AppPermissionsContent
import com.eightbee.app.ui.AppPickerContent
import com.eightbee.app.ui.AudioModsScreen
import com.eightbee.app.ui.BatteryDiagnosticScreen
import com.eightbee.app.ui.BatteryOptimizerScreen
import com.eightbee.app.ui.BluetoothRepairScreen
import com.eightbee.app.ui.BootManagerScreen
import com.eightbee.app.ui.BootloaderUtilitiesScreen
import com.eightbee.app.ui.BootloaderWizardBottomSheet
import com.eightbee.app.ui.BootloaderWizardContent
import com.eightbee.app.ui.ClearCachesContent
import com.eightbee.app.ui.DebloaterScreen
import com.eightbee.app.ui.CustomColorsContent
import com.eightbee.app.ui.DefaultAppsContent
import com.eightbee.app.ui.ForceRotationContent
import com.eightbee.app.ui.StatusBarIconsContent
import com.eightbee.app.ui.DeviceDetectionScreen
import com.eightbee.app.ui.DnsToggleScreen
import com.eightbee.app.ui.HaInstallerScreen
import com.eightbee.app.ui.KeepChangeDialog
import com.eightbee.app.ui.MainScaffold
import com.eightbee.app.ui.NoUndoDialog
import com.eightbee.app.ui.PhoneCheckContent
import com.eightbee.app.ui.PlayRepairContent
import com.eightbee.app.ui.PrivacyCheckContent
import com.eightbee.app.ui.SaveAppContent
import com.eightbee.app.ui.wrapLongNames
import com.eightbee.app.ui.PixelMagiskPatcherContent
import com.eightbee.app.ui.SideloadSheetContent
import com.eightbee.app.ui.UiAdjustmentsScreen
import com.eightbee.app.ui.UndoListContent
import com.eightbee.app.ui.VisionComfortContent
import com.eightbee.app.ui.WorkingIndicator
import com.eightbee.app.ui.theme.EightBeeAppTheme
import com.eightbee.app.features.BlockQuestion
import com.eightbee.app.features.BlockedApp
import com.eightbee.app.features.ClosingKind
import com.eightbee.app.features.Closings
import com.eightbee.app.features.DEVELOPER_CHECKS
import com.eightbee.app.features.WhyAppsCloseState
import com.eightbee.app.ui.BlockDialog
import com.eightbee.app.ui.DeveloperCheckScreen
import com.eightbee.app.ui.InternetBlockContent
import com.eightbee.app.ui.WhyAppsCloseContent
import java.time.LocalDateTime
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Every screen, at normal and at the largest font size, in light and dark. */
@RunWith(Parameterized::class)
class ScreenAccessibilityTest(private val fontScale: Float, private val dark: Boolean) {
    @get:Rule
    val compose = createComposeRule()

    private val application =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val viewModel by lazy { MainViewModel(application) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val engine = TweakEngine(PrefsTweakStore(InstrumentationRegistry.getInstrumentation().targetContext, "tweak_undo_test"))
    private val tweaks get() = viewModel.deviceTweaksController

    @After
    fun stopFakes() = scope.cancel()

    @Test
    fun home() {
        showDashboard()
        compose.assertAccessibleToBottom()
    }

    @Test
    fun activity() {
        showDashboard()
        compose.onNodeWithText(string(R.string.nav_activity)).performClick()
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.activity_undo)).performClick()
        compose.assertAccessible()
    }

    @Test
    fun undoList() {
        fun tweak(setting: PhoneSetting, old: SettingValue?, value: String?, time: Long) =
            SavedTweak(setting, old, value, pending = time == 3L, Tool.PRIVATE_DNS, "Private DNS: dns.quad9.net", time)

        fun step(vararg tweaks: SavedTweak) = UndoStep(tweaks[0].time, tweaks[0].label, tweaks[0].tool, tweaks.toList())
        val state = UndoState(
            steps = listOf(
                step(
                    tweak(PhoneSetting.global("private_dns_specifier"), SettingValue(null), "dns.quad9.net", 3),
                    tweak(PhoneSetting.global("private_dns_mode"), SettingValue(""), "hostname", 3)
                ),
                step(tweak(ScreenDensity, SettingValue("450"), null, 2)),
                step(tweak(ConfigSyncPause, null, "persistent", 1))
            ),
            result = "Put back: Animation speed: 0.5x"
        )
        val undone = mutableListOf<Long>()
        show { UndoListContent(state, enabled = true, onUndo = { steps -> undone += steps.map { it.time } }) }
        compose.assertAccessibleToBottom()
        compose.onNodeWithText(state.result!!).assert(isPoliteLiveRegion)
        // The last one's old value is unknown, so it has no button.
        compose.onAllNodesWithText(string(R.string.undo_step)).assertCountEquals(2)[1].performScrollTo().performClick()
        assertEquals(listOf(2L), undone)

        compose.onNodeWithText(string(R.string.undo_all)).performScrollTo().performClick()
        compose.assertAccessible()
        compose.onNode(hasText(string(R.string.undo_all)) and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf(2L, 3L, 2L), undone)
    }

    @Test
    fun about() {
        show { AboutTab() }
        val question = compose.onNodeWithText(string(R.string.about_faq_q1))
        question.assert(hasState(R.string.state_collapsed))
        question.performClick()
        question.assert(hasState(R.string.state_expanded))
        compose.assertAccessibleToBottom()
    }

    @Test
    fun noUndoQuestion() {
        show { NoUndoDialog(NoUndoQuestion("Private DNS: dns.quad9.net", canRead = false)) }
        compose.assertAccessible()
    }

    @Test
    fun connections() {
        showConnections()
        compose.assertAccessibleToBottom()
    }

    @Test
    fun pairingDialogs() {
        // Android 17 asks first, over the app
        if (Build.VERSION.SDK_INT >= 37) deviceShell("pm grant ${application.packageName} android.permission.ACCESS_LOCAL_NETWORK")
        showConnections()
        compose.onNodeWithText(string(R.string.action_pair_device)).performScrollTo().performClick()
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.action_use_pairing_code)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.wireless_pair_title)).assertIsDisplayed()
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.action_cancel)).performClick()
    }

    @Test
    fun audioMods() = checkTool { AudioModsScreen(tweaks) {} }

    @Test
    fun bluetoothRepair() = checkTool { BluetoothRepairScreen(tweaks) {} }

    @Test
    fun bootManager() = checkTool { BootManagerScreen(tweaks) {} }

    @Test
    fun privateDns() = checkTool { DnsToggleScreen(tweaks, isLocal = true) {} }

    @Test
    fun homeAssistant() = checkTool { HaInstallerScreen(tweaks) {} }

    @Test
    fun uiAdjustments() = checkTool { UiAdjustmentsScreen(tweaks) {} }

    @Test
    fun visionComfort() {
        val connection = FakeConnectionManager(shellResponder = ::deviceShell)
        val state = runBlocking { VisionReading(connection.queryKeyValues(VisionControl.QUERIES)) }
            .let { reading -> VisionControl.entries.associateWith { it.stateOn(reading) } }
        checkEach(emptyMap(), state) { VisionComfortContent(it, { _, _ -> }, {}, {}) }
    }

    @Test
    fun visionComfortControls() {
        val options = listOf(VisionOption("0", "Off"), VisionOption("12", "Red-green, green is weak"))
        val state = mapOf(
            VisionControl.COLOR_CORRECTION to VisionState("0", "Off", options),
            VisionControl.GRAYSCALE to VisionState("1", "On")
        )
        val changes = mutableListOf<Pair<VisionControl, String>>()
        show { VisionComfortContent(state, { control, value -> changes += control to value }, {}, {}) }
        compose.onNodeWithText(string(R.string.vision_correction_title)).performScrollTo().performClick()
        compose.onNode(hasText("Off") and hasAnyAncestor(isPopup())).assertIsSelected()
        compose.assertAccessible()
        compose.onNodeWithText("Red-green, green is weak").performClick()
        compose.onNodeWithText(string(R.string.vision_grayscale_title)).performScrollTo().assertIsOn().performClick()
        assertEquals(listOf(VisionControl.COLOR_CORRECTION to "12", VisionControl.GRAYSCALE to "0"), changes)
    }

    @Test
    fun usedPhoneCheck() {
        val connection = FakeConnectionManager(shellResponder = ::deviceShell)
        val controller = PhoneCheckController({ connection }, eagerRunner(scope, connection), engine, USED_PHONE_CHECKS, showUntested = true)
        controller.start()
        val onThisPhone = controller.state.value
        val oneOfEach = PhoneCheckState(
            "Done: 1 problem, 1 to look into, 1 couldn't be checked, 1 with nothing found.",
            USED_PHONE_CHECKS.zip(
                listOf(
                    CheckFinding(CheckResult.BAD, R.string.used_phone_accounts_locking, listOf(TextRes(R.string.check_named_format, listOf("Google", "1")))),
                    CheckFinding(CheckResult.WARN, R.string.used_phone_owner_profile, listOf(TextRes(R.string.used_phone_owner_profile_format, listOf(TextRes(R.string.used_phone_owner_unnamed))))),
                    CheckFinding(CheckResult.UNKNOWN, R.string.used_phone_payment_samsung),
                    CheckFinding(CheckResult.GOOD, R.string.used_phone_root_none)
                )
            )
        )
        checkEach(PhoneCheckState(), onThisPhone, oneOfEach) { state ->
            PhoneCheckContent(
                title = string(R.string.tool_used_phone_check_name),
                introTitle = string(R.string.used_phone_card_title),
                intro = string(R.string.used_phone_card_desc),
                state = state,
                enabled = true,
                onStart = {},
                onAction = { _, _ -> },
                onBack = {}
            )
        }
        compose.onNodeWithText("Controls a profile: an unnamed app").assertExists()
        compose.onNodeWithText(oneOfEach.status).assert(isPoliteLiveRegion)
    }

    @Test
    fun privacyCheck() {
        val connection = FakeConnectionManager(shellResponder = ::deviceShell)
        val controller = PhoneCheckController({ connection }, eagerRunner(scope, connection), engine, PRIVACY_CHECKS)
        controller.start()
        val pressed = mutableListOf<CheckAction>()
        val screen = PRIVACY_CHECKS.single { it.titleRes == R.string.privacy_screen_title }
        val app = "com.example.accessibility.screenreader"
        val turnOff = CheckAction(
            TextRes(R.string.privacy_access_off_format, listOf(app)),
            CheckQuestion(
                TextRes(R.string.privacy_screen_off_title_format, listOf(app)),
                TextRes(R.string.privacy_access_off_message_format, listOf(TextRes(R.string.privacy_screen_off_warning)))
            )
        ) { _, _ -> "" }
        val withButton = PhoneCheckState(
            "Done", listOf(screen to CheckFinding(CheckResult.WARN, R.string.privacy_screen_found, actions = listOf(turnOff)))
        )
        checkEach(PhoneCheckState(), controller.state.value, withButton) { state ->
            PrivacyCheckContent(state, enabled = true, onStart = {}, onAction = { _, action -> pressed += action }, onBack = {})
        }

        // It asks first
        fun pressTurnOff() = compose.onNodeWithText("Turn off for $app".wrapLongNames()).performScrollTo().performClick()
        pressTurnOff()
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.action_cancel)).performClick()
        assertEquals(emptyList<CheckAction>(), pressed)
        pressTurnOff()
        compose.onNodeWithText(string(R.string.check_turn_off)).performClick()
        assertEquals(listOf(turnOff), pressed)
    }

    @Test
    fun keepChangeQuestion() {
        show { KeepChangeDialog(KeepQuestion()) }
        compose.assertAccessible()
    }

    private val tasker = PhoneApp("net.dinglisch.android.taskerm", "Tasker", TextRes(R.string.known_app_tasker))

    @Test
    fun appPicker() {
        val apps = listOf(tasker) + (1..12).map { PhoneApp("com.example.reader$it", "Example Reader $it") }
        val picked = mutableListOf<PhoneApp>()
        checkEach(AppPickerState(), AppPickerState(problem = "The list of apps couldn't be read."), AppPickerState(apps)) { state ->
            AppPickerContent(
                title = string(R.string.tool_app_permissions_name),
                introTitle = string(R.string.app_permissions_card_title),
                intro = string(R.string.app_permissions_card_desc),
                state = state,
                onIncludeSystem = {},
                onPick = { picked += it },
                onBack = {}
            )
        }
        val list = compose.onAllNodes(hasScrollToIndexAction()).onFirst()
        list.performScrollToIndex(0)
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("task")
        compose.onNodeWithText("1 app").assert(isPoliteLiveRegion)
        list.performScrollToIndex(1)
        compose.onNodeWithText("Tasker").performClick()
        assertEquals(listOf(tasker), picked)
    }

    @Test
    fun appPermissions() {
        val changes = mutableListOf<Pair<List<AppAction>, Boolean>>()
        val everything = AppPermissionsState(tasker, AppAction.entries.associateWith { it == AppAction.BACKGROUND }, "Tasker: Read system reports, off.")
        checkEach(
            AppPermissionsState(tasker, status = "Reading what this app may do..."),
            AppPermissionsState(tasker, mapOf(AppAction.BATTERY to false)),
            everything
        ) { state -> AppPermissionsContent(state, enabled = true, onChange = { actions, on -> changes += actions.toList() to on }, onBack = {}) }
        compose.onNodeWithText(everything.status).assert(isPoliteLiveRegion)

        fun press(id: Int) = compose.onNodeWithText(string(id)).performScrollTo().performClick()
        press(R.string.app_action_background_title)
        // Special permissions are asked about first
        press(R.string.app_action_settings_title)
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.action_cancel)).performClick()
        press(R.string.app_special_all)
        compose.onNodeWithText("Let Tasker have 2 special permissions?").assertIsDisplayed()
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.app_special_allow)).performClick()
        assertEquals(
            listOf(listOf(AppAction.BACKGROUND) to false, listOf(AppAction.PROTECTED_SETTINGS, AppAction.SYSTEM_REPORTS) to true),
            changes
        )
    }

    @Test
    fun defaultApps() {
        val chrome = PhoneApp("com.android.chrome", "Chrome")
        val other = PhoneApp("com.example.browser.with.a.long.name", "Example Browser")
        val roles = DefaultRole.entries.map { RoleState(it, chrome.takeIf { _ -> !it.canBeNone }, listOf(chrome, other)) }
        val single = listOf(RoleState(DefaultRole.HOME, chrome, listOf(chrome)))
        val chosen = mutableListOf<TweakStep>()
        checkEach(
            SettingPageState(status = "Reading the default apps..."), SettingPageState(single), SettingPageState(roles, "Browser: Chrome.")
        ) { state -> DefaultAppsContent(state, enabled = true, onChange = { chosen += it }, onBack = {}) }
        compose.onNodeWithText("Browser: Chrome.").assert(isPoliteLiveRegion)

        fun pick(role: DefaultRole) {
            compose.onNodeWithText(string(role.descriptionRes)).performScrollTo().performClick()
            compose.assertAccessible()
            compose.onNodeWithText("Example Browser").performClick()
        }
        pick(DefaultRole.BROWSER)
        // An app that would see private things is asked about first
        pick(DefaultRole.SMS)
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.action_cancel)).performClick()
        fun step(role: DefaultRole) = roles.single { it.role == role }.step(other)
        assertEquals(listOf(step(DefaultRole.BROWSER)), chosen)
        pick(DefaultRole.SMS)
        compose.onNodeWithText(string(R.string.default_apps_use)).performClick()
        assertEquals(step(DefaultRole.SMS), chosen.last())
    }

    @Test
    fun statusBarIcons() {
        val icons = StatusBarIcons(listOf("rotate", "headset"), sdk = 36)
        val changes = mutableListOf<TweakStep>()
        checkEach(SettingPageState(status = "Reading the status bar icons..."), SettingPageState(icons, "NFC icon: shown.")) { state ->
            StatusBarIconsContent(state, enabled = true, onChange = { changes += it }, onBack = {})
        }
        compose.onNodeWithText("NFC icon: shown.").assert(isPoliteLiveRegion)
        compose.onNodeWithText(string(R.string.status_icon_headset)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.status_icon_clock)).performScrollTo().performClick()
        assertEquals(listOf(icons.step(StatusBarIcon.HEADSET, show = true), icons.step(StatusBarIcon.CLOCK, show = false)), changes)
    }

    @Test
    fun customColors() {
        val colors = CustomColors(null)
        val changes = mutableListOf<TweakStep>()
        checkEach(SettingPageState(status = "Needs Android 12 or newer."), SettingPageState(colors)) { state ->
            CustomColorsContent(state, enabled = true, onChange = { changes += it }, onBack = {})
        }

        fun use() = compose.onNodeWithText(string(R.string.colors_use)).performScrollTo()
        val code = compose.onNode(hasSetTextAction())
        code.performScrollTo().performTextReplacement("#12xyz")
        compose.assertAccessible()
        use().assertIsNotEnabled()
        code.performScrollTo().performTextReplacement("#12abcdef")
        use().performClick()
        compose.onNodeWithText(string(R.string.colors_color_desc)).performScrollTo().performClick()
        compose.assertAccessible()
        compose.onNodeWithText(NamedColor.TEAL.label).performClick()
        compose.onNodeWithText(string(R.string.colors_style_desc)).performScrollTo().performClick()
        compose.onNodeWithText(PaletteStyle.RAINBOW.label).performClick()
        use().performClick()
        compose.onNodeWithText(string(R.string.colors_use_wallpaper)).performScrollTo().performClick()
        assertEquals(
            listOf(colors.step("12ABCD", PaletteStyle.TONAL_SPOT), colors.step(NamedColor.TEAL.hex, PaletteStyle.RAINBOW), colors.wallpaperStep()),
            changes
        )
    }

    @Test
    fun forceRotation() {
        val old = ScreenRotation(direction = 2, isSideways = false, turnsEveryApp = null)
        val new = ScreenRotation(direction = null, isSideways = false, turnsEveryApp = true, fixed = "default")
        val changes = mutableListOf<TweakStep>()
        checkEach(SettingPageState(old), SettingPageState(new, "Turn every app: on.")) { state ->
            ForceRotationContent(state, enabled = true, onChange = { changes += it }, onBack = {})
        }
        compose.onNodeWithText(string(R.string.rotation_direction_title)).performScrollTo().performClick()
        compose.assertAccessible()
        compose.onNodeWithText("Landscape").performClick()
        compose.onNodeWithText(string(R.string.rotation_apps_title)).performScrollTo().performClick()
        assertEquals(listOf(new.directionStep(1), new.everyAppStep(false)), changes)
    }

    @Test
    fun saveApp() {
        val split = AppFiles("4.92.26.1020425048", listOf(ApkPart("/data/app/base.apk", 22_215_562), ApkPart("/data/app/split.apk", 270_546)))
        val saved = mutableListOf<AppFiles>()
        checkEach(
            SaveAppState(tasker, status = "Reading the app..."),
            SaveAppState(tasker, split, percent = 40, status = "Copying Tasker. Keep the phone connected and 80bee open..."),
            SaveAppState(tasker, split, status = "Tasker is saved.")
        ) { state -> SaveAppContent(state, enabled = state.percent == null, onSave = { saved += it }, onBack = {}) }
        compose.onNodeWithText("Tasker is saved.").assert(isPoliteLiveRegion)
        compose.onNodeWithText(string(R.string.save_app_button)).performScrollTo().performClick()
        assertEquals(listOf(split), saved)
    }

    @Test
    fun clearCaches() {
        var cleared = 0
        checkEach(
            ClearCachesState(),
            ClearCachesState(StorageSpace(16_729_985_024, 8_858_599_424), "Done: 205 MB freed.")
        ) { state -> ClearCachesContent(state, enabled = true, onClear = { cleared++ }, onBack = {}) }
        compose.onNodeWithText("Done: 205 MB freed.").assert(isPoliteLiveRegion)
        compose.onNodeWithText(string(R.string.clear_caches_button)).performScrollTo().performClick()
        assertEquals(1, cleared)
    }

    @Test
    fun playRepair() {
        val connection = FakeConnectionManager(shellResponder = ::deviceShell)
        val controller = PhoneCheckController({ connection }, eagerRunner(scope, connection), engine, PLAY_REPAIR_CHECKS)
        controller.start()
        val (check, healthy) = controller.state.value.findings.single()
        assertEquals(CheckResult.GOOD, healthy.result)
        val pressed = mutableListOf<CheckAction>()
        var opened = 0
        checkEach(PhoneCheckState(), PhoneCheckState("Done", listOf(check to healthy))) { state ->
            PlayRepairContent(
                state, enabled = true, onStart = {}, onAction = { _, action -> pressed += action }, onOpenClearCaches = { opened++ }, onBack = {}
            )
        }
        compose.onNodeWithText(string(R.string.play_repair_caches_open)).performScrollTo().performClick()
        assertEquals(1, opened)
        compose.onNodeWithText(string(R.string.play_repair_clear)).performScrollTo().performClick()
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.play_repair_clear_confirm)).performClick()
        assertEquals(healthy.actions, pressed)
    }

    @Test
    fun whyAppsClose() {
        val closings = ClosingKind.entries.mapIndexed { i, kind -> Closings(kind, times = i + 1, LocalDateTime.of(2026, 12, 23, 10, 27)) }
        val opened = mutableListOf<Screen>()
        var refreshed = 0
        checkEach(
            WhyAppsCloseState(tasker),
            WhyAppsCloseState(tasker, problem = "The phone didn't give its whole record. Try again."),
            WhyAppsCloseState(tasker, record = emptyMap()),
            WhyAppsCloseState(tasker, record = mapOf(tasker.packageName to closings))
        ) { state -> WhyAppsCloseContent(state, onRefresh = { refreshed++ }, onOpen = { opened += it }, onBack = {}) }
        compose.onNodeWithText(string(R.string.closings_refresh)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.closings_open_permissions)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.closings_open_developer)).performScrollTo().performClick()
        assertEquals(1, refreshed)
        assertEquals(listOf(Screen.AppPermissions, Screen.DeveloperCheck), opened)
    }

    @Test
    fun developerCheck() {
        val connection = FakeConnectionManager(shellResponder = ::deviceShell)
        val controller = PhoneCheckController({ connection }, eagerRunner(scope, connection), engine, DEVELOPER_CHECKS)
        controller.start()
        compose.waitUntil(20_000) { controller.state.value.findings.isNotEmpty() }
        checkTool { DeveloperCheckScreen(controller, connection, isExecuting = false, onBack = {}) }
        compose.onNodeWithText(controller.state.value.status).assert(isPoliteLiveRegion)
    }

    @Test
    fun internetBlock() {
        val on = BlockedApp("com.example.game.with.a.long.name", "Example Game", isOn = true)
        val ended = BlockedApp(tasker.packageName, tasker.name, isOn = false)
        val unblocked = mutableListOf<List<BlockedApp>>()
        var again = 0
        checkEach(
            SettingPageState(status = "Reading the blocked apps..."),
            SettingPageState(emptyList()),
            SettingPageState(listOf(on, ended), "Tasker: internet blocked.")
        ) { state ->
            InternetBlockContent(
                state, AppPickerState(listOf(tasker)), enabled = true, onIncludeSystem = {}, onPick = {},
                onUnblock = { unblocked += it }, onBlockAgain = { again++ }, onBack = {}
            )
        }
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(0)
        compose.onNodeWithText("Tasker: internet blocked.").performScrollTo().assert(isPoliteLiveRegion)
        compose.onNodeWithText(string(R.string.block_again)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.block_leave)).performScrollTo().performClick()
        compose.onNodeWithContentDescription("${string(R.string.block_unblock)} ${on.name}").performScrollTo().performClick()
        assertEquals(1, again)
        assertEquals(listOf(listOf(ended), listOf(on)), unblocked)
    }

    @Test
    fun internetBlockQuestion() {
        var confirmed = 0
        show { BlockDialog(BlockQuestion(tasker, listOf("com.example.first.shared", "com.example.second.shared")), { confirmed++ }, {}) }
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.block_confirm)).performClick()
        assertEquals(1, confirmed)
    }

    @Test
    fun debloater() {
        val packages = listOf(
            PresetPkg("com.example.mail", "Example Mail", 1, "Reads your mail.", ""),
            PresetPkg("com.example.keyboard", "Example Keyboard", 1, "The default keyboard.", "You may be unable to type.")
        )
        val connection = FakeConnectionManager(shellResponder = { command ->
            when (command) {
                "pm list packages --user 0" -> packages.joinToString("\n") { "package:${it.id}" }
                "pm list packages --user 0 -d" -> "package:com.example.mail"
                else -> ""
            }
        })
        val controller = DebloaterController(
            loadUltimateDb = { emptyMap() },
            loadDegoogleDb = { packages },
            loadSamsungDb = { emptyList() },
            openOutputStream = { null },
            readUriText = { "" },
            runner = eagerRunner(scope, connection)
        )
        show { DebloaterScreen(controller, connection) {} }
        compose.assertAccessibleToBottom()

        openDebloaterTab(R.string.debloater_tab_google)
        controller.scanDegoogle(1)
        compose.assertAccessibleToBottom()

        compose.onNodeWithText("Example Keyboard", substring = true).assertIsToggleable().performClick().assertIsOn()
        compose.onNodeWithText(string(R.string.debloater_disable)).performClick()
        compose.onNodeWithText(string(R.string.debloater_confirm_disable_title)).assertIsDisplayed()
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.action_cancel)).performClick()

        openDebloaterTab(R.string.debloater_tab_restore)
        controller.importSnapshot { "not a snapshot" }
        compose.assertAccessibleToBottom()
    }

    @Test
    fun sideloadSteps() {
        val ready = SideloadState.ConfigReady(
            appLabel = "Example Mail",
            packageName = "com.example.mail",
            versionName = "12.4.1",
            appIcon = null,
            totalSize = 48_000_000,
            apkFiles = listOf(File("base.apk"), File("split.apk")),
            isArchive = true,
            archiveName = "mail.apks",
            targetDeviceSdk = 36
        )
        checkEach(
            SideloadState.CopyingAndParsing,
            ready,
            ready.copy(isFromOtherApp = true),
            SideloadState.Installing(InstallStep.STREAM_APKS, setOf(InstallStep.CHECK_CONNECTION), "File 1 of 2"),
            SideloadState.Success("Example Mail"),
            SideloadState.Error("INSTALL_FAILED_VERSION_DOWNGRADE", InstallStep.COMMIT_INSTALL)
        ) { SideloadSheetContent(it, { _, _ -> }, {}) }
    }

    @Test
    fun sideloadAdvancedOptions() {
        val ready = SideloadState.ConfigReady("Example", "com.example", "1.0", null, 1_000, emptyList(), false, "")
        show { SideloadSheetContent(ready, { _, _ -> }, {}) }
        val toggle = compose.onNodeWithText(string(R.string.sideload_advanced_options))
        toggle.performScrollTo().assert(hasState(R.string.state_collapsed))
        toggle.performClick().assert(hasState(R.string.state_expanded))
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.sideload_opt_downgrade_title), substring = true)
            .performScrollTo().performClick().assertIsOn()
        compose.assertAccessible()
    }

    @Test
    fun batteryDiagnostic() {
        val battery = BackgroundOperationCoordinator()
        show { BatteryDiagnosticScreen(tweaks, battery) {} }
        compose.assertAccessibleToBottom()
        battery.connectionManager = FakeConnectionManager(shellResponder = {
            "Current Battery Service state:\n  AC powered: true\n  health: 2\n  level: 87\n  voltage: 4231\n  temperature: 291"
        })
        battery.startBatteryMonitor(scope)
        compose.waitUntil { battery.batteryTelemetry.value.contains("level") }
        compose.assertAccessibleToBottom()
        battery.stopBatteryMonitor()
    }

    @Test
    fun batteryOptimizer() = checkTool {
        BatteryOptimizerScreen(
            tweaks, viewModel.batteryOptimizerController, BackgroundOperationCoordinator(), activeConnection = null
        ) {}
    }

    @Test
    fun bootloaderTools() {
        val connection = FakeConnectionManager(initialConnectionState = ConnectionState.FastbootConnected)
        val controller = BootloaderWizardController(scope, { connection }, {})
        show { BootloaderUtilitiesScreen(controller, connection) {} }
        compose.assertAccessibleToBottom()

        val action = FastbootCommandPolicy.CURATED_UTILITY_ACTIONS.first { it.requiresConfirmation }
        val run = application.getString(R.string.bootloader_tools_cd_run_format, string(action.titleRes))
        compose.onNodeWithContentDescription(run).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.bootloader_tools_confirm_title)).assertIsDisplayed()
        compose.assertAccessible()
        compose.onNodeWithText(string(R.string.action_cancel)).performClick()
    }

    @Test
    fun bootloaderToolsWithoutUsb() = checkTool {
        BootloaderUtilitiesScreen(viewModel.bootloaderWizardController, activeConnection = null) {}
    }

    @Test
    fun bootloaderWizardSteps() {
        val command = "flashing unlock"
        checkEach(
            BootloaderWizardState.ConfirmingWarnings(isUnlock = true),
            BootloaderWizardState.ConfirmingWarnings(isUnlock = false),
            BootloaderWizardState.Rebooting(isUnlock = true),
            BootloaderWizardState.WaitingForFastboot(isUnlock = true),
            BootloaderWizardState.CommandSelection(isUnlock = true, listOf(command, "oem unlock")),
            BootloaderWizardState.ConfirmingExecution(isUnlock = false, command),
            BootloaderWizardState.ExecutingCommand(isUnlock = true, command),
            BootloaderWizardState.PhysicalConfirmationPrompt(isUnlock = true, command, ""),
            BootloaderWizardState.Finished(isUnlock = true, success = true, ""),
            BootloaderWizardState.Finished(isUnlock = true, success = false, "The phone refused the command.")
        ) { BootloaderWizardContent(it, viewModel.bootloaderWizardController) {} }
    }

    @Test
    fun bootloaderCustomCommand() {
        val state = BootloaderWizardState.CommandSelection(isUnlock = true, listOf("flashing unlock"))
        show { BootloaderWizardContent(state, viewModel.bootloaderWizardController) {} }
        compose.onNodeWithText(string(R.string.wizard_custom_command_title), substring = true)
            .performScrollTo().performClick().assertIsSelected()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("erase userdata")
        compose.assertAccessibleToBottom()
    }

    @Test
    fun bootloaderWizardSheet() {
        val controller = BootloaderWizardController(scope, { FakeConnectionManager() }, {})
        controller.start(isUnlock = true)
        show { BootloaderWizardBottomSheet(controller, activeConnection = null) {} }
        compose.onNodeWithText(string(R.string.wizard_warn_backup)).performScrollTo().performClick().assertIsOn()
        compose.assertAccessible()
    }

    @Test
    fun magiskPatcherSteps() {
        val device = MagiskDeviceData(
            codename = "cheetah", buildId = "BP1A.250505.005", apiLevel = 36, previewSdk = 0, isBeta = true,
            abi = "arm64-v8a", oemAllowed = false, currentSlot = "_a", isUnlocked = false, targetPartition = "init_boot"
        )
        val logs = LogLevel.entries.map { LogEntry(it, "Example log line") }
        val start = PixelMagiskPatcherState(isActive = true)
        val file = File("boot.img")
        checkEach(
            start,
            start.copy(reconPhase = ReconPhase.InProgress),
            start.copy(reconPhase = ReconPhase.Failed("")),
            start.copy(reconPhase = ReconPhase.Succeeded, deviceData = device),
            start.copy(currentStep = 2, deviceData = device),
            start.copy(
                currentStep = 2, firmwarePhase = FirmwarePhase.Loaded, bootFile = file,
                bootFileName = "init_boot.img", bootFileSize = "8 MB", imageWarning = "Check the build number."
            ),
            start.copy(currentStep = 2, firmwarePhase = FirmwarePhase.Failed("No boot image in this file.")),
            start.copy(currentStep = 3),
            start.copy(currentStep = 3, magiskExtractPhase = MagiskExtractPhase.InProgress(0.4f), extractLogs = logs),
            start.copy(currentStep = 3, magiskExtractPhase = MagiskExtractPhase.Failed("Not signed by Magisk.")),
            start.copy(currentStep = 4, bootFile = file, magiskApkFile = file, patchLogs = logs),
            start.copy(currentStep = 4, patchPhase = PatchPhase.InProgress(0.5f, "Pushing Magisk binaries...")),
            start.copy(currentStep = 4, patchPhase = PatchPhase.Succeeded, patchedFile = file),
            start.copy(currentStep = 4, patchPhase = PatchPhase.Failed("The phone ran out of space."), patchLogs = logs),
            start.copy(currentStep = 5, showUnlockWarning = true),
            start.copy(currentStep = 5, flashPhase = FlashPhase.RebootSent),
            start.copy(currentStep = 5, flashPhase = FlashPhase.FastbootReady, isFastbootConnected = true, patchLogs = logs),
            start.copy(currentStep = 5, flashPhase = FlashPhase.Failed("The phone refused the image.")),
            start.copy(currentStep = 6)
        ) { PixelMagiskPatcherContent(it, viewModel.magiskPatcherController, supportsFastboot = true) {} }
    }

    @Test
    fun workingIndicatorSpeaksStartAndFinish() {
        var working by mutableStateOf(false)
        show { WorkingIndicator(working) }
        compose.onNodeWithContentDescription(string(R.string.status_ready)).assert(isPoliteLiveRegion)
        working = true
        compose.onNodeWithContentDescription(string(R.string.status_working)).assert(isPoliteLiveRegion)
        working = false
        compose.onNodeWithContentDescription(string(R.string.status_ready)).assert(isPoliteLiveRegion)
    }

    private fun showDashboard() {
        viewModel.setActiveConnection(viewModel.shizukuManager)
        show { MainScaffold(viewModel) {} }
    }

    private fun showConnections() = show {
        DeviceDetectionScreen(viewModel.shizukuManager, viewModel.otgManager, viewModel.wirelessController, {}, hasWaitingApk = true, {}, {})
    }

    private fun checkTool(screen: @Composable () -> Unit) {
        show(screen)
        compose.assertAccessibleToBottom()
    }

    /** Shows [screen] in each of [states] in turn, starting each one from the top. */
    private fun <T> checkEach(vararg states: T, screen: @Composable (T) -> Unit) {
        var index by mutableIntStateOf(0)
        show { key(index) { screen(states[index]) } }
        states.indices.forEach {
            index = it
            try {
                compose.assertAccessibleToBottom()
            } catch (e: AssertionError) {
                throw AssertionError("In ${states[it]}:\n${e.message}", e)
            }
        }
    }

    private fun openDebloaterTab(label: Int) {
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasText(string(label)))
        compose.onNodeWithText(string(label)).performScrollTo().performClick()
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        check(LocalDensity.current.fontScale == fontScale) { "Not running at font scale $fontScale" }
        EightBeeAppTheme(darkTheme = dark) {
            Surface(color = MaterialTheme.colorScheme.background, content = content)
        }
    }

    private fun string(id: Int) = application.getString(id)

    private fun hasState(id: Int) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(id))

    private val isPoliteLiveRegion =
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "font {0}, dark {1}")
        fun configurations() = listOf(arrayOf<Any>(1f, false), arrayOf<Any>(2f, true))

        @JvmStatic
        @Parameterized.BeforeParam
        @Suppress("UNUSED_PARAMETER") // JUnit passes every parameter.
        fun setFontScale(fontScale: Float, dark: Boolean) = DeviceFontScale.set(fontScale)

        @JvmStatic
        @AfterClass
        fun restoreFontScale() = DeviceFontScale.restore()
    }
}
