package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.protocol.C50cProtocol
import com.example.ui.theme.TelemetryNumberSmall
import com.example.viewmodel.ChassisUiState
import com.example.viewmodel.ControlTab
import com.example.viewmodel.DamiaoAutoState
import com.example.viewmodel.DamiaoControlMode
import com.example.viewmodel.DpadDirection
import com.example.viewmodel.LiftDirection
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Unified Single-Screen Cockpit Control Bay:
 * Switches cleanly in-place between 行走 / 云台 / 升降 / 诊断 so the 3D robot viewport
 * and active controls are always visible together on one phone screen.
 */
@Composable
fun ControlDeckCard(
    state: ChassisUiState,
    onSelectTab: (ControlTab) -> Unit,
    onToggleControlMode: (Boolean) -> Unit,
    onDpadChange: (DpadDirection) -> Unit,
    onJoystickChange: (Float, Float) -> Unit,
    onLiftChange: (LiftDirection) -> Unit,
    onLiftStop: () -> Unit,
    onMarkLiftAtBottom: () -> Unit,
    onSelectDamiaoMode: (DamiaoControlMode) -> Unit,
    onDamiaoStepJog: (Int) -> Unit,
    onDamiaoContinuousHold: (Int) -> Unit,
    onDamiaoSpeedChange: (Int) -> Unit,
    onDamiaoHomeZero: () -> Unit,
    onDamiaoTargetDegChange: (Float) -> Unit,
    onDamiaoStartGotoTarget: () -> Unit,
    onDamiaoSweepSpanChange: (Int) -> Unit,
    onDamiaoToggleSweep: () -> Unit,
    onDamiaoStop: () -> Unit,
    onStopHeld: () -> Unit,
    onMultiTouchConflict: () -> Unit,
    onMaxVChange: (Int) -> Unit,
    onMaxWChange: (Int) -> Unit,
    onToggleReduceMotion: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDriving = state.activeDpad != DpadDirection.NONE || state.joyX != 0f || state.joyY != 0f
    val isLifting = state.activeLift != LiftDirection.NONE
    val isJogging = state.damiaoAutoState != DamiaoAutoState.IDLE || state.activeDamiaoJog != 0

    val tabs = ControlTab.entries
    val pager = rememberPagerState(initialPage = state.selectedTab.ordinal) { tabs.size }
    val scope = rememberCoroutineScope()

    val feedback = rememberControlFeedback()
    val navigation = remember(pager, scope, feedback) { ControlNavigation(pager, scope, feedback) }
    val activeTab = when {
        isDriving -> ControlTab.DRIVE
        isJogging -> ControlTab.GIMBAL
        isLifting -> ControlTab.LIFT
        else -> null
    }
    val navigating = navigation.scrubbing || pager.isScrollInProgress || navigation.destination != null
    LaunchedEffect(navigating, activeTab, pager.settledPage) {
        if (navigating) {
            if (activeTab != null) onStopHeld()
        } else {
            onSelectTab(tabs[pager.settledPage])
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().weight(1f),
            shape = PanelShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                val stageHeight = maxHeight

                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize().then(navigation.pageModifier).testTag("control_pager"),
                    userScrollEnabled = !navigation.scrubbing,
                    key = { tabs[it].name },
                    verticalAlignment = Alignment.Top,
                    pageSpacing = 16.dp
                ) { page ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (tabs[page]) {
                            ControlTab.DRIVE -> {
                                DriveDeckContent(
                                    state = state,
                                    driveEnabled = !navigating && state.canDrive && !isLifting && !isJogging,
                                    availableHeight = stageHeight,
                                    onToggleControlMode = onToggleControlMode,
                                    onDpadChange = onDpadChange,
                                    onJoystickChange = onJoystickChange,
                                    onStopHeld = onStopHeld,
                                    onMultiTouchConflict = onMultiTouchConflict,
                                    onMaxVChange = onMaxVChange,
                                    onMaxWChange = onMaxWChange
                                )
                            }

                            ControlTab.GIMBAL -> {
                                DamiaoControlPanel(
                                    state = state,
                                    navigating = navigating,
                                    onSelectMode = onSelectDamiaoMode,
                                    onStepJog = onDamiaoStepJog,
                                    onContinuousHold = onDamiaoContinuousHold,
                                    onSpeedChange = onDamiaoSpeedChange,
                                    onHomeZero = onDamiaoHomeZero,
                                    onTargetDegChange = onDamiaoTargetDegChange,
                                    onStartGotoTarget = onDamiaoStartGotoTarget,
                                    onSweepSpanChange = onDamiaoSweepSpanChange,
                                    onToggleSweep = onDamiaoToggleSweep,
                                    onStopDamiao = onDamiaoStop,
                                    onMultiTouchConflict = onMultiTouchConflict
                                )
                            }

                            ControlTab.LIFT -> {
                                LiftDeckContent(
                                    enabled = !navigating && state.canDrive && !isDriving && !isJogging,
                                    stopEnabled = state.canDrive,
                                    activeLift = state.activeLift,
                                    liftEstimatedFraction = state.liftEstimatedFraction,
                                    onLiftChange = onLiftChange,
                                    onLiftStop = onLiftStop,
                                    onMarkLiftAtBottom = onMarkLiftAtBottom,
                                    onMultiTouchConflict = onMultiTouchConflict
                                )
                            }

                            ControlTab.DIAGNOSTICS -> {
                                DiagnosticsDeckPanel(
                                    state = state,
                                    onToggleReduceMotion = onToggleReduceMotion
                                )
                            }
                        }
                    }
                }
            }
        }

        ControlDock(navigation, state.reduceMotion, activeTab)
    }
}

