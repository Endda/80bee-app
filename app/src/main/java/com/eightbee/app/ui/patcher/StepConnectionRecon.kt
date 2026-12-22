package com.eightbee.app.ui.patcher

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eightbee.app.PixelMagiskPatcherState
import com.eightbee.app.R
import com.eightbee.app.ReconPhase
import com.eightbee.app.features.MagiskPatcherController
import com.eightbee.app.ui.AlertBanner
import com.eightbee.app.ui.AlertTone
import com.eightbee.app.ui.LabeledValueRow
import com.eightbee.app.ui.announceAs
import com.eightbee.app.ui.announceChanges
import com.eightbee.app.ui.heading
import com.eightbee.app.ui.theme.StatusError
import com.eightbee.app.ui.theme.SuccessGreen

@Composable
internal fun StepConnectionRecon(
    controller: MagiskPatcherController,
    state: PixelMagiskPatcherState,
    supportsFastboot: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.patcher_recon_heading),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 8.dp).heading()
        )
        Text(
            text = stringResource(R.string.patcher_recon_desc),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            color = if (state.deviceData != null) SuccessGreen else StatusError,
                            shape = CircleShape
                        )
                )
                Text(
                    text = stringResource(
                        if (state.deviceData != null) R.string.patcher_device_synced
                        else R.string.patcher_waiting_device
                    ),
                    modifier = Modifier.announceChanges(),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        val reconPhase = state.reconPhase
        if (reconPhase is ReconPhase.Failed) {
            val displayMsg = reconPhase.message.ifBlank { stringResource(R.string.patcher_recon_failed_default) }
            AlertBanner(
                message = displayMsg,
                modifier = Modifier.announceAs(displayMsg),
                iconContentDescription = stringResource(R.string.cd_error),
                tone = AlertTone.Error
            )
        }

        if (!supportsFastboot) {
            AlertBanner(message = stringResource(R.string.reason_needs_usb), tone = AlertTone.Info)
        }

        Icon(
            imageVector = Icons.Filled.Share,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp)
        )

        val isReconning = reconPhase is ReconPhase.InProgress
        Button(
            onClick = { controller.startRecon() },
            enabled = supportsFastboot && !isReconning,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).announceChanges()
        ) {
            if (isReconning) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.status_working))
            } else {
                Text(stringResource(R.string.patcher_recon_button))
            }
        }

        state.deviceData?.let { device ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.patcher_dossier_header),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Start).heading()
            )

            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LabeledValueRow(label = stringResource(R.string.patcher_dossier_codename), value = device.codename)
                    LabeledValueRow(label = stringResource(R.string.patcher_dossier_build_id), value = device.buildId)
                    LabeledValueRow(
                        label = stringResource(R.string.patcher_dossier_channel),
                        value = stringResource(
                            if (device.isBeta) R.string.patcher_channel_beta
                            else R.string.patcher_channel_stable
                        )
                    )
                    LabeledValueRow(label = stringResource(R.string.patcher_dossier_api_level), value = device.apiLevel.toString())
                    LabeledValueRow(
                        label = stringResource(R.string.patcher_dossier_target_partition),
                        value = stringResource(R.string.patcher_target_partition_format, device.targetPartition)
                    )
                    LabeledValueRow(label = stringResource(R.string.patcher_dossier_current_slot), value = device.currentSlot)
                    LabeledValueRow(
                        label = stringResource(R.string.patcher_dossier_bootloader),
                        value = stringResource(
                            if (device.isUnlocked) R.string.patcher_bootloader_unlocked
                            else R.string.patcher_bootloader_locked
                        )
                    )
                    if (!device.isUnlocked) {
                        LabeledValueRow(
                            label = stringResource(R.string.patcher_dossier_oem_unlocking),
                            value = stringResource(
                                if (device.oemAllowed) R.string.patcher_oem_allowed
                                else R.string.patcher_oem_disabled
                            )
                        )
                    }
                }
            }

            if (device.isBeta) {
                AlertBanner(
                    message = stringResource(R.string.patcher_beta_warning),
                    iconContentDescription = stringResource(R.string.patcher_cd_beta_warning),
                    tone = AlertTone.Info
                )
            }

            if (!device.isUnlocked) {
                AlertBanner(
                    message = stringResource(
                        if (!device.oemAllowed) R.string.patcher_unlock_warn_oem_disabled
                        else R.string.patcher_unlock_warn_oem_allowed
                    ),
                    iconContentDescription = stringResource(R.string.cd_warning),
                    tone = AlertTone.Error
                )
            }
        }
    }
}
