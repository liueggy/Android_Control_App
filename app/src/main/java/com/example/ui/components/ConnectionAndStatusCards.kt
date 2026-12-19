package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.protocol.C50cProtocol
import com.example.ui.theme.LocalSemanticStatusColors
import com.example.ui.theme.TelemetryNumberSmall
import com.example.viewmodel.ChassisUiState
import java.util.Locale

/**
 * Deduplicated, zero-layout-shift sticky console header:
 * - Row 1: App title + tappable BLE badge + inline live notice + 48dp Update icon + Guarded Emergency Stop
 * - Row 2: 4 non-redundant telemetry tiles: 控制权 / 使能 / 电压 / 反馈
 * - Row 3: Explicit Connect / Claim / Release / Disconnect action strip
 */
@Composable
fun ChassisStickyHeader(
    state: ChassisUiState,
    onConnectBle: () -> Unit,
    onScanAllBle: () -> Unit,
    onDisconnect: () -> Unit,
    onClaimControl: () -> Unit,
    onEmergencyTakeover: () -> Unit = {},
    onReleaseControl: () -> Unit,
    onEmergencyStop: () -> Unit,
    onOpenUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val feedback = rememberControlFeedback()
    val semantic = LocalSemanticStatusColors.current

    val connDotColor by animateColorAsState(
        targetValue = when {
            state.connected -> semantic.online
            state.connecting -> semantic.warning
            else -> MaterialTheme.colorScheme.outline
        },
        label = "conn_dot"
    )

    val controlAccent = when {
        state.canDrive -> semantic.online
        state.hasSystemFault || state.ownerCode == C50cProtocol.OWNER_NX -> MaterialTheme.colorScheme.error
        state.connected -> semantic.warning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val enableAccent = when (state.enableStateText) {
        "已使能" -> semantic.online
        "未使能" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val voltageDisplay = if (state.feedbackFresh) {
        String.format(Locale.US, "%.1f V", state.voltageV)
    } else {
        "— V"
    }
    val voltageAccent = when {
        !state.feedbackFresh -> MaterialTheme.colorScheme.onSurfaceVariant
        state.isLowBattery -> semantic.warning
        else -> MaterialTheme.colorScheme.onSurface
    }

    val feedbackAccent = when (state.feedbackStateText) {
        "实时" -> semantic.online
        "已过期", "待回包" -> semantic.warning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val inlineNotice = state.stopFeedbackText
        ?: state.damiaoTaskLabel
        ?: state.infoMessage.takeIf { state.isErrorInfo }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Row 1: Title + BLE pill + Inline status pill + 48dp Update + Guarded Emergency Stop
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(enabled = !state.connected && !state.connecting, onClick = { feedback.tap(); onConnectBle() })
                            .testTag("connection_status_pill")
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(Modifier.size(8.dp).background(connDotColor, CircleShape))
                            Text(
                                text = if (state.connected && state.connectedDeviceLabel.isNotBlank()) {
                                    state.connectedDeviceLabel
                                } else {
                                    state.connectionBadgeText
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (!inlineNotice.isNullOrBlank()) {
                        val isAlert = state.isErrorInfo || state.hasSystemFault
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = if (isAlert) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            },
                            modifier = Modifier.weight(1f).testTag("info_message_banner")
                        ) {
                            Text(
                                text = inlineNotice,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isAlert) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = { feedback.tap(); onOpenUpdate() },
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("check_update_button")
                    ) {
                        BadgedBox(
                            badge = {
                                if (state.hasAvailableUpdate) {
                                    Badge(containerColor = MaterialTheme.colorScheme.primary)
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = stringResource(R.string.cd_check_update),
                                tint = if (state.hasAvailableUpdate) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Guarded industrial Emergency Stop capsule (prominent bezel)
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                    ) {
                        Button(
                            onClick = { onEmergencyStop(); feedback.stop() },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier
                                .padding(2.dp)
                                .height(44.dp)
                                .testTag("stop_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "急停",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Row 2: 4 Non-Redundant Instrument Tiles (控制权 · 使能 · 电压 · 反馈)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                CompactStatusPill(
                    label = "控制权",
                    icon = Icons.Rounded.Gamepad,
                    index = 0,
                    value = state.gateReasonText,
                    accent = controlAccent,
                    isMono = false,
                    modifier = Modifier
                        .weight(1.15f)
                        .testTag("status_control_tile")
                )
                CompactStatusPill(
                    label = "使能",
                    icon = Icons.Rounded.PowerSettingsNew,
                    index = 1,
                    value = state.enableStateText,
                    accent = enableAccent,
                    isMono = false,
                    modifier = Modifier
                        .weight(0.95f)
                        .testTag("status_enable_tile")
                )
                CompactStatusPill(
                    label = "电池",
                    icon = Icons.Rounded.BatteryStd,
                    index = 2,
                    value = voltageDisplay,
                    accent = voltageAccent,
                    isMono = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("voltage_metric_card")
                )
                CompactStatusPill(
                    label = "反馈",
                    icon = Icons.Rounded.Sensors,
                    index = 3,
                    value = state.feedbackStateText,
                    accent = feedbackAccent,
                    isMono = false,
                    modifier = Modifier
                        .weight(0.9f)
                        .testTag("status_feedback_tile")
                )
            }

            // Row 3: Stable Action Row
            if (!state.connected) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { feedback.tap(); onConnectBle() },
                        enabled = !state.connecting,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1.35f)
                            .height(48.dp)
                            .testTag("connect_button")
                    ) {
                        if (state.connecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("连接中")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Bluetooth,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("连接蓝牙")
                        }
                    }

                    FilledTonalButton(
                        onClick = { feedback.tap(); onScanAllBle() },
                        enabled = !state.connecting,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(0.85f)
                            .height(48.dp)
                            .testTag("scan_all_ble_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BluetoothSearching,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("全部设备")
                    }

                    if (state.connecting) {
                        OutlinedButton(
                            onClick = { feedback.tap(); onDisconnect() },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("cancel_connect_button")
                        ) {
                            Text("取消")
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val claimLabel = when {
                        state.canDrive -> "已获控制"
                        state.canTakeoverControl -> "紧急接管"
                        state.ownerCode == C50cProtocol.OWNER_NX -> "NX 占用"
                        state.claimed && !state.paused -> "等待确认"
                        else -> "申请控制"
                    }

                    Button(
                        onClick = {
                            feedback.tap()
                            if (state.canTakeoverControl) onEmergencyTakeover() else onClaimControl()
                        },
                        enabled = state.canClaimControl || state.canTakeoverControl,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1.15f)
                            .height(48.dp)
                            .testTag("claim_control_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(claimLabel, maxLines = 1)
                    }

                    FilledTonalButton(
                        onClick = { feedback.tap(); onReleaseControl() },
                        enabled = state.canReleaseControl,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("release_control_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PanTool,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("释放控制", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { feedback.tap(); onDisconnect() },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("disconnect_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LinkOff,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("断开", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactStatusPill(
    label: String,
    icon: ImageVector,
    index: Int,
    value: String,
    accent: Color,
    isMono: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = groupedShape(index, count = 4, horizontal = true),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 3.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Text(
                text = value,
                style = if (isMono) TelemetryNumberSmall else MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