@Composable
private fun DriveDeckContent(
    state: ChassisUiState,
    driveEnabled: Boolean,
    availableHeight: Dp,
    onToggleControlMode: (Boolean) -> Unit,
    onDpadChange: (DpadDirection) -> Unit,
    onJoystickChange: (Float, Float) -> Unit,
    onStopHeld: () -> Unit,
    onMultiTouchConflict: () -> Unit,
    onMaxVChange: (Int) -> Unit,
    onMaxWChange: (Int) -> Unit
) {
    val feedback = rememberControlFeedback()
    // Adapt touch-pad height cleanly to screen size so sliders and pad both stay visible without scrolling
    val padHeight = when {
        availableHeight < 250.dp -> 158.dp
        availableHeight < 310.dp -> 176.dp
        availableHeight < 370.dp -> 196.dp
        else -> 236.dp
    }
    val dpadButtonSize = ((padHeight - 8.dp) / 3f).coerceIn(48.dp, 76.dp)

    val cmdFraction = animateFloatAsState(
        targetValue = (state.cmdVx / C50cProtocol.MAX_V.toFloat()).coerceIn(-1f, 1f),
        animationSpec = if (state.reduceMotion) snap() else tween(110),
        label = "cmd_bar"
    )
    val leftFraction = animateFloatAsState(
        targetValue = if (state.feedbackFresh) (state.leftWheelMms / C50cProtocol.MAX_V.toFloat()).coerceIn(-1f, 1f) else 0f,
        animationSpec = if (state.reduceMotion) snap() else tween(140),
        label = "left_bar"
    )
    val rightFraction = animateFloatAsState(
        targetValue = if (state.feedbackFresh) (state.rightWheelMms / C50cProtocol.MAX_V.toFloat()).coerceIn(-1f, 1f) else 0f,
        animationSpec = if (state.reduceMotion) snap() else tween(140),
        label = "right_bar"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Speed Telemetry Row + D-Pad / Joystick Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            InlineSpeedGaugeCell(
                index = 0,
                label = "指令 Vx/Wz",
                value = "${state.cmdVx}/${state.cmdWz}",
                signedFraction = cmdFraction,
                barColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .weight(1.08f)
                    .testTag("metric_cmd_v")
            )
            InlineSpeedGaugeCell(
                index = 1,
                label = "左轮 mm/s",
                value = if (state.feedbackFresh) state.leftWheelMms.toString() else "—",
                signedFraction = leftFraction,
                barColor = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .weight(0.96f)
                    .testTag("metric_left_wheel")
            )
            InlineSpeedGaugeCell(
                index = 2,
                label = "右轮 mm/s",
                value = if (state.feedbackFresh) state.rightWheelMms.toString() else "—",
                signedFraction = rightFraction,
                barColor = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .weight(0.96f)
                    .testTag("metric_right_wheel")
            )

            FilledTonalButton(
                onClick = { feedback.tap(); onToggleControlMode(!state.useJoystick) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = CircleShape,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("control_mode_toggle_button")
            ) {
                Icon(
                    imageVector = if (state.useJoystick) Icons.Rounded.OpenWith else Icons.Rounded.Gamepad,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (state.useJoystick) "按键" else "摇杆",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        // 2. Main Drive Touch Pad (D-Pad or Virtual Joystick)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(padHeight),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = state.useJoystick,
                transitionSpec = {
                    if (state.reduceMotion) {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    } else {
                        fadeIn(tween(140)) togetherWith fadeOut(tween(110))
                    }
                },
                label = "control_surface"
            ) { joystickMode ->
                if (joystickMode) {
                    ChassisJoystick(
                        enabled = driveEnabled,
                        padDiameter = padHeight - 6.dp,
                        joyX = state.joyX,
                        joyY = state.joyY,
                        onVectorChange = onJoystickChange,
                        onRelease = onStopHeld,
                        onMultiTouchConflict = onMultiTouchConflict
                    )
                } else {
                    ChassisDpad(
                        enabled = driveEnabled,
                        buttonSize = dpadButtonSize,
                        activeDirection = state.activeDpad,
                        onDirectionChange = onDpadChange,
                        onStop = onStopHeld,
                        onMultiTouchConflict = onMultiTouchConflict
                    )
                }
            }
        }

        // 3. Compact Dual Speed Sliders with Step-Tick Haptic Feedback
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
    }
}

@Composable
private fun LiftDeckContent(
    enabled: Boolean,
    stopEnabled: Boolean,
    activeLift: LiftDirection,
    liftEstimatedFraction: Float?,
    onLiftChange: (LiftDirection) -> Unit,
    onLiftStop: () -> Unit,
    onMarkLiftAtBottom: () -> Unit,
    onMultiTouchConflict: () -> Unit
) {
    val feedback = rememberControlFeedback()
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().testTag("lift_control_strip"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerLowest) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = CircleShape, color = colors.tertiaryContainer) {
                        Icon(Icons.Rounded.Height, null, Modifier.padding(9.dp).size(22.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("电动升降立柱", style = MaterialTheme.typography.titleMedium)
                        Text(
                            when (activeLift) {
                                LiftDirection.UP -> "请求上升 · 无高度回传"
                                LiftDirection.DOWN -> "请求下降 · 无高度回传"
                                LiftDirection.NONE -> "开环控制 · 无高度回传"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Text(
                        liftEstimatedFraction?.let { "估算 ${(it * 100).toInt()}%" } ?: "未校准",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.primary
                    )
                }
                if (liftEstimatedFraction != null) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { liftEstimatedFraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HoldActionButton(
                label = if (activeLift == LiftDirection.UP) "请求上升" else "按住上升",
                icon = Icons.Rounded.ArrowUpward,
                contentDesc = stringResource(R.string.cd_lift_up),
                enabled = enabled,
                active = activeLift == LiftDirection.UP,
                onPress = { onLiftChange(LiftDirection.UP) },
                onRelease = { onLiftChange(LiftDirection.NONE) },
                onMultiTouchConflict = onMultiTouchConflict,
                modifier = Modifier.weight(1f).height(64.dp).testTag("lift_up_button")
            )
            HoldActionButton(
                label = if (activeLift == LiftDirection.DOWN) "请求下降" else "按住下降",
                icon = Icons.Rounded.ArrowDownward,
                contentDesc = stringResource(R.string.cd_lift_down),
                enabled = enabled,
                active = activeLift == LiftDirection.DOWN,
                onPress = { onLiftChange(LiftDirection.DOWN) },
                onRelease = { onLiftChange(LiftDirection.NONE) },
                onMultiTouchConflict = onMultiTouchConflict,
                modifier = Modifier.weight(1f).height(64.dp).testTag("lift_down_button")
            )
        }

        InstantBrakeButton(
            label = "立即刹停",
            contentDesc = stringResource(R.string.cd_lift_stop),
            enabled = stopEnabled,
            onStop = onLiftStop,
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("lift_stop_button")
        )

        Text(
            text = "全程上升约 9.6 秒，下降约 9 秒。仅在平台实际到达最低点后校准。",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        FilledTonalButton(
            enabled = enabled && activeLift == LiftDirection.NONE,
            onClick = { feedback.tap(); onMarkLiftAtBottom() },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text("确认已在最低点")
        }
    }
}

@Composable
private fun InlineSpeedGaugeCell(
    index: Int,
    label: String,
    value: String,
    signedFraction: State<Float>,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val tickColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)

    Surface(
        modifier = modifier,
        shape = groupedShape(index, count = 3, horizontal = true),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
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
            // 3dp bidirectional zero-center micro bar
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
            ) {
                val r = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(color = trackColor, size = size, cornerRadius = r)
                val clamped = signedFraction.value.coerceIn(-1f, 1f)
                val half = size.width / 2f
                val w = abs(clamped) * half
                if (w > 0.5f) {
                    val left = if (clamped < 0f) half - w else half
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(left, 0f),
                        size = Size(w, size.height),
                        cornerRadius = r
                    )
                }
                drawLine(
                    color = tickColor,
                    start = Offset(half, -0.5f),
                    end = Offset(half, size.height + 0.5f),
                    strokeWidth = 1.5f
                )
            }
        }
    }
}

