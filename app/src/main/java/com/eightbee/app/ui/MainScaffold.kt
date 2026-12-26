package com.eightbee.app.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.eightbee.app.MainViewModel
import com.eightbee.app.R
import com.eightbee.app.Screen

enum class NavItem(@param:StringRes val titleRes: Int, val icon: ImageVector) {
    Home(R.string.nav_home, Icons.Filled.Home),
    Activity(R.string.nav_activity, Icons.AutoMirrored.Filled.List),
    About(R.string.nav_about, Icons.Filled.Info)
}

@Composable
fun MainScaffold(viewModel: MainViewModel, onDisconnect: () -> Unit) {
    var selectedItem by rememberSaveable { mutableStateOf(NavItem.Home) }
    // Keeps each tab's search and scroll position while a tool or another tab is open.
    val tabStates = rememberSaveableStateHolder()
    val currentScreen by viewModel.currentScreen.collectAsState()
    val isExecuting by viewModel.isExecuting.collectAsState()
    val activeConnection by viewModel.activeConnection.collectAsState()
    val noUndoQuestion by viewModel.tweakEngine.question.collectAsState()
    val keepQuestion by viewModel.tweakEngine.keepQuestion.collectAsState()
    val onBack: () -> Unit = { viewModel.navigateBack() }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { message ->
            if (viewModel.currentScreen.value != Screen.Dashboard) {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = message,
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    SideloadBottomSheet(viewModel.sideloadController)
    noUndoQuestion?.let { NoUndoDialog(it) }
    keepQuestion?.let { KeepChangeDialog(it) }

    // Handle physical back button presses in SPA model
    BackHandler(enabled = currentScreen != Screen.Dashboard, onBack = onBack)

    val palette = rememberConsolePalette()

    Scaffold(
        containerColor = palette.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            val onDashboard = currentScreen == Screen.Dashboard
            Column {
                WorkingIndicator(
                    isWorking = isExecuting,
                    modifier = if (onDashboard) Modifier else Modifier.navigationBarsPadding()
                )
                if (onDashboard) {
                    HorizontalDivider(color = palette.border)
                    NavigationBar(containerColor = palette.background) {
                        NavItem.entries.forEach { item ->
                            NavigationBarItem(
                                icon = { Icon(item.icon, contentDescription = null) },
                                label = { Text(stringResource(item.titleRes)) },
                                selected = selectedItem == item,
                                onClick = { selectedItem = item },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = palette.onAccent,
                                    selectedTextColor = palette.accentText,
                                    indicatorColor = palette.accent,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        Surface(
            color = palette.background,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                // Mark the system-bar insets as handled so nested tool-screen Scaffolds/TopAppBars
                // don't pad for the status bar a second time.
                .consumeWindowInsets(paddingValues)
        ) {
            if (currentScreen == Screen.Dashboard) {
                tabStates.SaveableStateProvider(selectedItem) {
                    when (selectedItem) {
                        NavItem.Home -> HomeTab(viewModel, onDisconnect)
                        NavItem.Activity -> ActivityTab(viewModel)
                        NavItem.About -> AboutTab()
                    }
                }
            } else {
                when (currentScreen) {
                    Screen.Debloater -> DebloaterScreen(
                        controller = viewModel.debloaterController,
                        activeConnection = activeConnection,
                        onBack = onBack
                    )
                    Screen.AppPermissions -> AppPermissionsScreen(
                        controller = viewModel.appPermissionsController,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.DefaultApps -> DefaultAppsScreen(
                        controller = viewModel.defaultAppsController,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.SaveApp -> SaveAppScreen(
                        controller = viewModel.saveAppController,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.BatteryDiagnostic -> BatteryDiagnosticScreen(
                        controller = viewModel.deviceTweaksController,
                        backgroundOperations = viewModel.backgroundOperations,
                        onBack = onBack
                    )
                    Screen.BatteryOptimizer -> BatteryOptimizerScreen(
                        tweaksController = viewModel.deviceTweaksController,
                        optimizerController = viewModel.batteryOptimizerController,
                        backgroundOperations = viewModel.backgroundOperations,
                        activeConnection = activeConnection,
                        onBack = onBack
                    )
                    Screen.AudioMods -> AudioModsScreen(
                        controller = viewModel.deviceTweaksController,
                        onBack = onBack
                    )
                    Screen.BluetoothRepair -> BluetoothRepairScreen(
                        controller = viewModel.deviceTweaksController,
                        onBack = onBack
                    )
                    Screen.UsedPhoneCheck -> UsedPhoneCheckScreen(
                        controller = viewModel.usedPhoneCheck,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.PlayRepair -> PlayRepairScreen(
                        controller = viewModel.playRepair,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onOpenClearCaches = { viewModel.navigateTo(Screen.ClearCaches) },
                        onBack = onBack
                    )
                    Screen.ClearCaches -> ClearCachesScreen(
                        controller = viewModel.clearCachesController,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.PrivacyCheck -> PrivacyCheckScreen(
                        controller = viewModel.privacyCheck,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.HaInstaller -> HaInstallerScreen(
                        controller = viewModel.deviceTweaksController,
                        onBack = onBack
                    )
                    Screen.BootManager -> BootManagerScreen(
                        controller = viewModel.deviceTweaksController,
                        onBack = onBack
                    )
                    Screen.UiAdjustments -> UiAdjustmentsScreen(
                        controller = viewModel.deviceTweaksController,
                        onBack = onBack
                    )
                    Screen.VisionComfort -> VisionComfortScreen(
                        controller = viewModel.visionComfortController,
                        activeConnection = activeConnection,
                        onBack = onBack
                    )
                    Screen.WhyAppsClose -> WhyAppsCloseScreen(
                        controller = viewModel.whyAppsCloseController,
                        activeConnection = activeConnection,
                        onOpen = viewModel::navigateTo,
                        onBack = onBack
                    )
                    Screen.DeveloperCheck -> DeveloperCheckScreen(
                        controller = viewModel.developerCheck,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.InternetBlock -> InternetBlockScreen(
                        controller = viewModel.internetBlockController,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.StatusBarIcons -> StatusBarIconsScreen(
                        controller = viewModel.statusBarIconsController,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.CustomColors -> CustomColorsScreen(
                        controller = viewModel.customColorsController,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.ForceRotation -> ForceRotationScreen(
                        controller = viewModel.screenRotationController,
                        activeConnection = activeConnection,
                        isExecuting = isExecuting,
                        onBack = onBack
                    )
                    Screen.DnsToggle -> DnsToggleScreen(
                        controller = viewModel.deviceTweaksController,
                        isLocal = activeConnection?.isLocal == true,
                        onBack = onBack
                    )
                    Screen.BootloaderUtilities -> BootloaderUtilitiesScreen(
                        wizardController = viewModel.bootloaderWizardController,
                        activeConnection = activeConnection,
                        onBack = onBack
                    )
                    else -> {}
                }
            }
        }
    }
}
