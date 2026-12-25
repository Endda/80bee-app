package com.eightbee.app.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eightbee.app.InstallStep
import com.eightbee.app.R
import com.eightbee.app.SideloadInstallOptions
import com.eightbee.app.SideloadState
import com.eightbee.app.features.SideloadController
import com.eightbee.app.ui.theme.SuccessGreen
import java.util.Locale

private data class SideloadOptionSpec(
    @param:StringRes @get:StringRes val titleRes: Int,
    val descriptionRes: (isTargetAndroid14OrHigher: Boolean) -> Int,
    val isChecked: (SideloadInstallOptions) -> Boolean,
    val isEnabled: (isTargetAndroid14OrHigher: Boolean) -> Boolean = { true },
    val onCheckedChange: ((SideloadInstallOptions, Boolean) -> SideloadInstallOptions)? = null
)

private val PRIMARY_SIDELOAD_OPTIONS = listOf(
    SideloadOptionSpec(
        titleRes = R.string.sideload_opt_replace_title,
        descriptionRes = { R.string.sideload_opt_replace_desc },
        isChecked = { true },
        isEnabled = { false },
        onCheckedChange = null
    ),
    SideloadOptionSpec(
        titleRes = R.string.sideload_opt_bypass_sdk_title,
        descriptionRes = { isAndroid14Plus ->
            if (isAndroid14Plus) R.string.sideload_opt_bypass_sdk_supported
            else R.string.sideload_opt_bypass_sdk_unsupported
        },
        isChecked = { it.bypassLowTargetSdk },
        isEnabled = { isAndroid14Plus -> isAndroid14Plus },
        onCheckedChange = { opts, checked -> opts.copy(bypassLowTargetSdk = checked) }
    ),
    SideloadOptionSpec(
        titleRes = R.string.sideload_opt_grant_title,
        descriptionRes = { R.string.sideload_opt_grant_desc },
        isChecked = { it.grantAllPermissions },
        onCheckedChange = { opts, checked -> opts.copy(grantAllPermissions = checked) }
    )
)

private val ADVANCED_SIDELOAD_OPTIONS = listOf(
    SideloadOptionSpec(
        titleRes = R.string.sideload_opt_downgrade_title,
        descriptionRes = { R.string.sideload_opt_downgrade_desc },
        isChecked = { it.allowDowngrade },
        onCheckedChange = { opts, checked -> opts.copy(allowDowngrade = checked) }
    ),
    SideloadOptionSpec(
        titleRes = R.string.sideload_opt_test_title,
        descriptionRes = { R.string.sideload_opt_test_desc },
        isChecked = { it.testOnly },
        onCheckedChange = { opts, checked -> opts.copy(testOnly = checked) }
    ),
    SideloadOptionSpec(
        titleRes = R.string.sideload_opt_sdcard_title,
        descriptionRes = { R.string.sideload_opt_sdcard_desc },
        isChecked = { it.installToSdCard },
        onCheckedChange = { opts, checked -> opts.copy(installToSdCard = checked) }
    )
)

