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
import com.example.data.BleTransport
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
import kotlin.math.abs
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
    val infoMessage: String = "未连接底盘",
    val isErrorInfo: Boolean = false,
    // Derived status labels
    val connectionBadgeText: String = "未连接",
    val controlStateText: String = "未连接",
    val gateReasonText: String = "未连接",
    val enableStateText: String = "—",
    val powerStateText: String = "—",
    val isLowBattery: Boolean = false,
    val hasSystemFault: Boolean = false,
    val feedbackStateText: String = "未连接",
    val feedbackAgeText: String = "等待连接",
    val ownerLabelText: String = "无人控制",
    val ownerCode: Int = C50cProtocol.OWNER_NONE,
    val ownerFresh: Boolean = false,
    val canClaimControl: Boolean = false,
    val canReleaseControl: Boolean = false,
    val canDrive: Boolean = false,
    val feedbackFresh: Boolean = false,
    val stopFeedbackText: String? = null,
    // Telemetry values
    val voltageV: Float = 0f,
    val cmdVx: Int = 0,
    val cmdWz: Int = 0,
    val leftWheelMms: Int = 0,
    val rightWheelMms: Int = 0,
    val rawLeftWheelMms: Float = 0f,
    val rawRightWheelMms: Float = 0f,
    val hasImu: Boolean = false,
    val acc: ImuVector = ImuVector(),
    val gyro: ImuVector = ImuVector(),
    // Damiao CAN position diagnostics (0x5c..0xa7)
    val damiaoFresh: Boolean = false,
    val damiaoValid: Boolean = false,
    val damiaoAngleRad: Float = 0f,
    val damiaoAngleDeg: Float = 0f,
    val damiaoAngleText: String = "—",
    val damiaoReplyCount: Int = 0,
    val damiaoStatusText: String = "等待蓝牙回传",
    val activeDamiaoJog: Int = 0,
    val canJogDamiao: Boolean = false,
    // Control inputs & settings
    val useJoystick: Boolean = false,
    val show3dPreview: Boolean = true,
    val reduceMotion: Boolean = false,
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

