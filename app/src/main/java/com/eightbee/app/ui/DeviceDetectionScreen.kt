package com.eightbee.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.connection.OtgConnectionManager
import com.eightbee.app.connection.ShizukuConnectionManager
import com.eightbee.app.features.WirelessController
import com.eightbee.app.ui.theme.ConsoleBgDark
import com.eightbee.app.ui.theme.ConsoleCardDark
import com.eightbee.app.ui.theme.ConsoleEmerald
import com.eightbee.app.ui.theme.ConsoleEmeraldLight
import com.eightbee.app.ui.theme.HoneyGold
import com.eightbee.app.ui.theme.HoneyGoldTextLight
import com.eightbee.app.ui.theme.OnHoneyGold

internal data class ConsolePalette(
    val background: Color,
    val card: Color,
    val border: Color,
    val ready: Color,
    val accent: Color,
    val accentText: Color,
    val onAccent: Color,
    val mutedNode: Color
)

@Composable
internal fun rememberConsolePalette(): ConsolePalette {
    val isDark = isSystemInDarkTheme()
    return ConsolePalette(
        background = if (isDark) ConsoleBgDark else MaterialTheme.colorScheme.background,
        card = if (isDark) ConsoleCardDark else MaterialTheme.colorScheme.surfaceContainerLow,
        border = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.09f else 0.12f),
        ready = if (isDark) ConsoleEmerald else ConsoleEmeraldLight,
        accent = HoneyGold,
        accentText = if (isDark) HoneyGold else HoneyGoldTextLight,
        onAccent = OnHoneyGold,
        mutedNode = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.28f else 0.32f)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceDetectionScreen(
    shizukuManager: ShizukuConnectionManager,
    otgManager: OtgConnectionManager,
    wirelessController: WirelessController,
    onRequestShizukuPermission: () -> Unit,
    hasWaitingApk: Boolean,
    onForgetApk: () -> Unit,
    onConnect: (ConnectionManager) -> Unit
) {
    val isShizukuAvailable by shizukuManager.isAvailableFlow.collectAsState()
    val isOtgAvailable by otgManager.isAvailableFlow.collectAsState()
    val wirelessState by wirelessController.state.collectAsState()
    val palette = rememberConsolePalette()

    var showSetupGuide by rememberSaveable { mutableStateOf(false) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }

    Scaffold(containerColor = palette.background) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LaunchHeader(palette = palette)

            Spacer(modifier = Modifier.height(10.dp))

            if (hasWaitingApk) {
                AlertBanner(message = stringResource(R.string.open_apk_waiting), tone = AlertTone.Info)
                TextButton(onClick = onForgetApk, modifier = Modifier.padding(bottom = 6.dp)) {
                    Text(stringResource(R.string.open_apk_forget))
                }
            }

            BridgeRadarCard(
                palette = palette,
                shizukuReady = isShizukuAvailable,
                wirelessActive = wirelessState.isBusy || wirelessState.lastTarget != null,
                otgReady = isOtgAvailable
            )

            Spacer(modifier = Modifier.height(10.dp))

            ShizukuBentoCard(
                palette = palette,
                isReady = isShizukuAvailable,
                onRequestPermission = onRequestShizukuPermission,
                onLaunch = { onConnect(shizukuManager) }
            )

            Spacer(modifier = Modifier.height(10.dp))

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackCards = isLargeFont() || maxWidth < 300.dp
                if (stackCards) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        WirelessConnectCard(controller = wirelessController, palette = palette)
                        OtgBentoCard(
                            palette = palette,
                            isReady = isOtgAvailable,
                            onLaunch = { onConnect(otgManager) }
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        WirelessConnectCard(
                            controller = wirelessController,
                            palette = palette,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        OtgBentoCard(
                            palette = palette,
                            isReady = isOtgAvailable,
                            onLaunch = { onConnect(otgManager) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            DockedUtilityBar(
                palette = palette,
                onSetupGuide = { showSetupGuide = true },
                onAbout = { showAboutSheet = true }
            )

            Spacer(modifier = Modifier.height(6.dp))
        }
    }

    if (showSetupGuide) {
        SetupGuideDialog(onDismiss = { showSetupGuide = false })
    }

    if (showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Box(modifier = Modifier.heightIn(max = 640.dp)) {
                AboutTab()
            }
        }
    }
}

@Composable
private fun LaunchHeader(palette: ConsolePalette) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.accent),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(30.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.app_name),
            modifier = Modifier.heading(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun BridgeRadarCard(
    palette: ConsolePalette,
    shizukuReady: Boolean,
    wirelessActive: Boolean,
    otgReady: Boolean
) {
    val anyReady = shizukuReady || otgReady
    val pulse by rememberInfiniteTransition(label = "radarPulse").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )
    val radarDescription = stringResource(R.string.launch_radar_desc)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
                    .semantics { contentDescription = radarDescription }
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .clearAndSetSemantics {}
                ) {
                    val hostCenter = Offset(size.width * 0.5f, size.height * 0.36f)
                    val nodeY = size.height * 0.78f
                    val nodeXs = listOf(size.width / 6f, size.width / 2f, size.width * 5f / 6f)
                    val nodeStates = listOf(shizukuReady, wirelessActive, otgReady)

                    // Soft radial glow behind the host phone node (contained cleanly within box)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                palette.accent.copy(alpha = 0.22f * pulse),
                                palette.accent.copy(alpha = 0.0f)
                            ),
                            center = hostCenter,
                            radius = size.minDimension * 0.42f
                        ),
                        radius = size.minDimension * 0.42f,
                        center = hostCenter
                    )

                    // Concentric radar rings sized so the outer ring never clips the card edge
                    listOf(0.15f, 0.25f, 0.35f).forEachIndexed { idx, factor ->
                        val alpha = (0.24f - idx * 0.05f) * (0.75f + 0.25f * pulse)
                        drawCircle(
                            color = palette.accentText.copy(alpha = alpha),
                            radius = size.minDimension * factor,
                            center = hostCenter,
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }

                    // Branch lines from HOST down to Shizuku, Wi-Fi, and USB-C
                    val splitY = size.height * 0.64f
                    nodeXs.forEachIndexed { idx, targetX ->
                        val isLit = nodeStates[idx]
                        val lineColor = if (isLit) {
                            if (idx == 1 && !shizukuReady && !otgReady) palette.accentText.copy(alpha = 0.7f)
                            else palette.accentText.copy(alpha = 0.9f)
                        } else {
                            palette.mutedNode.copy(alpha = 0.55f)
                        }
                        val path = Path().apply {
                            moveTo(hostCenter.x, hostCenter.y + 12.dp.toPx())
                            lineTo(hostCenter.x, splitY)
                            lineTo(targetX, splitY)
                            lineTo(targetX, nodeY - 11.dp.toPx())
                        }
                        drawPath(
                            path = path,
                            color = lineColor,
                            style = Stroke(width = (if (isLit) 2.dp else 1.2.dp).toPx(), cap = StrokeCap.Round)
                        )
                    }

                    // Host phone glyph
                    val phoneW = 13.dp.toPx()
                    val phoneH = 21.dp.toPx()
                    drawRoundRect(
                        color = palette.card,
                        topLeft = Offset(hostCenter.x - phoneW / 2, hostCenter.y - phoneH / 2),
                        size = Size(phoneW, phoneH),
                        cornerRadius = CornerRadius(2.5.dp.toPx())
                    )
                    drawRoundRect(
                        color = palette.accentText,
                        topLeft = Offset(hostCenter.x - phoneW / 2, hostCenter.y - phoneH / 2),
                        size = Size(phoneW, phoneH),
                        cornerRadius = CornerRadius(2.5.dp.toPx()),
                        style = Stroke(width = 1.6.dp.toPx())
                    )
                    drawLine(
                        color = palette.accentText,
                        start = Offset(hostCenter.x - 2.5.dp.toPx(), hostCenter.y + phoneH / 2 - 3.dp.toPx()),
                        end = Offset(hostCenter.x + 2.5.dp.toPx(), hostCenter.y + phoneH / 2 - 3.dp.toPx()),
                        strokeWidth = 1.3.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    // Three bridge nodes
                    nodeXs.forEachIndexed { idx, x ->
                        val active = (idx == 0 && shizukuReady) || (idx == 2 && otgReady)
                        val standby = idx == 1 && wirelessActive
                        val center = Offset(x, nodeY)
                        if (active || standby) {
                            drawCircle(
                                color = (if (active) palette.ready else palette.accent).copy(alpha = 0.22f * pulse),
                                radius = 15.dp.toPx(),
                                center = center
                            )
                        }
                        drawCircle(
                            color = palette.card,
                            radius = 9.5.dp.toPx(),
                            center = center
                        )
                        drawCircle(
                            color = when {
                                active -> palette.ready
                                standby -> palette.accent.copy(alpha = 0.85f)
                                else -> palette.mutedNode
                            },
                            radius = 9.5.dp.toPx(),
                            center = center,
                            style = Stroke(width = (if (active || standby) 2.dp else 1.2.dp).toPx())
                        )
                        if (active || standby) {
                            drawCircle(
                                color = if (active) palette.accent else palette.accent.copy(alpha = 0.7f),
                                radius = 3.5.dp.toPx(),
                                center = center
                            )
                        }
                    }
                }

                // Crisp scalable text labels mathematically centered under HOST and each bridge node
                Text(
                    text = stringResource(R.string.launch_radar_host),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.8.sp,
                    color = palette.accentText,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 70.dp)
                        .background(palette.card, RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                        .clearAndSetSemantics {}
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .clearAndSetSemantics {}
                ) {
                    RadarNodeLabel(
                        text = stringResource(R.string.launch_radar_shizuku),
                        active = shizukuReady,
                        modifier = Modifier.weight(1f)
                    )
                    RadarNodeLabel(
                        text = stringResource(R.string.launch_radar_wifi),
                        active = wirelessActive,
                        modifier = Modifier.weight(1f)
                    )
                    RadarNodeLabel(
                        text = stringResource(R.string.launch_radar_usb),
                        active = otgReady,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(
                    if (anyReady) R.string.launch_radar_ready
                    else R.string.launch_radar_prompt
                ),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.announceChanges()
            )
        }
    }
}