private val SIDELOAD_TROUBLESHOOTING_TIPS = listOf(
    R.string.sideload_tip_1,
    R.string.sideload_tip_2,
    R.string.sideload_tip_3,
    R.string.sideload_tip_4,
    R.string.sideload_tip_5
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SideloadBottomSheet(controller: SideloadController) {
    val sideloadState by controller.state.collectAsState()
    if (sideloadState is SideloadState.Idle) return

    ModalBottomSheet(
        onDismissRequest = {
            if (sideloadState !is SideloadState.Installing) controller.clear()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // The default handle is narrower than a 48dp touch target.
        dragHandle = { BottomSheetDefaults.DragHandle(width = 48.dp) }
    ) {
        IgnoreCoveredTaps()
        SideloadSheetContent(
            state = sideloadState,
            onInstall = controller::executeInstall,
            onDismiss = controller::clear
        )
    }
}

/**
 * Another app can open this sheet, and Android won't ask again before 80bee installs something. So taps don't count
 * while another app's window covers it. Android 12 and newer block most of those taps already.
 */
@Composable
internal fun IgnoreCoveredTaps() {
    val window = LocalView.current.rootView
    SideEffect { window.filterTouchesWhenObscured = true }
}

@Composable
internal fun SideloadSheetContent(
    state: SideloadState,
    onInstall: (SideloadState.ConfigReady, SideloadInstallOptions) -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when (state) {
            is SideloadState.Idle -> {
                Text(stringResource(R.string.sideload_idle_prompt), style = MaterialTheme.typography.bodyLarge)
            }
            is SideloadState.CopyingAndParsing -> ParsingView()
            is SideloadState.ConfigReady -> ConfigView(
                config = state,
                onInstall = { options -> onInstall(state, options) },
                onCancel = onDismiss
            )
            is SideloadState.Installing -> InstallingView(state = state)
            is SideloadState.Success -> SuccessView(appLabel = state.appLabel, onDismiss = onDismiss)
            is SideloadState.Error -> ErrorView(message = state.message, step = state.step, onDismiss = onDismiss)
        }
    }
}

@Composable
fun ParsingView() {
    Spacer(modifier = Modifier.height(16.dp))
    CircularProgressIndicator(modifier = Modifier.size(48.dp))
    Spacer(modifier = Modifier.height(16.dp))
    val title = stringResource(R.string.sideload_preparing_title)
    Text(
        text = title,
        modifier = Modifier.heading().announceAs(title),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = stringResource(R.string.sideload_preparing_desc),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 8.dp)
    )
    Spacer(modifier = Modifier.height(16.dp))
}

