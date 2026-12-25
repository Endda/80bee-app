package com.eightbee.app

import android.app.Application
import android.content.Context
import android.hardware.usb.UsbManager
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.eightbee.app.connection.AdbServiceDiscovery
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.connection.ConnectionState
import com.eightbee.app.connection.OtgConnectionManager
import com.eightbee.app.connection.ShizukuConnectionManager
import com.eightbee.app.connection.WirelessConnectionManager
import com.eightbee.app.features.AppPermissionsController
import com.eightbee.app.features.BackgroundOperationCoordinator
import com.eightbee.app.features.BatteryOptimizerController
import com.eightbee.app.features.BootloaderWizardController
import com.eightbee.app.features.ClearCachesController
import com.eightbee.app.features.CommandRunner
import com.eightbee.app.features.DebloaterController
import com.eightbee.app.features.CustomColors
import com.eightbee.app.features.DEVELOPER_CHECKS
import com.eightbee.app.features.InternetBlockController
import com.eightbee.app.features.ScreenRotation
import com.eightbee.app.features.SettingPageController
import com.eightbee.app.features.StatusBarIcons
import com.eightbee.app.features.WhyAppsCloseController
import com.eightbee.app.features.readDefaultApps
import com.eightbee.app.features.DeviceTweaksController
import com.eightbee.app.features.MagiskPatcherController
import com.eightbee.app.features.PLAY_REPAIR_CHECKS
import com.eightbee.app.features.PRIVACY_CHECKS
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PrefsTweakStore
import com.eightbee.app.features.PrefsWirelessTargetStore
import com.eightbee.app.features.SaveAppController
import com.eightbee.app.features.SideloadController
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.UndoController
import com.eightbee.app.features.USED_PHONE_CHECKS
import com.eightbee.app.features.VisionComfortController
import com.eightbee.app.features.WirelessController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val shizukuManager = ShizukuConnectionManager(application)
    val otgManager = OtgConnectionManager(
        application.applicationContext,
        application.getSystemService(Context.USB_SERVICE) as UsbManager
    )
    val wirelessManager = WirelessConnectionManager(application.applicationContext)

    private val _activeConnection = MutableStateFlow<ConnectionManager?>(null)
    val activeConnection: StateFlow<ConnectionManager?> = _activeConnection.asStateFlow()

    private val commandRunner = CommandRunner(
        viewModelScope,
        connectionProvider = { _activeConnection.value },
        lock = (application as EightBeeApplication).commandLock
    )
    val output: StateFlow<String> = commandRunner.output
    val isExecuting: StateFlow<Boolean> = commandRunner.isExecuting
    val snackbarEvents: SharedFlow<String> = commandRunner.snackbarEvents

    // Navigation State
    private val _currentScreen = MutableStateFlow(Screen.Dashboard)
    val currentScreen: StateFlow<Screen> = _currentScreen.asStateFlow()
    private val navStack = mutableListOf(Screen.Dashboard)

    val backgroundOperations: BackgroundOperationCoordinator =
        (application as EightBeeApplication).backgroundOperations

    val tweakEngine = TweakEngine(PrefsTweakStore(application.applicationContext))

    val deviceTweaksController = DeviceTweaksController(
        application = application,
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        engine = tweakEngine
    )

    val debloaterController = DebloaterController(
        application = application,
        runner = commandRunner
    )

    val appPermissionsController = AppPermissionsController(
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        engine = tweakEngine,
        loadDatabase = { PackageDatabase.loadUltimateDb(application) }
    )

    val defaultAppsController = settingPage("the default apps") { conn ->
        readDefaultApps(conn, PackageDatabase.loadUltimateDb(application))
    }
    val statusBarIconsController = settingPage("the status bar icons", StatusBarIcons::read)
    val customColorsController = settingPage("the colors", CustomColors::read)
    val screenRotationController = settingPage("the screen rotation", ScreenRotation::read)

    val saveAppController = SaveAppController(
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        loadDatabase = { PackageDatabase.loadUltimateDb(application) }
    )

    val clearCachesController = ClearCachesController(
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value },
        runner = commandRunner
    )

    val batteryOptimizerController = BatteryOptimizerController(
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        engine = tweakEngine
    )

    val visionComfortController = VisionComfortController(
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        engine = tweakEngine
    )

    val usedPhoneCheck = PhoneCheckController(
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        engine = tweakEngine,
        checks = USED_PHONE_CHECKS
    )

    val privacyCheck = PhoneCheckController(
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        engine = tweakEngine,
        checks = PRIVACY_CHECKS
    )

    val playRepair = PhoneCheckController(
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        engine = tweakEngine,
        checks = PLAY_REPAIR_CHECKS
    )

    val developerCheck = PhoneCheckController(
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        engine = tweakEngine,
        checks = DEVELOPER_CHECKS
    )

    val whyAppsCloseController = WhyAppsCloseController(
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value },
        loadDatabase = { PackageDatabase.loadUltimateDb(application) }
    )

    val internetBlockController = InternetBlockController(
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        engine = tweakEngine,
        loadDatabase = { PackageDatabase.loadUltimateDb(application) }
    )

    val undoController = UndoController(
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value },
        runner = commandRunner,
        engine = tweakEngine,
        onUndone = {
            deviceTweaksController.refreshSettings()
            internetBlockController.refresh() // Home may be offering to block an app again
        }
    )

    val bootloaderWizardController = BootloaderWizardController(
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value },
        onOutput = commandRunner::show
    )

    val sideloadController = SideloadController(
        application = application,
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value }
    )

    private val _waitingApk = MutableStateFlow<Uri?>(null)

    /** An APK from another app, to be loaded once a phone is connected. */
    val waitingApk: StateFlow<Uri?> = _waitingApk.asStateFlow()

    val magiskPatcherController = MagiskPatcherController(
        application = application,
        scope = viewModelScope,
        connectionProvider = { _activeConnection.value }
    )

    private val adbServiceDiscovery = AdbServiceDiscovery(application.applicationContext)

    val wirelessController = WirelessController(
        scope = viewModelScope,
        manager = wirelessManager,
        store = PrefsWirelessTargetStore(application.applicationContext),
        findConnectPort = adbServiceDiscovery::findConnectPort,
        findPairingService = adbServiceDiscovery::findPairingService,
        onConnected = { setActiveConnection(wirelessManager) }
    )

    init {
        shizukuManager.startListening()
        viewModelScope.launch {
            activeConnection.collectLatest { conn ->
                deviceTweaksController.forgetDevice()
                undoController.onConnectionChanged()
                forgetPhone()
                conn?.connectionState?.collect { state ->
                    magiskPatcherController.onConnectionStateChanged(state)
                    deviceTweaksController.onConnectionStateChanged(state)
                    undoController.onConnectionChanged()
                    forgetPhone()
                    // A dropped wireless link can't come back by itself (unlike OTG), so leave the dashboard.
                    if (conn === wirelessManager && state == ConnectionState.Disconnected) {
                        setActiveConnection(null)
                    }
                }
            }
        }
    }

    private fun <T : Any> settingPage(what: String, read: suspend (ConnectionManager) -> T) =
        SettingPageController(viewModelScope, { _activeConnection.value }, commandRunner, tweakEngine, what, read = read)

    /** Drops what the tools read, which may be another phone's. */
    private fun forgetPhone() {
        appPermissionsController.onConnectionChanged()
        listOf(defaultAppsController, statusBarIconsController, customColorsController, screenRotationController)
            .forEach { it.onConnectionChanged() }
        saveAppController.onConnectionChanged()
        clearCachesController.onConnectionChanged()
        usedPhoneCheck.onConnectionChanged()
        playRepair.onConnectionChanged()
        privacyCheck.onConnectionChanged()
        developerCheck.onConnectionChanged()
        whyAppsCloseController.onConnectionChanged()
        internetBlockController.onConnectionChanged()
    }

    override fun onCleared() {
        shizukuManager.close()
        otgManager.close()
        wirelessManager.close()
        val activeCoordinatorConn = backgroundOperations.connectionManager
        if (activeCoordinatorConn === otgManager || activeCoordinatorConn === wirelessManager ||
            activeCoordinatorConn === _activeConnection.value
        ) {
            backgroundOperations.connectionManager = null
        }
    }

    fun navigateTo(screen: Screen) {
        if (navStack.lastOrNull() != screen) {
            navStack.add(screen)
            _currentScreen.value = screen
        }
    }

    fun navigateBack(): Boolean {
        if (navStack.size > 1) {
            navStack.removeAt(navStack.lastIndex)
            _currentScreen.value = navStack.last()
            return true
        }
        return false
    }

    fun resetNavigation() {
        navStack.clear()
        navStack.add(Screen.Dashboard)
        _currentScreen.value = Screen.Dashboard
    }

    /**
     * Loads an APK that another app sent, now or once a phone is connected. Any app can do that at any time, so it never
     * replaces a file that's already loaded or waiting: a tap meant for one app could install another.
     * Returns false if 80bee is in the middle of something.
     */
    fun openApk(uri: Uri): Boolean {
        val isFlashing = bootloaderWizardController.state.value !is BootloaderWizardState.Idle ||
            magiskPatcherController.state.value.isActive
        val isAnotherWaiting = _waitingApk.value.let { it != null && it != uri }
        if (sideloadController.isBusy || isFlashing || isAnotherWaiting) return false
        if (_activeConnection.value == null) {
            _waitingApk.value = uri
        } else {
            sideloadController.startSideload(uri, isFromOtherApp = true)
        }
        return true
    }

    fun forgetWaitingApk() {
        _waitingApk.value = null
    }

    fun setActiveConnection(connection: ConnectionManager?) {
        if (_activeConnection.value === wirelessManager && connection !== wirelessManager) {
            viewModelScope.launch { wirelessManager.disconnect() }
        }
        _activeConnection.value = connection
        backgroundOperations.connectionManager = connection
        if (connection == null) {
            resetNavigation()
            // It was read for this phone. A running install reports its own error.
            if (sideloadController.state.value !is SideloadState.Installing) sideloadController.clear()
        } else {
            _waitingApk.value?.let { sideloadController.startSideload(it, isFromOtherApp = true) }
            forgetWaitingApk()
        }
    }
}