@Composable
private fun RadarNodeLabel(text: String, active: Boolean, modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun ShizukuBentoCard(
    palette: ConsolePalette,
    isReady: Boolean,
    onRequestPermission: () -> Unit,
    onLaunch: () -> Unit
) {
    val stackAction = isLargeFont() || !isReady
    val borderColor = if (isReady) palette.ready.copy(alpha = 0.35f) else palette.border

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, borderColor)
    ) {
        if (stackAction) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ShizukuInfoRow(palette = palette, isReady = isReady)
                Button(
                    onClick = if (isReady) onLaunch else onRequestPermission,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(
                            if (isReady) R.string.action_launch
                            else R.string.action_request_permission
                        ),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ShizukuInfoRow(palette = palette, isReady = isReady, modifier = Modifier.weight(1f))
                Button(
                    onClick = onLaunch,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent
                    ),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.action_launch),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ShizukuInfoRow(palette: ConsolePalette, isReady: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PhoneGlyph(
            tint = if (isReady) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            size = 24.dp
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.connection_shizuku_short),
                modifier = Modifier.heading(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(
                    if (isReady) R.string.connection_shizuku_tag_ready
                    else R.string.connection_shizuku_tag_idle
                ),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.5.sp,
                color = if (isReady) palette.ready else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.announceChanges()
            )
        }
    }
}

