package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalSemanticStatusColors
import com.example.ui.theme.TelemetryNumberMedium
import com.example.ui.theme.TelemetryNumberSmall
import com.example.viewmodel.ChassisUiState
import java.util.Locale
import kotlin.math.abs

/**
 * Compact power & collapsible diagnostics card:
 * - Always visible: Battery voltage & freshness tag
 * - Collapsed by default ("详情"): Damiao rad & reply count, 6-axis IMU, and Reduce-Motion toggle
 */
@Composable
fun TelemetryCard(
    state: ChassisUiState,
    onToggleReduceMotion: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var showDetails by rememberSaveable { mutableStateOf(false) }
    val semantic = LocalSemanticStatusColors.current

    val animatedVoltageRatio by animateFloatAsState(
        targetValue = if (state.feedbackFresh) (state.voltageV / 28f).coerceIn(0f, 1f) else 0f,
        animationSpec = if (state.reduceMotion) snap() else tween(durationMillis = 160),
        label = "voltage_bar"
    )

    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("voltage_metric_card")
                ) {
                    Icon(
                        imageVector = if (state.isLowBattery) {
                            Icons.Rounded.BatteryAlert
                        } else {
                            Icons.Rounded.BatteryChargingFull
                        },
                        contentDescription = null,
                        tint = if (state.isLowBattery) semantic.warning else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "电源",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = if (state.feedbackFresh) {
                            String.format(Locale.US, "%.1f V", state.voltageV)
                        } else {
                            "— V"
                        },
                        style = TelemetryNumberMedium,
                        color = if (state.isLowBattery) semantic.warning else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = state.feedbackAgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.feedbackFresh) semantic.online else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FilterChip(
                    selected = showDetails,
                    onClick = { showDetails = !showDetails },
                    label = { Text("详情", style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "展开或收起诊断详情",
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("toggle_imu_chip")
                )
            }

            LinearTelemetryBar(
                progress = animatedVoltageRatio,
                activeColor = if (state.isLowBattery) semantic.warning else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )

            AnimatedVisibility(visible = showDetails) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    // Damiao detailed radian & packet count readout
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "达妙 CAN 诊断",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "单步 0.05 rad · 限速 0.2 rad/s",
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
                                text = "注：仅回传实时位置，不含到位与失能确认",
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
                            title = "Acc",
                            x = if (state.hasImu) formatImu(state.acc.x) else "—",
                            y = if (state.hasImu) formatImu(state.acc.y) else "—",
                            z = if (state.hasImu) formatImu(state.acc.z) else "—",
                            modifier = Modifier.weight(1f)
                        )
                        ImuGroupBox(
                            title = "Gyro",
                            x = if (state.hasImu) formatImu(state.gyro.x) else "—",
                            y = if (state.hasImu) formatImu(state.gyro.y) else "—",
                            z = if (state.hasImu) formatImu(state.gyro.z) else "—",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Reduce motion preference chip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "显示偏好 · v${state.currentVersionName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilterChip(
                            selected = state.reduceMotion,
                            onClick = { onToggleReduceMotion(!state.reduceMotion) },
                            label = { Text("减少动画", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.MotionPhotosOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            modifier = Modifier
                                .height(30.dp)
                                .testTag("reduce_motion_chip")
                        )
                    }
                }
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
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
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

@Composable
private fun LinearTelemetryBar(
    progress: Float,
    activeColor: Color,
    trackColor: Color
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(5.dp)
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            size = size,
            cornerRadius = radius
        )
        val fillWidth = (size.width * progress.coerceIn(0f, 1f)).coerceAtLeast(0f)
        if (fillWidth > 0f) {
            drawRoundRect(
                color = activeColor,
                size = Size(fillWidth, size.height),
                cornerRadius = radius
            )
        }
    }
}
