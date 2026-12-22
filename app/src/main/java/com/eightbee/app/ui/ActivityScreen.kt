package com.eightbee.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.eightbee.app.MainViewModel
import com.eightbee.app.R

private enum class ActivityPane(@param:StringRes val titleRes: Int) {
    Log(R.string.activity_log),
    Undo(R.string.activity_undo)
}

@Composable
fun ActivityTab(viewModel: MainViewModel) {
    var pane by rememberSaveable { mutableStateOf(ActivityPane.Log) }
    val isExecuting by viewModel.isExecuting.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        ScreenTitle(stringResource(R.string.nav_activity))
        Spacer(modifier = Modifier.height(8.dp))
        PrimaryTabRow(selectedTabIndex = pane.ordinal) {
            ActivityPane.entries.forEach { item ->
                Tab(selected = pane == item, onClick = { pane = item }, text = { Text(stringResource(item.titleRes)) })
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        when (pane) {
            ActivityPane.Log -> OutputLog(viewModel, Modifier.weight(1f))
            ActivityPane.Undo -> UndoList(viewModel.undoController, isExecuting, Modifier.weight(1f))
        }
    }
}

@Composable
private fun OutputLog(viewModel: MainViewModel, modifier: Modifier) {
    val outputText by viewModel.output.collectAsState()
    val scrollState = rememberScrollState()

    // Follow the newest output, like a terminal.
    LaunchedEffect(outputText) {
        scrollState.scrollTo(scrollState.maxValue)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 4.dp
    ) {
        SelectionContainer(modifier = Modifier.padding(12.dp).verticalScroll(scrollState)) {
            Text(
                text = outputText,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
