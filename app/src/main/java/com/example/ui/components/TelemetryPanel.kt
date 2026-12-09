package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.rounded.Sensors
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.protocol.C50cProtocol
import com.example.ui.theme.LocalSemanticStatusColors
import com.example.ui.theme.TelemetryNumberLarge
import com.example.ui.theme.TelemetryNumberMedium
import com.example.ui.theme.TelemetryNumberSmall
import com.example.viewmodel.ChassisUiState
import java.util.Locale
import kotlin.math.abs

@Composable
fun TelemetryCard(
    state: ChassisUiState,
    modifier: Modifier = Modifier
) {
    var showImu by rememberSaveable { mutableStateOf(false) }
    val semantic = LocalSemanticStatusColors.current

    val animatedVoltageRatio by animateFloatAsState(
        targetValue = if (state.feedbackFresh) (state.voltageV / 28f).coerceIn(0f, 1f) else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "voltage_bar"
    )
    val animatedCmdV by animateFloatAsState(
        targetValue = (state.cmdVx / C50cProtocol.MAX_V.toFloat()).coerceIn(-1f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "cmd_v_bar"
    )
    val animatedCmdW by animateFloatAsState(
        targetValue = (state.cmdWz / C50cProtocol.MAX_W.toFloat()).coerceIn(-1f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "cmd_w_bar"
    )
    val animatedLeft by animateFloatAsState(
        targetValue = if (state.feedbackFresh) (state.leftWheelMms / C50cProtocol.MAX_V.toFloat()).coerceIn(-1f, 1f) else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "left_wheel_bar"
    )
    val animatedRight by animateFloatAsState(
        targetValue = if (state.feedbackFresh) (state.rightWheelMms / C50cProtocol.MAX_V.toFloat()).coerceIn(-1f, 1f) else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "right_wheel_bar"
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
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "运行反馈",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = state.feedbackAgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.feedbackFresh) semantic.online else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FilterChip(
                    selected = showImu,
                    onClick = { showImu = !showImu },
                    label = { Text("IMU", style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Sensors,
                            contentDescription = stringResource(R.string.cd_toggle_imu),
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("toggle_imu_chip")
                )
            }

            // Voltage Hero Metric
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (state.isLowBattery) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("voltage_metric_card")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                                text = "电池电压",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = if (state.feedbackFresh) {
                                    String.format(Locale.US, "%.1f", state.voltageV)
                                } else {
                                    "—"
                                },
                                style = TelemetryNumberLarge,
                                color = if (state.isLowBattery) semantic.warning else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "V",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 3.dp)
                            )
                        }
                    }

                    LinearTelemetryBar(
                        progress = animatedVoltageRatio,
                        activeColor = if (state.isLowBattery) semantic.warning else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                }
            }

            // 2x2 Signed Telemetry Gauges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SignedMetricTile(
                    label = "前进指令",
                    valueText = state.cmdVx.toString(),
                    unit = "mm/s",
                    signedFraction = animatedCmdV,
                    barColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metric_cmd_v")
                )
                SignedMetricTile(
                    label = "转向指令",
                    valueText = state.cmdWz.toString(),
                    unit = "mrad/s",
                    signedFraction = animatedCmdW,
                    barColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metric_cmd_w")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SignedMetricTile(
                    label = "左轮速度",
                    valueText = if (state.feedbackFresh) state.leftWheelMms.toString() else "—",
                    unit = "mm/s",
                    signedFraction = animatedLeft,
                    barColor = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metric_left_wheel")
                )
                SignedMetricTile(
                    label = "右轮速度",
                    valueText = if (state.feedbackFresh) state.rightWheelMms.toString() else "—",
                    unit = "mm/s",
                    signedFraction = animatedRight,
                    barColor = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metric_right_wheel")
                )
            }

            // Optional collapsible 6-axis IMU readout
            AnimatedVisibility(visible = showImu) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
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

@Composable
private fun SignedMetricTile(
    label: String,
    valueText: String,
    unit: String,
    signedFraction: Float,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val centerMarkColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = valueText,
                style = TelemetryNumberMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 1.dp)
            )
        }
        SignedTelemetryBar(
            signedFraction = signedFraction,
            activeColor = barColor,
            trackColor = trackColor,
            centerMarkColor = centerMarkColor
        )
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
            .height(6.dp)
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

@Composable
private fun SignedTelemetryBar(
    signedFraction: Float,
    activeColor: Color,
    trackColor: Color,
    centerMarkColor: Color
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            size = size,
            cornerRadius = radius
        )
        val clamped = signedFraction.coerceIn(-1f, 1f)
        val halfWidth = size.width / 2f
        val barWidth = abs(clamped) * halfWidth
        if (barWidth > 0.5f) {
            val left = if (clamped < 0f) halfWidth - barWidth else halfWidth
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(left, 0f),
                size = Size(barWidth, size.height),
                cornerRadius = radius
            )
        }
        // Center zero-reference tick
        drawLine(
            color = centerMarkColor,
            start = Offset(halfWidth, -1f),
            end = Offset(halfWidth, size.height + 1f),
            strokeWidth = 2f
        )
    }
}