@Composable
private fun OtgBentoCard(
    palette: ConsolePalette,
    isReady: Boolean,
    onLaunch: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, if (isReady) palette.ready.copy(alpha = 0.4f) else palette.border)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                UsbGlyph(
                    tint = if (isReady) palette.ready else MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 22.dp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.connection_otg_short),
                    modifier = Modifier.heading(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.connection_otg_tag),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(
                        if (isReady) R.string.connection_otg_ready
                        else R.string.connection_otg_waiting
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.announceChanges()
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (isReady) {
                Button(
                    onClick = onLaunch,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.action_open_dashboard),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                StatusChip(
                    label = stringResource(R.string.connection_otg_pill_idle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    borderColor = palette.border
                )
            }
        }
    }
}

@Composable
internal fun StatusChip(label: String, color: Color, borderColor: Color) {
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = color,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun DockedUtilityBar(
    palette: ConsolePalette,
    onSetupGuide: () -> Unit,
    onAbout: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = palette.card,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Row(
            modifier = Modifier.height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(topStart = 50.dp, bottomStart = 50.dp))
                    .clickable(role = Role.Button, onClick = onSetupGuide)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HelpGlyph(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp)
                Text(
                    text = stringResource(R.string.launch_setup_guide),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
            VerticalDivider(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(vertical = 8.dp),
                color = palette.border
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(topEnd = 50.dp, bottomEnd = 50.dp))
                    .clickable(role = Role.Button, onClick = onAbout)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.launch_about_faq),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SetupGuideDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.launch_setup_guide)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GuideSection(R.string.launch_setup_local_title, R.string.about_faq_a3)
                HorizontalDivider()
                GuideSection(R.string.launch_setup_wireless_title, R.string.wireless_qr_steps)
                HorizontalDivider()
                GuideSection(R.string.launch_setup_otg_title, R.string.about_faq_a4)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun GuideSection(titleRes: Int, bodyRes: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = stringResource(bodyRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PhoneGlyph(tint: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width * 0.58f
        val h = this.size.height * 0.84f
        val left = (this.size.width - w) / 2f
        val top = (this.size.height - h) / 2f
        drawRoundRect(
            color = tint,
            topLeft = Offset(left, top),
            size = Size(w, h),
            cornerRadius = CornerRadius(this.size.minDimension * 0.14f),
            style = Stroke(width = 1.8.dp.toPx())
        )
        drawCircle(
            color = tint,
            radius = 1.2.dp.toPx(),
            center = Offset(this.size.width / 2f, top + h - 3.6.dp.toPx())
        )
    }
}

@Composable
internal fun WifiGlyph(tint: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height * 0.78f
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round)
        listOf(0.86f, 0.58f, 0.31f).forEach { factor ->
            val r = this.size.width * factor * 0.52f
            drawArc(
                color = tint,
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx - r, cy - r),
                size = Size(r * 2, r * 2),
                style = stroke
            )
        }
        drawCircle(color = tint, radius = 1.6.dp.toPx(), center = Offset(cx, cy))
    }
}

