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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowDropUp
import androidx.compose.material.icons.rounded.ArrowLeft
import androidx.compose.material.icons.rounded.ArrowRight
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.protocol.C50cProtocol
import com.example.ui.theme.LocalSemanticStatusColors
import com.example.ui.theme.TelemetryNumberMedium
import com.example.ui.theme.TelemetryNumberSmall
import com.example.viewmodel.ChassisUiState
import com.example.viewmodel.DpadDirection
import com.example.viewmodel.LiftDirection
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun ControlDeckCard(
    state: ChassisUiState,
    onToggleControlMode: (Boolean) -> Unit,
    onDpadChange: (DpadDirection) -> Unit,
    onJoystickChange: (Float, Float) -> Unit,
    onLiftChange: (LiftDirection) -> Unit,
    onLiftStop: () -> Unit,
    onDamiaoJog: (Int) -> Unit,
    onStopHeld: () -> Unit,
    onMultiTouchConflict: () -> Unit,
    onMaxVChange: (Int) -> Unit,
    onMaxWChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalSemanticStatusColors.current
    val isDriving = state.activeDpad != DpadDirection.NONE || state.joyX != 0f || state.joyY != 0f
    val isLifting = state.activeLift != LiftDirection.NONE
    val isJogging = state.activeDamiaoJog != 0

    val driveEnabled = state.canDrive && !isLifting && !isJogging
    val liftEnabled = state.canDrive && !isDriving && !isJogging

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Drive Header + Mode Switch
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
                        text = "底盘行走",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (state.canDrive) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ) {
                        Text(
                            text = if (state.canDrive) "可操控" else state.gateReasonText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.canDrive) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                semantic.warning
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                FilledTonalButton(
                    onClick = { onToggleControlMode(!state.useJoystick) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("control_mode_toggle_button")
                ) {
                    Icon(
                        imageVector = if (state.useJoystick) Icons.Rounded.OpenWith else Icons.Rounded.Gamepad,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (state.useJoystick) "方向键" else "摇杆",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            // Inline Target vs Measured Wheel Velocity Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InlineSpeedCell(
                    label = "目标指令",
                    value = "${state.cmdVx} / ${state.cmdWz}",
                    modifier = Modifier
                        .weight(1.1f)
                        .testTag("metric_cmd_v")
                )
                InlineSpeedCell(
                    label = "左轮实测",
                    value = if (state.feedbackFresh) "${state.leftWheelMms} mm/s" else "—",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metric_left_wheel")
                )
                InlineSpeedCell(
                    label = "右轮实测",
                    value = if (state.feedbackFresh) "${state.rightWheelMms} mm/s" else "—",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metric_right_wheel")
                )
            }

            // Control Surface (D-Pad or Virtual Joystick)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(216.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = state.useJoystick,
                    transitionSpec = {
                        if (state.reduceMotion) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else {
                            fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                        }
                    },
                    label = "control_surface"
                ) { joystickMode ->
                    if (joystickMode) {
                        ChassisJoystick(
                            enabled = driveEnabled,
                            joyX = state.joyX,
                            joyY = state.joyY,
                            onVectorChange = onJoystickChange,
                            onRelease = onStopHeld,
                            onMultiTouchConflict = onMultiTouchConflict
                        )
                    } else {
                        ChassisDpad(
                            enabled = driveEnabled,
                            activeDirection = state.activeDpad,
                            onDirectionChange = onDpadChange,
                            onStop = onStopHeld,
                            onMultiTouchConflict = onMultiTouchConflict
                        )
                    }
                }
            }

            // Velocity Limit Sliders
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LimitSliderBlock(
                    label = "线速上限",
                    value = state.maxV,
                    unit = "mm/s",
                    min = C50cProtocol.MIN_V,
                    max = C50cProtocol.MAX_V,
                    step = C50cProtocol.STEP_V,
                    onValueChange = onMaxVChange,
                    testTagName = "slider_max_v",
                    modifier = Modifier.weight(1f)
                )
                LimitSliderBlock(
                    label = "角速上限",
                    value = state.maxW,
                    unit = "mrad/s",
                    min = C50cProtocol.MIN_W,
                    max = C50cProtocol.MAX_W,
                    step = C50cProtocol.STEP_W,
                    onValueChange = onMaxWChange,
                    testTagName = "slider_max_w",
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 2. Lift Platform Control Strip (Open-loop tagged clearly)
            LiftControlStrip(
                enabled = liftEnabled,
                stopEnabled = state.canDrive,
                activeLift = state.activeLift,
                onLiftChange = onLiftChange,
                onLiftStop = onLiftStop,
                onMultiTouchConflict = onMultiTouchConflict
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 3. Damiao Gimbal Single-Step Jog Strip (Degrees primary, concise state)
            DamiaoControlStrip(
                state = state,
                onDamiaoJog = onDamiaoJog,
                onMultiTouchConflict = onMultiTouchConflict
            )
        }
    }
}

