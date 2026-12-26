package com.eightbee.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eightbee.app.MainViewModel
import com.eightbee.app.R
import com.eightbee.app.ui.theme.ConsoleLogBg
import com.eightbee.app.ui.theme.ConsoleLogText

private enum class ActivityPane(@param:StringRes val titleRes: Int) {
    Log(R.string.activity_log),
    Undo(R.string.activity_undo)
}

@Composable
fun ActivityTab(viewModel: MainViewModel) {
    var pane by rememberSaveable { mutableStateOf(ActivityPane.Log) }
    val isExecuting by viewModel.isExecuting.collectAsState()
    val palette = rememberConsolePalette()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        ScreenTitle(stringResource(R.string.nav_activity))
        Spacer(modifier = Modifier.height(14.dp))
        Surface(
            shape = CircleShape,
            color = palette.card,
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(4.dp)) {
                ActivityPane.entries.forEach { item ->
                    val isSelected = pane == item
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (isSelected) palette.accent else palette.card)
                            .clickable(role = Role.Tab) { pane = item }
                            .semantics { selected = isSelected }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(item.titleRes).uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp,
                            color = if (isSelected) palette.onAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        when (pane) {
            ActivityPane.Log -> OutputLog(viewModel, palette, Modifier.weight(1f))
            ActivityPane.Undo -> UndoList(viewModel.undoController, isExecuting, Modifier.weight(1f))
        }
    }
}

@Composable
private fun OutputLog(viewModel: MainViewModel, palette: ConsolePalette, modifier: Modifier) {
    val outputText by viewModel.output.collectAsState()
    val scrollState = rememberScrollState()

    // Follow the newest output, like a terminal.
    LaunchedEffect(outputText) {
        scrollState.scrollTo(scrollState.maxValue)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = ConsoleLogBg,
        border = BorderStroke(1.dp, palette.border)
    ) {
        SelectionContainer(modifier = Modifier.padding(14.dp).verticalScroll(scrollState)) {
            Text(
                text = outputText,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = ConsoleLogText
            )
        }
    }
}
