package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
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
    val feedback = rememberControlFeedback()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("diagnostics_deck_panel"),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // Damiao CAN raw radians & packet counter
        Surface(
            shape = groupedShape(0, 2),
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
                        text = "步长 5° · 限速 0.2 rad/s",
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
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            ImuGroupBox(
                title = "加速度 Acc",
                index = 0,
                x = if (state.hasImu) formatImu(state.acc.x) else "—",
                y = if (state.hasImu) formatImu(state.acc.y) else "—",
                z = if (state.hasImu) formatImu(state.acc.z) else "—",
                modifier = Modifier.weight(1f)
            )
            ImuGroupBox(
                title = "角速度 Gyro",
                index = 1,
                x = if (state.hasImu) formatImu(state.gyro.x) else "—",
                y = if (state.hasImu) formatImu(state.gyro.y) else "—",
                z = if (state.hasImu) formatImu(state.gyro.z) else "—",
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = "控制台",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 5.dp)
        )
        Surface(
            shape = groupedShape(0, 2),
            color = MaterialTheme.colorScheme.surfaceContainerLowest
        ) {
            PreferenceRow(
                icon = Icons.Rounded.Info,
                title = "控制归属：${state.ownerLabelText}",
                subtitle = "${state.feedbackAgeText} · 版本 v${state.currentVersionName}"
            )
        }
        Surface(
            shape = groupedShape(1, 2),
            color = MaterialTheme.colorScheme.surfaceContainerLowest
        ) {
            PreferenceRow(
                icon = Icons.Rounded.MotionPhotosOff,
                title = "减少动画",
                subtitle = "减少切换面板和三维视图的动效",
                modifier = Modifier
                    .testTag("reduce_motion_chip")
                    .toggleable(
                        value = state.reduceMotion,
                        role = Role.Switch,
                        onValueChange = { feedback.tick(); onToggleReduceMotion(it) }
                    )
            ) {
                Switch(checked = state.reduceMotion, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun PreferenceRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {}
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
            Icon(icon, contentDescription = null, modifier = Modifier.padding(9.dp).size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        trailing()
    }
}

private fun formatImu(value: Double): String =
    if (abs(value - value.toLong()) < 1e-4) value.toLong().toString()
    else String.format(Locale.US, "%.2f", value)

@Composable
private fun ImuGroupBox(
    title: String,
    index: Int,
    x: String,
    y: String,
    z: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = groupedShape(index, 2, horizontal = true).copy(
            topStart = CornerSize(5.dp),
            topEnd = CornerSize(5.dp)
        ),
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
            listOf("X" to x, "Y" to y, "Z" to z).forEach { (axis, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(axis, style = TelemetryNumberSmall, color = MaterialTheme.colorScheme.primary)
                    Text(value, style = TelemetryNumberSmall)
                }
            }
        }
    }
}