@Composable
private fun InlineSpeedCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(11.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = TelemetryNumberSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LiftControlStrip(
    enabled: Boolean,
    stopEnabled: Boolean,
    activeLift: LiftDirection,
    onLiftChange: (LiftDirection) -> Unit,
    onLiftStop: () -> Unit,
    onMultiTouchConflict: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lift_control_strip"),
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
                    imageVector = Icons.Rounded.Height,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = "升降立柱",
                    style = MaterialTheme.typography.titleSmall
                )
            }
            Surface(
                shape = CircleShape,
                color = if (activeLift != LiftDirection.NONE) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Text(
                    text = when (activeLift) {
                        LiftDirection.UP -> "请求上升 · 无位置反馈"
                        LiftDirection.DOWN -> "请求下降 · 无位置反馈"
                        LiftDirection.NONE -> "无位置反馈"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (activeLift != LiftDirection.NONE) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HoldActionButton(
                label = "升",
                icon = Icons.Rounded.ArrowUpward,
                contentDesc = stringResource(R.string.cd_lift_up),
                enabled = enabled,
                active = activeLift == LiftDirection.UP,
                onPress = { onLiftChange(LiftDirection.UP) },
                onRelease = { onLiftChange(LiftDirection.NONE) },
                onMultiTouchConflict = onMultiTouchConflict,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("lift_up_button")
            )
            HoldActionButton(
                label = "降",
                icon = Icons.Rounded.ArrowDownward,
                contentDesc = stringResource(R.string.cd_lift_down),
                enabled = enabled,
                active = activeLift == LiftDirection.DOWN,
                onPress = { onLiftChange(LiftDirection.DOWN) },
                onRelease = { onLiftChange(LiftDirection.NONE) },
                onMultiTouchConflict = onMultiTouchConflict,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("lift_down_button")
            )
            InstantBrakeButton(
                label = "停",
                contentDesc = stringResource(R.string.cd_lift_stop),
                enabled = stopEnabled,
                onStop = onLiftStop,
                modifier = Modifier
                    .weight(0.85f)
                    .height(50.dp)
                    .testTag("lift_stop_button")
            )
        }
    }
}

@Composable
private fun DamiaoControlStrip(
    state: ChassisUiState,
    onDamiaoJog: (Int) -> Unit,
    onMultiTouchConflict: () -> Unit
) {
    val semantic = LocalSemanticStatusColors.current
    val dotColor by animateColorAsState(
        targetValue = when {
            state.damiaoValid -> semantic.online
            state.damiaoFresh -> semantic.warning
            else -> MaterialTheme.colorScheme.outline
        },
        label = "damiao_dot"
    )
    val canTagText = when {
        !state.connected -> "未连接"
        !state.damiaoFresh -> "回包过期"
        state.damiaoValid -> "CAN 实时"
        else -> "待回包"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("damiao_can_status_strip"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    text = "达妙云台",
                    style = MaterialTheme.typography.titleSmall
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Text(
                            text = canTagText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "按住单步",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
                Text(
                    text = state.damiaoAngleText,
                    style = TelemetryNumberMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.damiaoValid) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val negActive = state.activeDamiaoJog == -1
            val posActive = state.activeDamiaoJog == 1

            HoldActionButton(
                label = if (negActive) "已请求 -2.9°" else "反向 -2.9°",
                icon = Icons.Rounded.RotateLeft,
                contentDesc = "按住反向单步点动约 2.9 度，松开可再次点动",
                enabled = state.canJogDamiao || negActive,
                active = negActive,
                onPress = { onDamiaoJog(-1) },
                onRelease = { onDamiaoJog(0) },
                onMultiTouchConflict = onMultiTouchConflict,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("damiao_jog_neg_button")
            )
            HoldActionButton(
                label = if (posActive) "已请求 +2.9°" else "正向 +2.9°",
                icon = Icons.Rounded.RotateRight,
                contentDesc = "按住正向单步点动约 2.9 度，松开可再次点动",
                enabled = state.canJogDamiao || posActive,
                active = posActive,
                onPress = { onDamiaoJog(1) },
                onRelease = { onDamiaoJog(0) },
                onMultiTouchConflict = onMultiTouchConflict,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("damiao_jog_pos_button")
            )
        }
    }
}

/**
 * Momentary hold button with immediate haptic feedback, press highlight,
 * out-of-bounds slide-out cancellation, and multi-touch conflict reset.
 */
@Composable
private fun HoldActionButton(
    label: String,
    icon: ImageVector,
    contentDesc: String,
    enabled: Boolean,
    active: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    onMultiTouchConflict: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val bgColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.primary
            enabled -> MaterialTheme.colorScheme.surfaceContainerLowest
            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
        },
        animationSpec = tween(80),
        label = "hold_bg"
    )
    val fgColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.onPrimary
            enabled -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        },
        animationSpec = tween(80),
        label = "hold_fg"
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(
            width = if (active) 2.dp else 1.dp,
            color = if (active) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (enabled) 0.9f else 0.4f)
            }
        ),
        tonalElevation = if (active) 3.dp else 0.dp,
        modifier = modifier
            .semantics { contentDescription = contentDesc }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPress()
                    val slopPx = 14.dp.toPx()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1) {
                                onMultiTouchConflict()
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            val pos = change.position
                            if (pos.x < -slopPx || pos.x > size.width + slopPx ||
                                pos.y < -slopPx || pos.y > size.height + slopPx
                            ) {
                                break
                            }
                            change.consume()
                        }
                    } finally {
                        onRelease()
                    }
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fgColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun InstantBrakeButton(
    label: String,
    contentDesc: String,
    enabled: Boolean,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val bgColor = if (enabled) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
    }
    val fgColor = if (enabled) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        modifier = modifier
            .semantics { contentDescription = contentDesc }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onStop()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) break
                        change.consume()
                    }
                }
            }
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fgColor
            )
        }
    }
}

