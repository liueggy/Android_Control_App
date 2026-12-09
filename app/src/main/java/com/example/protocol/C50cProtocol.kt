package com.example.protocol

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID
import kotlin.math.roundToInt

enum class ConnectionMode {
    BLE,
    NX
}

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

sealed interface ParsedBleFrame {
    data class Telemetry(val data: ParsedBleTelemetry) : ParsedBleFrame
    data class Owner(val data: ParsedBleOwner) : ParsedBleFrame
}

sealed interface ParsedNxMessage {
    data object Hello : ParsedNxMessage
    data class Claimed(val lease: String?) : ParsedNxMessage
    data class Released(val confirmed: Boolean) : ParsedNxMessage
    data class Error(val code: String?, val message: String) : ParsedNxMessage
    data class Telemetry(
        val owner: Int,
        val state: Int,
        val statusByte: Int,
        val ready: Boolean,
        val enabled: Boolean,
        val fresh: Boolean,
        val voltageV: Double,
        val leftMms: Double,
        val rightMms: Double,
        val hasImu: Boolean,
        val acc: ImuVector,
        val gyro: ImuVector,
        val lease: String?
    ) : ParsedNxMessage
}

data class SocketEndpoint(
    val wsUrl: String,
    val derivedOrigin: String
)

object C50cProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val MIN_V = 30
    const val MAX_V = 500
    const val DEFAULT_MAX_V = 150
    const val STEP_V = 10

    const val MIN_W = 100
    const val MAX_W = 800
    const val DEFAULT_MAX_W = 400
    const val STEP_W = 25

    const val FEEDBACK_FRESH_MS = 650L
    const val NX_LEASE_MAX_AGE_MS = 250L
    const val BLE_PENDING_MAX_AGE_MS = 150L
    const val NX_CONNECT_TIMEOUT_MS = 8000L
    const val SEND_INTERVAL_MS = 50L
    const val WATCHDOG_INTERVAL_MS = 100L
    const val DEFAULT_NX_ADDRESS = "192.168.31.50:8765"

    const val STATUS_BIT_BASE_READY = 0x01
    const val STATUS_BIT_ENABLED = 0x20 // 32
    const val STATUS_BIT_LOW_BATTERY = 0x40 // 64
    const val STATUS_FAULT_MASK = 0xCE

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
     * Exact 11-byte BLE command frame matching web/index.html buildFrame(vx, wz, release).
     * [0]=0x7b, [1]=release?0x10:0x00, [3..4]=vx (big-endian s16), [7..8]=wz (big-endian s16),
     * [9]=XOR(bytes[0..8]), [10]=0x7d.
     */
    fun buildBleFrame(vx: Int, wz: Int, release: Boolean): ByteArray {
        val clampedVx = clampVelocity(vx)
        val clampedWz = clampAngular(wz)
        val b = ByteArray(11)
        b[0] = 0x7b.toByte()
        b[1] = if (release) 0x10.toByte() else 0x00.toByte()
        b[3] = ((clampedVx shr 8) and 0xFF).toByte()
        b[4] = (clampedVx and 0xFF).toByte()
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

    /**
     * Exact drive safety interlock matching web/index.html canDrive().
     */
    fun canDrive(
        mode: ConnectionMode,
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
        val ownerFresh = mode != ConnectionMode.BLE || (nowMs - ownerAtMs) < FEEDBACK_FRESH_MS
        val expectedOwner = if (mode == ConnectionMode.BLE) OWNER_BLE else OWNER_NX
        val noFaults = (statusByte and STATUS_FAULT_MASK) == 0
        val baseReady = (statusByte and STATUS_BIT_BASE_READY) != 0
        val driveEnabled = (statusByte and STATUS_BIT_ENABLED) != 0
        return connected && !paused && claimed && ready && enabled &&
            feedbackFresh && ownerFresh && owner == expectedOwner &&
            noFaults && baseReady && driveEnabled
    }

    fun ownerLabel(owner: Int, feedbackFresh: Boolean): String {
        if (!feedbackFresh) return "无人控制"
        return when (owner) {
            OWNER_NONE -> "无人控制"
            OWNER_NX -> "NX 控制"
            OWNER_BLE -> "蓝牙控制"
            else -> "等待就绪"
        }
    }

    /**
     * Normalizes user-entered Jetson NX host/URL into ws(s)://.../ws and derives the
     * matching HTTP(S) Origin header required by control_gateway.py.
     */
    fun normalizeSocketAddress(rawValue: String): Result<SocketEndpoint> {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("请填写设备地址"))
        }
        val explicitScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(trimmed)
        val candidate = if (explicitScheme) trimmed else "ws://$trimmed"

        val uri = try {
            URI(candidate)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("请检查设备地址"))
        }

        val normalizedScheme = when (uri.scheme?.lowercase()) {
            "http", "ws" -> "ws"
            "https", "wss" -> "wss"
            else -> return Result.failure(IllegalArgumentException("请检查设备地址"))
        }

        val host = uri.host
        if (host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
            return Result.failure(IllegalArgumentException("请检查设备地址"))
        }

        val port = when {
            uri.port > 0 -> uri.port
            !explicitScheme -> 8765
            else -> -1
        }
        val path = if (uri.rawPath.isNullOrEmpty() || uri.rawPath == "/") "/ws" else uri.rawPath

        val hostFormatted = if (host.contains(':') && !host.startsWith('[')) "[$host]" else host
        val authority = if (port > 0) "$hostFormatted:$port" else hostFormatted
        val wsUrl = "$normalizedScheme://$authority$path"

        val originScheme = if (normalizedScheme == "wss") "https" else "http"
        val isDefaultOriginPort =
            (originScheme == "http" && port == 80) || (originScheme == "https" && port == 443)
        val originAuthority =
            if (port > 0 && !isDefaultOriginPort) "$hostFormatted:$port" else hostFormatted
        val derivedOrigin = "$originScheme://$originAuthority"

        return Result.success(SocketEndpoint(wsUrl = wsUrl, derivedOrigin = derivedOrigin))
    }

    fun buildNxAuthJson(token: String): String =
        JSONObject().apply {
            put("type", "auth")
            put("token", token)
        }.toString()

    fun buildNxClaimJson(): String =
        JSONObject().apply {
            put("type", "claim")
        }.toString()

    fun buildNxReleaseJson(): String =
        JSONObject().apply {
            put("type", "release")
        }.toString()

    fun buildNxCmdJson(seq: Long, vx: Int, wz: Int, lease: String): String =
        JSONObject().apply {
            put("type", "cmd")
            put("seq", seq)
            put("vx", clampVelocity(vx))
            put("wz", clampAngular(wz))
            put("lease", lease)
        }.toString()

    fun parseNxMessage(rawText: String): ParsedNxMessage? {
        val obj = try {
            JSONObject(rawText)
        } catch (_: Exception) {
            return null
        }
        return when (obj.optString("type")) {
            "hello" -> ParsedNxMessage.Hello
            "claimed" -> {
                val lease = if (obj.has("lease") && !obj.isNull("lease")) {
                    obj.optString("lease").takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                ParsedNxMessage.Claimed(lease = lease)
            }
            "released" -> ParsedNxMessage.Released(
                confirmed = obj.optBoolean("confirmed", true)
            )
            "error" -> ParsedNxMessage.Error(
                code = obj.optString("code").takeIf { it.isNotEmpty() },
                message = obj.optString("message").ifBlank { "暂时无法控制" }
            )
            "telemetry" -> parseNxTelemetry(obj)
            else -> null
        }
    }

    private fun parseNxTelemetry(obj: JSONObject): ParsedNxMessage.Telemetry? {
        val voltageV = obj.optFiniteDouble("voltage_v") ?: return null
        val leftMps = obj.optFiniteDouble("left_mps") ?: return null
        val rightMps = obj.optFiniteDouble("right_mps") ?: return null
        val owner = obj.optStrictInt("owner") ?: return null
        val statusByte = obj.optStrictInt("status") ?: return null
        val state = obj.optStrictInt("state") ?: 0
        val ready = obj.opt("ready") == true
        val enabled = obj.opt("enabled") == true
        val fresh = obj.opt("fresh") == true
        val lease = if (obj.has("lease") && obj.opt("lease") is String) {
            obj.getString("lease")
        } else {
            null
        }

        val accArr = obj.optJSONArray("acc")
        val gyroArr = obj.optJSONArray("gyro")
        val accVec = accArr?.toImuVectorOrNull()
        val gyroVec = gyroArr?.toImuVectorOrNull()
        val hasImu = accVec != null && gyroVec != null

        return ParsedNxMessage.Telemetry(
            owner = owner,
            state = state,
            statusByte = statusByte,
            ready = ready,
            enabled = enabled,
            fresh = fresh,
            voltageV = voltageV,
            leftMms = leftMps * 1000.0,
            rightMms = rightMps * 1000.0,
            hasImu = hasImu,
            acc = accVec ?: ImuVector(),
            gyro = gyroVec ?: ImuVector(),
            lease = lease
        )
    }

    private fun JSONObject.optFiniteDouble(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key)
        if (raw is Boolean || raw !is Number) return null
        val value = raw.toDouble()
        return if (value.isFinite()) value else null
    }

    private fun JSONObject.optStrictInt(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key)
        if (raw is Boolean || raw !is Number) return null
        val d = raw.toDouble()
        if (!d.isFinite() || d % 1.0 != 0.0) return null
        return raw.toInt()
    }

    private fun JSONArray.toImuVectorOrNull(): ImuVector? {
        if (length() != 3) return null
        val values = DoubleArray(3)
        for (i in 0 until 3) {
            val raw = opt(i)
            if (raw is Boolean || raw !is Number) return null
            val d = raw.toDouble()
            if (!d.isFinite()) return null
            values[i] = d
        }
        return ImuVector(values[0], values[1], values[2])
    }
}

/**
 * Stateful streaming parser for incoming BLE notifications.
 * Matches web/index.html onNotify / applyTelem / applyOwner framing rules exactly.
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
            val expectedTail = if (expectedLen == 22) 0xa5 else 0xa6
            val actualTail = frame[expectedLen - 1].toInt() and 0xFF
            val actualXor = frame[expectedLen - 2].toInt() and 0xFF
            val computedXor = C50cProtocol.xorBytes(frame, expectedLen - 2)

            if (actualTail != expectedTail || computedXor != actualXor) {
                buffer = buffer.copyOfRange(1, buffer.size)
                continue
            }

            buffer = buffer.copyOfRange(expectedLen, buffer.size)

            if (expectedLen == 22) {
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
            } else if ((frame[1].toInt() and 0xFF) == 1) {
                parsed.add(
                    ParsedBleFrame.Owner(
                        ParsedBleOwner(
                            owner = frame[2].toInt() and 0xFF,
                            ownerStatus = frame[3].toInt() and 0xFF
                        )
                    )
                )
            }
        }

        if (buffer.size > 128) {
            buffer = buffer.copyOfRange(buffer.size - 32, buffer.size)
        }
        return parsed
    }
}
