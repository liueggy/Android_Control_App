package com.example.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.TextureView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.protocol.C50cProtocol
import com.example.ui.theme.LocalSemanticStatusColors
import com.example.ui.theme.TelemetryNumberSmall
import com.example.viewmodel.ChassisUiState
import com.example.viewmodel.LiftDirection
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

private const val DEFAULT_AZIMUTH_DEG = 216f
private const val DEFAULT_ELEVATION_DEG = 24f
internal const val DEFAULT_CAMERA_DISTANCE_MM = 2020f
internal const val GROUND_GRID_SPACING_MM = 200f
private const val WHEEL_TRACK_MM = 550f
internal const val MIN_CAMERA_DISTANCE_MM = 620f
internal const val MAX_CAMERA_DISTANCE_MM = 3200f

internal fun computeZoomedCameraDistanceMm(currentDistanceMm: Float, zoomFactor: Float): Float {
    if (!currentDistanceMm.isFinite() || !zoomFactor.isFinite() || zoomFactor <= 0.01f) {
        return currentDistanceMm.coerceIn(MIN_CAMERA_DISTANCE_MM, MAX_CAMERA_DISTANCE_MM)
    }
    val clampedFactor = zoomFactor.coerceIn(0.25f, 4.0f)
    return (currentDistanceMm / clampedFactor).coerceIn(MIN_CAMERA_DISTANCE_MM, MAX_CAMERA_DISTANCE_MM)
}

internal fun computeCameraZoomMultiplier(distanceMm: Float): Float {
    val safeDist = distanceMm.coerceIn(MIN_CAMERA_DISTANCE_MM, MAX_CAMERA_DISTANCE_MM)
    return DEFAULT_CAMERA_DISTANCE_MM / safeDist
}

