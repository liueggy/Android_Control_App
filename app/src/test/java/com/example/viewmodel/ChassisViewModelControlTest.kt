package com.example.viewmodel

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.BleClientListener
import com.example.data.BleDeviceItem
import com.example.data.BleTransport
import com.example.protocol.C50cProtocol
import com.example.ui.components.RobotMeshAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

private class FakeBleTransport : BleTransport {
    var listener: BleClientListener? = null
    var activeEpoch: Long = 0L
    val writtenFrames = mutableListOf<ByteArray>()
    var releaseSequencesSent = 0
    var pendingClearedCount = 0

    override fun setListener(clientListener: BleClientListener?) {
        listener = clientListener
    }

    override fun isBluetoothSupported(): Boolean = true
    override fun isBluetoothEnabled(): Boolean = true
    override fun startScan(scanAll: Boolean) = Unit
    override fun stopScan() = Unit

    override fun connect(address: String, epoch: Long) {
        activeEpoch = epoch
        listener?.onBleConnected(epoch, "C50C-BLE")
    }

    override fun enqueueWrite(bytes: ByteArray, epoch: Long) {
        if (epoch == activeEpoch) {
            writtenFrames.add(bytes.copyOf())
        }
    }

    override suspend fun sendReleaseSequence(epoch: Long) {
        if (epoch == activeEpoch) {
            releaseSequencesSent++
        }
    }

    override fun clearPending() {
        pendingClearedCount++
    }

