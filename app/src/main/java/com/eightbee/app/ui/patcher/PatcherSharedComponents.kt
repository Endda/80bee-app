package com.eightbee.app.ui.patcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eightbee.app.LogEntry
import com.eightbee.app.LogLevel
import com.eightbee.app.R
import com.eightbee.app.ui.heading
import com.eightbee.app.ui.theme.StatusError
import com.eightbee.app.ui.theme.StatusWarning
import com.eightbee.app.ui.theme.SuccessGreen
import com.eightbee.app.ui.theme.TerminalBackground
import com.eightbee.app.ui.theme.TerminalBorder
import com.eightbee.app.ui.theme.TerminalPrompt
import com.eightbee.app.ui.theme.TerminalTextDefault
import com.eightbee.app.ui.theme.TerminalTextPrompt

/** A round marker that grows with the font, so its number always fits. */
@Composable
private fun StepBadge(size: TextUnit, color: Color, content: @Composable BoxScope.() -> Unit) {
    Surface(
        modifier = Modifier.size(with(LocalDensity.current) { size.toDp() }),
        shape = CircleShape,
        color = color
    ) {
        Box(contentAlignment = Alignment.Center, content = content)
    }
}

@Composable
internal fun StepInstructionRow(number: Int, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        StepBadge(size = 24.sp, color = MaterialTheme.colorScheme.primary) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
internal fun WorkflowItem(
    stepNumber: Int,
    title: String,
    description: String,
    active: Boolean,
    completed: Boolean,
    content: @Composable () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        StepBadge(
            size = 32.sp,
            color = when {
                completed -> SuccessGreen
                active -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
        ) {
            if (completed) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = stringResource(R.string.cd_step_completed),
                    tint = Color.Black,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Text(
                    text = stepNumber.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                modifier = Modifier.heading(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (active && !completed) {
                Spacer(modifier = Modifier.height(8.dp))
                content()
            }
        }
    }
}

@Composable
internal fun TerminalLogView(
    logs: List<LogEntry>,
    modifier: Modifier = Modifier
) {
    val state = rememberLazyListState()

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            state.animateScrollToItem(logs.size - 1)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(TerminalBackground, shape = RoundedCornerShape(8.dp))
            .border(1.dp, TerminalBorder, shape = RoundedCornerShape(8.dp))
            .padding(12.dp)
    ) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(logs) { log ->
                val color = when (log.level) {
                    LogLevel.ERROR -> StatusError
                    LogLevel.SUCCESS -> SuccessGreen
                    LogLevel.WARNING -> StatusWarning
                    LogLevel.PROMPT -> TerminalTextPrompt
                    LogLevel.INFO -> TerminalTextDefault
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = ">",
                        modifier = Modifier.clearAndSetSemantics {},
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = TerminalPrompt,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        text = "[${log.level}] ${log.message}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = color,
                            fontFamily = FontFamily.Monospace
                        )
                    )
                }
            }
        }
    }
}
