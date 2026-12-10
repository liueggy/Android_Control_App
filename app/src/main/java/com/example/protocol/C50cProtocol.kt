package com.example.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

data class ImuVector(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val z: Double = 0.0
)

data class ParsedBleTelemetry(
    val statusByte: Int,
    val leftMms: Int,
    val rightMms: Int,
    val voltageV: Double,
    val acc: ImuVector,
    val gyro: ImuVector,
    val enabled: Boolean
)

data class ParsedBleOwner(
    val owner: Int,
    val ownerStatus: Int
)

data class ParsedBleDamiao(
    val valid: Boolean,
    val angleRad: Float,
    val replyCount: Int,
    val supportsV13: Boolean = false
)

sealed interface ParsedBleFrame {
    data class Telemetry(val data: ParsedBleTelemetry) : ParsedBleFrame
    data class Owner(val data: ParsedBleOwner) : ParsedBleFrame
    data class Damiao(val data: ParsedBleDamiao) : ParsedBleFrame
}

object C50cProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val MIN_V = 30
    const val MAX_V = 600
    const val DEFAULT_MAX_V = 600
    const val STEP_V = 10

    const val MIN_W = 100
    const val MAX_W = 400
    const val DEFAULT_MAX_W = 400
    const val STEP_W = 25

    const val LIFT_UP_CMD = 400
    const val LIFT_DOWN_CMD = -400
    const val LIFT_STOP_CMD = 0

    const val FEEDBACK_FRESH_MS = 650L
    const val DAMIAO_FRESH_MS = 800L
    const val BLE_PENDING_MAX_AGE_MS = 150L
    const val SEND_INTERVAL_MS = 50L
    const val WATCHDOG_INTERVAL_MS = 100L

    const val STATUS_BIT_BASE_READY = 0x01
    const val STATUS_BIT_UART_TIMEOUT = 0x02
    const val STATUS_BIT_UART_RX_ERROR = 0x04
    const val STATUS_BIT_UART_WAIT = 0x08
    const val STATUS_BIT_SOFT_STOP = 0x10
    const val STATUS_BIT_ENABLED = 0x20 // 32
    const val STATUS_BIT_LOW_BATTERY = 0x40 // 64
    const val STATUS_BIT_SYSTEM_FAULT = 0x80 // 128
    const val STATUS_FAULT_MASK = 0xCE

    const val DAMIAO_JOG_STEP_RAD = 0.08726646f
    const val DAMIAO_JOG_STEP_DEG = 5f
    const val DAMIAO_MAX_SPEED_RAD_S = 0.2f
    const val DAMIAO_PULSE_HOLD_MS = 350L
    const val DAMIAO_PULSE_GAP_MS = 160L
    const val DAMIAO_TARGET_DEADBAND_RAD = 0.032f
    const val DAMIAO_SAFE_LIMIT_RAD = 2.90f
    const val DAMIAO_SWEEP_PAUSE_MS = 400L
    const val DAMIAO_MAX_STALL_PULSES = 4
    const val DAMIAO_STALL_MIN_PROGRESS_RAD = 0.012f
    const val DRIVE_WHEEL_RADIUS_MM = 85f
    const val OMNI_WHEEL_RADIUS_MM = 76f

    const val OWNER_NONE = 0
    const val OWNER_NX = 3
    const val OWNER_BLE = 4

    fun clampVelocity(vx: Int): Int = vx.coerceIn(-MAX_V, MAX_V)
    fun clampAngular(wz: Int): Int = wz.coerceIn(-MAX_W, MAX_W)

    fun computeTargetVx(jy: Float, maxV: Int): Int =
        clampVelocity((-jy * maxV).roundToInt())

    fun computeTargetWz(jx: Float, maxW: Int): Int =
        clampAngular((-jx * maxW).roundToInt())

    /**
     * Exact 11-byte BLE command frame matching c50c-diff-chassis tools/bluetooth_control.html:
     * [0]=0x7b, [1]=release?0x10:0x00, [3..4]=vx (big-endian s16),
     * [5..6]=lift (big-endian s16: +400 up, -400 down, 0 stop),
     * [7..8]=wz (big-endian s16), [9]=XOR(bytes[0..8]), [10]=0x7d.
     */
    private fun buildV13Frame(mode: Int, argument: Int, value: Int): ByteArray {
        val frame = buildBleFrame(0, 0)
        frame[1] = mode.toByte()
        frame[2] = argument.toByte()
        frame[3] = (value shr 8).toByte()
        frame[4] = value.toByte()
        frame[9] = (0 until 9).fold(0) { xor, i -> xor xor (frame[i].toInt() and 0xff) }.toByte()
        return frame
    }

    fun buildTakeoverFrame(): ByteArray = buildV13Frame(0x11, 0, 0)

    fun buildGimbalPositionFrame(angleRad: Float): ByteArray =
        buildV13Frame(0x22, 50, (angleRad.coerceIn(-2.95f, 2.95f) * 1000f).roundToInt())

    fun buildGimbalVelocityFrame(direction: Int, speed: Int = 500): ByteArray =
        buildV13Frame(0x23, 0, direction.coerceIn(-1, 1) * speed.coerceIn(0, 1200))

    fun buildBleFrame(vx: Int, wz: Int, lift: Int = 0, release: Boolean = false, jog: Int = 0): ByteArray {
        val clampedVx = clampVelocity(vx)
        val clampedWz = clampAngular(wz)
        val b = ByteArray(11)
        b[0] = 0x7b.toByte()
        require(jog in -1..1 && (jog == 0 || (!release && vx == 0 && wz == 0 && lift == 0)))
        b[1] = when {
            release -> 0x10
            jog < 0 -> 0x20
            jog > 0 -> 0x21
            else -> 0
        }.toByte()
        b[3] = ((clampedVx shr 8) and 0xFF).toByte()
        b[4] = (clampedVx and 0xFF).toByte()
        b[5] = ((lift shr 8) and 0xFF).toByte()
        b[6] = (lift and 0xFF).toByte()
        b[7] = ((clampedWz shr 8) and 0xFF).toByte()
        b[8] = (clampedWz and 0xFF).toByte()
        var xor = 0
        for (i in 0 until 9) {
            xor = xor xor (b[i].toInt() and 0xFF)
        }
        b[9] = xor.toByte()
        b[10] = 0x7d.toByte()
        return b
    }

    fun xorBytes(bytes: ByteArray, length: Int): Int {
        var acc = 0
        for (i in 0 until length) {
            acc = acc xor (bytes[i].toInt() and 0xFF)
        }
        return acc
    }

    fun readU16(bytes: ByteArray, offset: Int): Int {
        val hi = bytes[offset].toInt() and 0xFF
        val lo = bytes[offset + 1].toInt() and 0xFF
        return (hi shl 8) or lo
    }

    fun readS16(bytes: ByteArray, offset: Int): Int {
        val value = readU16(bytes, offset)
        return if (value > 32767) value - 65536 else value
    }

    fun readFloat32LE(bytes: ByteArray, offset: Int): Float =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).float

    /**
     * Exact BLE drive safety interlock matching tools/bluetooth_control.html canDrive().
     */
    fun canDriveBle(
        connected: Boolean,
        paused: Boolean,
        claimed: Boolean,
        ready: Boolean,
        enabled: Boolean,
        hasTelemetry: Boolean,
        fresh: Boolean,
        lastRxAtMs: Long,
        ownerAtMs: Long,
        owner: Int,
        statusByte: Int,
        nowMs: Long
    ): Boolean {
        val feedbackFresh = hasTelemetry && fresh && (nowMs - lastRxAtMs) < FEEDBACK_FRESH_MS
        val ownerFresh = (nowMs - ownerAtMs) < FEEDBACK_FRESH_MS
        val noFaults = (statusByte and STATUS_FAULT_MASK) == 0
        val baseReady = (statusByte and STATUS_BIT_BASE_READY) != 0
        val driveEnabled = (statusByte and STATUS_BIT_ENABLED) != 0
        return connected && !paused && claimed && ready && enabled &&
            feedbackFresh && ownerFresh && owner == OWNER_BLE &&
            noFaults && baseReady && driveEnabled
    }

    fun ownerLabel(owner: Int, feedbackFresh: Boolean): String {
        if (!feedbackFresh) return "无人控制"
        return when (owner) {
            OWNER_NONE -> "无人控制"
            OWNER_NX -> "NX 占用"
            OWNER_BLE -> "蓝牙控制"
            else -> "等待就绪"
        }
    }

    fun radToDeg(rad: Float): Float =
        if (rad.isFinite()) (rad * 180.0 / Math.PI).toFloat() else 0f

    fun degToRad(deg: Float): Float =
        if (deg.isFinite()) (deg * Math.PI / 180.0).toFloat() else 0f

    /**
     * Pure display-layer angle smoothing with jump/discontinuity guard so power-cycle resets
     * or wrap jumps snap directly instead of spinning the 3D turret a full circle.
     */
    fun stepInterpolatedAngleRad(
        displayRad: Float,
        targetRad: Float,
        alpha: Float,
        maxSmoothJumpRad: Float = 0.8f
    ): Float {
        if (!targetRad.isFinite()) return if (displayRad.isFinite()) displayRad else 0f
        if (!displayRad.isFinite()) return targetRad
        val delta = targetRad - displayRad
        if (abs(delta) > maxSmoothJumpRad) return targetRad
        return displayRad + delta * alpha.coerceIn(0f, 1f)
    }

    fun formatDamiaoAngleDeg(
        connected: Boolean,
        fresh: Boolean,
        valid: Boolean,
        angleRad: Float
    ): String {
        if (!connected) return "—"
        if (!fresh) return "已过期"
        if (!valid || !angleRad.isFinite()) return "待回包"
        return String.format(Locale.US, "%+.1f°", radToDeg(angleRad))
    }

    fun describeControlGate(
        connected: Boolean,
        connecting: Boolean,
        paused: Boolean,
        claimed: Boolean,
        ready: Boolean,
        hasTelemetry: Boolean,
        feedbackFresh: Boolean,
        ownerFresh: Boolean,
        owner: Int,
        statusByte: Int
    ): String {
        if (connecting && !connected) return "连接中"
        if (!connected) return "未连接"
        if (!hasTelemetry) return "等待回包"
        if (!feedbackFresh || !ownerFresh) return "反馈过期"
        if ((statusByte and STATUS_BIT_SYSTEM_FAULT) != 0) return "底盘故障"
        if ((statusByte and STATUS_BIT_LOW_BATTERY) != 0) return "低电禁行"
        if ((statusByte and STATUS_BIT_ENABLED) == 0) return "电机未使能"
        if (owner == OWNER_NX) return "NX 占用"
        if (paused || !claimed) return "待申请"
        if (owner != OWNER_BLE || !ready || (statusByte and STATUS_BIT_BASE_READY) == 0) {
            return "等待确认"
        }
        if ((statusByte and STATUS_FAULT_MASK) != 0) return "链路未就绪"
        return "已获控制"
    }

    fun formatDamiaoStatus(
        connected: Boolean,
        fresh: Boolean,
        valid: Boolean,
        angleRad: Float,
        replyCount: Int
    ): String {
        if (!connected || !fresh) return "等待蓝牙回传"
        return if (valid && angleRad.isFinite()) {
            String.format(Locale.US, "CAN 有效 · %.3f rad · 回包计数 %d", angleRad, replyCount)
        } else {
            "等待电机回包"
        }
    }
}

