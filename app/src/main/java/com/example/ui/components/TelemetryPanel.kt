package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.TelemetryNumberSmall
import com.example.viewmodel.ChassisUiState
import java.util.Locale
import kotlin.math.abs

/**
 * Diagnostics & display preferences content rendered inside the "诊断" tab of the unified cockpit bay.
 */
@Composable
fun DiagnosticsDeckPanel(
    state: ChassisUiState,
    onToggleReduceMotion: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("diagnostics_deck_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Damiao CAN raw radians & packet counter
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "达妙 CAN 位置回传",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "步长 0.05 rad · 限速 0.2 rad/s",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = if (state.damiaoValid) {
                        String.format(
                            Locale.US,
                            "%+.3f rad（%+.1f°）· 回包 #%d",
                            state.damiaoAngleRad,
                            state.damiaoAngleDeg,
                            state.damiaoReplyCount
                        )
                    } else {
                        state.damiaoStatusText
                    },
                    style = TelemetryNumberSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "注：归零、定角与摆扫基于实时 CAN 位置闭环步进，遇卡滞自动停机",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 6-axis IMU readout
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ImuGroupBox(
                title = "加速度 Acc",
                x = if (state.hasImu) formatImu(state.acc.x) else "—",
                y = if (state.hasImu) formatImu(state.acc.y) else "—",
                z = if (state.hasImu) formatImu(state.acc.z) else "—",
                modifier = Modifier.weight(1f)
            )
            ImuGroupBox(
                title = "角速度 Gyro",
                x = if (state.hasImu) formatImu(state.gyro.x) else "—",
                y = if (state.hasImu) formatImu(state.gyro.y) else "—",
                z = if (state.hasImu) formatImu(state.gyro.z) else "—",
                modifier = Modifier.weight(1f)
            )
        }

        // Chassis telemetry & Reduce Motion preference
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "控制归属：${state.ownerLabelText} · ${state.feedbackAgeText}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "版本 v${state.currentVersionName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FilterChip(
                    selected = state.reduceMotion,
                    onClick = { onToggleReduceMotion(!state.reduceMotion) },
                    label = { Text("减少动画", style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.MotionPhotosOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("reduce_motion_chip")
                )
            }
        }
    }
}

private fun formatImu(value: Double): String =
    if (abs(value - value.toLong()) < 1e-4) value.toLong().toString()
    else String.format(Locale.US, "%.2f", value)

@Composable
private fun ImuGroupBox(
    title: String,
    x: String,
    y: String,
    z: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "X $x · Y $y · Z $z",
                style = TelemetryNumberSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
