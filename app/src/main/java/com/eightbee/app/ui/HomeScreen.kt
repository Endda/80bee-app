package com.eightbee.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
    val isExecuting by viewModel.isExecuting.collectAsState()
    val connection = viewModel.activeConnection.collectAsState().value ?: return
    val connectionState by connection.connectionState.collectAsState()
    val settings by viewModel.deviceTweaksController.settings.collectAsState()
    val resources = LocalResources.current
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.nav_home),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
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

        // Command output lives in the Activity tab; just signal activity here.
        if (isExecuting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }

        Spacer(modifier = Modifier.height(8.dp))
        ToolSearchField(query = query, onQueryChange = { query = it })
        if (query.isNotBlank()) {
            val count = found.values.sumOf { it.size }
            Text(
                text = if (count == 0) {
                    stringResource(R.string.search_none)
                } else {
                    pluralStringResource(R.plurals.search_count, count, count)
                },
                modifier = Modifier.padding(top = 8.dp),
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

@Composable
private fun ToolSearchField(query: String, onQueryChange: (String) -> Unit) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.search_label)) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.search_clear))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
    )
}
