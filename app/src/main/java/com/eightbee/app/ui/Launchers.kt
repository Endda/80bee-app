package com.eightbee.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.Tool
import com.eightbee.app.ToolState
import com.eightbee.app.UnavailableReason

/** A tool's card on Home. With an [unavailable] reason it's dimmed but still opens, so people can look around. */
@Composable
fun ToolCard(tool: Tool, unavailable: UnavailableReason?, onClick: () -> Unit) {
    val dimmed = MaterialTheme.colorScheme.onSurfaceVariant
    ElevatedCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(tool.nameRes),
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (unavailable == null) MaterialTheme.colorScheme.onSurface else dimmed
                )
                if (tool.state != ToolState.STABLE) {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ) {
                        Text(
                            stringResource(
                                if (tool.state == ToolState.BETA) R.string.badge_beta else R.string.badge_untested
                            )
                        )
                    }
                }
            }
            Text(
                text = stringResource(tool.descriptionRes),
                style = MaterialTheme.typography.bodyMedium,
                color = dimmed
            )
            if (unavailable != null) {
                Text(
                    text = stringResource(unavailable.messageRes, *unavailable.args.toTypedArray()),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