@Composable
private fun ChassisDpad(
    enabled: Boolean,
    activeDirection: DpadDirection,
    onDirectionChange: (DpadDirection) -> Unit,
    onStop: () -> Unit,
    onMultiTouchConflict: () -> Unit
) {
    val gap = 8.dp
    val buttonSize = 66.dp

    Column(
        verticalArrangement = Arrangement.spacedBy(gap),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.testTag("dpad_container")
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            Spacer(modifier = Modifier.size(buttonSize))
            DpadHoldButton(
                icon = Icons.Rounded.ArrowDropUp,
                contentDesc = stringResource(R.string.cd_dpad_forward),
                enabled = enabled,
                active = activeDirection == DpadDirection.FORWARD,
                onPress = { onDirectionChange(DpadDirection.FORWARD) },
                onRelease = onStop,
                onMultiTouchConflict = onMultiTouchConflict,
                modifier = Modifier
                    .size(buttonSize)
                    .testTag("dpad_forward_button")
            )
            Spacer(modifier = Modifier.size(buttonSize))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            DpadHoldButton(
                icon = Icons.Rounded.ArrowLeft,
                contentDesc = stringResource(R.string.cd_dpad_left),
                enabled = enabled,
                active = activeDirection == DpadDirection.LEFT,
                onPress = { onDirectionChange(DpadDirection.LEFT) },
                onRelease = onStop,
                onMultiTouchConflict = onMultiTouchConflict,
                modifier = Modifier
                    .size(buttonSize)
                    .testTag("dpad_left_button")
            )
            DpadStopButton(
                contentDesc = stringResource(R.string.cd_dpad_stop),
                onStop = onStop,
                modifier = Modifier
                    .size(buttonSize)
                    .testTag("dpad_stop_button")
            )
            DpadHoldButton(
                icon = Icons.Rounded.ArrowRight,
                contentDesc = stringResource(R.string.cd_dpad_right),
                enabled = enabled,
                active = activeDirection == DpadDirection.RIGHT,
                onPress = { onDirectionChange(DpadDirection.RIGHT) },
                onRelease = onStop,
                onMultiTouchConflict = onMultiTouchConflict,
                modifier = Modifier
                    .size(buttonSize)
                    .testTag("dpad_right_button")
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            Spacer(modifier = Modifier.size(buttonSize))
            DpadHoldButton(
                icon = Icons.Rounded.ArrowDropDown,
                contentDesc = stringResource(R.string.cd_dpad_backward),
                enabled = enabled,
                active = activeDirection == DpadDirection.BACKWARD,
                onPress = { onDirectionChange(DpadDirection.BACKWARD) },
                onRelease = onStop,
                onMultiTouchConflict = onMultiTouchConflict,
                modifier = Modifier
                    .size(buttonSize)
                    .testTag("dpad_backward_button")
            )
            Spacer(modifier = Modifier.size(buttonSize))
        }
    }
}

@Composable
private fun DpadHoldButton(
    icon: ImageVector,
    contentDesc: String,
    enabled: Boolean,
    active: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    onMultiTouchConflict: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val containerColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.primary
            enabled -> MaterialTheme.colorScheme.surfaceContainerLowest
            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
        },
        animationSpec = tween(70),
        label = "dpad_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.onPrimary
            enabled -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        },
        animationSpec = tween(70),
        label = "dpad_fg"
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(
            width = if (active) 2.dp else 1.dp,
            color = if (active) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (enabled) 0.9f else 0.4f)
            }
        ),
        tonalElevation = if (active) 4.dp else 1.dp,
        modifier = modifier
            .semantics { contentDescription = contentDesc }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPress()
                    val slopPx = 14.dp.toPx()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1) {
                                onMultiTouchConflict()
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            val pos = change.position
                            if (pos.x < -slopPx || pos.x > size.width + slopPx ||
                                pos.y < -slopPx || pos.y > size.height + slopPx
                            ) {
                                break
                            }
                            change.consume()
                        }
                    } finally {
                        onRelease()
                    }
                }
            }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

