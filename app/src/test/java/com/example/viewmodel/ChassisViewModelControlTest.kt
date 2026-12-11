package com.example.viewmodel

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.BleClientListener
import com.example.data.BleDeviceItem
import com.example.data.BleTransport
import com.example.protocol.C50cProtocol
import com.example.ui.components.DEFAULT_CAMERA_DISTANCE_MM
import com.example.ui.components.MAX_CAMERA_DISTANCE_MM
import com.example.ui.components.MIN_CAMERA_DISTANCE_MM
import com.example.ui.components.RobotMeshAsset
import com.example.ui.components.RobotPartIds
import com.example.ui.components.computeCameraZoomMultiplier
import com.example.ui.components.computeZoomedCameraDistanceMm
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
    var callback: BleClientListener? = null
    var activeEpoch: Long = 0L
    val writtenFrames = mutableListOf<ByteArray>()
    var releaseSequencesSent = 0
    var pendingClearedCount = 0

    override fun setListener(clientListener: BleClientListener?) {
        callback = clientListener
    }

    override fun isBluetoothSupported(): Boolean = true
    override fun isBluetoothEnabled(): Boolean = true
    override fun startScan(scanAll: Boolean) = Unit
    override fun stopScan() = Unit

    override fun connect(address: String, epoch: Long) {
        activeEpoch = epoch
        callback?.onBleConnected(epoch, "C50C-BLE")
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
        fakeBle.callback?.onBleBytesReceived(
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
        fakeBle.callback?.onBleBytesReceived(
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
        fakeBle.callback?.onBleBytesReceived(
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
        fakeBle.callback?.onBleBytesReceived(fakeBle.activeEpoch, buildPacket(statusByte = 0x28, owner = 0, ownerStatus = 0))
        vm.rearm()
        nowMs += 50L
        fakeBle.callback?.onBleBytesReceived(fakeBle.activeEpoch, buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1))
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
        fakeBle.callback?.onBleBytesReceived(fakeBle.activeEpoch, buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1))
        assertTrue(vm.uiState.value.canDrive)
        assertEquals(DpadDirection.NONE, vm.uiState.value.activeDpad)
        fakeBle.writtenFrames.clear()
        vm.tickSendForTest()
        assertEquals(0, C50cProtocol.readS16(fakeBle.writtenFrames.last(), 3))
    }

    @Test
    fun damiaoMultiMode_homeTargetSweepStallAndTabSwitch_workClosedLoop() {
        var nowMs = 20_000L
        val fakeBle = FakeBleTransport()
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = ChassisViewModel(
            application = app,
            bleClient = fakeBle,
            startBackgroundLoops = false,
            persistPreferences = false,
            clockMs = { nowMs }
        )

        vm.connectBleDevice(BleDeviceItem("AA:BB:CC:DD:EE:FF", "JDY-31", -48, true))
        fakeBle.callback?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(statusByte = 0x28, owner = 0, ownerStatus = 0, damiaoAngleRad = 0.12f)
        )
        vm.rearm()
        nowMs += 50L
        fakeBle.callback?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1, damiaoAngleRad = 0.12f)
        )
        assertTrue(vm.uiState.value.canDrive)

        // 1. One-tap Return-to-Zero (from +0.12 rad -> 0.0 rad): pulses 0x20 (-1)
        fakeBle.writtenFrames.clear()
        vm.startDamiaoHome()
        assertEquals(DamiaoAutoState.HOMING, vm.uiState.value.damiaoAutoState)
        assertEquals(-1, vm.uiState.value.activeDamiaoJog)
        assertEquals(0x20, fakeBle.writtenFrames.last()[1].toInt() and 0xFF)

        // After 350ms hold, sequencer enters 160ms zero-frame gap (0x00) to reset firmware state 5->0
        nowMs += 360L
        fakeBle.callback?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1, damiaoAngleRad = 0.07f)
        )
        fakeBle.writtenFrames.clear()
        vm.tickSendForTest()
        assertEquals(0, vm.uiState.value.activeDamiaoJog)
        assertEquals(0x00, fakeBle.writtenFrames.last()[1].toInt() and 0xFF)

        // After 160ms gap, starts second negative pulse (0x20)
        nowMs += 170L
        fakeBle.callback?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1, damiaoAngleRad = 0.07f)
        )
        fakeBle.writtenFrames.clear()
        vm.tickSendForTest()
        assertEquals(-1, vm.uiState.value.activeDamiaoJog)
        assertEquals(0x20, fakeBle.writtenFrames.last()[1].toInt() and 0xFF)

        // CAN 0x5C reports arrival within deadband (0.01 rad <= 0.032 rad) -> immediate zero frame + IDLE
        nowMs += 120L
        fakeBle.writtenFrames.clear()
        fakeBle.callback?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1, damiaoAngleRad = 0.01f)
        )
        assertEquals(DamiaoAutoState.IDLE, vm.uiState.value.damiaoAutoState)
        assertEquals(0, vm.uiState.value.activeDamiaoJog)
        assertEquals("云台已归零", vm.uiState.value.infoMessage)
        assertEquals(0x00, fakeBle.writtenFrames.last()[1].toInt() and 0xFF)

        // 2. Continuous cruise stall protection: 4 full pulse cycles with unchanged angle auto-stops
        vm.setDamiaoContinuousHold(1)
        assertEquals(DamiaoAutoState.CONTINUOUS_CRUISE, vm.uiState.value.damiaoAutoState)
        repeat(C50cProtocol.DAMIAO_MAX_STALL_PULSES) {
            nowMs += 360L
            fakeBle.callback?.onBleBytesReceived(
                fakeBle.activeEpoch,
                buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1, damiaoAngleRad = 0.01f)
            )
            vm.tickSendForTest() // enter gap
            nowMs += 170L
            fakeBle.callback?.onBleBytesReceived(
                fakeBle.activeEpoch,
                buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1, damiaoAngleRad = 0.01f)
            )
            vm.tickSendForTest() // evaluate stall at end of gap
        }
        assertEquals(DamiaoAutoState.IDLE, vm.uiState.value.damiaoAutoState)
        assertEquals("云台角度未变化，已自动停止", vm.uiState.value.infoMessage)

        // 3. Reciprocating sweep turnaround & Tab switch auto-stop
        vm.selectControlTab(ControlTab.GIMBAL)
        vm.updateDamiaoSweepSpanDeg(30)
        val span30Rad = C50cProtocol.degToRad(30f)
        // Position slightly negative -> first sweep leg targets +30 deg (+1)
        nowMs += 50L
        fakeBle.callback?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1, damiaoAngleRad = -0.05f)
        )
        vm.toggleDamiaoSweep()
        assertEquals(DamiaoAutoState.SWEEPING, vm.uiState.value.damiaoAutoState)
        assertEquals(1, vm.uiState.value.activeDamiaoJog)

        // Reach +30 deg -> pauses for 400ms (0x00), then reverses toward -30 deg (-1 / 0x20)
        nowMs += 100L
        fakeBle.callback?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1, damiaoAngleRad = span30Rad)
        )
        vm.tickSendForTest()
        assertEquals(0, vm.uiState.value.activeDamiaoJog)

        nowMs += C50cProtocol.DAMIAO_SWEEP_PAUSE_MS + 20L
        fakeBle.callback?.onBleBytesReceived(
            fakeBle.activeEpoch,
            buildPacket(statusByte = 0x21, owner = 4, ownerStatus = 1, damiaoAngleRad = span30Rad)
        )
        fakeBle.writtenFrames.clear()
        vm.tickSendForTest()
        assertEquals(-1, vm.uiState.value.activeDamiaoJog)
        assertEquals(0x20, fakeBle.writtenFrames.last()[1].toInt() and 0xFF)

        // Switching cockpit tab immediately aborts active sweep and sends clean zero frame
        fakeBle.writtenFrames.clear()
        vm.selectControlTab(ControlTab.DRIVE)
        assertEquals(ControlTab.DRIVE, vm.uiState.value.selectedTab)
        assertEquals(DamiaoAutoState.IDLE, vm.uiState.value.damiaoAutoState)
        assertEquals(0x00, fakeBle.writtenFrames.last()[1].toInt() and 0xFF)
    }

    @Test
    fun solidCraftBinaryRobotAsset_loadsAllArticulatedMeshChunks() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val chunks = RobotMeshAsset.load(app)
        // 8 CAD chunks and 11 procedural chunks, including the floor grid and telescopic lift shaft.
        assertEquals(19, chunks.size)
        assertEquals(1, chunks.count { it.partId == RobotPartIds.FLOOR_GRID })
        assertEquals(1, chunks.count { it.partId == RobotPartIds.LIFT_SHAFT_OPAQUE })
        assertTrue(chunks.all { it.vertexCount > 0 && it.indexCount > 0 })
    }

    @Test
    fun cameraPinchZoom_scalesDistanceSmoothlyAndClampsWithinSafeBounds() {
        // Default 1.0x zoom
        assertEquals(1.0f, computeCameraZoomMultiplier(DEFAULT_CAMERA_DISTANCE_MM), 1e-4f)

        // Spreading fingers (zoomFactor = 2.0f) halves distance -> 2.0x magnification
        val zoomedIn = computeZoomedCameraDistanceMm(DEFAULT_CAMERA_DISTANCE_MM, 2.0f)
        assertEquals(DEFAULT_CAMERA_DISTANCE_MM / 2f, zoomedIn, 1e-3f)
        assertEquals(2.0f, computeCameraZoomMultiplier(zoomedIn), 1e-3f)

        // Extreme pinch-in clamps cleanly at MIN_CAMERA_DISTANCE_MM (620 mm)
        val maxIn = computeZoomedCameraDistanceMm(zoomedIn, 5.0f)
        assertEquals(MIN_CAMERA_DISTANCE_MM, maxIn, 1e-3f)

        // Pinching fingers together (zoomFactor = 0.5f) zooms out and clamps at MAX_CAMERA_DISTANCE_MM (3200 mm)
        val zoomedOut = computeZoomedCameraDistanceMm(DEFAULT_CAMERA_DISTANCE_MM, 0.5f)
        assertEquals(MAX_CAMERA_DISTANCE_MM, zoomedOut, 1e-3f)

        // Non-finite or zero factor preserves valid clamped distance
        assertEquals(
            DEFAULT_CAMERA_DISTANCE_MM,
            computeZoomedCameraDistanceMm(DEFAULT_CAMERA_DISTANCE_MM, Float.NaN),
            1e-3f
        )
    }
}
