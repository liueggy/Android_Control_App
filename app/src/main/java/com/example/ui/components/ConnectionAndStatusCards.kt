package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.protocol.C50cProtocol
import com.example.ui.theme.LocalSemanticStatusColors
import com.example.viewmodel.ChassisUiState

/**
 * Sticky top console header:
 * 1) App title + update icon + ALWAYS-VISIBLE Emergency Stop button
 * 2) 4 core status pills: BLE connection, Control ownership/gate, Motor enable, Feedback freshness
 * 3) Explicit action strip: Connect BLE / Claim Control / Release Control / Disconnect
 * 4) Slim 1-line stop/fault feedback banner when active
 */
@Composable
fun ChassisStickyHeader(
    state: ChassisUiState,
    onConnectBle: () -> Unit,
    onScanAllBle: () -> Unit,
    onDisconnect: () -> Unit,
    onClaimControl: () -> Unit,
    onReleaseControl: () -> Unit,
    onEmergencyStop: () -> Unit,
    onOpenUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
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

    val feedbackAccent = when (state.feedbackStateText) {
        "实时" -> semantic.online
        "已过期", "待回包" -> semantic.warning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Row 1: Title + device badge + Update button + Pinned Emergency Stop
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.testTag("connection_status_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(connDotColor)
                            )
                            Text(
                                text = if (state.connected && state.connectedDeviceLabel.isNotBlank()) {
                                    state.connectedDeviceLabel
                                } else {
                                    state.connectionBadgeText
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onOpenUpdate,
                        modifier = Modifier
                            .size(34.dp)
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
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Button(
                        onClick = onEmergencyStop,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(38.dp)
                            .testTag("stop_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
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

            // Row 2: 4 Core Status Pills (蓝牙 / 控制权 / 使能 / 反馈)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompactStatusPill(
                    label = "蓝牙",
                    value = state.connectionBadgeText,
                    accent = connDotColor,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("status_ble_tile")
                )
                CompactStatusPill(
                    label = "控制权",
                    value = state.gateReasonText,
                    accent = controlAccent,
                    modifier = Modifier
                        .weight(1.15f)
                        .testTag("status_control_tile")
                )
                CompactStatusPill(
                    label = "使能",
                    value = state.enableStateText,
                    accent = enableAccent,
                    modifier = Modifier
                        .weight(0.95f)
                        .testTag("status_enable_tile")
                )
                CompactStatusPill(
                    label = "反馈",
                    value = state.feedbackStateText,
                    accent = feedbackAccent,
                    modifier = Modifier
                        .weight(0.95f)
                        .testTag("status_feedback_tile")
                )
            }

            // Row 3: Explicit Connection & Control Ownership Actions
            if (!state.connected) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onConnectBle,
                        enabled = !state.connecting,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(42.dp)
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
                        onClick = onScanAllBle,
                        enabled = !state.connecting,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(0.9f)
                            .height(42.dp)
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
                            onClick = onDisconnect,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(42.dp)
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
                        state.ownerCode == C50cProtocol.OWNER_NX -> "NX 占用"
                        state.claimed && !state.paused -> "等待确认"
                        else -> "申请控制"
                    }

                    Button(
                        onClick = onClaimControl,
                        enabled = state.canClaimControl,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1.15f)
                            .height(42.dp)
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
                        onClick = onReleaseControl,
                        enabled = state.canReleaseControl,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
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
                        onClick = onDisconnect,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(42.dp)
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

            // Row 4: Concise 1-line notice only when stop feedback, error, or fault occurs
            val activeNotice = state.stopFeedbackText ?: state.infoMessage.takeIf {
                state.isErrorInfo || state.connecting || (state.connected && !state.canDrive)
            }
            if (!activeNotice.isNullOrBlank()) {
                val isAlert = state.isErrorInfo || state.hasSystemFault || state.isLowBattery
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isAlert) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("info_message_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isAlert) Icons.Rounded.ErrorOutline else Icons.Rounded.Info,
                            contentDescription = null,
                            tint = if (isAlert) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = activeNotice,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isAlert) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

@Composable
private fun CompactStatusPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(11.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
