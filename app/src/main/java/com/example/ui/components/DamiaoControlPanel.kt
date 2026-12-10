package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.protocol.C50cProtocol
import com.example.ui.theme.LocalSemanticStatusColors
import com.example.ui.theme.TelemetryNumberLarge
import com.example.ui.theme.TelemetryNumberSmall
import com.example.viewmodel.ChassisUiState
import com.example.viewmodel.DamiaoAutoState
import com.example.viewmodel.DamiaoControlMode
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun DamiaoControlPanel(
    state: ChassisUiState,
    onSelectMode: (DamiaoControlMode) -> Unit,
    onStepJog: (Int) -> Unit,
    onContinuousHold: (Int) -> Unit,
    onSpeedChange: (Int) -> Unit,
    onHomeZero: () -> Unit,
    onTargetDegChange: (Float) -> Unit,
    onStartGotoTarget: () -> Unit,
    onSweepSpanChange: (Int) -> Unit,
    onToggleSweep: () -> Unit,
    onStopDamiao: () -> Unit,
    onMultiTouchConflict: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalSemanticStatusColors.current
    val haptic = LocalHapticFeedback.current

    val isAutoRunning = state.damiaoAutoState == DamiaoAutoState.HOMING ||
        state.damiaoAutoState == DamiaoAutoState.MOVING_TO_TARGET ||
        state.damiaoAutoState == DamiaoAutoState.SWEEPING

    val dotColor by animateColorAsState(
        targetValue = when {
            state.damiaoValid -> semantic.online
            state.damiaoFresh -> semantic.warning
            else -> MaterialTheme.colorScheme.outline
        },
        label = "dm_status_dot"
    )
    val canTagText = when {
        !state.connected -> "未连接"
        !state.damiaoFresh -> "回包过期"
        state.damiaoTaskLabel != null -> state.damiaoTaskLabel
        state.damiaoValid -> "CAN 实时"
        else -> "待回包"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("damiao_can_status_strip"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Instrument Protractor Gauge + Live Angle + One-Tap Return-to-Zero (0°) / Stop
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Arc protractor gauge + live angle readout
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    GimbalArcGauge(
                        currentDeg = state.damiaoAngleDeg,
                        valid = state.damiaoValid,
                        goalDeg = state.damiaoActiveGoalRad?.let { C50cProtocol.radToDeg(it) }
                            ?: state.damiaoTargetInputDeg.takeIf { state.damiaoMode == DamiaoControlMode.TARGET },
                        modifier = Modifier.size(width = 78.dp, height = 46.dp)
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Text(
                                text = canTagText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isAutoRunning) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Text(
                            text = state.damiaoAngleText,
                            style = TelemetryNumberLarge,
                            color = if (state.damiaoValid) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                // Prominent One-Tap Home Zero (0°) or Stop Auto Task button (48dp touch height)
                if (isAutoRunning) {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onStopDamiao()
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("damiao_stop_auto_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("停止云台", fontWeight = FontWeight.Bold)
                    }
                } else {
                    FilledTonalButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onHomeZero()
                        },
                        enabled = state.canJogDamiao,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("damiao_home_zero_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("归零 0°", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 2. 4-Way Motion Mode Pill Selector (步进 / 连转 / 定角 / 摆扫)
        Surface(
            shape = RoundedCornerShape(13.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val modes = listOf(
                    DamiaoControlMode.STEP to "步进",
                    DamiaoControlMode.CONTINUOUS to "连转",
                    DamiaoControlMode.TARGET to "定角",
                    DamiaoControlMode.SWEEP to "摆扫"
                )
                modes.forEach { (mode, title) ->
                    val selected = state.damiaoMode == mode
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                        },
                        tonalElevation = if (selected) 2.dp else 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectMode(mode)
                            }
                            .testTag("damiao_mode_${mode.name.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }

        // 3. Mode-Specific Control Deck
        AnimatedContent(
            targetState = state.damiaoMode,
            transitionSpec = {
                if (state.reduceMotion) {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                } else {
                    fadeIn(tween(130)) togetherWith fadeOut(tween(100))
                }
            },
            label = "damiao_mode_body"
        ) { mode ->
            when (mode) {
                DamiaoControlMode.STEP -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val negActive = state.damiaoAutoState == DamiaoAutoState.HOLDING_STEP &&
                            state.activeDamiaoJog < 0
                        val posActive = state.damiaoAutoState == DamiaoAutoState.HOLDING_STEP &&
                            state.activeDamiaoJog > 0

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HoldActionButton(
                                label = if (negActive) "已发送 -5°" else "反向 -5°",
                                icon = Icons.Rounded.RotateLeft,
                                contentDesc = "按住反向单步点动 5 度",
                                enabled = state.canJogDamiao || negActive,
                                active = negActive,
                                onPress = { onStepJog(-1) },
                                onRelease = { onStepJog(0) },
                                onMultiTouchConflict = onMultiTouchConflict,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(58.dp)
                                    .testTag("damiao_jog_neg_button")
                            )
                            HoldActionButton(
                                label = if (posActive) "已发送 +5°" else "正向 +5°",
                                icon = Icons.Rounded.RotateRight,
                                contentDesc = "按住正向单步点动 5 度",
                                enabled = state.canJogDamiao || posActive,
                                active = posActive,
                                onPress = { onStepJog(1) },
                                onRelease = { onStepJog(0) },
                                onMultiTouchConflict = onMultiTouchConflict,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(58.dp)
                                    .testTag("damiao_jog_pos_button")
                            )
                        }
                        Text(
                            text = "单步精调：每次按下前进 5°，松开可再次步进",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                DamiaoControlMode.CONTINUOUS -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val negCruise = state.damiaoAutoState == DamiaoAutoState.CONTINUOUS_CRUISE &&
                            state.damiaoContinuousDirection < 0
                        val posCruise = state.damiaoAutoState == DamiaoAutoState.CONTINUOUS_CRUISE &&
                            state.damiaoContinuousDirection > 0

                        Text(
                            text = "连转速度上限（rad/s）",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((speed, label) in listOf(250 to "低 · 0.25", 500 to "中 · 0.5", 750 to "高 · 0.75")) {
                                FilterChip(
                                    selected = state.damiaoSpeed == speed,
                                    onClick = { onSpeedChange(speed) },
                                    enabled = state.damiaoSpeedAvailable &&
                                        state.damiaoAutoState == DamiaoAutoState.IDLE,
                                    label = { Text(label, maxLines = 1) }
                                )
                            }
                        }
                        if (!state.damiaoSpeedAvailable) {
                            Text("调速需要 v1.3 固件及有效云台反馈",
                                style = MaterialTheme.typography.labelSmall)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HoldActionButton(
                                label = if (negCruise) "正在左旋..." else "按住左旋",
                                icon = Icons.Rounded.FastRewind,
                                contentDesc = "按住持续左旋，松手即停",
                                enabled = state.canJogDamiao || negCruise,
                                active = negCruise,
                                onPress = { onContinuousHold(-1) },
                                onRelease = { onContinuousHold(0) },
                                onMultiTouchConflict = onMultiTouchConflict,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(58.dp)
                                    .testTag("damiao_cruise_neg_button")
                            )
                            HoldActionButton(
                                label = if (posCruise) "正在右旋..." else "按住右旋",
                                icon = Icons.Rounded.FastForward,
                                contentDesc = "按住持续右旋，松手即停",
                                enabled = state.canJogDamiao || posCruise,
                                active = posCruise,
                                onPress = { onContinuousHold(1) },
                                onRelease = { onContinuousHold(0) },
                                onMultiTouchConflict = onMultiTouchConflict,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(58.dp)
                                    .testTag("damiao_cruise_pos_button")
                            )
                        }
                        Text(
                            text = "按住连转 · 松手或达 ±166° 自动停机",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                DamiaoControlMode.TARGET -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Quick preset angle pills
                        val presets = listOf(-90f, -45f, 0f, 45f, 90f)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { deg ->
                                val isSelected = kotlin.math.abs(state.damiaoTargetInputDeg - deg) < 1f
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLowest
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onTargetDegChange(deg)
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (deg == 0f) "0°" else String.format(Locale.US, "%+.0f°", deg),
                                            style = TelemetryNumberSmall,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Fine target slider (-165..+165 deg, 5-deg steps with haptic tick)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "目标角度",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%+.0f°", state.damiaoTargetInputDeg),
                                        style = TelemetryNumberSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = state.damiaoTargetInputDeg,
                                    onValueChange = { raw ->
                                        val snapped = ((raw / 5f).roundToInt() * 5f).coerceIn(-165f, 165f)
                                        if (snapped != state.damiaoTargetInputDeg) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onTargetDegChange(snapped)
                                        }
                                    },
                                    valueRange = -165f..165f,
                                    steps = 65,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("damiao_target_slider")
                                )
                            }

                            val movingTarget = state.damiaoAutoState == DamiaoAutoState.MOVING_TO_TARGET
                            Button(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (movingTarget) onStopDamiao() else onStartGotoTarget()
                                },
                                enabled = state.canJogDamiao || movingTarget,
                                colors = if (movingTarget) {
                                    ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    )
                                } else {
                                    ButtonDefaults.buttonColors()
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("damiao_goto_execute_button")
                            ) {
                                Icon(
                                    imageVector = if (movingTarget) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (movingTarget) "停止" else "执行")
                            }
                        }
                    }
                }

                DamiaoControlMode.SWEEP -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val spans = listOf(30, 45, 60, 90)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            spans.forEach { span ->
                                val selected = state.damiaoSweepSpanDeg == span
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLowest
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = state.damiaoAutoState != DamiaoAutoState.SWEEPING) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSweepSpanChange(span)
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "±${span}°",
                                            style = TelemetryNumberSmall,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        val sweeping = state.damiaoAutoState == DamiaoAutoState.SWEEPING
                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleSweep()
                            },
                            enabled = state.canJogDamiao || sweeping,
                            colors = if (sweeping) {
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("damiao_sweep_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (sweeping) Icons.Rounded.Stop else Icons.Rounded.Sync,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (sweeping) {
                                    "停止往复摆扫"
                                } else {
                                    "开始测绘往复摆扫（±${state.damiaoSweepSpanDeg}°）"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Semi-circular degree protractor gauge (-170° .. +170°) showing 0° home tick,
 * optional amber target marker, and live CAN measured angle needle.
 */
@Composable
private fun GimbalArcGauge(
    currentDeg: Float,
    valid: Boolean,
    goalDeg: Float?,
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val tickColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val activeColor = MaterialTheme.colorScheme.primary
    val goalColor = LocalSemanticStatusColors.current.warning

    Canvas(modifier = modifier) {
        val strokePx = 5.dp.toPx()
        val radius = (size.width / 2f - strokePx).coerceAtMost(size.height - strokePx * 1.2f)
        val center = Offset(size.width / 2f, size.height - strokePx * 0.6f)
        val arcTopLeft = Offset(center.x - radius, center.y - radius)
        val arcSize = Size(radius * 2f, radius * 2f)

        // Background semi-circle (-180°..0° in Compose drawArc coordinates, where -90° is top 12 o'clock)
        drawArc(
            color = trackColor,
            startAngle = 188f,
            sweepAngle = 164f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round)
        )

        // 0° top center home tick
        drawLine(
            color = tickColor,
            start = Offset(center.x, center.y - radius - 3.dp.toPx()),
            end = Offset(center.x, center.y - radius + 4.dp.toPx()),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )

        // Target angle marker dot on the arc
        if (goalDeg != null) {
            val clampedGoal = goalDeg.coerceIn(-170f, 170f)
            val rad = Math.toRadians((-90.0 + clampedGoal * (82.0 / 170.0)))
            val gx = center.x + (radius * cos(rad)).toFloat()
            val gy = center.y + (radius * sin(rad)).toFloat()
            drawCircle(
                color = goalColor,
                radius = 3.8.dp.toPx(),
                center = Offset(gx, gy)
            )
        }

        // Live CAN angle swept arc & needle from 0°
        if (valid) {
            val clamped = currentDeg.coerceIn(-170f, 170f)
            val mappedSweep = clamped * (82f / 170f)
            drawArc(
                color = activeColor,
                startAngle = 270f,
                sweepAngle = mappedSweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            val needleRad = Math.toRadians((-90.0 + mappedSweep))
            val tip = Offset(
                x = center.x + ((radius - 2.dp.toPx()) * cos(needleRad)).toFloat(),
                y = center.y + ((radius - 2.dp.toPx()) * sin(needleRad)).toFloat()
            )
            drawLine(
                color = activeColor,
                start = center,
                end = tip,
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = activeColor,
                radius = 3.dp.toPx(),
                center = center
            )
        }
    }
}
