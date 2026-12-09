package com.example.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class C50cProtocolTest {

    @Test
    fun buildBleFrame_matchesReferenceFormatAndChecksum() {
        // vx = 150 (0x0096), wz = -400 (0xFE70), release = false
        val frame = C50cProtocol.buildBleFrame(vx = 150, wz = -400, release = false)
        assertEquals(11, frame.size)
        assertEquals(0x7b, frame[0].toInt() and 0xFF)
        assertEquals(0x00, frame[1].toInt() and 0xFF)
        assertEquals(0x00, frame[3].toInt() and 0xFF)
        assertEquals(0x96, frame[4].toInt() and 0xFF)
        assertEquals(0xFE, frame[7].toInt() and 0xFF)
        assertEquals(0x70, frame[8].toInt() and 0xFF)
        val expectedXor = C50cProtocol.xorBytes(frame, 9)
        assertEquals(expectedXor, frame[9].toInt() and 0xFF)
        assertEquals(0x7d, frame[10].toInt() and 0xFF)

        // Release flag sets byte[1] = 0x10 and clamps out-of-range velocity
        val rel = C50cProtocol.buildBleFrame(vx = 999, wz = -1200, release = true)
        assertEquals(0x10, rel[1].toInt() and 0xFF)
        assertEquals(500, C50cProtocol.readS16(rel, 3))
        assertEquals(-800, C50cProtocol.readS16(rel, 7))
        assertEquals(C50cProtocol.xorBytes(rel, 9), rel[9].toInt() and 0xFF)
    }

    @Test
    fun bleFrameParser_parsesSplitTelemetryAndOwnerFramesWithNoise() {
        val parser = BleFrameParser()

        // Construct valid 22-byte telemetry frame
        val telem = ByteArray(22)
        telem[0] = 0x5a.toByte()
        telem[1] = 0x21.toByte() // baseReady (1) | enabled (32)
        // left = 120 mm/s, right = -85 mm/s, voltage = 24800 mV
        telem[2] = 0x00
        telem[3] = 120.toByte()
        telem[4] = 0xFF.toByte()
        telem[5] = 0xAB.toByte() // -85
        telem[6] = (24800 shr 8).toByte()
        telem[7] = (24800 and 0xFF).toByte()
        telem[8] = 0x00
        telem[9] = 10.toByte() // ax = 10
        telem[20] = C50cProtocol.xorBytes(telem, 20).toByte()
        telem[21] = 0xa5.toByte()

        // Construct valid 6-byte owner frame (owner=4 BLE, status=1 ready)
        val owner = ByteArray(6)
        owner[0] = 0x5b.toByte()
        owner[1] = 0x01.toByte()
        owner[2] = 0x04.toByte()
        owner[3] = 0x01.toByte()
        owner[4] = C50cProtocol.xorBytes(owner, 4).toByte()
        owner[5] = 0xa6.toByte()

        // Prefix with noise bytes and split across two BLE notification chunks
        val stream = byteArrayOf(0x00, 0xFF.toByte()) + telem + owner
        val firstHalf = stream.copyOfRange(0, 12)
        val secondHalf = stream.copyOfRange(12, stream.size)

        assertTrue(parser.feed(firstHalf).isEmpty())
        val frames = parser.feed(secondHalf)
        assertEquals(2, frames.size)

        val parsedTelem = (frames[0] as ParsedBleFrame.Telemetry).data
        assertEquals(0x21, parsedTelem.statusByte)
        assertEquals(120, parsedTelem.leftMms)
        assertEquals(-85, parsedTelem.rightMms)
        assertEquals(24.8, parsedTelem.voltageV, 0.001)
        assertEquals(10.0, parsedTelem.acc.x, 0.001)
        assertTrue(parsedTelem.enabled)

        val parsedOwner = (frames[1] as ParsedBleFrame.Owner).data
        assertEquals(4, parsedOwner.owner)
        assertEquals(1, parsedOwner.ownerStatus)
    }

    @Test
    fun normalizeSocketAddress_handlesBareHostHttpHttpsAndRejectsInvalid() {
        val bare = C50cProtocol.normalizeSocketAddress("192.168.31.50").getOrThrow()
        assertEquals("ws://192.168.31.50:8765/ws", bare.wsUrl)
        assertEquals("http://192.168.31.50:8765", bare.derivedOrigin)

        val withPort = C50cProtocol.normalizeSocketAddress("192.168.31.50:8765").getOrThrow()
        assertEquals("ws://192.168.31.50:8765/ws", withPort.wsUrl)
        assertEquals("http://192.168.31.50:8765", withPort.derivedOrigin)

        val secure = C50cProtocol.normalizeSocketAddress("https://robot.example.com:9443/").getOrThrow()
        assertEquals("wss://robot.example.com:9443/ws", secure.wsUrl)
        assertEquals("https://robot.example.com:9443", secure.derivedOrigin)

        assertTrue(C50cProtocol.normalizeSocketAddress("").isFailure)
        assertTrue(C50cProtocol.normalizeSocketAddress("ftp://192.168.31.50").isFailure)
        assertTrue(C50cProtocol.normalizeSocketAddress("ws://192.168.31.50:8765/ws?x=1").isFailure)
    }

    @Test
    fun canDrive_enforcesOwnerStatusBitmasksAndFreshness() {
        val now = 10_000L
        assertTrue(
            C50cProtocol.canDrive(
                mode = ConnectionMode.NX,
                connected = true,
                paused = false,
                claimed = true,
                ready = true,
                enabled = true,
                hasTelemetry = true,
                fresh = true,
                lastRxAtMs = now - 200L,
                ownerAtMs = 0L,
                owner = C50cProtocol.OWNER_NX,
                statusByte = 0x21, // bit 0 + bit 5
                nowMs = now
            )
        )

        // Fault bit (0xCE, e.g. bit 1 = 0x02) must block driving
        assertFalse(
            C50cProtocol.canDrive(
                mode = ConnectionMode.NX,
                connected = true,
                paused = false,
                claimed = true,
                ready = true,
                enabled = true,
                hasTelemetry = true,
                fresh = true,
                lastRxAtMs = now - 200L,
                ownerAtMs = 0L,
                owner = C50cProtocol.OWNER_NX,
                statusByte = 0x23,
                nowMs = now
            )
        )

        // Stale telemetry (>= 650ms) must block driving
        assertFalse(
            C50cProtocol.canDrive(
                mode = ConnectionMode.BLE,
                connected = true,
                paused = false,
                claimed = true,
                ready = true,
                enabled = true,
                hasTelemetry = true,
                fresh = true,
                lastRxAtMs = now - 700L,
                ownerAtMs = now - 100L,
                owner = C50cProtocol.OWNER_BLE,
                statusByte = 0x21,
                nowMs = now
            )
        )
    }
}
