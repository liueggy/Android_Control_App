package com.example.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class C50cProtocolTest {

    @Test
    fun buildBleFrame_encodesVelocityLiftAndReleaseWithChecksum() {
        // vx = 600 (0x0258), lift = 400 (0x0190), wz = -400 (0xFE70), release = false
        val frame = C50cProtocol.buildBleFrame(vx = 600, wz = -400, lift = 400, release = false)
        assertEquals(11, frame.size)
        assertEquals(0x7b, frame[0].toInt() and 0xFF)
        assertEquals(0x00, frame[1].toInt() and 0xFF)
        assertEquals(600, C50cProtocol.readS16(frame, 3))
        assertEquals(400, C50cProtocol.readS16(frame, 5))
        assertEquals(-400, C50cProtocol.readS16(frame, 7))
        assertEquals(C50cProtocol.xorBytes(frame, 9), frame[9].toInt() and 0xFF)
        assertEquals(0x7d, frame[10].toInt() and 0xFF)

        // Release flag + negative lift (-400) + clamping out-of-range speeds to 600 / 400
        val rel = C50cProtocol.buildBleFrame(vx = 999, wz = -1200, lift = -400, release = true)
        assertEquals(0x10, rel[1].toInt() and 0xFF)
        assertEquals(600, C50cProtocol.readS16(rel, 3))
        assertEquals(-400, C50cProtocol.readS16(rel, 5))
        assertEquals(-400, C50cProtocol.readS16(rel, 7))
        assertEquals(C50cProtocol.xorBytes(rel, 9), rel[9].toInt() and 0xFF)

        // Damiao single-step jog hold frames (0x20 reverse, 0x21 forward, zero wheel/lift)
        val jogNeg = C50cProtocol.buildBleFrame(vx = 0, wz = 0, lift = 0, release = false, jog = -1)
        assertEquals(0x20, jogNeg[1].toInt() and 0xFF)
        assertEquals(C50cProtocol.xorBytes(jogNeg, 9), jogNeg[9].toInt() and 0xFF)

        val jogPos = C50cProtocol.buildBleFrame(vx = 0, wz = 0, lift = 0, release = false, jog = 1)
        assertEquals(0x21, jogPos[1].toInt() and 0xFF)
        assertEquals(C50cProtocol.xorBytes(jogPos, 9), jogPos[9].toInt() and 0xFF)
    }

    @Test
    fun describeControlGateAndAngleInterpolation_handlesReasonsAndDiscontinuity() {
        assertEquals(
            "NX 占用",
            C50cProtocol.describeControlGate(
                connected = true,
                connecting = false,
                paused = true,
                claimed = false,
                ready = false,
                hasTelemetry = true,
                feedbackFresh = true,
                ownerFresh = true,
                owner = C50cProtocol.OWNER_NX,
                statusByte = 0x21
            )
        )
        assertEquals(
            "电机未使能",
            C50cProtocol.describeControlGate(
                connected = true,
                connecting = false,
                paused = false,
                claimed = true,
                ready = true,
                hasTelemetry = true,
                feedbackFresh = true,
                ownerFresh = true,
                owner = C50cProtocol.OWNER_BLE,
                statusByte = 0x01
            )
        )
        assertEquals(
            "等待确认",
            C50cProtocol.describeControlGate(
                connected = true,
                connecting = false,
                paused = false,
                claimed = true,
                ready = false,
                hasTelemetry = true,
                feedbackFresh = true,
                ownerFresh = true,
                owner = C50cProtocol.OWNER_NONE,
                statusByte = 0x28
            )
        )
        assertEquals("+5.7°", C50cProtocol.formatDamiaoAngleDeg(true, true, true, 0.10f))
        assertEquals("已过期", C50cProtocol.formatDamiaoAngleDeg(true, false, true, 0.10f))

        // Small step interpolates smoothly; large discontinuity (>0.8 rad) snaps without full-turn spin
        val smooth = C50cProtocol.stepInterpolatedAngleRad(0.10f, 0.15f, alpha = 0.5f)
        assertEquals(0.125f, smooth, 1e-4f)
        val snapped = C50cProtocol.stepInterpolatedAngleRad(-1.4f, 1.4f, alpha = 0.3f)
        assertEquals(1.4f, snapped, 1e-4f)
    }

    @Test
    fun bleFrameParser_parses37BytePacketWithTelemetryOwnerAndDamiaoCan() {
        val parser = BleFrameParser()

        // 22-byte telemetry frame (0x5a..0xa5)
        val telem = ByteArray(22)
        telem[0] = 0x5a.toByte()
        telem[1] = 0x21.toByte()
        telem[2] = 0x00
        telem[3] = 120.toByte()
        telem[4] = 0xFF.toByte()
        telem[5] = 0xAB.toByte() // -85
        telem[6] = (24800 shr 8).toByte()
        telem[7] = (24800 and 0xFF).toByte()
        telem[20] = C50cProtocol.xorBytes(telem, 20).toByte()
        telem[21] = 0xa5.toByte()

        // 6-byte owner frame (0x5b..0xa6)
        val owner = ByteArray(6)
        owner[0] = 0x5b.toByte()
        owner[1] = 0x01.toByte()
        owner[2] = 0x04.toByte()
        owner[3] = 0x01.toByte()
        owner[4] = C50cProtocol.xorBytes(owner, 4).toByte()
        owner[5] = 0xa6.toByte()

        // 9-byte Damiao CAN diagnostic frame (0x5c..0xa7)
        val damiao = ByteArray(9)
        damiao[0] = 0x5c.toByte()
        damiao[1] = 0x01.toByte() // valid
        val angleBytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(1.571f).array()
        System.arraycopy(angleBytes, 0, damiao, 2, 4)
        damiao[6] = 42.toByte() // reply count
        damiao[7] = C50cProtocol.xorBytes(damiao, 7).toByte()
        damiao[8] = 0xa7.toByte()

        // 37-byte packet split across two BLE notification chunks with leading noise
        val stream = byteArrayOf(0x00, 0xFF.toByte()) + telem + owner + damiao
        assertTrue(parser.feed(stream.copyOfRange(0, 15)).isEmpty())
        val frames = parser.feed(stream.copyOfRange(15, stream.size))
        assertEquals(3, frames.size)

        val parsedTelem = (frames[0] as ParsedBleFrame.Telemetry).data
        assertEquals(120, parsedTelem.leftMms)
        assertEquals(-85, parsedTelem.rightMms)
        assertEquals(24.8, parsedTelem.voltageV, 0.001)

        val parsedOwner = (frames[1] as ParsedBleFrame.Owner).data
        assertEquals(4, parsedOwner.owner)
        assertEquals(1, parsedOwner.ownerStatus)

        val parsedDamiao = (frames[2] as ParsedBleFrame.Damiao).data
        assertTrue(parsedDamiao.valid)
        assertEquals(1.571f, parsedDamiao.angleRad, 0.0005f)
        assertEquals(42, parsedDamiao.replyCount)

        assertEquals(
            "CAN 有效 · 1.571 rad · 回包计数 42",
            C50cProtocol.formatDamiaoStatus(true, true, parsedDamiao.valid, parsedDamiao.angleRad, parsedDamiao.replyCount)
        )
        assertEquals(
            "等待电机回包",
            C50cProtocol.formatDamiaoStatus(true, true, false, 0f, 0)
        )
        assertEquals(
            "等待蓝牙回传",
            C50cProtocol.formatDamiaoStatus(true, false, true, 1.0f, 5)
        )
    }

    @Test
    fun canDriveBle_enforcesOwnerStatusBitmasksAndFreshness() {
        val now = 10_000L
        assertTrue(
            C50cProtocol.canDriveBle(
                connected = true,
                paused = false,
                claimed = true,
                ready = true,
                enabled = true,
                hasTelemetry = true,
                fresh = true,
                lastRxAtMs = now - 200L,
                ownerAtMs = now - 150L,
                owner = C50cProtocol.OWNER_BLE,
                statusByte = 0x21,
                nowMs = now
            )
        )

        assertFalse(
            C50cProtocol.canDriveBle(
                connected = true,
                paused = false,
                claimed = true,
                ready = true,
                enabled = true,
                hasTelemetry = true,
                fresh = true,
                lastRxAtMs = now - 200L,
                ownerAtMs = now - 150L,
                owner = C50cProtocol.OWNER_BLE,
                statusByte = 0x23,
                nowMs = now
            )
        )
    }

    @Test
    fun appVersionComparator_comparesReleaseTagsAndValidatesUrls() {
        assertTrue(com.example.data.AppVersionComparator.isRemoteNewer("1.0.3", "v1.0.4"))
        assertTrue(com.example.data.AppVersionComparator.isRemoteNewer("1.0.3", "v1.0-build-5"))
        assertFalse(com.example.data.AppVersionComparator.isRemoteNewer("1.0.5", "v1.0.5"))
        assertFalse(com.example.data.AppVersionComparator.isRemoteNewer("1.0.6", "v1.0.5"))

        assertTrue(
            com.example.data.AppVersionComparator.isAllowedReleaseUrl(
                "https://github.com/liueggy/Android_Control_App/releases/tag/v1.0.6",
                "liueggy",
                "Android_Control_App"
            )
        )
        assertFalse(
            com.example.data.AppVersionComparator.isAllowedReleaseUrl(
                "http://github.com/liueggy/Android_Control_App/releases",
                "liueggy",
                "Android_Control_App"
            )
        )
        assertFalse(
            com.example.data.AppVersionComparator.isAllowedReleaseUrl(
                "https://evil.example.com/liueggy/Android_Control_App/releases",
                "liueggy",
                "Android_Control_App"
            )
        )
    }
}