    override fun disconnect(newEpoch: Long) {
        activeEpoch = newEpoch
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChassisViewModelControlTest {

    private fun buildPacket(
        statusByte: Int = 0x21,
        leftMms: Int = 0,
        rightMms: Int = 0,
        owner: Int = C50cProtocol.OWNER_BLE,
        ownerStatus: Int = 1,
        damiaoValid: Boolean = true,
        damiaoAngleRad: Float = 0.25f,
        damiaoCount: Int = 10
    ): ByteArray {
        val telem = ByteArray(22)
        telem[0] = 0x5a.toByte()
        telem[1] = statusByte.toByte()
        telem[2] = ((leftMms shr 8) and 0xFF).toByte()
        telem[3] = (leftMms and 0xFF).toByte()
        telem[4] = ((rightMms shr 8) and 0xFF).toByte()
        telem[5] = (rightMms and 0xFF).toByte()
        val mv = 24600
        telem[6] = ((mv shr 8) and 0xFF).toByte()
        telem[7] = (mv and 0xFF).toByte()
        telem[20] = C50cProtocol.xorBytes(telem, 20).toByte()
        telem[21] = 0xa5.toByte()

        val own = ByteArray(6)
        own[0] = 0x5b.toByte()
        own[1] = 0x01
        own[2] = owner.toByte()
        own[3] = ownerStatus.toByte()
        own[4] = C50cProtocol.xorBytes(own, 4).toByte()
        own[5] = 0xa6.toByte()

        val dm = ByteArray(9)
        dm[0] = 0x5c.toByte()
        dm[1] = (if (damiaoValid) 1 else 0).toByte()
        val angleBytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(damiaoAngleRad).array()
        System.arraycopy(angleBytes, 0, dm, 2, 4)
        dm[6] = damiaoCount.toByte()
        dm[7] = C50cProtocol.xorBytes(dm, 7).toByte()
        dm[8] = 0xa7.toByte()

        return telem + own + dm
    }

    @Test
    fun connectEntersReadOnly_blocksNxPreemption_andUnlocksOnlyAfterOwner4() {
        var nowMs = 1_000L
        val fakeBle = FakeBleTransport()
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = ChassisViewModel(
            application = app,
            bleClient = fakeBle,
            startBackgroundLoops = false,
            persistPreferences = false,
            clockMs = { nowMs }
        )

        vm.connectBleDevice(BleDeviceItem("AA:BB:CC:DD:EE:FF", "JDY-31", -55, true))
        // Must NOT auto-claim or write frames on initial BLE connection
        assertTrue(vm.uiState.value.connected)
        assertFalse(vm.uiState.value.claimed)
        assertFalse(vm.uiState.value.canDrive)
        assertTrue(fakeBle.writtenFrames.isEmpty())

        // Firmware reports NX owns control (owner = 3): Bluetooth cannot claim/preempt
        fakeBle.listener?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(owner = C50cProtocol.OWNER_NX, ownerStatus = 1)
        )
        assertEquals("NX 占用", vm.uiState.value.gateReasonText)
        assertFalse(vm.uiState.value.canClaimControl)
        vm.rearm()
        assertFalse(vm.uiState.value.claimed)
        assertTrue(fakeBle.writtenFrames.isEmpty())

        // NX releases (owner = 0): user explicitly claims control -> sends zero frame, waits for owner=4
        nowMs += 100L
        fakeBle.listener?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(statusByte = 0x28, owner = C50cProtocol.OWNER_NONE, ownerStatus = 0)
        )
        assertTrue(vm.uiState.value.canClaimControl)
        vm.rearm()
        assertTrue(vm.uiState.value.claimed)
        assertFalse(vm.uiState.value.canDrive)
        assertEquals("等待确认", vm.uiState.value.gateReasonText)
        assertEquals(1, fakeBle.writtenFrames.size)

        // Firmware confirms owner = 4 and base ready (0x21) -> controls unlock
        nowMs += 50L
        fakeBle.listener?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(statusByte = 0x21, owner = C50cProtocol.OWNER_BLE, ownerStatus = 1)
        )
        assertTrue(vm.uiState.value.canDrive)
        assertEquals("已获控制", vm.uiState.value.gateReasonText)
    }

    @Test
    fun mutualExclusion_staleFeedbackAndBackground_clearGesturesWithoutResurrection() {
        var nowMs = 5_000L
        val fakeBle = FakeBleTransport()
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = ChassisViewModel(
            application = app,
            bleClient = fakeBle,
            startBackgroundLoops = false,
            persistPreferences = false,
            clockMs = { nowMs }
        )

        vm.connectBleDevice(BleDeviceItem("AA:BB:CC:DD:EE:FF", "JDY-31", -50, true))
        fakeBle.listener?.onBleBytesReceived(fakeBle.activeEpoch, buildPacket(statusByte = 0x28, owner = 0, ownerStatus = 0))
        vm.rearm()
        nowMs += 50L
        fakeBle.listener?.onBleBytesReceived(fakeBle.activeEpoch, buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1))
        assertTrue(vm.uiState.value.canDrive)

        // 1. Holding Damiao jog blocks D-pad and lift inputs
        fakeBle.writtenFrames.clear()
        vm.setDamiaoJog(1)
        assertEquals(1, vm.uiState.value.activeDamiaoJog)
        assertEquals(0x21, fakeBle.writtenFrames.last()[1].toInt() and 0xFF)

        vm.setDpadInput(DpadDirection.FORWARD)
        vm.setLiftInput(LiftDirection.UP)
        assertEquals(DpadDirection.NONE, vm.uiState.value.activeDpad)
        assertEquals(LiftDirection.NONE, vm.uiState.value.activeLift)

        // Multi-touch conflict immediately wipes active jog and sends clean zero frame
        vm.onMultiTouchConflict()
        assertEquals(0, vm.uiState.value.activeDamiaoJog)
        assertEquals(0x00, fakeBle.writtenFrames.last()[1].toInt() and 0xFF)

        // 2. Holding D-pad forward blocks lift and Damiao jog; stale feedback clears gesture
        vm.setDpadInput(DpadDirection.FORWARD)
        assertEquals(DpadDirection.FORWARD, vm.uiState.value.activeDpad)
        vm.setDamiaoJog(-1)
        assertEquals(0, vm.uiState.value.activeDamiaoJog)

        // Advance clock past FEEDBACK_FRESH_MS (650ms) and run watchdog
        nowMs += 750L
        vm.tickWatchdogForTest()
        assertFalse(vm.uiState.value.feedbackFresh)
        assertFalse(vm.uiState.value.canDrive)
        assertEquals(DpadDirection.NONE, vm.uiState.value.activeDpad)
        assertEquals("已请求停止 · 反馈未确认", vm.uiState.value.stopFeedbackText)

        // When fresh telemetry returns, previous D-pad gesture must NOT resurrect
        nowMs += 50L
        fakeBle.listener?.onBleBytesReceived(fakeBle.activeEpoch, buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1))
        assertTrue(vm.uiState.value.canDrive)
        assertEquals(DpadDirection.NONE, vm.uiState.value.activeDpad)
        fakeBle.writtenFrames.clear()
        vm.tickSendForTest()
        assertEquals(0, C50cProtocol.readS16(fakeBle.writtenFrames.last(), 3))
    }

    @Test
    fun solidCraftBinaryRobotAsset_loadsAllArticulatedMeshChunks() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val chunks = RobotMeshAsset.load(app)
        // 8 SolidCraft binary chunks (opaque + translucent) + 3 procedural guide chunks
        assertEquals(11, chunks.size)
        assertTrue(chunks.all { it.vertexCount > 0 && it.indexCount > 0 })
    }
}
