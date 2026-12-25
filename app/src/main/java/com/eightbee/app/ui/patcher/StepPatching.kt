package com.eightbee.app.ui.patcher

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eightbee.app.PatchPhase
import com.eightbee.app.PixelMagiskPatcherState
import com.eightbee.app.R
import com.eightbee.app.features.MagiskPatcherController
import com.eightbee.app.ui.AlertBanner
import com.eightbee.app.ui.AlertTone
import com.eightbee.app.ui.SpreadRow
import com.eightbee.app.ui.announceAs
import com.eightbee.app.ui.announceChanges
import com.eightbee.app.ui.heading

@Composable
internal fun StepPatching(controller: MagiskPatcherController, state: PixelMagiskPatcherState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.patcher_patching_heading),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.CenterHorizontally).heading()
        )
        Text(
            text = stringResource(R.string.patcher_patching_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        val patchPhase = state.patchPhase
        val patchStatusLabel = when (patchPhase) {
            PatchPhase.Idle -> stringResource(R.string.patcher_patch_status_idle)
            is PatchPhase.InProgress -> stringResource(R.string.patcher_patch_status_running)
            PatchPhase.Succeeded -> stringResource(R.string.patcher_patch_status_done)
            is PatchPhase.Failed -> stringResource(R.string.patcher_patch_status_failed)
        }
        val patchProgress = when (patchPhase) {
            is PatchPhase.InProgress -> patchPhase.progress
            PatchPhase.Succeeded -> 1f
            else -> 0f
        }
        val patchProgressLabel = when (patchPhase) {
            is PatchPhase.InProgress -> {
                val detailLabelRes = patchPhase.stage.detailLabelRes
                if (patchPhase.detail != null && detailLabelRes != null) {
                    stringResource(detailLabelRes, patchPhase.detail)
                } else {
                    stringResource(patchPhase.stage.labelRes)
                }
            }
            PatchPhase.Succeeded -> stringResource(R.string.patcher_patch_stage_complete)
            else -> ""
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                SpreadRow {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Menu,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.patcher_op_patch_core),
                            modifier = Modifier.heading(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = patchStatusLabel,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).announceChanges(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (patchProgress > 0f) {
                    Spacer(modifier = Modifier.height(12.dp))
                    SpreadRow {
                        Text(
                            text = patchProgressLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.patcher_percent_format, (patchProgress * 100).toInt()),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { patchProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(8.dp))

                TerminalLogView(logs = state.patchLogs, modifier = Modifier.height(240.dp))
            }
        }

        if (patchPhase is PatchPhase.Failed) {
            AlertBanner(
                message = patchPhase.message,
                modifier = Modifier.announceAs(patchPhase.message),
                iconContentDescription = stringResource(R.string.cd_error),
                tone = AlertTone.Error
            )
        }

        Button(
            onClick = { controller.startPatching() },
            enabled = patchPhase !is PatchPhase.InProgress && state.bootFile != null && state.magiskApkFile != null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.patcher_start_patching))
        }
    }
}