@Composable
private fun ConfigView(
    config: SideloadState.ConfigReady,
    onInstall: (SideloadInstallOptions) -> Unit,
    onCancel: () -> Unit
) {
    val isTargetAndroid14OrHigher = config.targetDeviceSdk >= 34
    var options by remember(config.targetDeviceSdk) {
        mutableStateOf(SideloadInstallOptions(bypassLowTargetSdk = isTargetAndroid14OrHigher))
    }
    var advancedExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (config.appIcon != null) {
            Image(
                bitmap = config.appIcon.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop
            )
        } else {
            Surface(
                modifier = Modifier.size(64.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Build,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column {
            Text(
                text = config.appLabel,
                modifier = Modifier.heading().announceAs(config.appLabel),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = config.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(
                    R.string.sideload_version_size_format,
                    config.versionName,
                    formatSize(config.totalSize)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(modifier = Modifier.height(16.dp))

    if (config.isFromOtherApp) {
        AlertBanner(
            message = stringResource(R.string.sideload_from_other_app),
            tone = AlertTone.Info,
            modifier = Modifier.padding(bottom = 16.dp)
        )
    }

    if (config.isArchive) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(8.dp)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.List,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = pluralStringResource(
                        R.plurals.sideload_split_bundle,
                        config.apkFiles.size,
                        config.apkFiles.size
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }

    SideloadOptionGroup(
        specs = PRIMARY_SIDELOAD_OPTIONS,
        options = options,
        isTargetAndroid14OrHigher = isTargetAndroid14OrHigher,
        onOptionsChange = { options = it }
    )

    Spacer(modifier = Modifier.height(8.dp))
    val expandedState = stringResource(if (advancedExpanded) R.string.state_expanded else R.string.state_collapsed)
    TextButton(
        onClick = { advancedExpanded = !advancedExpanded },
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = expandedState }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.sideload_advanced_options))
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.rotate(if (advancedExpanded) 180f else 0f)
            )
        }
    }

    AnimatedVisibility(visible = advancedExpanded) {
        SideloadOptionGroup(
            specs = ADVANCED_SIDELOAD_OPTIONS,
            options = options,
            isTargetAndroid14OrHigher = isTargetAndroid14OrHigher,
            onOptionsChange = { options = it },
            modifier = Modifier.padding(start = 16.dp)
        )
    }

    Spacer(modifier = Modifier.height(24.dp))

    ButtonRow(
        { modifier ->
            OutlinedButton(onClick = onCancel, modifier = modifier) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        { modifier ->
            Button(
                onClick = {
                    onInstall(
                        options.copy(
                            bypassLowTargetSdk = options.bypassLowTargetSdk && isTargetAndroid14OrHigher
                        )
                    )
                },
                modifier = modifier
            ) {
                Text(stringResource(R.string.sideload_install_button))
            }
        }
    )
}

@Composable
private fun SideloadOptionGroup(
    specs: List<SideloadOptionSpec>,
    options: SideloadInstallOptions,
    isTargetAndroid14OrHigher: Boolean,
    onOptionsChange: (SideloadInstallOptions) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        specs.forEach { spec ->
            CheckboxRow(
                checked = spec.isChecked(options),
                onCheckedChange = { checked -> spec.onCheckedChange?.let { onOptionsChange(it(options, checked)) } },
                enabled = spec.isEnabled(isTargetAndroid14OrHigher)
            ) {
                Text(stringResource(spec.titleRes), style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = stringResource(spec.descriptionRes(isTargetAndroid14OrHigher)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun InstallingView(state: SideloadState.Installing) {
    Spacer(modifier = Modifier.height(16.dp))
    val title = stringResource(R.string.sideload_installing_title)
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().heading().announceAs(title),
        textAlign = TextAlign.Start
    )
    Spacer(modifier = Modifier.height(16.dp))

    InstallStep.entries.forEach { step ->
        val isCompleted = state.completedSteps.contains(step)
        val isCurrent = state.currentStep == step
        val label = stringResource(step.labelResId())

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) { if (isCurrent) paneTitle = label }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isCompleted) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = stringResource(R.string.cd_step_completed),
                        tint = SuccessGreen
                    )
                } else if (isCurrent) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = stringResource(R.string.sideload_cd_step_pending),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        isCurrent -> MaterialTheme.colorScheme.primary
                        isCompleted -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                if (isCurrent && step == InstallStep.STREAM_APKS && state.currentFileProgress.isNotEmpty()) {
                    Text(
                        text = state.currentFileProgress,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
    }
    Spacer(modifier = Modifier.height(24.dp))
}

@Composable
fun SuccessView(appLabel: String, onDismiss: () -> Unit) {
    Spacer(modifier = Modifier.height(16.dp))
    Icon(
        imageVector = Icons.Filled.CheckCircle,
        contentDescription = null,
        tint = SuccessGreen,
        modifier = Modifier.size(64.dp)
    )
    Spacer(modifier = Modifier.height(16.dp))
    val title = stringResource(R.string.sideload_success_title)
    Text(
        text = title,
        modifier = Modifier.heading().announceAs(title),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
    )
    Text(
        text = stringResource(R.string.sideload_success_desc_format, appLabel),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(vertical = 12.dp)
    )
    Spacer(modifier = Modifier.height(16.dp))
    Button(
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.action_done))
    }
}

@Composable
fun ErrorView(message: String, step: InstallStep, onDismiss: () -> Unit) {
    Spacer(modifier = Modifier.height(16.dp))
    Icon(
        imageVector = Icons.Filled.Warning,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error,
        modifier = Modifier.size(64.dp)
    )
    Spacer(modifier = Modifier.height(16.dp))
    val title = stringResource(R.string.sideload_failed_title)
    Text(
        text = title,
        modifier = Modifier.heading().announceAs(title),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.error
    )
    Text(
        text = stringResource(R.string.sideload_failed_step_format, stringResource(step.labelResId())),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.errorContainer
    ) {
        Text(
            text = message.wrapLongNames(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(12.dp),
            fontFamily = FontFamily.Monospace
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 24.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = stringResource(R.string.sideload_tips_header),
            modifier = Modifier.heading(),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        SIDELOAD_TROUBLESHOOTING_TIPS.forEach { tipRes ->
            BulletItem(stringResource(tipRes))
        }
    }

    Button(
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.action_close))
    }
}

@Composable
fun BulletItem(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "•",
            modifier = Modifier.clearAndSetSemantics {},
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

fun formatSize(bytes: Long): String {
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.2f MB", mb)
    } else {
        String.format(Locale.US, "%.2f KB", kb)
    }
}
