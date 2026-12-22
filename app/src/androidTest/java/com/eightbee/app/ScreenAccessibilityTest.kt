package com.eightbee.app

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.eightbee.app.ui.AboutTab
import com.eightbee.app.ui.AudioModsScreen
import com.eightbee.app.ui.BluetoothRepairScreen
import com.eightbee.app.ui.BootManagerScreen
import com.eightbee.app.ui.DeviceDetectionScreen
import com.eightbee.app.ui.DnsToggleScreen
import com.eightbee.app.ui.HaInstallerScreen
import com.eightbee.app.ui.MainScaffold
import com.eightbee.app.ui.UiAdjustmentsScreen
import com.eightbee.app.ui.WorkingIndicator
import com.eightbee.app.ui.theme.EightBeeAppTheme
import org.junit.AfterClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Every screen from phase 9, at normal and at the largest font size, in light and dark. */
@RunWith(Parameterized::class)
class ScreenAccessibilityTest(private val fontScale: Float, private val dark: Boolean) {
    @get:Rule
    val compose = createComposeRule()

    private val application =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val viewModel by lazy { MainViewModel(application) }
    private val tweaks get() = viewModel.deviceTweaksController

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
    fun connections() {
        showConnections()
        compose.assertAccessibleToBottom()
    }

    @Test
    fun pairingDialogs() {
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
    fun privateDns() = checkTool { DnsToggleScreen(tweaks) {} }

    @Test
    fun homeAssistant() = checkTool { HaInstallerScreen(tweaks) {} }

    @Test
    fun uiAdjustments() = checkTool { UiAdjustmentsScreen(tweaks) {} }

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
        DeviceDetectionScreen(viewModel.shizukuManager, viewModel.otgManager, viewModel.wirelessController, {}, {})
    }

    private fun checkTool(screen: @Composable () -> Unit) {
        show(screen)
        compose.assertAccessibleToBottom()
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