/**
 * Shared momentary hold button with 0.96x spring press tactile scale (non-layout-shifting),
 * immediate haptic tick, out-of-bounds slide-out cancel, and multi-touch conflict reset.
 */
@Composable
internal fun HoldActionButton(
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
    val haptic = rememberControlFeedback()
    var pressedLocal by remember { mutableStateOf(false) }
    val isPressed = active || pressedLocal

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.965f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "hold_scale"
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.primary
            enabled -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = tween(75),
        label = "hold_bg"
    )
    val fgColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.onPrimary
            enabled -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        },
        animationSpec = tween(75),
        label = "hold_fg"
    )

    Surface(
        shape = CircleShape,
        color = bgColor,
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .semantics { contentDescription = contentDesc }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressedLocal = true
                    haptic.tap()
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
                        pressedLocal = false
                        onRelease()
                    }
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(19.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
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
    val haptic = rememberControlFeedback()
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "brake_scale"
    )
    val bgColor = if (enabled) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
    }
    val fgColor = if (enabled) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    Surface(
        shape = CircleShape,
        color = bgColor,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .semantics { contentDescription = contentDesc }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    haptic.stop()
                    onStop()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            change.consume()
                        }
                    } finally {
                        pressed = false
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
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = fgColor
            )
        }
    }
}