@Composable
private fun DpadStopButton(
    contentDesc: String,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.error,
        tonalElevation = 3.dp,
        modifier = modifier
            .semantics { contentDescription = contentDesc }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onStop()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) break
                        change.consume()
                    }
                }
            }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onError,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun ChassisJoystick(
    enabled: Boolean,
    joyX: Float,
    joyY: Float,
    onVectorChange: (Float, Float) -> Unit,
    onRelease: () -> Unit,
    onMultiTouchConflict: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val surfaceLowest = MaterialTheme.colorScheme.surfaceContainerLowest
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val disabledColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val joystickDesc = stringResource(R.string.cd_joystick)

    Box(
        modifier = Modifier
            .size(210.dp)
            .semantics { contentDescription = joystickDesc }
            .testTag("joystick_pad")
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)

                    fun dispatchFrom(pos: Offset) {
                        val halfW = size.width / 2f
                        val halfH = size.height / 2f
                        if (halfW <= 0f || halfH <= 0f) return
                        var dx = (pos.x - halfW) / halfW
                        var dy = (pos.y - halfH) / halfH
                        val mag = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                        if (mag > 1f) {
                            dx /= mag
                            dy /= mag
                        }
                        onVectorChange(dx, dy)
                    }

                    dispatchFrom(down.position)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1) {
                                onMultiTouchConflict()
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            change.consume()
                            dispatchFrom(change.position)
                        }
                    } finally {
                        onRelease()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerRadius = size.minDimension / 2f - 4.dp.toPx()
            val knobRadius = 31.dp.toPx()
            val maxTravel = (outerRadius - knobRadius * 0.85f).coerceAtLeast(1f)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(surfaceLowest, surfaceHigh),
                    center = center,
                    radius = outerRadius
                ),
                radius = outerRadius,
                center = center
            )

            drawCircle(
                color = if (enabled) outlineColor else outlineColor.copy(alpha = 0.45f),
                radius = outerRadius,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawCircle(
                color = outlineColor.copy(alpha = 0.5f),
                radius = outerRadius * 0.66f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            val crossLen = outerRadius * 0.85f
            drawLine(
                color = outlineColor.copy(alpha = 0.35f),
                start = Offset(center.x - crossLen, center.y),
                end = Offset(center.x + crossLen, center.y),
                strokeWidth = 1.dp.toPx()
            )
            drawLine(
                color = outlineColor.copy(alpha = 0.35f),
                start = Offset(center.x, center.y - crossLen),
                end = Offset(center.x, center.y + crossLen),
                strokeWidth = 1.dp.toPx()
            )

            val knobCenter = Offset(
                x = center.x + joyX * maxTravel,
                y = center.y + joyY * maxTravel
            )

            if (enabled && (joyX != 0f || joyY != 0f)) {
                drawLine(
                    color = primaryColor.copy(alpha = 0.5f),
                    start = center,
                    end = knobCenter,
                    strokeWidth = 4.dp.toPx()
                )
                drawCircle(
                    color = primaryContainer.copy(alpha = 0.55f),
                    radius = knobRadius + 7.dp.toPx(),
                    center = knobCenter
                )
            }

            drawCircle(
                color = if (enabled) primaryColor else disabledColor,
                radius = knobRadius,
                center = knobCenter
            )
            drawCircle(
                color = if (enabled) onPrimary.copy(alpha = 0.25f) else onPrimary.copy(alpha = 0.1f),
                radius = knobRadius * 0.45f,
                center = knobCenter,
                style = Stroke(width = 2.dp.toPx())
            )
        }
    }
}

@Composable
private fun LimitSliderBlock(
    label: String,
    value: Int,
    unit: String,
    min: Int,
    max: Int,
    step: Int,
    onValueChange: (Int) -> Unit,
    testTagName: String,
    modifier: Modifier = Modifier
) {
    val stepsCount = ((max - min) / step - 1).coerceAtLeast(0)
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value.toString(),
                    style = TelemetryNumberSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { raw ->
                val snapped = ((raw - min) / step).roundToInt() * step + min
                onValueChange(snapped.coerceIn(min, max))
            },
            valueRange = min.toFloat()..max.toFloat(),
            steps = stepsCount,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTagName)
        )
    }
}