/**
 * Stateful streaming parser for incoming BLE notifications.
 * Supports 22-byte telemetry (0x5a..0xa5), 6-byte owner (0x5b..0xa6),
 * and 9-byte Damiao CAN position diagnostic (0x5c..0xa7) frames.
 */
class BleFrameParser {
    private var buffer = ByteArray(0)

    fun reset() {
        buffer = ByteArray(0)
    }

    fun feed(chunk: ByteArray): List<ParsedBleFrame> {
        if (chunk.isEmpty()) return emptyList()
        buffer += chunk
        val parsed = mutableListOf<ParsedBleFrame>()

        while (buffer.isNotEmpty()) {
            val head = buffer[0].toInt() and 0xFF
            val expectedLen = when (head) {
                0x5a -> 22
                0x5b -> 6
                0x5c -> 9
                else -> 0
            }
            if (expectedLen == 0) {
                buffer = buffer.copyOfRange(1, buffer.size)
                continue
            }
            if (buffer.size < expectedLen) {
                break
            }
            val frame = buffer.copyOfRange(0, expectedLen)
            val expectedTail = when (expectedLen) {
                22 -> 0xa5
                6 -> 0xa6
                else -> 0xa7
            }
            val actualTail = frame[expectedLen - 1].toInt() and 0xFF
            val actualXor = frame[expectedLen - 2].toInt() and 0xFF
            val computedXor = C50cProtocol.xorBytes(frame, expectedLen - 2)

            if (actualTail != expectedTail || computedXor != actualXor) {
                buffer = buffer.copyOfRange(1, buffer.size)
                continue
            }

            buffer = buffer.copyOfRange(expectedLen, buffer.size)

            when (expectedLen) {
                22 -> {
                    val statusByte = frame[1].toInt() and 0xFF
                    parsed.add(
                        ParsedBleFrame.Telemetry(
                            ParsedBleTelemetry(
                                statusByte = statusByte,
                                leftMms = C50cProtocol.readS16(frame, 2),
                                rightMms = C50cProtocol.readS16(frame, 4),
                                voltageV = C50cProtocol.readU16(frame, 6) / 1000.0,
                                acc = ImuVector(
                                    x = C50cProtocol.readS16(frame, 8).toDouble(),
                                    y = C50cProtocol.readS16(frame, 10).toDouble(),
                                    z = C50cProtocol.readS16(frame, 12).toDouble()
                                ),
                                gyro = ImuVector(
                                    x = C50cProtocol.readS16(frame, 14).toDouble(),
                                    y = C50cProtocol.readS16(frame, 16).toDouble(),
                                    z = C50cProtocol.readS16(frame, 18).toDouble()
                                ),
                                enabled = (statusByte and C50cProtocol.STATUS_BIT_ENABLED) != 0
                            )
                        )
                    )
                }
                6 -> if ((frame[1].toInt() and 0xFF) == 1) {
                    parsed.add(
                        ParsedBleFrame.Owner(
                            ParsedBleOwner(
                                owner = frame[2].toInt() and 0xFF,
                                ownerStatus = frame[3].toInt() and 0xFF
                            )
                        )
                    )
                }
                9 -> {
                    val flags = frame[1].toInt() and 0xFF
                    val valid = flags and 1 != 0
                    val angleRad = C50cProtocol.readFloat32LE(frame, 2)
                    val replyCount = frame[6].toInt() and 0xFF
                    parsed.add(
                        ParsedBleFrame.Damiao(
                            ParsedBleDamiao(
                                valid = valid && angleRad.isFinite(),
                                supportsV13 = flags and 0x80 != 0,
                                angleRad = angleRad,
                                replyCount = replyCount
                            )
                        )
                    )
                }
            }
        }

        if (buffer.size > 128) {
            buffer = buffer.copyOfRange(buffer.size - 32, buffer.size)
        }
        return parsed
    }
}