@Composable
private fun ChassisDpad(
    enabled: Boolean,
    buttonSize: Dp,
    activeDirection: DpadDirection,
    onDirectionChange: (DpadDirection) -> Unit,
    onStop: () -> Unit,
    onMultiTouchConflict: () -> Unit
) {
    val gap = 4.dp

    Column(
        verticalArrangement = Arrangement.spacedBy(gap),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.testTag("dpad_container")
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            Spacer(modifier = Modifier.size(buttonSize))
            DpadHoldButton(
                icon = Icons.Rounded.ArrowUpward,
                shape = RoundedCornerShape(50, 50, 16, 16),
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
                icon = Icons.Rounded.ArrowBack,
                shape = RoundedCornerShape(50, 16, 16, 50),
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
                icon = Icons.Rounded.ArrowForward,
                shape = RoundedCornerShape(16, 50, 50, 16),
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
                icon = Icons.Rounded.ArrowDownward,
                shape = RoundedCornerShape(16, 16, 50, 50),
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
    shape: RoundedCornerShape,
    icon: ImageVector,
    contentDesc: String,
    enabled: Boolean,
    active: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    onMultiTouchConflict: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = rememberControlFeedback()
    val scale by animateFloatAsState(
        targetValue = if (active && enabled) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "dpad_scale"
    )
    val containerColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.primary
            enabled -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = tween(70),
        label = "dpad_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.onPrimary
            enabled -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        },
        animationSpec = tween(70),
        label = "dpad_fg"
    )

    Surface(
        shape = shape,
        color = containerColor,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .semantics { contentDescription = contentDesc }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptic.tap()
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
                modifier = Modifier.size(32.dp)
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
    val haptic = rememberControlFeedback()
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "dpad_stop_scale"
    )
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.error,
        tonalElevation = 3.dp,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .semantics { contentDescription = contentDesc }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    haptic.stop()
                    onStop()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            change.consume()
                        }
                    } finally {
                        pressed = false
                    }
                }
            }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onError,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun ChassisJoystick(
    enabled: Boolean,
    padDiameter: Dp,
    joyX: Float,
    joyY: Float,
    onVectorChange: (Float, Float) -> Unit,
    onRelease: () -> Unit,
    onMultiTouchConflict: () -> Unit
) {
    val haptic = rememberControlFeedback()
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
            .size(padDiameter)
            .semantics { contentDescription = joystickDesc }
            .testTag("joystick_pad")
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptic.tap()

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
            val knobRadius = 29.dp.toPx()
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
    val haptic = rememberControlFeedback()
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
                val snapped = (((raw - min) / step).roundToInt() * step + min).coerceIn(min, max)
                if (snapped != value) {
                    haptic.tick(frequent = true)
                    onValueChange(snapped)
                }
            },
            valueRange = min.toFloat()..max.toFloat(),
            steps = stepsCount,
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .testTag(testTagName)
        )
    }
}
