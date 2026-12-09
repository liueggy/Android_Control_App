package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.protocol.C50cProtocol
import com.example.ui.theme.LocalSemanticStatusColors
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
    onDamiaoJog: (Int) -> Unit = {},
    onStopHeld: () -> Unit,
    onMaxVChange: (Int) -> Unit,
    onMaxWChange: (Int) -> Unit,
    onReleaseControl: () -> Unit,
    onRearmControl: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header + D-Pad / Joystick mode switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "底盘操控",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (state.canDrive) "按住行驶 · 松开即停" else "连接并就绪后启用操控",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FilledTonalButton(
                    onClick = { onToggleControlMode(!state.useJoystick) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("control_mode_toggle_button")
                ) {
                    Icon(
                        imageVector = if (state.useJoystick) Icons.Rounded.OpenWith else Icons.Rounded.Gamepad,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (state.useJoystick) "切换方向键" else "切换摇杆",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            // Control Surface (D-Pad or Virtual Joystick)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(224.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = state.useJoystick,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    label = "control_surface"
                ) { joystickMode ->
                    if (joystickMode) {
                        ChassisJoystick(
                            enabled = state.canDrive,
                            joyX = state.joyX,
                            joyY = state.joyY,
                            onVectorChange = onJoystickChange,
                            onRelease = onStopHeld
                        )
                    } else {
                        ChassisDpad(
                            enabled = state.canDrive,
                            activeDirection = state.activeDpad,
                            onDirectionChange = onDpadChange,
                            onStop = onStopHeld
                        )
                    }
                }
            }

            // Velocity Limit Sliders (30..600 mm/s, 100..400 mrad/s)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                LimitSliderBlock(
                    label = "前进上限",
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
                    label = "转向上限",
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

            // Release / Claim Control Ownership Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onReleaseControl,
                    enabled = state.connected && !state.paused,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("release_control_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PanTool,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("释放控制")
                }

                FilledTonalButton(
                    onClick = onRearmControl,
                    enabled = state.connected && (state.paused || !state.claimed),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("claim_control_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("申请控制")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

            // Lift Platform Control Strip (按住升/降，松开自动停)
            LiftControlStrip(
                enabled = state.canDrive,
                activeLift = state.activeLift,
                onLiftChange = onLiftChange,
                onLiftStop = onLiftStop
            )

            // Damiao CAN Position Diagnostics Strip (0x5c..0xa7)
            DamiaoCanStatusStrip(
                fresh = state.damiaoFresh,
                valid = state.damiaoValid,
                statusText = state.damiaoStatusText
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiftHoldButton(
                    label = "反向点动", icon = Icons.Rounded.ArrowLeft,
                    contentDesc = "按住反向点动约 2.9 度",
                    enabled = state.canDrive && state.damiaoFresh && state.damiaoValid,
                    active = false, onPress = { onDamiaoJog(-1) },
                    onRelease = { onDamiaoJog(0) }, modifier = Modifier.weight(1f)
                )
                LiftHoldButton(
                    label = "正向点动", icon = Icons.Rounded.ArrowRight,
                    contentDesc = "按住正向点动约 2.9 度",
                    enabled = state.canDrive && state.damiaoFresh && state.damiaoValid,
                    active = false, onPress = { onDamiaoJog(1) },
                    onRelease = { onDamiaoJog(0) }, modifier = Modifier.weight(1f)
                )
            }

            // Footer with Emergency Stop All button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "按住行驶 · 松开即停",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(
                    onClick = onStopHeld,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("stop_all_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("停止行驶", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun LiftControlStrip(
    enabled: Boolean,
    activeLift: LiftDirection,
    onLiftChange: (LiftDirection) -> Unit,
    onLiftStop: () -> Unit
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
                    text = "升降平台",
                    style = MaterialTheme.typography.titleSmall
                )
            }
            Text(
                text = when (activeLift) {
                    LiftDirection.UP -> "正在上升"
                    LiftDirection.DOWN -> "正在下降"
                    LiftDirection.NONE -> "按住升降 · 松开即停"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (activeLift != LiftDirection.NONE) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiftHoldButton(
                label = "升",
                icon = Icons.Rounded.ArrowUpward,
                contentDesc = stringResource(R.string.cd_lift_up),
                enabled = enabled,
                active = activeLift == LiftDirection.UP,
                onPress = { onLiftChange(LiftDirection.UP) },
                onRelease = { onLiftChange(LiftDirection.NONE) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("lift_up_button")
            )
            LiftHoldButton(
                label = "降",
                icon = Icons.Rounded.ArrowDownward,
                contentDesc = stringResource(R.string.cd_lift_down),
                enabled = enabled,
                active = activeLift == LiftDirection.DOWN,
                onPress = { onLiftChange(LiftDirection.DOWN) },
                onRelease = { onLiftChange(LiftDirection.NONE) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("lift_down_button")
            )
            LiftBrakeButton(
                label = "停",
                contentDesc = stringResource(R.string.cd_lift_stop),
                enabled = enabled,
                onStop = onLiftStop,
                modifier = Modifier
                    .weight(0.85f)
                    .height(48.dp)
                    .testTag("lift_stop_button")
            )
        }
    }
}

@Composable
private fun LiftHoldButton(
    label: String,
    icon: ImageVector,
    contentDesc: String,
    enabled: Boolean,
    active: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val bgColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.primary
            enabled -> MaterialTheme.colorScheme.surfaceContainerLowest
            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
        },
        label = "lift_bg"
    )
    val fgColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.onPrimary
            enabled -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        },
        label = "lift_fg"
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
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            change.consume()
                        }
                    } finally {
                        onRelease()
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
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fgColor
            )
        }
    }
}

@Composable
private fun LiftBrakeButton(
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
private fun DamiaoCanStatusStrip(
    fresh: Boolean,
    valid: Boolean,
    statusText: String
) {
    val semantic = LocalSemanticStatusColors.current
    val dotColor by animateColorAsState(
        targetValue = when {
            valid -> semantic.online
            fresh -> semantic.warning
            else -> MaterialTheme.colorScheme.outline
        },
        label = "damiao_dot"
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = 1.dp,
            color = if (valid) {
                semantic.online.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("damiao_can_status_strip")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "达妙 CAN",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = statusText,
                    style = TelemetryNumberSmall,
                    color = if (valid) {
                        MaterialTheme.colorScheme.onSurface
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

@Composable
private fun ChassisDpad(
    enabled: Boolean,
    activeDirection: DpadDirection,
    onDirectionChange: (DpadDirection) -> Unit,
    onStop: () -> Unit
) {
    val gap = 8.dp
    val buttonSize = 68.dp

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
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val containerColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.primary
            enabled -> MaterialTheme.colorScheme.surfaceContainerLowest
            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
        },
        label = "dpad_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.onPrimary
            enabled -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        },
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
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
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
    onRelease: () -> Unit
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
            .size(216.dp)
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
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                break
                            }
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
            val knobRadius = 32.dp.toPx()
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
                color = outlineColor.copy(alpha = 0.55f),
                radius = outerRadius * 0.68f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(
                color = outlineColor.copy(alpha = 0.35f),
                radius = outerRadius * 0.36f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            val crossLen = outerRadius * 0.86f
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
