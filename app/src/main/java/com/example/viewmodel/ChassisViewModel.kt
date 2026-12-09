package com.example.viewmodel

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.AppUpdateChecker
import com.example.data.BleChassisClient
import com.example.data.BleClientListener
import com.example.data.BleDeviceItem
import com.example.data.ChassisPreferences
import com.example.data.UpdateCheckState
import com.example.protocol.BleFrameParser
import com.example.protocol.C50cProtocol
import com.example.protocol.ImuVector
import com.example.protocol.ParsedBleFrame
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class DpadDirection {
    NONE,
    FORWARD,
    BACKWARD,
    LEFT,
    RIGHT
}

enum class LiftDirection {
    NONE,
    UP,
    DOWN
}

data class ChassisUiState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val paused: Boolean = true,
    val claimed: Boolean = false,
    val connectedDeviceLabel: String = "",
    val infoMessage: String = "选择蓝牙设备后连接",
    val isErrorInfo: Boolean = false,
    // Derived status labels (1:1 with tools/bluetooth_control.html)
    val connectionBadgeText: String = "未连接",
    val controlStateText: String = "未就绪",
    val enableStateText: String = "—",
    val powerStateText: String = "—",
    val isLowBattery: Boolean = false,
    val feedbackStateText: String = "等待连接",
    val feedbackAgeText: String = "等待更新",
    val ownerLabelText: String = "无人控制",
    val canDrive: Boolean = false,
    val feedbackFresh: Boolean = false,
    // Telemetry values
    val voltageV: Float = 0f,
    val cmdVx: Int = 0,
    val cmdWz: Int = 0,
    val leftWheelMms: Int = 0,
    val rightWheelMms: Int = 0,
    val hasImu: Boolean = false,
    val acc: ImuVector = ImuVector(),
    val gyro: ImuVector = ImuVector(),
    // Damiao CAN position diagnostics (0x5c..0xa7)
    val damiaoFresh: Boolean = false,
    val damiaoValid: Boolean = false,
    val damiaoStatusText: String = "等待蓝牙回传",
    // Control inputs & settings
    val useJoystick: Boolean = false,
    val maxV: Int = C50cProtocol.DEFAULT_MAX_V,
    val maxW: Int = C50cProtocol.DEFAULT_MAX_W,
    val activeDpad: DpadDirection = DpadDirection.NONE,
    val activeLift: LiftDirection = LiftDirection.NONE,
    val joyX: Float = 0f,
    val joyY: Float = 0f,
    // BLE scanner sheet state
    val showBleSheet: Boolean = false,
    val bleScanAll: Boolean = false,
    val bleScanning: Boolean = false,
    val bleDevices: List<BleDeviceItem> = emptyList(),
    val bleScanError: String? = null,
    // App update state
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val showUpdateDialog: Boolean = false,
    val updateCheckState: UpdateCheckState = UpdateCheckState.Idle,
    val hasAvailableUpdate: Boolean = false
)

class ChassisViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = ChassisPreferences(application.applicationContext)
    private val bleClient = BleChassisClient(application.applicationContext)
    private val bleParser = BleFrameParser()
    private val updateChecker = AppUpdateChecker()

    val fallbackReleasesUrl: String
        get() = updateChecker.fallbackReleasesUrl

    private val _uiState = MutableStateFlow(ChassisUiState())
    val uiState: StateFlow<ChassisUiState> = _uiState.asStateFlow()

    private val stateLock = Any()
    private var connected: Boolean = false
    private var connecting: Boolean = false
    private var paused: Boolean = true
    private var claimed: Boolean = false
    private var connectedDeviceLabel: String = ""
    private var connectionEpoch: Long = 0L

    private var owner: Int = 0
    private var ownerStatus: Int = 0
    private var statusByte: Int = 0
    private var lastRxAtMs: Long = 0L
    private var ownerAtMs: Long = 0L
    private var fresh: Boolean = false
    private var ready: Boolean = false
    private var enabled: Boolean = false
    private var hasTelemetry: Boolean = false
    private var hasImu: Boolean = false

    // Damiao CAN diagnostics state
    private var damiaoLastRxAtMs: Long = 0L
    private var damiaoValid: Boolean = false
    private var damiaoAngleRad: Float = 0f
    private var damiaoReplyCount: Int = 0

    private var targetVoltageV: Double = 0.0
    private var targetLeftMms: Double = 0.0
    private var targetRightMms: Double = 0.0
    private var targetCmdVx: Int = 0
    private var targetCmdWz: Int = 0
    private var targetAcc: ImuVector = ImuVector()
    private var targetGyro: ImuVector = ImuVector()

    private var jx: Float = 0f
    private var jy: Float = 0f
    private var activeDpad: DpadDirection = DpadDirection.NONE
    private var liftCmd: Int = C50cProtocol.LIFT_STOP_CMD
    private var activeLift: LiftDirection = LiftDirection.NONE
    private var maxV: Int = C50cProtocol.DEFAULT_MAX_V
    private var maxW: Int = C50cProtocol.DEFAULT_MAX_W
    private var isInBackground: Boolean = false

    private var infoMessage: String = "选择蓝牙设备后连接"
    private var isErrorInfo: Boolean = false

    private var connectTimeoutJob: Job? = null
    private var lastPublishedNumberAtMs: Long = 0L

    init {
        attachBleListener()
        loadSavedPreferences()
        startCommandAndWatchdogLoops()
        checkForUpdates(openDialog = false)
    }

    fun openUpdateDialog() {
        _uiState.update { it.copy(showUpdateDialog = true) }
        val current = _uiState.value.updateCheckState
        if (current is UpdateCheckState.Idle || current is UpdateCheckState.Error) {
            checkForUpdates(openDialog = true)
        }
    }

    fun dismissUpdateDialog() {
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun checkForUpdates(openDialog: Boolean = true) {
        if (openDialog) {
            _uiState.update {
                it.copy(
                    showUpdateDialog = true,
                    updateCheckState = UpdateCheckState.Checking
                )
            }
        }
        viewModelScope.launch {
            val result = updateChecker.checkLatestRelease(BuildConfig.VERSION_NAME)
            result.fold(
                onSuccess = { release ->
                    _uiState.update {
                        it.copy(
                            updateCheckState = UpdateCheckState.Ready(release),
                            hasAvailableUpdate = release.hasUpdate
                        )
                    }
                },
                onFailure = { err ->
                    if (openDialog || _uiState.value.showUpdateDialog) {
                        _uiState.update {
                            it.copy(
                                updateCheckState = UpdateCheckState.Error(
                                    err.message ?: "检查更新失败，请稍后重试"
                                )
                            )
                        }
                    }
                }
            )
        }
    }

    private fun nowMs(): Long = SystemClock.elapsedRealtime()

    private fun loadSavedPreferences() {
        viewModelScope.launch {
            val saved = preferences.configFlow.first()
            synchronized(stateLock) {
                if (!connected && !connecting) {
                    infoMessage = if (bleClient.isBluetoothSupported()) {
                        "选择蓝牙设备后连接"
                    } else {
                        "此设备不支持蓝牙"
                    }
                }
                maxV = saved.maxV
                maxW = saved.maxW
            }
            _uiState.update {
                it.copy(
                    maxV = saved.maxV,
                    maxW = saved.maxW,
                    useJoystick = saved.useJoystick,
                    infoMessage = infoMessage
                )
            }
            publishUiState(forceNumbers = true)
        }
    }

    private fun attachBleListener() {
        bleClient.setListener(object : BleClientListener {
            override fun onScanResults(devices: List<BleDeviceItem>) {
                _uiState.update { it.copy(bleDevices = devices, bleScanError = null) }
            }

            override fun onScanError(message: String) {
                _uiState.update {
                    it.copy(
                        bleScanning = false,
                        bleScanError = message
                    )
                }
                synchronized(stateLock) {
                    infoMessage = message
                    isErrorInfo = true
                }
                publishUiState(forceNumbers = false)
            }

            override fun onBleConnected(epoch: Long, deviceName: String) {
                synchronized(stateLock) {
                    if (epoch != connectionEpoch) return
                    connectTimeoutJob?.cancel()
                    connected = true
                    connecting = false
                    claimed = true
                    paused = false
                    connectedDeviceLabel = deviceName
                    resetFeedbackLocked()
                    clearGestureLocked()
                    infoMessage = deviceName.ifBlank { "蓝牙已连接" }
                    isErrorInfo = false
                }
                publishUiState(forceNumbers = true)
            }

            override fun onBleDisconnected(epoch: Long, message: String) {
                synchronized(stateLock) {
                    if (epoch != connectionEpoch) return
                    connectTimeoutJob?.cancel()
                    connected = false
                    connecting = false
                    claimed = false
                    paused = true
                    connectedDeviceLabel = ""
                    bleClient.clearPending()
                    clearGestureLocked()
                    resetFeedbackLocked()
                    infoMessage = message
                    isErrorInfo = false
                }
                publishUiState(forceNumbers = true)
            }

            override fun onBleConnectFailed(epoch: Long, message: String) {
                synchronized(stateLock) {
                    if (epoch != connectionEpoch) return
                    connectTimeoutJob?.cancel()
                    connected = false
                    connecting = false
                    claimed = false
                    paused = true
                    connectedDeviceLabel = ""
                    bleClient.clearPending()
                    clearGestureLocked()
                    resetFeedbackLocked()
                    infoMessage = message
                    isErrorInfo = true
                }
                publishUiState(forceNumbers = true)
            }

            override fun onBleBytesReceived(epoch: Long, bytes: ByteArray) {
                var shouldPublish = false
                synchronized(stateLock) {
                    if (epoch != connectionEpoch) return
                    val frames = bleParser.feed(bytes)
                    if (frames.isEmpty()) return
                    val now = nowMs()
                    for (frame in frames) {
                        when (frame) {
                            is ParsedBleFrame.Telemetry -> {
                                val t = frame.data
                                statusByte = t.statusByte
                                targetVoltageV = t.voltageV
                                targetLeftMms = t.leftMms.toDouble()
                                targetRightMms = t.rightMms.toDouble()
                                targetAcc = t.acc
                                targetGyro = t.gyro
                                lastRxAtMs = now
                                fresh = true
                                hasTelemetry = true
                                hasImu = true
                                enabled = t.enabled
                                ready = (owner == C50cProtocol.OWNER_BLE && ownerStatus == 1)
                                if (!canDriveLocked(now)) clearGestureLocked()
                                shouldPublish = true
                            }
                            is ParsedBleFrame.Owner -> {
                                val o = frame.data
                                owner = o.owner
                                ownerStatus = o.ownerStatus
                                ownerAtMs = now
                                ready = (owner == C50cProtocol.OWNER_BLE && ownerStatus == 1)
                                if (!canDriveLocked(now)) clearGestureLocked()
                                shouldPublish = true
                            }
                            is ParsedBleFrame.Damiao -> {
                                val d = frame.data
                                damiaoLastRxAtMs = now
                                damiaoValid = d.valid
                                damiaoAngleRad = d.angleRad
                                damiaoReplyCount = d.replyCount
                                shouldPublish = true
                            }
                        }
                    }
                }
                if (shouldPublish) publishUiState(forceNumbers = false)
            }

            override fun onBleWriteFailed(epoch: Long, message: String) {
                synchronized(stateLock) {
                    if (epoch != connectionEpoch) return
                    bleClient.clearPending()
                    clearGestureLocked()
                    paused = true
                    claimed = false
                    infoMessage = message
                    isErrorInfo = true
                }
                publishUiState(forceNumbers = true)
            }
        })
    }

    private fun startCommandAndWatchdogLoops() {
        // 20Hz teleoperation heartbeat (50ms) matching setInterval(tickSend, 50)
        viewModelScope.launch {
            while (isActive) {
                delay(C50cProtocol.SEND_INTERVAL_MS)
                tickSend()
            }
        }
        // 10Hz freshness watchdog (100ms) for telemetry & Damiao CAN timeouts
        viewModelScope.launch {
            while (isActive) {
                delay(C50cProtocol.WATCHDOG_INTERVAL_MS)
                var changed = false
                synchronized(stateLock) {
                    val now = nowMs()
                    if (!feedbackFreshLocked(now) &&
                        (jx != 0f || jy != 0f || activeDpad != DpadDirection.NONE || liftCmd != 0)
                    ) {
                        clearGestureLocked()
                        changed = true
                    }
                }
                publishUiState(forceNumbers = changed)
            }
        }
    }

    fun updateMaxV(value: Int) {
        val clamped = value.coerceIn(C50cProtocol.MIN_V, C50cProtocol.MAX_V)
        synchronized(stateLock) { maxV = clamped }
        _uiState.update { it.copy(maxV = clamped) }
        viewModelScope.launch { preferences.saveLimits(clamped, maxW) }
    }

    fun updateMaxW(value: Int) {
        val clamped = value.coerceIn(C50cProtocol.MIN_W, C50cProtocol.MAX_W)
        synchronized(stateLock) { maxW = clamped }
        _uiState.update { it.copy(maxW = clamped) }
        viewModelScope.launch { preferences.saveLimits(maxV, clamped) }
    }

    fun setUseJoystick(useJoystick: Boolean) {
        stopHeld()
        _uiState.update { it.copy(useJoystick = useJoystick) }
        viewModelScope.launch { preferences.saveUseJoystick(useJoystick) }
    }

    // --- BLE Scanner & Connection ---

    fun isBluetoothSupported(): Boolean = bleClient.isBluetoothSupported()

    fun isBluetoothEnabled(): Boolean = bleClient.isBluetoothEnabled()

    fun openBleScanner(scanAll: Boolean) {
        if (!bleClient.isBluetoothSupported()) {
            setInfo("此设备不支持蓝牙", isError = true)
            return
        }
        if (!bleClient.isBluetoothEnabled()) {
            setInfo("请先开启手机蓝牙", isError = true)
            return
        }
        _uiState.update {
            it.copy(
                showBleSheet = true,
                bleScanAll = scanAll,
                bleScanning = true,
                bleDevices = emptyList(),
                bleScanError = null
            )
        }
        bleClient.startScan(scanAll)
    }

    fun toggleBleScanAll(scanAll: Boolean) {
        _uiState.update {
            it.copy(
                bleScanAll = scanAll,
                bleScanning = true,
                bleDevices = emptyList(),
                bleScanError = null
            )
        }
        bleClient.startScan(scanAll)
    }

    fun rescanBle() {
        val scanAll = _uiState.value.bleScanAll
        _uiState.update {
            it.copy(
                bleScanning = true,
                bleDevices = emptyList(),
                bleScanError = null
            )
        }
        bleClient.startScan(scanAll)
    }

    fun closeBleScanner() {
        bleClient.stopScan()
        _uiState.update { it.copy(showBleSheet = false, bleScanning = false) }
    }

    fun connectBleDevice(device: BleDeviceItem) {
        bleClient.stopScan()
        _uiState.update { it.copy(showBleSheet = false, bleScanning = false) }
        val epoch: Long
        synchronized(stateLock) {
            epoch = ++connectionEpoch
            connecting = true
            connected = false
            paused = true
            claimed = false
            connectedDeviceLabel = device.name
            resetFeedbackLocked()
            clearGestureLocked()
            infoMessage = "正在连接 ${device.name}..."
            isErrorInfo = false
        }
        publishUiState(forceNumbers = true)

        connectTimeoutJob?.cancel()
        connectTimeoutJob = viewModelScope.launch {
            delay(10_000L)
            synchronized(stateLock) {
                if (epoch == connectionEpoch && connecting) {
                    bleClient.disconnect(++connectionEpoch)
                    connecting = false
                    connected = false
                    claimed = false
                    paused = true
                    infoMessage = "蓝牙连接超时，请重试"
                    isErrorInfo = true
                }
            }
            publishUiState(forceNumbers = true)
        }

        bleClient.connect(device.address, epoch)
    }

    // --- Control Ownership Actions ---

    fun releaseControl() {
        viewModelScope.launch {
            releaseControlInternal()
        }
    }

    private suspend fun releaseControlInternal() {
        val wasConnected: Boolean
        val epoch: Long
        synchronized(stateLock) {
            clearGestureLocked()
            bleClient.clearPending()
            wasConnected = connected
            epoch = connectionEpoch
            paused = true
            claimed = false
        }
        publishUiState(forceNumbers = true)
        if (!wasConnected) return

        bleClient.sendReleaseSequence(epoch)
        synchronized(stateLock) {
            if (epoch == connectionEpoch) {
                infoMessage = "已释放控制"
                isErrorInfo = false
            }
        }
        publishUiState(forceNumbers = true)
    }

    fun rearm() {
        val epoch: Long
        synchronized(stateLock) {
            clearGestureLocked()
            bleClient.clearPending()
            if (!connected) return
            epoch = connectionEpoch
            paused = false
            claimed = true
            infoMessage = "已申请蓝牙控制"
            isErrorInfo = false
        }
        bleClient.enqueueWrite(C50cProtocol.buildBleFrame(0, 0, 0, false), epoch)
        publishUiState(forceNumbers = true)
    }

    fun disconnect() {
        viewModelScope.launch {
            connectTimeoutJob?.cancel()
            releaseControlInternal()
            val nextEpoch: Long
            synchronized(stateLock) {
                nextEpoch = ++connectionEpoch
                bleClient.clearPending()
                connected = false
                connecting = false
                claimed = false
                paused = true
                connectedDeviceLabel = ""
                clearGestureLocked()
                resetFeedbackLocked()
                infoMessage = "连接已断开"
                isErrorInfo = false
            }
            bleClient.disconnect(nextEpoch)
            publishUiState(forceNumbers = true)
        }
    }

    // --- Motion & Lift Input Handlers ---

    fun setDpadInput(direction: DpadDirection) {
        var shouldSendZero = false
        synchronized(stateLock) {
            if (direction == DpadDirection.NONE) {
                shouldSendZero = true
            } else {
                if (!canDriveLocked(nowMs())) return
                activeDpad = direction
                when (direction) {
                    DpadDirection.FORWARD -> {
                        jx = 0f
                        jy = -1f
                    }
                    DpadDirection.BACKWARD -> {
                        jx = 0f
                        jy = 1f
                    }
                    DpadDirection.LEFT -> {
                        jx = -1f
                        jy = 0f
                    }
                    DpadDirection.RIGHT -> {
                        jx = 1f
                        jy = 0f
                    }
                    DpadDirection.NONE -> {
                        jx = 0f
                        jy = 0f
                    }
                }
            }
        }
        if (shouldSendZero) {
            stopHeld()
        } else {
            publishUiState(forceNumbers = false)
        }
    }

    fun setJoystickInput(x: Float, y: Float) {
        synchronized(stateLock) {
            if (!canDriveLocked(nowMs())) return
            activeDpad = DpadDirection.NONE
            jx = x.coerceIn(-1f, 1f)
            jy = y.coerceIn(-1f, 1f)
        }
        publishUiState(forceNumbers = false)
    }

    fun setKeyboardVector(x: Float, y: Float) {
        if (x == 0f && y == 0f) {
            stopHeld()
            return
        }
        synchronized(stateLock) {
            if (!canDriveLocked(nowMs())) return
            activeDpad = DpadDirection.NONE
            jx = x.coerceIn(-1f, 1f)
            jy = y.coerceIn(-1f, 1f)
        }
        publishUiState(forceNumbers = false)
    }

    private var damiaoJog = 0

    fun setDamiaoJog(direction: Int) {
        if (direction == 0) {
            stopHeld()
            return
        }
        synchronized(stateLock) {
            val now = nowMs()
            if (direction !in -1..1 || !canDriveLocked(now) || !damiaoValid ||
                damiaoLastRxAtMs == 0L ||
                now - damiaoLastRxAtMs > C50cProtocol.DAMIAO_FRESH_MS) return
            clearGestureLocked()
            bleClient.clearPending()
            damiaoJog = direction
        }
    }

    fun setLiftInput(direction: LiftDirection) {
        synchronized(stateLock) {
            if (direction == LiftDirection.NONE) {
                activeLift = LiftDirection.NONE
                liftCmd = C50cProtocol.LIFT_STOP_CMD
            } else {
                if (!canDriveLocked(nowMs())) return
                activeLift = direction
                liftCmd = when (direction) {
                    LiftDirection.UP -> C50cProtocol.LIFT_UP_CMD
                    LiftDirection.DOWN -> C50cProtocol.LIFT_DOWN_CMD
                    LiftDirection.NONE -> C50cProtocol.LIFT_STOP_CMD
                }
            }
        }
        publishUiState(forceNumbers = false)
    }

    fun stopLift() {
        var shouldSendNow = false
        var vxNow = 0
        var wzNow = 0
        synchronized(stateLock) {
            activeLift = LiftDirection.NONE
            liftCmd = C50cProtocol.LIFT_STOP_CMD
            val now = nowMs()
            val ok = canDriveLocked(now)
            shouldSendNow = connected && !paused && claimed
            vxNow = if (ok) C50cProtocol.computeTargetVx(jy, maxV) else 0
            wzNow = if (ok) C50cProtocol.computeTargetWz(jx, maxW) else 0
        }
        if (shouldSendNow) {
            sendCommand(vxNow, wzNow, C50cProtocol.LIFT_STOP_CMD)
        }
        publishUiState(forceNumbers = false)
    }

    fun stopHeld() {
        var sendZeroNow = false
        synchronized(stateLock) {
            clearGestureLocked()
            bleClient.clearPending()
            sendZeroNow = connected && !paused && claimed
        }
        if (sendZeroNow) {
            sendCommand(0, 0, C50cProtocol.LIFT_STOP_CMD)
        }
        publishUiState(forceNumbers = true)
    }

    fun onAppBackgrounded() {
        synchronized(stateLock) {
            isInBackground = true
        }
        stopHeld()
    }

    fun onAppForegrounded() {
        synchronized(stateLock) {
            isInBackground = false
        }
    }

    fun setInfo(message: String, isError: Boolean = false) {
        synchronized(stateLock) {
            infoMessage = message
            isErrorInfo = isError
        }
        publishUiState(forceNumbers = false)
    }

    // --- Internal Protocol Dispatch ---

    private fun tickSend() {
        val vx: Int
        val wz: Int
        val lift: Int
        synchronized(stateLock) {
            if (!connected || paused || !claimed) return
            if (isInBackground) {
                clearGestureLocked()
                return
            }
            val now = nowMs()
            val driveAllowed = canDriveLocked(now)
            if (damiaoJog != 0) {
                if (driveAllowed && damiaoValid &&
                    now - damiaoLastRxAtMs <= C50cProtocol.DAMIAO_FRESH_MS) {
                    bleClient.enqueueWrite(C50cProtocol.buildBleFrame(0, 0, jog = damiaoJog), connectionEpoch)
                    return
                }
                clearGestureLocked()
            }
            if (!driveAllowed) {
                clearGestureLocked()
            }
            vx = if (driveAllowed) C50cProtocol.computeTargetVx(jy, maxV) else 0
            wz = if (driveAllowed) C50cProtocol.computeTargetWz(jx, maxW) else 0
            lift = if (driveAllowed) liftCmd else C50cProtocol.LIFT_STOP_CMD
        }
        sendCommand(vx, wz, lift)
    }

    private fun sendCommand(vx: Int, wz: Int, lift: Int) {
        val epoch: Long
        synchronized(stateLock) {
            targetCmdVx = vx
            targetCmdWz = wz
            epoch = connectionEpoch
        }
        bleClient.enqueueWrite(C50cProtocol.buildBleFrame(vx, wz, lift, false), epoch)
    }

    private fun feedbackFreshLocked(now: Long): Boolean =
        hasTelemetry && fresh && (now - lastRxAtMs) < C50cProtocol.FEEDBACK_FRESH_MS

    private fun canDriveLocked(now: Long): Boolean =
        C50cProtocol.canDriveBle(
            connected = connected,
            paused = paused,
            claimed = claimed,
            ready = ready,
            enabled = enabled,
            hasTelemetry = hasTelemetry,
            fresh = fresh,
            lastRxAtMs = lastRxAtMs,
            ownerAtMs = ownerAtMs,
            owner = owner,
            statusByte = statusByte,
            nowMs = now
        )

    private fun clearGestureLocked() {
        damiaoJog = 0
        jx = 0f
        jy = 0f
        activeDpad = DpadDirection.NONE
        liftCmd = C50cProtocol.LIFT_STOP_CMD
        activeLift = LiftDirection.NONE
        targetCmdVx = 0
        targetCmdWz = 0
    }

    private fun resetFeedbackLocked() {
        owner = 0
        ownerStatus = 0
        statusByte = 0
        lastRxAtMs = 0L
        ownerAtMs = 0L
        damiaoLastRxAtMs = 0L
        damiaoValid = false
        damiaoAngleRad = 0f
        damiaoReplyCount = 0
        fresh = false
        ready = false
        enabled = false
        hasTelemetry = false
        hasImu = false
        targetVoltageV = 0.0
        targetLeftMms = 0.0
        targetRightMms = 0.0
        targetCmdVx = 0
        targetCmdWz = 0
        targetAcc = ImuVector()
        targetGyro = ImuVector()
        bleParser.reset()
    }

    private fun publishUiState(forceNumbers: Boolean) {
        val now = nowMs()
        val updateNumbers = forceNumbers || (now - lastPublishedNumberAtMs >= 120L)
        if (updateNumbers) lastPublishedNumberAtMs = now

        val snapshot = synchronized(stateLock) {
            val fbFresh = feedbackFreshLocked(now)
            val driveOk = canDriveLocked(now)
            val dmFresh = connected && damiaoLastRxAtMs > 0L && (now - damiaoLastRxAtMs) <= C50cProtocol.DAMIAO_FRESH_MS
            val dmStatusText = C50cProtocol.formatDamiaoStatus(
                connected = connected,
                fresh = dmFresh,
                valid = damiaoValid,
                angleRad = damiaoAngleRad,
                replyCount = damiaoReplyCount
            )

            val connText = when {
                connecting -> "连接中"
                connected -> "蓝牙已连接"
                else -> "未连接"
            }
            val ctrlText = when {
                !connected -> "未就绪"
                paused -> "已释放"
                driveOk -> "可控制"
                else -> "等待就绪"
            }
            val enableText = if (fbFresh) {
                if ((statusByte and C50cProtocol.STATUS_BIT_ENABLED) != 0) "已开启" else "已关闭"
            } else {
                "—"
            }
            val lowBat = fbFresh && ((statusByte and C50cProtocol.STATUS_BIT_LOW_BATTERY) != 0)
            val powerText = if (fbFresh) {
                if (lowBat) "电量偏低" else "正常"
            } else {
                "—"
            }
            val fbStateText = when {
                !connected -> "等待连接"
                fbFresh -> "正常"
                else -> "等待更新"
            }
            val fbAgeText = if (fbFresh) "实时更新" else "等待更新"
            val ownerText = C50cProtocol.ownerLabel(owner, fbFresh)

            val prev = _uiState.value
            prev.copy(
                connected = connected,
                connecting = connecting,
                paused = paused,
                claimed = claimed,
                connectedDeviceLabel = connectedDeviceLabel,
                infoMessage = infoMessage,
                isErrorInfo = isErrorInfo,
                connectionBadgeText = connText,
                controlStateText = ctrlText,
                enableStateText = enableText,
                powerStateText = powerText,
                isLowBattery = lowBat,
                feedbackStateText = fbStateText,
                feedbackAgeText = fbAgeText,
                ownerLabelText = ownerText,
                canDrive = driveOk,
                feedbackFresh = fbFresh,
                voltageV = if (updateNumbers) {
                    if (fbFresh) targetVoltageV.toFloat() else 0f
                } else prev.voltageV,
                cmdVx = if (updateNumbers) targetCmdVx else prev.cmdVx,
                cmdWz = if (updateNumbers) targetCmdWz else prev.cmdWz,
                leftWheelMms = if (updateNumbers) {
                    if (fbFresh) ((targetLeftMms / 5.0).roundToInt() * 5) else 0
                } else prev.leftWheelMms,
                rightWheelMms = if (updateNumbers) {
                    if (fbFresh) ((targetRightMms / 5.0).roundToInt() * 5) else 0
                } else prev.rightWheelMms,
                hasImu = hasImu && fbFresh,
                acc = if (updateNumbers) targetAcc else prev.acc,
                gyro = if (updateNumbers) targetGyro else prev.gyro,
                damiaoFresh = dmFresh,
                damiaoValid = dmFresh && damiaoValid,
                damiaoStatusText = dmStatusText,
                maxV = maxV,
                maxW = maxW,
                activeDpad = activeDpad,
                activeLift = activeLift,
                joyX = jx,
                joyY = jy
            )
        }
        _uiState.value = snapshot
    }

    override fun onCleared() {
        super.onCleared()
        val nextEpoch = synchronized(stateLock) { ++connectionEpoch }
        bleClient.disconnect(nextEpoch)
    }
}
