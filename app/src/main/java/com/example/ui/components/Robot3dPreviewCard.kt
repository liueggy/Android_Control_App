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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.protocol.C50cProtocol
import com.example.ui.theme.LocalSemanticStatusColors
import com.example.viewmodel.ChassisUiState
import com.example.viewmodel.LiftDirection
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private const val DEFAULT_AZIMUTH_DEG = 216f
private const val DEFAULT_ELEVATION_DEG = 23f
private const val DEFAULT_DISTANCE_MM = 1660f

@Composable
fun Robot3dPreviewCard(
    state: ChassisUiState,
    onToggleVisible: (Boolean) -> Unit,
    viewportHeight: Dp = 206.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isInspection = LocalInspectionMode.current
    val semantic = LocalSemanticStatusColors.current
    val systemAnimationsDisabled = remember(context) { isSystemReduceMotionEnabled(context) }
    val effectiveReduceMotion = state.reduceMotion || systemAnimationsDisabled

    val viewportBg = MaterialTheme.colorScheme.surfaceContainerLow
    val isStale = state.connected && !state.feedbackFresh

    val badgeText = when {
        !state.connected -> "静态预览"
        isStale -> "反馈已过期"
        state.activeLift == LiftDirection.UP -> "升降指令 ↑（无位置反馈）"
        state.activeLift == LiftDirection.DOWN -> "升降指令 ↓（无位置反馈）"
        state.damiaoValid -> "云台 ${state.damiaoAngleText}"
        else -> "实测联动"
    }

    val badgeColor = when {
        !state.connected -> MaterialTheme.colorScheme.onSurfaceVariant
        isStale -> semantic.warning
        state.feedbackFresh -> semantic.online
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val controller = remember { RobotGlController() }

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
            liftDirection = state.activeLift,
            reduceMotion = effectiveReduceMotion,
            bgR = viewportBg.red,
            bgG = viewportBg.green,
            bgB = viewportBg.blue
        )
    }

    OutlinedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("robot_3d_preview_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (isStale) {
                semantic.warning.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                    Icon(
                        imageVector = Icons.Rounded.ViewInAr,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "三维机身",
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
                                    .background(badgeColor)
                            )
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isStale) semantic.warning else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (state.show3dPreview) {
                        IconButton(
                            onClick = { controller.resetCamera() },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("reset_3d_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CenterFocusStrong,
                                contentDescription = "复位视角",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = { onToggleVisible(!state.show3dPreview) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(30.dp)
                            .testTag("toggle_3d_preview_button")
                    ) {
                        Icon(
                            imageVector = if (state.show3dPreview) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = if (state.show3dPreview) "收起" else "展开",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            AnimatedVisibility(visible = state.show3dPreview) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(viewportHeight)
                        .clip(RoundedCornerShape(14.dp))
                        .background(viewportBg)
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                controller.orbitBy(
                                    deltaAzimuthDeg = -dragAmount.x * 0.35f,
                                    deltaElevationDeg = dragAmount.y * 0.25f
                                )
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

                    // Bottom-left forward indicator pill
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.36f),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = "车头：主动轮方向 · 拖动旋转",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    if (isStale) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "反馈已过期 · 动画已冻结",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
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

/**
 * Dedicated OpenGL ES 2.0 render controller driving a TextureView SurfaceTexture.
 * Zero external dependencies, hardware depth test, sleeps at 0% CPU when idle,
 * and never touches BLE I/O threads.
 */
private class RobotGlController {
    private val lock = Object()

    private var renderThread: RobotGlThread? = null

    private var azimuthDeg: Float = DEFAULT_AZIMUTH_DEG
    private var elevationDeg: Float = DEFAULT_ELEVATION_DEG
    private var distanceMm: Float = DEFAULT_DISTANCE_MM

    private var connected: Boolean = false
    private var feedbackFresh: Boolean = false
    private var leftWheelMms: Float = 0f
    private var rightWheelMms: Float = 0f
    private var damiaoValid: Boolean = false
    private var targetGimbalRad: Float = 0f
    private var liftDirection: LiftDirection = LiftDirection.NONE
    private var reduceMotion: Boolean = false

    private var bgR: Float = 0.95f
    private var bgG: Float = 0.96f
    private var bgB: Float = 0.97f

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
            elevationDeg = (elevationDeg + deltaElevationDeg).coerceIn(2f, 68f)
            dirty = true
            lock.notifyAll()
        }
    }

    fun resetCamera() {
        synchronized(lock) {
            azimuthDeg = DEFAULT_AZIMUTH_DEG
            elevationDeg = DEFAULT_ELEVATION_DEG
            distanceMm = DEFAULT_DISTANCE_MM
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
        liftDirection: LiftDirection,
        reduceMotion: Boolean,
        bgR: Float,
        bgG: Float,
        bgB: Float
    ) {
        synchronized(lock) {
            val changed =
                this.connected != connected ||
                    this.feedbackFresh != feedbackFresh ||
                    abs(this.leftWheelMms - leftWheelMms) > 0.5f ||
                    abs(this.rightWheelMms - rightWheelMms) > 0.5f ||
                    this.damiaoValid != damiaoValid ||
                    (damiaoValid && abs(this.targetGimbalRad - damiaoAngleRad) > 0.0005f) ||
                    this.liftDirection != liftDirection ||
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
            this.liftDirection = liftDirection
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
        private var uStaleMixLoc = -1
        private var uTintBoostLoc = -1

        private val gpuBuffers = ArrayList<GpuChunk>()

        // Animated joint display states (pure display layer, never fed back to control!)
        private var leftDriveAngleDeg = 0f
        private var rightDriveAngleDeg = 0f
        private var leftOmniAngleDeg = 0f
        private var rightOmniAngleDeg = 0f
        private var displayGimbalRad = 0f
        private var hasInitializedGimbal = false
        private var liftPulsePhaseRad = 0f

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
                    val snapLift: LiftDirection
                    val snapReduce: Boolean
                    val snapBgR: Float
                    val snapBgG: Float
                    val snapBgB: Float

                    synchronized(lock) {
                        while (running) {
                            val needsContinuousTick = !reduceMotion && (
                                (connected && feedbackFresh &&
                                    (abs(leftWheelMms) > 1.5f || abs(rightWheelMms) > 1.5f)) ||
                                    (connected && damiaoValid &&
                                        abs(targetGimbalRad - displayGimbalRad) > 0.0015f) ||
                                    (connected && feedbackFresh && liftDirection != LiftDirection.NONE)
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
                        snapLift = liftDirection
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

                    drawFrame(
                        azimDeg = snapAzim,
                        elevDeg = snapElev,
                        distMm = snapDist,
                        connected = snapConn,
                        feedbackFresh = snapFresh,
                        liftDir = snapLift,
                        clearR = snapBgR,
                        clearG = snapBgG,
                        clearB = snapBgB
                    )

                    EGL14.eglSwapBuffers(eglDisplay, eglSurface)

                    // Cap active animation loop cleanly around 60fps
                    val elapsedMs = (SystemClock.elapsedRealtimeNanos() - nowNs) / 1_000_000L
                    val sleepMs = (16L - elapsedMs).coerceAtLeast(1L)
                    synchronized(lock) {
                        if (running && !dirty) {
                            lock.wait(sleepMs)
                        }
                    }
                }
            } catch (_: Throwable) {
                // Keep UI unaffected if an OEM GPU driver fails EGL surface teardown.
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
            // 1. Wheels: driven strictly by fresh measured encoder velocities (forward = -X -> dTheta = -v / R)
            if (connected && feedbackFresh && !reduceMotion && dtSec > 0f) {
                val radToDegFactor = (180.0 / Math.PI).toFloat()
                if (abs(leftV) > 1.5f) {
                    leftDriveAngleDeg = wrapDeg(
                        leftDriveAngleDeg - (leftV / C50cProtocol.DRIVE_WHEEL_RADIUS_MM) * dtSec * radToDegFactor
                    )
                    leftOmniAngleDeg = wrapDeg(
                        leftOmniAngleDeg - (leftV / C50cProtocol.OMNI_WHEEL_RADIUS_MM) * dtSec * radToDegFactor
                    )
                }
                if (abs(rightV) > 1.5f) {
                    rightDriveAngleDeg = wrapDeg(
                        rightDriveAngleDeg - (rightV / C50cProtocol.DRIVE_WHEEL_RADIUS_MM) * dtSec * radToDegFactor
                    )
                    rightOmniAngleDeg = wrapDeg(
                        rightOmniAngleDeg - (rightV / C50cProtocol.OMNI_WHEEL_RADIUS_MM) * dtSec * radToDegFactor
                    )
                }
            }

            // 2. Damiao gimbal: driven strictly by fresh valid CAN angle feedback (~150ms time constant)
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

            // 3. Lift direction cue pulse (pure directional chevron oscillation, no fake height accumulation)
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
            Matrix.perspectiveM(projMatrix, 0, 35f, aspect, 120f, 4800f)

            val targetX = 0f
            val targetY = 0f
            val targetZ = 470f
            val elevRad = Math.toRadians(elevDeg.toDouble())
            val azimRad = Math.toRadians(azimDeg.toDouble())
            val eyeX = targetX + (distMm * cos(elevRad) * cos(azimRad)).toFloat()
            val eyeY = targetY + (distMm * cos(elevRad) * sin(azimRad)).toFloat()
            val eyeZ = targetZ + (distMm * sin(elevRad)).toFloat()

            Matrix.setLookAtM(
                viewMatrix, 0,
                eyeX, eyeY, eyeZ,
                targetX, targetY, targetZ,
                0f, 0f, 1f
            )
            Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

            GLES20.glUseProgram(programId)

            val staleMix = when {
                connected && !feedbackFresh -> 0.58f
                !connected -> 0.16f
                else -> 0f
            }
            GLES20.glUniform1f(uStaleMixLoc, staleMix)

            // Pass 1: Opaque geometry with depth writes ON
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glCullFace(GLES20.GL_BACK)

            for (chunk in gpuBuffers) {
                if (chunk.partId == RobotPartIds.BASE_TRANSLUCENT ||
                    chunk.partId == RobotPartIds.FLOOR_GUIDE ||
                    chunk.partId == RobotPartIds.LIFT_ARROW_UP ||
                    chunk.partId == RobotPartIds.LIFT_ARROW_DOWN
                ) {
                    continue
                }
                buildPartModelMatrix(chunk)
                val tintBoost = if (chunk.partId == RobotPartIds.LIFT_OPAQUE &&
                    connected && feedbackFresh && liftDir != LiftDirection.NONE
                ) {
                    0.08f
                } else {
                    0f
                }
                GLES20.glUniform1f(uTintBoostLoc, tintBoost)
                drawChunk(chunk)
            }

            // Pass 2: Translucent floor guide, smoked acrylic doors, and open-loop lift direction arrows
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glUniform1f(uTintBoostLoc, 0f)

            for (chunk in gpuBuffers) {
                when (chunk.partId) {
                    RobotPartIds.FLOOR_GUIDE, RobotPartIds.BASE_TRANSLUCENT -> {
                        Matrix.setIdentityM(modelMatrix, 0)
                        drawChunk(chunk)
                    }
                    RobotPartIds.LIFT_ARROW_UP -> {
                        if (connected && feedbackFresh && liftDir == LiftDirection.UP) {
                            Matrix.setIdentityM(modelMatrix, 0)
                            Matrix.translateM(modelMatrix, 0, 0f, 0f, sin(liftPulsePhaseRad) * 18f)
                            GLES20.glUniform1f(uTintBoostLoc, 0.18f)
                            drawChunk(chunk)
                            GLES20.glUniform1f(uTintBoostLoc, 0f)
                        }
                    }
                    RobotPartIds.LIFT_ARROW_DOWN -> {
                        if (connected && feedbackFresh && liftDir == LiftDirection.DOWN) {
                            Matrix.setIdentityM(modelMatrix, 0)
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

        private fun buildPartModelMatrix(chunk: GpuChunk) {
            Matrix.setIdentityM(modelMatrix, 0)
            when (chunk.partId) {
                RobotPartIds.GIMBAL_OPAQUE -> {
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

            val attribList = intArrayOf(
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
            if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) ||
                numConfigs[0] <= 0
            ) {
                return false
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
            uniform float uStaleMix;
            uniform float uTintBoost;
            varying vec3 vNormal;
            varying vec4 vColor;
            void main() {
                vec3 n = normalize(vNormal);
                vec3 keyDir = normalize(vec3(-0.62, -0.46, 0.63));
                vec3 fillDir = normalize(vec3(0.55, 0.52, 0.65));
                float keyDiff = max(dot(n, keyDir), 0.0);
                float fillDiff = max(dot(n, fillDir), 0.0);
                float hemi = 0.44 + 0.14 * n.z;
                float light = hemi + 0.48 * keyDiff + 0.20 * fillDiff;
                vec3 lit = clamp(vColor.rgb * light + vec3(uTintBoost), 0.0, 1.0);
                float luma = dot(lit, vec3(0.299, 0.587, 0.114));
                vec3 staleGrey = mix(vec3(luma), vec3(0.52), 0.30);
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