@Composable
private fun UsbGlyph(tint: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val cx = this.size.width / 2f
        val strokeW = 1.8.dp.toPx()
        // Central stem
        drawLine(
            color = tint,
            start = Offset(cx, this.size.height * 0.14f),
            end = Offset(cx, this.size.height * 0.80f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        // Top arrow head
        val arrow = Path().apply {
            moveTo(cx - 3.dp.toPx(), this@Canvas.size.height * 0.25f)
            lineTo(cx, this@Canvas.size.height * 0.11f)
            lineTo(cx + 3.dp.toPx(), this@Canvas.size.height * 0.25f)
        }
        drawPath(arrow, tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))
        // Left branch to circle
        val leftX = cx - this.size.width * 0.26f
        val leftPath = Path().apply {
            moveTo(cx, this@Canvas.size.height * 0.62f)
            lineTo(leftX, this@Canvas.size.height * 0.50f)
            lineTo(leftX, this@Canvas.size.height * 0.37f)
        }
        drawPath(leftPath, tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))
        drawCircle(tint, radius = 2.1.dp.toPx(), center = Offset(leftX, this.size.height * 0.33f))
        // Right branch to square
        val rightX = cx + this.size.width * 0.26f
        val rightPath = Path().apply {
            moveTo(cx, this@Canvas.size.height * 0.56f)
            lineTo(rightX, this@Canvas.size.height * 0.44f)
            lineTo(rightX, this@Canvas.size.height * 0.34f)
        }
        drawPath(rightPath, tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))
        drawRect(
            color = tint,
            topLeft = Offset(rightX - 2.dp.toPx(), this.size.height * 0.27f),
            size = Size(4.dp.toPx(), 4.dp.toPx())
        )
        // Base circle
        drawCircle(tint, radius = 2.6.dp.toPx(), center = Offset(cx, this.size.height * 0.84f))
    }
}

@Composable
private fun HelpGlyph(tint: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        drawCircle(
            color = tint,
            radius = this.size.minDimension * 0.44f,
            style = Stroke(width = 1.4.dp.toPx())
        )
        drawArc(
            color = tint,
            startAngle = 190f,
            sweepAngle = 220f,
            useCenter = false,
            topLeft = Offset(this.size.width * 0.33f, this.size.height * 0.24f),
            size = Size(this.size.width * 0.34f, this.size.height * 0.28f),
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
        )
        drawLine(
            color = tint,
            start = Offset(this.size.width * 0.5f, this.size.height * 0.50f),
            end = Offset(this.size.width * 0.5f, this.size.height * 0.60f),
            strokeWidth = 1.4.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = tint,
            radius = 0.9.dp.toPx(),
            center = Offset(this.size.width * 0.5f, this.size.height * 0.72f)
        )
    }
}