@Composable
fun Robot3dPreviewCard(
    state: ChassisUiState,
    onToggleVisible: (Boolean) -> Unit,
    fillAvailableHeight: Boolean = false,
    viewportHeight: Dp = 200.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isInspection = LocalInspectionMode.current
    val isDark = isSystemInDarkTheme()
    val semantic = LocalSemanticStatusColors.current
    val systemAnimationsDisabled = remember(context) { isSystemReduceMotionEnabled(context) }
    val effectiveReduceMotion = state.reduceMotion || systemAnimationsDisabled

    // Recessed studio backdrop with crisp contrast against brushed silver aluminum in both themes
    val studioBackdrop = if (isDark) Color(0xFF12191C) else Color(0xFFDCE6E9)
    val hudPillBg = if (isDark) {
        Color(0xFF0A1012).copy(alpha = 0.72f)
    } else {
        Color(0xFF152024).copy(alpha = 0.72f)
    }
    val hudTextPrimary = Color(0xFFF1F7F9)

    val isStale = state.connected && !state.feedbackFresh

    val controller = remember { RobotGlController() }
    var zoomMultiplier by remember { mutableFloatStateOf(1f) }
    val resetCameraAndZoom = {
        controller.resetCamera()
        zoomMultiplier = 1f
    }

    DisposableEffect(controller) {
        onDispose {
            controller.shutdown()
        }
    }

    SideEffect {
        controller.updateTelemetry(
            connected = state.connected,
            feedbackFresh = state.feedbackFresh,
            leftWheelMms = if (state.feedbackFresh) state.rawLeftWheelMms else 0f,
            rightWheelMms = if (state.feedbackFresh) state.rawRightWheelMms else 0f,
            damiaoValid = state.damiaoValid && state.damiaoFresh,
            damiaoAngleRad = state.damiaoAngleRad,
            damiaoGoalRad = state.damiaoActiveGoalRad,
            liftDirection = state.activeLift,
            liftEstimatedFraction = state.liftEstimatedFraction,
            reduceMotion = effectiveReduceMotion,
            bgR = studioBackdrop.red,
            bgG = studioBackdrop.green,
            bgB = studioBackdrop.blue
        )
    }

    if (!state.show3dPreview) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .testTag("robot_3d_preview_card"),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ViewInAr,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "三维实车视图已收起",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = { onToggleVisible(true) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("toggle_3d_preview_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("展开模型", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        return
    }

    val boxModifier = if (fillAvailableHeight) {
        modifier.fillMaxSize()
    } else {
        modifier
            .fillMaxWidth()
            .height(viewportHeight)
    }

    Surface(
        modifier = boxModifier.testTag("robot_3d_preview_card"),
        shape = RoundedCornerShape(20.dp),
        color = studioBackdrop,
        border = BorderStroke(
            width = 1.dp,
            color = if (isStale) {
                semantic.warning.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            }
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(20.dp))
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { resetCameraAndZoom() }
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        val touchSlop = viewConfiguration.touchSlop
                        var totalPanDistance = 0f
                        var gestureActive = false
                        var pinching = false

                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.any { it.isConsumed }) break

                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break

                            if (pressed.size >= 2) {
                                pinching = true
                                val zoom = event.calculateZoom()
                                if (zoom.isFinite() && zoom > 0.01f && abs(zoom - 1f) > 0.0005f) {
                                    gestureActive = true
                                    zoomMultiplier = controller.zoomBy(zoom)
                                }
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            } else if (!pinching) {
                                val pan = event.calculatePan()
                                if (!gestureActive) {
                                    totalPanDistance += pan.getDistance()
                                    if (totalPanDistance > touchSlop) {
                                        gestureActive = true
                                    }
                                }
                                if (gestureActive && (pan.x != 0f || pan.y != 0f)) {
                                    val orbitDamp = 1f / sqrt(zoomMultiplier.coerceAtLeast(1f))
                                    controller.orbitBy(
                                        deltaAzimuthDeg = -pan.x * 0.36f * orbitDamp,
                                        deltaElevationDeg = pan.y * 0.24f * orbitDamp
                                    )
                                    event.changes.forEach { change ->
                                        if (change.positionChanged()) {
                                            change.consume()
                                        }
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .testTag("robot_3d_viewport")
        ) {
            if (!isInspection) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            isOpaque = true
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(
                                    surface: SurfaceTexture,
                                    width: Int,
                                    height: Int
                                ) {
                                    controller.attachSurface(ctx.applicationContext, surface, width, height)
                                }

                                override fun onSurfaceTextureSizeChanged(
                                    surface: SurfaceTexture,
                                    width: Int,
                                    height: Int
                                ) {
                                    controller.resizeSurface(width, height)
                                }

                                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                    controller.detachSurface()
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Top-Left HUD: Live joint telemetry summary
            val statusDotColor = when {
                !state.connected -> Color(0xFF94A3B8)
                isStale -> Color(0xFFFBBF24)
                else -> Color(0xFF4ADE80)
            }
            val hudStatusLabel = when {
                !state.connected -> "三维预览"
                isStale -> "反馈已过期"
                state.damiaoTaskLabel != null -> state.damiaoTaskLabel
                state.activeLift == LiftDirection.UP -> "升降 ↑ ${state.liftEstimatedFraction?.let { "估算 ${(it * 100).toInt()}%" } ?: "未校准"}"
                state.activeLift == LiftDirection.DOWN -> "升降 ↓ ${state.liftEstimatedFraction?.let { "估算 ${(it * 100).toInt()}%" } ?: "未校准"}"
                state.damiaoValid -> "云台 ${state.damiaoAngleText}"
                else -> "轮速实时联动"
            }

            Surface(
                shape = CircleShape,
                color = hudPillBg,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusDotColor)
                    )
                    Text(
                        text = hudStatusLabel,
                        style = TelemetryNumberSmall,
                        color = if (isStale) Color(0xFFFDE68A) else hudTextPrimary
                    )
                }
            }

            // Top-Right HUD: Live zoom badge (when zoomed) + 48dp accessible Reset View & Collapse buttons
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (abs(zoomMultiplier - 1f) >= 0.04f) {
                    Surface(
                        shape = CircleShape,
                        color = hudPillBg,
                        modifier = Modifier
                            .padding(end = 2.dp)
                            .clip(CircleShape)
                            .clickable { resetCameraAndZoom() }
                            .testTag("zoom_3d_badge")
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f×", zoomMultiplier),
                            style = TelemetryNumberSmall,
                            color = hudTextPrimary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { resetCameraAndZoom() },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = hudPillBg,
                        contentColor = hudTextPrimary
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .padding(5.dp)
                        .testTag("reset_3d_camera_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CenterFocusStrong,
                        contentDescription = "复位视角",
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    onClick = { onToggleVisible(false) },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = hudPillBg,
                        contentColor = hudTextPrimary
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .padding(5.dp)
                        .testTag("toggle_3d_preview_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ExpandLess,
                        contentDescription = "收起三维视图",
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            // Bottom-Left HUD: Forward cue & gesture hint
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = hudPillBg,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
            ) {
                Text(
                    text = "地面网格 20 cm · 单指旋转 / 双指缩放 / 双击复位",
                    style = MaterialTheme.typography.labelSmall,
                    color = hudTextPrimary.copy(alpha = 0.88f),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

private fun isSystemReduceMotionEnabled(context: Context): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            !ValueAnimator.areAnimatorsEnabled()
        } else {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }
    } catch (_: Exception) {
        false
    }
}

private class RobotGlController {
    private val lock = Object()

    private var renderThread: RobotGlThread? = null

    private var azimuthDeg: Float = DEFAULT_AZIMUTH_DEG
    private var elevationDeg: Float = DEFAULT_ELEVATION_DEG
    private var distanceMm: Float = DEFAULT_CAMERA_DISTANCE_MM

    private var connected: Boolean = false
    private var feedbackFresh: Boolean = false
    private var leftWheelMms: Float = 0f
    private var rightWheelMms: Float = 0f
    private var damiaoValid: Boolean = false
    private var targetGimbalRad: Float = 0f
    private var activeGoalRad: Float? = null
    private var liftDirection: LiftDirection = LiftDirection.NONE
    private var liftTargetFraction = 0f
    private var reduceMotion: Boolean = false

    private var bgR: Float = 0.86f
    private var bgG: Float = 0.90f
    private var bgB: Float = 0.91f

    private var dirty: Boolean = true

    fun attachSurface(appContext: Context, surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        detachSurface()
        val thread = RobotGlThread(appContext, surfaceTexture, width, height)
        synchronized(lock) {
            renderThread = thread
            dirty = true
        }
        thread.start()
    }

    fun resizeSurface(width: Int, height: Int) {
        synchronized(lock) {
            renderThread?.updateViewport(width, height)
            dirty = true
            lock.notifyAll()
        }
    }

    fun detachSurface() {
        val existing: RobotGlThread?
        synchronized(lock) {
            existing = renderThread
            renderThread = null
            lock.notifyAll()
        }
        existing?.requestStop()
    }

    fun shutdown() {
        detachSurface()
    }

    fun orbitBy(deltaAzimuthDeg: Float, deltaElevationDeg: Float) {
        synchronized(lock) {
            azimuthDeg = (azimuthDeg + deltaAzimuthDeg) % 360f
            elevationDeg = (elevationDeg + deltaElevationDeg).coerceIn(4f, 68f)
            dirty = true
            lock.notifyAll()
        }
    }

    fun zoomBy(zoomFactor: Float): Float {
        synchronized(lock) {
            val nextDist = computeZoomedCameraDistanceMm(distanceMm, zoomFactor)
            if (abs(nextDist - distanceMm) > 0.2f) {
                distanceMm = nextDist
                dirty = true
                lock.notifyAll()
            }
            return computeCameraZoomMultiplier(distanceMm)
        }
    }

    fun resetCamera() {
        synchronized(lock) {
            azimuthDeg = DEFAULT_AZIMUTH_DEG
            elevationDeg = DEFAULT_ELEVATION_DEG
            distanceMm = DEFAULT_CAMERA_DISTANCE_MM
            dirty = true
            lock.notifyAll()
        }
    }

    fun updateTelemetry(
        connected: Boolean,
        feedbackFresh: Boolean,
        leftWheelMms: Float,
        rightWheelMms: Float,
        damiaoValid: Boolean,
        damiaoAngleRad: Float,
        damiaoGoalRad: Float?,
        liftDirection: LiftDirection,
        liftEstimatedFraction: Float?,
        reduceMotion: Boolean,
        bgR: Float,
        bgG: Float,
        bgB: Float
    ) {
        synchronized(lock) {
            val goalChanged = (this.activeGoalRad == null) != (damiaoGoalRad == null) ||
                (this.activeGoalRad != null && damiaoGoalRad != null &&
                    abs(this.activeGoalRad!! - damiaoGoalRad) > 0.001f)

            val changed =
                this.connected != connected ||
                    this.feedbackFresh != feedbackFresh ||
                    abs(this.leftWheelMms - leftWheelMms) > 0.5f ||
                    abs(this.rightWheelMms - rightWheelMms) > 0.5f ||
                    this.damiaoValid != damiaoValid ||
                    (damiaoValid && abs(this.targetGimbalRad - damiaoAngleRad) > 0.0005f) ||
                    goalChanged ||
                    this.liftDirection != liftDirection ||
                    (liftEstimatedFraction != null && liftTargetFraction != liftEstimatedFraction) ||
                    this.reduceMotion != reduceMotion ||
                    abs(this.bgR - bgR) > 0.005f ||
                    abs(this.bgG - bgG) > 0.005f ||
                    abs(this.bgB - bgB) > 0.005f

            this.connected = connected
            this.feedbackFresh = feedbackFresh
            this.leftWheelMms = leftWheelMms
            this.rightWheelMms = rightWheelMms
            this.damiaoValid = damiaoValid
            if (damiaoValid && damiaoAngleRad.isFinite()) {
                this.targetGimbalRad = damiaoAngleRad
            }
            this.activeGoalRad = damiaoGoalRad
            this.liftDirection = liftDirection
            if (liftEstimatedFraction != null) liftTargetFraction = liftEstimatedFraction
            this.reduceMotion = reduceMotion
            this.bgR = bgR
            this.bgG = bgG
            this.bgB = bgB

            if (changed) {
                dirty = true
                lock.notifyAll()
            }
        }
    }

    private inner class RobotGlThread(
        private val appContext: Context,
        private val surfaceTexture: SurfaceTexture,
        @Volatile private var vpWidth: Int,
        @Volatile private var vpHeight: Int
    ) : Thread("Robot3dGlThread") {

        @Volatile
        private var running = true

        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

        private var programId = 0
        private var aPosLoc = -1
        private var aNormalLoc = -1
        private var aColorLoc = -1
        private var uMvpLoc = -1
        private var uModelLoc = -1
        private var uViewDirLoc = -1
        private var uStaleMixLoc = -1
        private var uTintBoostLoc = -1

        private val gpuBuffers = ArrayList<GpuChunk>()

        private var leftDriveAngleDeg = 0f
        private var rightDriveAngleDeg = 0f
        private var leftOmniAngleDeg = 0f
        private var rightOmniAngleDeg = 0f
        private var displayGimbalRad = 0f
        private var hasInitializedGimbal = false
        private var liftPulsePhaseRad = 0f
        private var displayLiftFraction = 0f
        private var gridX = 0f
        private var gridY = 0f
        private var headingRad = 0f
        private var displayLeftV = 0f
        private var displayRightV = 0f

        private val projMatrix = FloatArray(16)
        private val viewMatrix = FloatArray(16)
        private val vpMatrix = FloatArray(16)
        private val modelMatrix = FloatArray(16)
        private val mvpMatrix = FloatArray(16)

        fun updateViewport(w: Int, h: Int) {
            vpWidth = w
            vpHeight = h
        }

        fun requestStop() {
            synchronized(lock) {
                running = false
                lock.notifyAll()
            }
        }

        override fun run() {
            try {
                if (!initEgl() || !initGlScene()) {
                    return
                }
                var lastFrameNs = SystemClock.elapsedRealtimeNanos()

                while (running) {
                    val snapAzim: Float
                    val snapElev: Float
                    val snapDist: Float
                    val snapConn: Boolean
                    val snapFresh: Boolean
                    val snapLeftV: Float
                    val snapRightV: Float
                    val snapDmValid: Boolean
                    val snapTargetGimbal: Float
                    val snapGoalRad: Float?
                    val snapLift: LiftDirection
                    val snapLiftFraction: Float
                    val snapReduce: Boolean
                    val snapBgR: Float
                    val snapBgG: Float
                    val snapBgB: Float

                    synchronized(lock) {
                        while (running) {
                            val needsContinuousTick = !reduceMotion && (
                                (connected && feedbackFresh &&
                                    (abs(leftWheelMms) > 1.5f || abs(rightWheelMms) > 1.5f ||
                                        abs(displayLeftV) > 1.5f || abs(displayRightV) > 1.5f)) ||
                                    (connected && damiaoValid &&
                                        abs(targetGimbalRad - displayGimbalRad) > 0.0015f) ||
                                    (connected && feedbackFresh && liftDirection != LiftDirection.NONE) ||
                                    abs(liftTargetFraction - displayLiftFraction) > 0.001f
                                )
                            if (dirty || needsContinuousTick) {
                                dirty = false
                                break
                            }
                            lock.wait()
                            lastFrameNs = SystemClock.elapsedRealtimeNanos()
                        }
                        if (!running) break

                        snapAzim = azimuthDeg
                        snapElev = elevationDeg
                        snapDist = distanceMm
                        snapConn = connected
                        snapFresh = feedbackFresh
                        snapLeftV = leftWheelMms
                        snapRightV = rightWheelMms
                        snapDmValid = damiaoValid
                        snapTargetGimbal = targetGimbalRad
                        snapGoalRad = activeGoalRad
                        snapLift = liftDirection
                        snapLiftFraction = liftTargetFraction
                        snapReduce = reduceMotion
                        snapBgR = bgR
                        snapBgG = bgG
                        snapBgB = bgB
                    }

                    val nowNs = SystemClock.elapsedRealtimeNanos()
                    val dtSec = ((nowNs - lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.08f)
                    lastFrameNs = nowNs

                    stepJointAnimations(
                        dtSec = dtSec,
                        connected = snapConn,
                        feedbackFresh = snapFresh,
                        leftV = snapLeftV,
                        rightV = snapRightV,
                        dmValid = snapDmValid,
                        targetGimbal = snapTargetGimbal,
                        liftDir = snapLift,
                        reduceMotion = snapReduce
                    )

                    val liftBlend = if (snapReduce || dtSec <= 0f) 1f else 1f - exp(-dtSec / 0.12f)
                    displayLiftFraction += (snapLiftFraction - displayLiftFraction) * liftBlend

                    drawFrame(
                        azimDeg = snapAzim,
                        elevDeg = snapElev,
                        distMm = snapDist,
                        connected = snapConn,
                        feedbackFresh = snapFresh,
                        goalRad = snapGoalRad,
                        liftDir = snapLift,
                        clearR = snapBgR,
                        clearG = snapBgG,
                        clearB = snapBgB
                    )

                    EGL14.eglSwapBuffers(eglDisplay, eglSurface)

                    val elapsedMs = (SystemClock.elapsedRealtimeNanos() - nowNs) / 1_000_000L
                    val sleepMs = (16L - elapsedMs).coerceAtLeast(1L)
                    synchronized(lock) {
                        if (running && !dirty) {
                            lock.wait(sleepMs)
                        }
                    }
                }
            } catch (_: Throwable) {
                // Keep UI resilient if an OEM GPU driver fails surface teardown.
            } finally {
                releaseGlResources()
            }
        }

        private fun stepJointAnimations(
            dtSec: Float,
            connected: Boolean,
            feedbackFresh: Boolean,
            leftV: Float,
            rightV: Float,
            dmValid: Boolean,
            targetGimbal: Float,
            liftDir: LiftDirection,
            reduceMotion: Boolean
        ) {
            if (!connected || !feedbackFresh || reduceMotion) {
                displayLeftV = 0f
                displayRightV = 0f
            } else if (dtSec > 0f) {
                val alpha = 1f - exp(-dtSec / 0.12f)
                displayLeftV += ((if (abs(leftV) > 1.5f) leftV else 0f) - displayLeftV) * alpha
                displayRightV += ((if (abs(rightV) > 1.5f) rightV else 0f) - displayRightV) * alpha
                val turn = (displayRightV - displayLeftV) * dtSec / WHEEL_TRACK_MM
                val distance = (displayLeftV + displayRightV) * 0.5f * dtSec
                val midHeading = headingRad + turn * 0.5f
                gridX = (gridX - distance * cos(midHeading)) % GROUND_GRID_SPACING_MM
                gridY = (gridY - distance * sin(midHeading)) % GROUND_GRID_SPACING_MM
                headingRad = (headingRad + turn) % (2f * Math.PI.toFloat())

                val radToDegFactor = (180.0 / Math.PI).toFloat()
                if (abs(displayLeftV) > 1.5f) {
                    leftDriveAngleDeg = wrapDeg(
                        leftDriveAngleDeg - (displayLeftV / C50cProtocol.DRIVE_WHEEL_RADIUS_MM) * dtSec * radToDegFactor
                    )
                    leftOmniAngleDeg = wrapDeg(
                        leftOmniAngleDeg - (displayLeftV / C50cProtocol.OMNI_WHEEL_RADIUS_MM) * dtSec * radToDegFactor
                    )
                }
                if (abs(displayRightV) > 1.5f) {
                    rightDriveAngleDeg = wrapDeg(
                        rightDriveAngleDeg - (displayRightV / C50cProtocol.DRIVE_WHEEL_RADIUS_MM) * dtSec * radToDegFactor
                    )
                    rightOmniAngleDeg = wrapDeg(
                        rightOmniAngleDeg - (displayRightV / C50cProtocol.OMNI_WHEEL_RADIUS_MM) * dtSec * radToDegFactor
                    )
                }
            }

            if (connected && dmValid) {
                if (!hasInitializedGimbal || reduceMotion || dtSec <= 0f) {
                    displayGimbalRad = targetGimbal
                    hasInitializedGimbal = true
                } else {
                    val alpha = (1.0 - exp((-dtSec / 0.14f).toDouble())).toFloat()
                    displayGimbalRad = C50cProtocol.stepInterpolatedAngleRad(
                        displayRad = displayGimbalRad,
                        targetRad = targetGimbal,
                        alpha = alpha
                    )
                }
            }

            if (connected && feedbackFresh && liftDir != LiftDirection.NONE && !reduceMotion) {
                liftPulsePhaseRad = ((liftPulsePhaseRad + dtSec * 6.5f) % (Math.PI * 2.0)).toFloat()
            } else {
                liftPulsePhaseRad = 0f
            }
        }

        private fun wrapDeg(deg: Float): Float {
            var d = deg % 360f
            if (d > 180f) d -= 360f
            if (d < -180f) d += 360f
            return d
        }

        private fun drawFrame(
            azimDeg: Float,
            elevDeg: Float,
            distMm: Float,
            connected: Boolean,
            feedbackFresh: Boolean,
            goalRad: Float?,
            liftDir: LiftDirection,
            clearR: Float,
            clearG: Float,
            clearB: Float
        ) {
            val w = vpWidth.coerceAtLeast(1)
            val h = vpHeight.coerceAtLeast(1)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glClearColor(clearR, clearG, clearB, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

            val aspect = w.toFloat() / h.toFloat()
            // Preserve a minimum horizontal field of view in narrow preview panes.
            val verticalFov = Math.toDegrees(
                2.0 * kotlin.math.atan(kotlin.math.tan(Math.toRadians(17.5)) / aspect.coerceAtMost(1f))
            ).toFloat()
            Matrix.perspectiveM(projMatrix, 0, verticalFov, aspect, 60f, 6000f)

            val targetX = 0f
            val targetY = 0f
            val targetZ = 470f
            val elevRad = Math.toRadians(elevDeg.toDouble())
            val azimRad = Math.toRadians(azimDeg.toDouble())
            val dx = (distMm * cos(elevRad) * cos(azimRad)).toFloat()
            val dy = (distMm * cos(elevRad) * sin(azimRad)).toFloat()
            val dz = (distMm * sin(elevRad)).toFloat()
            val eyeX = targetX + dx
            val eyeY = targetY + dy
            val eyeZ = targetZ + dz

            Matrix.setLookAtM(
                viewMatrix, 0,
                eyeX, eyeY, eyeZ,
                targetX, targetY, targetZ,
                0f, 0f, 1f
            )
            Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

            GLES20.glUseProgram(programId)

            val invLen = 1f / sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
            GLES20.glUniform3f(uViewDirLoc, dx * invLen, dy * invLen, dz * invLen)

            val staleMix = when {
                connected && !feedbackFresh -> 0.62f
                !connected -> 0.12f
                else -> 0f
            }
            GLES20.glUniform1f(uStaleMixLoc, staleMix)

            // Pass 1: Opaque CAD geometry with depth writes ON
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glCullFace(GLES20.GL_BACK)

            for (chunk in gpuBuffers) {
                if (chunk.partId >= RobotPartIds.BASE_TRANSLUCENT &&
                    chunk.partId != RobotPartIds.LIFT_SHAFT_OPAQUE
                ) continue
                buildPartModelMatrix(chunk)
                val tintBoost = if ((chunk.partId == RobotPartIds.LIFT_OPAQUE ||
                        chunk.partId == RobotPartIds.LIFT_SHAFT_OPAQUE) &&
                    connected && feedbackFresh && liftDir != LiftDirection.NONE
                ) {
                    0.07f
                } else {
                    0f
                }
                GLES20.glUniform1f(uTintBoostLoc, tintBoost)
                drawChunk(chunk)
            }

            // Pass 2: Ground contact shadow, floor dial, wheel phase markers, gimbal compass & translucent acrylic
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glUniform1f(uTintBoostLoc, 0f)

            for (chunk in gpuBuffers) {
                when (chunk.partId) {
                    RobotPartIds.FLOOR_GRID -> {
                        Matrix.setIdentityM(modelMatrix, 0)
                        Matrix.rotateM(modelMatrix, 0, -C50cProtocol.radToDeg(headingRad), 0f, 0f, 1f)
                        Matrix.translateM(modelMatrix, 0, -gridX, -gridY, 0f)
                        drawChunk(chunk)
                    }
                    RobotPartIds.FLOOR_SHADOW,
                    RobotPartIds.FLOOR_GUIDE,
                    RobotPartIds.BASE_TRANSLUCENT -> {
                        Matrix.setIdentityM(modelMatrix, 0)
                        drawChunk(chunk)
                    }
                    RobotPartIds.GIMBAL_COMPASS_RING -> {
                        Matrix.setIdentityM(modelMatrix, 0)
                        translateLiftPreview()
                        drawChunk(chunk)
                    }
                    RobotPartIds.WHEEL_MARKER_DRIVE_LEFT -> {
                        Matrix.setIdentityM(modelMatrix, 0)
                        rotateAroundPivot(chunk.pivotX, chunk.pivotY, chunk.pivotZ, leftDriveAngleDeg, 0f, 1f, 0f)
                        GLES20.glUniform1f(uTintBoostLoc, 0.14f)
                        drawChunk(chunk)
                        GLES20.glUniform1f(uTintBoostLoc, 0f)
                    }
                    RobotPartIds.WHEEL_MARKER_DRIVE_RIGHT -> {
                        Matrix.setIdentityM(modelMatrix, 0)
                        rotateAroundPivot(chunk.pivotX, chunk.pivotY, chunk.pivotZ, rightDriveAngleDeg, 0f, 1f, 0f)
                        GLES20.glUniform1f(uTintBoostLoc, 0.14f)
                        drawChunk(chunk)
                        GLES20.glUniform1f(uTintBoostLoc, 0f)
                    }
                    RobotPartIds.GIMBAL_HEADING_NEEDLE -> {
                        Matrix.setIdentityM(modelMatrix, 0)
                        translateLiftPreview()
                        val deg = C50cProtocol.radToDeg(displayGimbalRad)
                        rotateAroundPivot(chunk.pivotX, chunk.pivotY, chunk.pivotZ, deg, 0f, 0f, 1f)
                        GLES20.glUniform1f(uTintBoostLoc, 0.18f)
                        drawChunk(chunk)
                        GLES20.glUniform1f(uTintBoostLoc, 0f)
                    }
                    RobotPartIds.GIMBAL_TARGET_MARKER -> {
                        if (goalRad != null) {
                            Matrix.setIdentityM(modelMatrix, 0)
                            translateLiftPreview()
                            val goalDeg = C50cProtocol.radToDeg(goalRad)
                            rotateAroundPivot(chunk.pivotX, chunk.pivotY, chunk.pivotZ, goalDeg, 0f, 0f, 1f)
                            GLES20.glUniform1f(uTintBoostLoc, 0.20f)
                            drawChunk(chunk)
                            GLES20.glUniform1f(uTintBoostLoc, 0f)
                        }
                    }
                    RobotPartIds.LIFT_ARROW_UP -> {
                        if (connected && feedbackFresh && liftDir == LiftDirection.UP) {
                            Matrix.setIdentityM(modelMatrix, 0)
                            translateLiftPreview()
                            Matrix.translateM(modelMatrix, 0, 0f, 0f, sin(liftPulsePhaseRad) * 18f)
                            GLES20.glUniform1f(uTintBoostLoc, 0.18f)
                            drawChunk(chunk)
                            GLES20.glUniform1f(uTintBoostLoc, 0f)
                        }
                    }
                    RobotPartIds.LIFT_ARROW_DOWN -> {
                        if (connected && feedbackFresh && liftDir == LiftDirection.DOWN) {
                            Matrix.setIdentityM(modelMatrix, 0)
                            translateLiftPreview()
                            Matrix.translateM(modelMatrix, 0, 0f, 0f, -sin(liftPulsePhaseRad) * 18f)
                            GLES20.glUniform1f(uTintBoostLoc, 0.18f)
                            drawChunk(chunk)
                            GLES20.glUniform1f(uTintBoostLoc, 0f)
                        }
                    }
                }
            }
            GLES20.glDepthMask(true)
        }

        private fun translateLiftPreview() {
            // Illustrative travel. The actual full-stroke distance is unknown.
            Matrix.translateM(modelMatrix, 0, 0f, 0f, displayLiftFraction * 100f)
        }

        private fun buildPartModelMatrix(chunk: GpuChunk) {
            Matrix.setIdentityM(modelMatrix, 0)
            when (chunk.partId) {
                RobotPartIds.LIFT_SHAFT_OPAQUE -> {
                    // Telescopic inner lift shaft spans continuously from lower sleeve (Z=415) into rising column (Z=470+travel+10)
                    Matrix.translateM(modelMatrix, 0, 0f, 0f, 415f)
                    Matrix.scaleM(modelMatrix, 0, 1f, 1f, 65f + displayLiftFraction * 100f)
                }
                RobotPartIds.LIFT_OPAQUE -> {
                    translateLiftPreview()
                }
                RobotPartIds.GIMBAL_OPAQUE -> {
                    translateLiftPreview()
                    val deg = C50cProtocol.radToDeg(displayGimbalRad)
                    rotateAroundPivot(chunk.pivotX, chunk.pivotY, chunk.pivotZ, deg, 0f, 0f, 1f)
                }
                RobotPartIds.WHEEL_DRIVE_LEFT -> {
                    rotateAroundPivot(chunk.pivotX, chunk.pivotY, chunk.pivotZ, leftDriveAngleDeg, 0f, 1f, 0f)
                }
                RobotPartIds.WHEEL_DRIVE_RIGHT -> {
                    rotateAroundPivot(chunk.pivotX, chunk.pivotY, chunk.pivotZ, rightDriveAngleDeg, 0f, 1f, 0f)
                }
                RobotPartIds.WHEEL_OMNI_LEFT -> {
                    rotateAroundPivot(chunk.pivotX, chunk.pivotY, chunk.pivotZ, leftOmniAngleDeg, 0f, 1f, 0f)
                }
                RobotPartIds.WHEEL_OMNI_RIGHT -> {
                    rotateAroundPivot(chunk.pivotX, chunk.pivotY, chunk.pivotZ, rightOmniAngleDeg, 0f, 1f, 0f)
                }
            }
        }

        private fun rotateAroundPivot(
            px: Float,
            py: Float,
            pz: Float,
            angleDeg: Float,
            ax: Float,
            ay: Float,
            az: Float
        ) {
            if (abs(angleDeg) < 0.01f) return
            Matrix.translateM(modelMatrix, 0, px, py, pz)
            Matrix.rotateM(modelMatrix, 0, angleDeg, ax, ay, az)
            Matrix.translateM(modelMatrix, 0, -px, -py, -pz)
        }

        private fun drawChunk(chunk: GpuChunk) {
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(uModelLoc, 1, false, modelMatrix, 0)

            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, chunk.vboId)
            val stride = RobotMeshAsset.STRIDE_BYTES
            GLES20.glEnableVertexAttribArray(aPosLoc)
            GLES20.glVertexAttribPointer(aPosLoc, 3, GLES20.GL_FLOAT, false, stride, 0)
            GLES20.glEnableVertexAttribArray(aNormalLoc)
            GLES20.glVertexAttribPointer(aNormalLoc, 3, GLES20.GL_FLOAT, false, stride, 12)
            GLES20.glEnableVertexAttribArray(aColorLoc)
            GLES20.glVertexAttribPointer(aColorLoc, 4, GLES20.GL_FLOAT, false, stride, 24)

            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, chunk.iboId)
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, chunk.indexCount, GLES20.GL_UNSIGNED_SHORT, 0)
        }

        private fun initEgl(): Boolean {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

            val msaaAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SAMPLE_BUFFERS, 1,
                EGL14.EGL_SAMPLES, 4,
                EGL14.EGL_NONE
            )
            val fallbackAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )

            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            val hasMsaa = EGL14.eglChooseConfig(eglDisplay, msaaAttribs, 0, configs, 0, 1, numConfigs, 0) &&
                numConfigs[0] > 0 && configs[0] != null
            if (!hasMsaa) {
                if (!EGL14.eglChooseConfig(eglDisplay, fallbackAttribs, 0, configs, 0, 1, numConfigs, 0) ||
                    numConfigs[0] <= 0
                ) {
                    return false
                }
            }
            val config = configs[0] ?: return false

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false

            val surfAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, surfaceTexture, surfAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) return false

            return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
        }

        private fun initGlScene(): Boolean {
            val chunks = RobotMeshAsset.load(appContext)
            programId = createShaderProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            if (programId == 0) return false

            aPosLoc = GLES20.glGetAttribLocation(programId, "aPos")
            aNormalLoc = GLES20.glGetAttribLocation(programId, "aNormal")
            aColorLoc = GLES20.glGetAttribLocation(programId, "aColor")
            uMvpLoc = GLES20.glGetUniformLocation(programId, "uMvp")
            uModelLoc = GLES20.glGetUniformLocation(programId, "uModel")
            uViewDirLoc = GLES20.glGetUniformLocation(programId, "uViewDir")
            uStaleMixLoc = GLES20.glGetUniformLocation(programId, "uStaleMix")
            uTintBoostLoc = GLES20.glGetUniformLocation(programId, "uTintBoost")

            val ids = IntArray(2)
            for (c in chunks) {
                GLES20.glGenBuffers(2, ids, 0)
                c.vertexBuffer.position(0)
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
                GLES20.glBufferData(
                    GLES20.GL_ARRAY_BUFFER,
                    c.vertexCount * RobotMeshAsset.STRIDE_BYTES,
                    c.vertexBuffer,
                    GLES20.GL_STATIC_DRAW
                )

                c.indexBuffer.position(0)
                GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[1])
                GLES20.glBufferData(
                    GLES20.GL_ELEMENT_ARRAY_BUFFER,
                    c.indexCount * 2,
                    c.indexBuffer,
                    GLES20.GL_STATIC_DRAW
                )

                gpuBuffers.add(
                    GpuChunk(
                        partId = c.partId,
                        pivotX = c.pivotX,
                        pivotY = c.pivotY,
                        pivotZ = c.pivotZ,
                        indexCount = c.indexCount,
                        vboId = ids[0],
                        iboId = ids[1]
                    )
                )
            }
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
            return true
        }

        private fun releaseGlResources() {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                if (eglContext != EGL14.EGL_NO_CONTEXT && eglSurface != EGL14.EGL_NO_SURFACE) {
                    val bufIds = IntArray(gpuBuffers.size * 2)
                    var idx = 0
                    for (g in gpuBuffers) {
                        bufIds[idx++] = g.vboId
                        bufIds[idx++] = g.iboId
                    }
                    if (bufIds.isNotEmpty()) {
                        GLES20.glDeleteBuffers(bufIds.size, bufIds, 0)
                    }
                    gpuBuffers.clear()
                    if (programId != 0) {
                        GLES20.glDeleteProgram(programId)
                        programId = 0
                    }
                }
                EGL14.eglMakeCurrent(
                    eglDisplay,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT
                )
                if (eglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    eglSurface = EGL14.EGL_NO_SURFACE
                }
                if (eglContext != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(eglDisplay, eglContext)
                    eglContext = EGL14.EGL_NO_CONTEXT
                }
                EGL14.eglTerminate(eglDisplay)
                eglDisplay = EGL14.EGL_NO_DISPLAY
            }
        }
    }

    private class GpuChunk(
        val partId: Int,
        val pivotX: Float,
        val pivotY: Float,
        val pivotZ: Float,
        val indexCount: Int,
        val vboId: Int,
        val iboId: Int
    )

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 uMvp;
            uniform mat4 uModel;
            attribute vec3 aPos;
            attribute vec3 aNormal;
            attribute vec4 aColor;
            varying vec3 vNormal;
            varying vec4 vColor;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
                vNormal = normalize((uModel * vec4(aNormal, 0.0)).xyz);
                vColor = aColor;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec3 uViewDir;
            uniform float uStaleMix;
            uniform float uTintBoost;
            varying vec3 vNormal;
            varying vec4 vColor;
            void main() {
                vec3 n = normalize(vNormal);
                vec3 v = normalize(uViewDir);
                vec3 keyDir = normalize(vec3(-0.62, -0.45, 0.64));
                vec3 fillDir = normalize(vec3(0.54, 0.55, 0.64));
                float keyDiff = max(dot(n, keyDir), 0.0);
                float fillDiff = max(dot(n, fillDir), 0.0);
                float hemi = 0.42 + 0.16 * n.z;

                vec3 halfVec = normalize(keyDir + v);
                float spec = pow(max(dot(n, halfVec), 0.0), 28.0) * 0.22;
                float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * 0.12;

                float light = hemi + 0.50 * keyDiff + 0.18 * fillDiff;
                vec3 lit = clamp(vColor.rgb * light + vec3(spec + rim + uTintBoost), 0.0, 1.0);
                float luma = dot(lit, vec3(0.299, 0.587, 0.114));
                vec3 staleGrey = mix(vec3(luma), vec3(0.50), 0.32);
                vec3 finalRgb = mix(lit, staleGrey, uStaleMix);
                gl_FragColor = vec4(finalRgb, vColor.a);
            }
        """

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            if (shader == 0) return 0
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                GLES20.glDeleteShader(shader)
                return 0
            }
            return shader
        }

        private fun createShaderProgram(vsSrc: String, fsSrc: String): Int {
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSrc)
            if (vs == 0) return 0
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSrc)
            if (fs == 0) {
                GLES20.glDeleteShader(vs)
                return 0
            }
            val prog = GLES20.glCreateProgram()
            if (prog == 0) return 0
            GLES20.glAttachShader(prog, vs)
            GLES20.glAttachShader(prog, fs)
            GLES20.glLinkProgram(prog)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            val status = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                GLES20.glDeleteProgram(prog)
                return 0
            }
            return prog
        }
    }
}
