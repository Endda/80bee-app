package com.eightbee.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eightbee.app.BuildConfig
import com.eightbee.app.ConnectedPhone
import com.eightbee.app.MainViewModel
import com.eightbee.app.R
import com.eightbee.app.Tool
import com.eightbee.app.ToolCatalog
import com.eightbee.app.connection.ConnectionState

@Composable
fun HomeTab(viewModel: MainViewModel, onDisconnect: () -> Unit) {
    val connection = viewModel.activeConnection.collectAsState().value ?: return
    val connectionState by connection.connectionState.collectAsState()
    val settings by viewModel.deviceTweaksController.settings.collectAsState()
    val resources = LocalResources.current
    val blocks by viewModel.internetBlockController.state.collectAsState()
    val isExecuting by viewModel.isExecuting.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var showSideloadSheet by remember { mutableStateOf(false) }

    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            viewModel.sideloadController.startSideload(uri)
            showSideloadSheet = true
        }
    }
    val openTool: (Tool) -> Unit = { tool ->
        when (tool) {
            Tool.SIDELOAD -> apkPicker.launch("*/*")
            Tool.MAGISK_PATCHER -> viewModel.magiskPatcherController.startPatcher()
            else -> tool.screen?.let(viewModel::navigateTo)
        }
    }
    val phone = ConnectedPhone(
        inFastboot = connectionState == ConnectionState.FastbootConnected,
        supportsFastboot = connection.supportsFastboot,
        brand = settings.brand,
        sdk = settings.sdk
    )
    val found = remember(query, resources) {
        ToolCatalog.find(query, showUntested = BuildConfig.DEBUG, text = resources::getString)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        SpreadRow {
            ScreenTitle(stringResource(R.string.nav_home))
            Row {
                IconButton(onClick = { viewModel.deviceTweaksController.refreshSettings() }) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_status)
                    )
                }
                TextButton(onClick = onDisconnect) {
                    Text(stringResource(R.string.action_disconnect))
                }
            }
        }

        BlockOffer(
            blocks.content.orEmpty(),
            enabled = !isExecuting,
            onBlockAgain = viewModel.internetBlockController::blockAgain,
            onLeave = viewModel.internetBlockController::unblock
        )
        Spacer(modifier = Modifier.height(8.dp))
        SearchField(query = query, onQueryChange = { query = it }, label = stringResource(R.string.search_label))
        if (query.isNotBlank()) {
            val count = found.values.sumOf { it.size }
            Text(
                text = if (count == 0) {
                    stringResource(R.string.search_none)
                } else {
                    pluralStringResource(R.plurals.search_count, count, count)
                },
                modifier = Modifier.padding(top = 8.dp).announceChanges(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        found.forEach { (group, tools) ->
            Spacer(modifier = Modifier.height(24.dp))
            ToolSectionHeader(
                title = stringResource(group.nameRes),
                subtitle = group.warningRes?.let { stringResource(it) },
                subtitleColor = MaterialTheme.colorScheme.error
            )
            tools.forEach { tool ->
                Spacer(modifier = Modifier.height(12.dp))
                ToolCard(
                    tool = tool,
                    unavailable = ToolCatalog.unavailableReason(tool.needs, phone),
                    onClick = { openTool(tool) }
                )
            }
        }
    }

    if (showSideloadSheet) {
        SideloadBottomSheet(
            controller = viewModel.sideloadController,
            onDismiss = { showSideloadSheet = false }
        )
    }
}