class ChassisViewModel internal constructor(
    application: Application,
    private val bleClient: BleTransport,
    startBackgroundLoops: Boolean,
    private val persistPreferences: Boolean,
    private val clockMs: () -> Long
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        bleClient = BleChassisClient(application.applicationContext),
        startBackgroundLoops = true,
        persistPreferences = true,
        clockMs = { SystemClock.elapsedRealtime() }
    )

    private val preferences: ChassisPreferences? =
        if (persistPreferences) ChassisPreferences(application.applicationContext) else null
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
    private var damiaoJog: Int = 0

    private var maxV: Int = C50cProtocol.DEFAULT_MAX_V
    private var maxW: Int = C50cProtocol.DEFAULT_MAX_W
    private var isInBackground: Boolean = false

    private var lastStopRequestedAtMs: Long = 0L
    private var lastStopWasDamiao: Boolean = false

    private var infoMessage: String = "未连接底盘"
    private var isErrorInfo: Boolean = false

    private var connectTimeoutJob: Job? = null
    private var lastPublishedNumberAtMs: Long = 0L

    init {
        attachBleListener()
        if (persistPreferences) {
            loadSavedPreferences()
            checkForUpdates(openDialog = false)
        } else {
            publishUiState(forceNumbers = true)
        }
        if (startBackgroundLoops) {
            startCommandAndWatchdogLoops()
        }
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
                                    err.message ?: "检查更新失败"
                                )
                            )
                        }
                    }
                }
            )
        }
    }

    private fun nowMs(): Long = clockMs()

    private fun loadSavedPreferences() {
        val prefs = preferences ?: return
        viewModelScope.launch {
            val saved = prefs.configFlow.first()
            synchronized(stateLock) {
                if (!connected && !connecting) {
                    infoMessage = if (bleClient.isBluetoothSupported()) {
                        "未连接底盘"
                    } else {
                        "设备不支持蓝牙"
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
                    show3dPreview = saved.show3dPreview,
                    reduceMotion = saved.reduceMotion,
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
                    // Read-only telemetry observation first; explicit claim required to send 20Hz frames.
                    claimed = false
                    paused = true
                    connectedDeviceLabel = deviceName
                    resetFeedbackLocked()
                    clearGestureLocked()
                    lastStopRequestedAtMs = 0L
                    lastStopWasDamiao = false
                    infoMessage = "${deviceName.ifBlank { "已连接" }} · 点申请控制"
                    isErrorInfo = false
                }
                publishUiState(forceNumbers = true)
            }

            override fun onBleDisconnected(epoch: Long, message: String) {
                synchronized(stateLock) {
                    if (epoch != connectionEpoch) return
                    connectTimeoutJob?.cancel()
                    val hadActiveMotion = isAnyMotionActiveLocked()
                    connected = false
                    connecting = false
                    claimed = false
                    paused = true
                    connectedDeviceLabel = ""
                    bleClient.clearPending()
                    clearGestureLocked()
                    resetFeedbackLocked()
                    if (hadActiveMotion) {
                        lastStopRequestedAtMs = nowMs()
                    }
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
                                if (!canDriveLocked(now)) {
                                    clearGestureLocked()
                                } else if (infoMessage == "等待控制确认") {
                                    infoMessage = "已获蓝牙控制"
                                    isErrorInfo = false
                                }
                                shouldPublish = true
                            }
                            is ParsedBleFrame.Owner -> {
                                val o = frame.data
                                owner = o.owner
                                ownerStatus = o.ownerStatus
                                ownerAtMs = now
                                ready = (owner == C50cProtocol.OWNER_BLE && ownerStatus == 1)
                                if (owner == C50cProtocol.OWNER_NX && (claimed || !paused)) {
                                    // Bluetooth cannot preempt NX; drop pending claim cleanly.
                                    clearGestureLocked()
                                    bleClient.clearPending()
                                    claimed = false
                                    paused = true
                                    infoMessage = "NX 占用中，蓝牙不可抢占"
                                    isErrorInfo = true
                                } else if (!canDriveLocked(now)) {
                                    clearGestureLocked()
                                } else if (infoMessage == "等待控制确认") {
                                    infoMessage = "已获蓝牙控制"
                                    isErrorInfo = false
                                }
                                shouldPublish = true
                            }
                            is ParsedBleFrame.Damiao -> {
                                val d = frame.data
                                damiaoLastRxAtMs = now
                                damiaoValid = d.valid
                                damiaoAngleRad = d.angleRad
                                damiaoReplyCount = d.replyCount
                                if (!d.valid && damiaoJog != 0) {
                                    clearGestureLocked()
                                    bleClient.clearPending()
                                }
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
        viewModelScope.launch {
            while (isActive) {
                delay(C50cProtocol.SEND_INTERVAL_MS)
                tickSend()
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(C50cProtocol.WATCHDOG_INTERVAL_MS)
                watchdogStep()
            }
        }
    }

    internal fun tickSendForTest() = tickSend()

    internal fun tickWatchdogForTest() = watchdogStep()

    private fun watchdogStep() {
        var changed = false
        synchronized(stateLock) {
            val now = nowMs()
            val driveAllowed = canDriveLocked(now)
            val dmFreshAndValid = damiaoFreshLocked(now) && damiaoValid
            if ((!driveAllowed && isAnyMotionActiveLocked()) ||
                (damiaoJog != 0 && !dmFreshAndValid)
            ) {
                val wasJog = damiaoJog != 0
                clearGestureLocked()
                bleClient.clearPending()
                lastStopRequestedAtMs = now
                lastStopWasDamiao = wasJog
                changed = true
            }
        }
        publishUiState(forceNumbers = changed)
    }

    fun updateMaxV(value: Int) {
        val clamped = value.coerceIn(C50cProtocol.MIN_V, C50cProtocol.MAX_V)
        val currentMaxW: Int
        synchronized(stateLock) {
            maxV = clamped
            currentMaxW = maxW
        }
        _uiState.update { it.copy(maxV = clamped) }
        preferences?.let { prefs ->
            viewModelScope.launch { prefs.saveLimits(clamped, currentMaxW) }
        }
    }

    fun updateMaxW(value: Int) {
        val clamped = value.coerceIn(C50cProtocol.MIN_W, C50cProtocol.MAX_W)
        val currentMaxV: Int
        synchronized(stateLock) {
            maxW = clamped
            currentMaxV = maxV
        }
        _uiState.update { it.copy(maxW = clamped) }
        preferences?.let { prefs ->
            viewModelScope.launch { prefs.saveLimits(currentMaxV, clamped) }
        }
    }

    fun setUseJoystick(useJoystick: Boolean) {
        stopHeld()
        _uiState.update { it.copy(useJoystick = useJoystick) }
        preferences?.let { prefs ->
            viewModelScope.launch { prefs.saveUseJoystick(useJoystick) }
        }
    }

    fun setShow3dPreview(show: Boolean) {
        _uiState.update { it.copy(show3dPreview = show) }
        preferences?.let { prefs ->
            viewModelScope.launch { prefs.saveShow3dPreview(show) }
        }
    }

    fun setReduceMotion(reduce: Boolean) {
        _uiState.update { it.copy(reduceMotion = reduce) }
        preferences?.let { prefs ->
            viewModelScope.launch { prefs.saveReduceMotion(reduce) }
        }
    }

    // --- BLE Scanner & Connection ---

    fun isBluetoothSupported(): Boolean = bleClient.isBluetoothSupported()

    fun isBluetoothEnabled(): Boolean = bleClient.isBluetoothEnabled()

    fun openBleScanner(scanAll: Boolean) {
        if (!bleClient.isBluetoothSupported()) {
            setInfo("设备不支持蓝牙", isError = true)
            return
        }
        if (!bleClient.isBluetoothEnabled()) {
            setInfo("请先开启蓝牙", isError = true)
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
            lastStopRequestedAtMs = 0L
            infoMessage = "连接 ${device.name}..."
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
                    infoMessage = "蓝牙连接超时"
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
            val wasJog = damiaoJog != 0
            clearGestureLocked()
            bleClient.clearPending()
            wasConnected = connected
            epoch = connectionEpoch
            paused = true
            claimed = false
            if (wasConnected) {
                lastStopRequestedAtMs = nowMs()
                lastStopWasDamiao = wasJog
            }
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
        var shouldWriteZero = false
        var epoch = 0L
        synchronized(stateLock) {
            clearGestureLocked()
            bleClient.clearPending()
            if (!connected) return
            val now = nowMs()
            if (ownerFreshLocked(now) && owner == C50cProtocol.OWNER_NX) {
                claimed = false
                paused = true
                infoMessage = "NX 占用中，蓝牙不可抢占"
                isErrorInfo = true
            } else {
                epoch = connectionEpoch
                paused = false
                claimed = true
                lastStopRequestedAtMs = 0L
                infoMessage = if (canDriveLocked(now)) "已获蓝牙控制" else "等待控制确认"
                isErrorInfo = false
                shouldWriteZero = true
            }
        }
        if (shouldWriteZero) {
            bleClient.enqueueWrite(C50cProtocol.buildBleFrame(0, 0, 0, false), epoch)
        }
        publishUiState(forceNumbers = true)
    }

    fun disconnect() {
        viewModelScope.launch {
            connectTimeoutJob?.cancel()
            val shouldSendRelease = synchronized(stateLock) { connected && (claimed || !paused) }
            if (shouldSendRelease) {
                releaseControlInternal()
            }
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
                lastStopRequestedAtMs = 0L
                infoMessage = "连接已断开"
                isErrorInfo = false
            }
            bleClient.disconnect(nextEpoch)
            publishUiState(forceNumbers = true)
        }
    }

    // --- Motion, Lift & Damiao Input Handlers (Strict 3-Way Mutual Exclusion) ---

    private fun isDrivingLocked(): Boolean =
        activeDpad != DpadDirection.NONE || jx != 0f || jy != 0f

    private fun isLiftingLocked(): Boolean =
        activeLift != LiftDirection.NONE || liftCmd != C50cProtocol.LIFT_STOP_CMD

    private fun isJoggingLocked(): Boolean = damiaoJog != 0

    private fun isAnyMotionActiveLocked(): Boolean =
        isDrivingLocked() || isLiftingLocked() || isJoggingLocked()

    fun onMultiTouchConflict() {
        stopHeld()
    }

    fun setDpadInput(direction: DpadDirection) {
        if (direction == DpadDirection.NONE) {
            val wasDriving = synchronized(stateLock) { isDrivingLocked() }
            if (wasDriving) stopHeld()
            return
        }
        synchronized(stateLock) {
            if (!canDriveLocked(nowMs()) || isLiftingLocked() || isJoggingLocked()) return
            activeDpad = direction
            lastStopRequestedAtMs = 0L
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
        publishUiState(forceNumbers = false)
    }

    fun setJoystickInput(x: Float, y: Float) {
        synchronized(stateLock) {
            if (!canDriveLocked(nowMs()) || isLiftingLocked() || isJoggingLocked()) return
            activeDpad = DpadDirection.NONE
            jx = x.coerceIn(-1f, 1f)
            jy = y.coerceIn(-1f, 1f)
            if (jx != 0f || jy != 0f) {
                lastStopRequestedAtMs = 0L
            }
        }
        publishUiState(forceNumbers = false)
    }

    fun setKeyboardVector(x: Float, y: Float) {
        if (x == 0f && y == 0f) {
            val wasDriving = synchronized(stateLock) { isDrivingLocked() }
            if (wasDriving) stopHeld()
            return
        }
        synchronized(stateLock) {
            if (!canDriveLocked(nowMs()) || isLiftingLocked() || isJoggingLocked()) return
            activeDpad = DpadDirection.NONE
            jx = x.coerceIn(-1f, 1f)
            jy = y.coerceIn(-1f, 1f)
            lastStopRequestedAtMs = 0L
        }
        publishUiState(forceNumbers = false)
    }

    fun setDamiaoJog(direction: Int) {
        if (direction == 0) {
            val wasJogging = synchronized(stateLock) { damiaoJog != 0 }
            if (wasJogging) stopHeldInternal(fromDamiao = true)
            return
        }
        var epochToSend = 0L
        var accepted = false
        synchronized(stateLock) {
            val now = nowMs()
            if (direction !in -1..1 ||
                !canDriveLocked(now) ||
                isDrivingLocked() ||
                isLiftingLocked() ||
                !damiaoValid ||
                !damiaoFreshLocked(now)
            ) {
                return
            }
            clearGestureLocked()
            bleClient.clearPending()
            damiaoJog = direction
            lastStopRequestedAtMs = 0L
            lastStopWasDamiao = false
            epochToSend = connectionEpoch
            accepted = true
        }
        if (accepted) {
            bleClient.enqueueWrite(C50cProtocol.buildBleFrame(0, 0, jog = direction), epochToSend)
            publishUiState(forceNumbers = false)
        }
    }

    fun setLiftInput(direction: LiftDirection) {
        if (direction == LiftDirection.NONE) {
            stopLift()
            return
        }
        var epochToSend = 0L
        var liftToSend = C50cProtocol.LIFT_STOP_CMD
        synchronized(stateLock) {
            if (!canDriveLocked(nowMs()) || isDrivingLocked() || isJoggingLocked()) return
            activeLift = direction
            liftCmd = when (direction) {
                LiftDirection.UP -> C50cProtocol.LIFT_UP_CMD
                LiftDirection.DOWN -> C50cProtocol.LIFT_DOWN_CMD
                LiftDirection.NONE -> C50cProtocol.LIFT_STOP_CMD
            }
            lastStopRequestedAtMs = 0L
            epochToSend = connectionEpoch
            liftToSend = liftCmd
        }
        if (liftToSend != C50cProtocol.LIFT_STOP_CMD) {
            bleClient.enqueueWrite(C50cProtocol.buildBleFrame(0, 0, liftToSend, false), epochToSend)
        }
        publishUiState(forceNumbers = false)
    }

    fun stopLift() {
        var shouldSendNow = false
        var vxNow = 0
        var wzNow = 0
        synchronized(stateLock) {
            val wasLifting = isLiftingLocked()
            activeLift = LiftDirection.NONE
            liftCmd = C50cProtocol.LIFT_STOP_CMD
            val now = nowMs()
            if (connected && wasLifting) {
                lastStopRequestedAtMs = now
                lastStopWasDamiao = false
            }
            val ok = canDriveLocked(now) && !isJoggingLocked()
            shouldSendNow = connected && !paused && claimed && !isJoggingLocked()
            vxNow = if (ok) C50cProtocol.computeTargetVx(jy, maxV) else 0
            wzNow = if (ok) C50cProtocol.computeTargetWz(jx, maxW) else 0
        }
        if (shouldSendNow) {
            sendCommand(vxNow, wzNow, C50cProtocol.LIFT_STOP_CMD)
        }
        publishUiState(forceNumbers = false)
    }

    fun stopHeld() {
        stopHeldInternal(fromDamiao = false)
    }

    private fun stopHeldInternal(fromDamiao: Boolean) {
        var sendZeroNow = false
        synchronized(stateLock) {
            val wasDamiao = fromDamiao || damiaoJog != 0
            clearGestureLocked()
            bleClient.clearPending()
            if (connected) {
                lastStopRequestedAtMs = nowMs()
                lastStopWasDamiao = wasDamiao
            }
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
                if (driveAllowed && damiaoValid && damiaoFreshLocked(now)) {
                    bleClient.enqueueWrite(
                        C50cProtocol.buildBleFrame(0, 0, jog = damiaoJog),
                        connectionEpoch
                    )
                    return
                }
                clearGestureLocked()
                bleClient.clearPending()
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

    private fun ownerFreshLocked(now: Long): Boolean =
        ownerAtMs > 0L && (now - ownerAtMs) < C50cProtocol.FEEDBACK_FRESH_MS

    private fun damiaoFreshLocked(now: Long): Boolean =
        connected && damiaoLastRxAtMs > 0L && (now - damiaoLastRxAtMs) <= C50cProtocol.DAMIAO_FRESH_MS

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
        val updateNumbers = forceNumbers || (now - lastPublishedNumberAtMs >= 100L)
        if (updateNumbers) lastPublishedNumberAtMs = now

        val snapshot = synchronized(stateLock) {
            val fbFresh = feedbackFreshLocked(now)
            val ownFresh = ownerFreshLocked(now)
            val driveOk = canDriveLocked(now)
            val dmFresh = damiaoFreshLocked(now)
            val dmValidNow = dmFresh && damiaoValid && damiaoAngleRad.isFinite()

            val dmStatusText = C50cProtocol.formatDamiaoStatus(
                connected = connected,
                fresh = dmFresh,
                valid = damiaoValid,
                angleRad = damiaoAngleRad,
                replyCount = damiaoReplyCount
            )
            val dmAngleText = C50cProtocol.formatDamiaoAngleDeg(
                connected = connected,
                fresh = dmFresh,
                valid = damiaoValid,
                angleRad = damiaoAngleRad
            )

            val gateReason = C50cProtocol.describeControlGate(
                connected = connected,
                connecting = connecting,
                paused = paused,
                claimed = claimed,
                ready = ready,
                hasTelemetry = hasTelemetry,
                feedbackFresh = fbFresh,
                ownerFresh = ownFresh,
                owner = owner,
                statusByte = statusByte
            )

            val connText = when {
                connecting -> "连接中"
                connected -> "已连接"
                else -> "未连接"
            }
            val enableText = if (fbFresh) {
                if ((statusByte and C50cProtocol.STATUS_BIT_ENABLED) != 0) "已使能" else "未使能"
            } else {
                "—"
            }
            val lowBat = fbFresh && ((statusByte and C50cProtocol.STATUS_BIT_LOW_BATTERY) != 0)
            val sysFault = fbFresh && ((statusByte and C50cProtocol.STATUS_BIT_SYSTEM_FAULT) != 0)
            val powerText = when {
                !fbFresh -> "—"
                sysFault -> "故障"
                lowBat -> "低电量"
                else -> "正常"
            }
            val fbStateText = when {
                !connected -> "未连接"
                !hasTelemetry -> "待回包"
                fbFresh && ownFresh -> "实时"
                else -> "已过期"
            }
            val fbAgeText = when {
                !connected -> "等待连接"
                fbFresh -> "实时更新"
                hasTelemetry -> "反馈已过期"
                else -> "等待回包"
            }
            val ownerText = C50cProtocol.ownerLabel(owner, ownFresh)

            val nxOccupied = ownFresh && owner == C50cProtocol.OWNER_NX
            val canClaim = connected && (!claimed || paused) && !nxOccupied
            val canRelease = connected && (claimed || !paused)
            val canJog = driveOk && dmValidNow && !isDrivingLocked() && !isLiftingLocked()

            val stopBanner = if (lastStopRequestedAtMs > 0L && (now - lastStopRequestedAtMs) <= 2200L) {
                when {
                    !connected || !fbFresh -> "已请求停止 · 反馈未确认"
                    lastStopWasDamiao && !dmValidNow -> "已请求停止 · CAN 未确认"
                    lastStopWasDamiao -> "已松开点动"
                    abs(targetLeftMms) <= 6.0 && abs(targetRightMms) <= 6.0 -> "已停稳（轮速 0）"
                    else -> "已请求停止 · 减速中"
                }
            } else {
                null
            }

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
                controlStateText = gateReason,
                gateReasonText = gateReason,
                enableStateText = enableText,
                powerStateText = powerText,
                isLowBattery = lowBat,
                hasSystemFault = sysFault,
                feedbackStateText = fbStateText,
                feedbackAgeText = fbAgeText,
                ownerLabelText = ownerText,
                ownerCode = if (ownFresh) owner else C50cProtocol.OWNER_NONE,
                ownerFresh = ownFresh,
                canClaimControl = canClaim,
                canReleaseControl = canRelease,
                canDrive = driveOk,
                feedbackFresh = fbFresh,
                stopFeedbackText = stopBanner,
                voltageV = if (updateNumbers) {
                    if (fbFresh) targetVoltageV.toFloat() else 0f
                } else prev.voltageV,
                cmdVx = targetCmdVx,
                cmdWz = targetCmdWz,
                leftWheelMms = if (updateNumbers) {
                    if (fbFresh) ((targetLeftMms / 5.0).roundToInt() * 5) else 0
                } else prev.leftWheelMms,
                rightWheelMms = if (updateNumbers) {
                    if (fbFresh) ((targetRightMms / 5.0).roundToInt() * 5) else 0
                } else prev.rightWheelMms,
                rawLeftWheelMms = if (fbFresh) targetLeftMms.toFloat() else 0f,
                rawRightWheelMms = if (fbFresh) targetRightMms.toFloat() else 0f,
                hasImu = hasImu && fbFresh,
                acc = if (updateNumbers) targetAcc else prev.acc,
                gyro = if (updateNumbers) targetGyro else prev.gyro,
                damiaoFresh = dmFresh,
                damiaoValid = dmValidNow,
                damiaoAngleRad = if (dmValidNow) damiaoAngleRad else prev.damiaoAngleRad,
                damiaoAngleDeg = if (dmValidNow) C50cProtocol.radToDeg(damiaoAngleRad) else prev.damiaoAngleDeg,
                damiaoAngleText = dmAngleText,
                damiaoReplyCount = damiaoReplyCount,
                damiaoStatusText = dmStatusText,
                activeDamiaoJog = damiaoJog,
                canJogDamiao = canJog,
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
