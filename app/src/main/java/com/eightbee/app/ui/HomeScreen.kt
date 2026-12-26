package com.eightbee.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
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

    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            viewModel.sideloadController.startSideload(uri)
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

    val palette = rememberConsolePalette()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        SpreadRow {
            ScreenTitle(stringResource(R.string.nav_home))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = palette.card,
                    border = BorderStroke(1.dp, palette.border),
                    onClick = { viewModel.deviceTweaksController.refreshSettings() }
                ) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_status),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp).size(18.dp)
                    )
                }
                OutlinedButton(
                    onClick = onDisconnect,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, palette.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = palette.card,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        stringResource(R.string.action_disconnect),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        BlockOffer(
            blocks.content.orEmpty(),
            enabled = !isExecuting,
            onBlockAgain = viewModel.internetBlockController::blockAgain,
            onLeave = viewModel.internetBlockController::unblock
        )
        Spacer(modifier = Modifier.height(12.dp))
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
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        found.forEach { (group, tools) ->
            Spacer(modifier = Modifier.height(22.dp))
            ToolSectionHeader(
                title = stringResource(group.nameRes),
                subtitle = group.warningRes?.let { stringResource(it) },
                subtitleColor = MaterialTheme.colorScheme.error
            )
            tools.forEach { tool ->
                Spacer(modifier = Modifier.height(10.dp))
                ToolCard(
                    tool = tool,
                    unavailable = ToolCatalog.unavailableReason(tool.needs, phone),
                    onClick = { openTool(tool) }
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
