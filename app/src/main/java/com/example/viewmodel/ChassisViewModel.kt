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
import java.util.Locale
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

enum class ControlTab {
    DRIVE,
    GIMBAL,
    LIFT,
    DIAGNOSTICS
}

enum class DamiaoControlMode {
    STEP,
    CONTINUOUS,
    TARGET,
    SWEEP
}

enum class DamiaoAutoState {
    IDLE,
    HOLDING_STEP,
    CONTINUOUS_CRUISE,
    HOMING,
    MOVING_TO_TARGET,
    SWEEPING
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
    val canTakeoverControl: Boolean = false,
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
    // Damiao CAN position diagnostics & multi-mode motion state
    val damiaoFresh: Boolean = false,
    val damiaoValid: Boolean = false,
    val damiaoAngleRad: Float = 0f,
    val damiaoAngleDeg: Float = 0f,
    val damiaoAngleText: String = "—",
    val damiaoReplyCount: Int = 0,
    val damiaoStatusText: String = "等待蓝牙回传",
    val activeDamiaoJog: Int = 0,
    val damiaoContinuousDirection: Int = 0,
    val damiaoSpeed: Int = 500,
    val damiaoSpeedAvailable: Boolean = false,
    val canJogDamiao: Boolean = false,
    val damiaoMode: DamiaoControlMode = DamiaoControlMode.STEP,
    val damiaoAutoState: DamiaoAutoState = DamiaoAutoState.IDLE,
    val damiaoTargetInputDeg: Float = 0f,
    val damiaoSweepSpanDeg: Int = 45,
    val damiaoActiveGoalRad: Float? = null,
    val damiaoTaskLabel: String? = null,
    // Cockpit deck tab & display settings
    val selectedTab: ControlTab = ControlTab.DRIVE,
    val useJoystick: Boolean = false,
    val show3dPreview: Boolean = true,
    val reduceMotion: Boolean = false,
    val maxV: Int = C50cProtocol.DEFAULT_MAX_V,
    val maxW: Int = C50cProtocol.DEFAULT_MAX_W,
    val activeDpad: DpadDirection = DpadDirection.NONE,
    val activeLift: LiftDirection = LiftDirection.NONE,
    val liftEstimatedFraction: Float? = null,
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

    private var firmwareV13 = false
    private var takeoverRequestedAt: Long? = null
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

    // Damiao CAN diagnostics & closed-loop pulse sequencer state
    private var damiaoLastRxAtMs: Long = 0L
    private var damiaoValid: Boolean = false
    private var damiaoAngleRad: Float = 0f
    private var damiaoReplyCount: Int = 0

    private var damiaoJog: Int = 0
    private var damiaoAutoState: DamiaoAutoState = DamiaoAutoState.IDLE
    private var pulseDir: Int = 0
    private var inGapPhase: Boolean = false
    private var phaseStartedAtMs: Long = 0L
    private var pulseAnchorRad: Float = 0f
    private var stallCount: Int = 0
    private var goalAngleRad: Float = 0f
    private var sweepSpanRad: Float = C50cProtocol.degToRad(45f)
    private var sweepLegDir: Int = 1
    private var sweepPauseUntilMs: Long = 0L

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
    private var liftEstimatedAtStart: Float? = null
    private var liftEstimateStartedAt = 0L
    private var activeLift: LiftDirection = LiftDirection.NONE
        set(direction) {
            if (field == direction) return
            val now = nowMs()
            liftEstimatedAtStart = estimateLiftLocked(now)
            liftEstimateStartedAt = now
            field = direction
        }

    private fun estimateLiftLocked(now: Long): Float? {
        val start = liftEstimatedAtStart ?: return null
        val elapsed = (now - liftEstimateStartedAt).coerceAtLeast(0L)
        val delta = when (activeLift) {
            LiftDirection.UP -> elapsed / 9600f
            LiftDirection.DOWN -> -elapsed / 9000f
            LiftDirection.NONE -> 0f
        }
        return (start + delta).coerceIn(0f, 1f)
    }

    fun markLiftAtBottom() {
        synchronized(stateLock) {
            if (!canDriveLocked(nowMs()) || isLiftingLocked()) return
            liftEstimatedAtStart = 0f
        }
        publishUiState(forceNumbers = true)
    }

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
                var sendImmediateZeroEpoch: Long? = null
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
                                val takeoverAt = takeoverRequestedAt
                                if (takeoverAt != null && ready &&
                                    now - takeoverAt < 800L && !isInBackground) {
                                    takeoverRequestedAt = null
                                    claimed = true
                                    paused = false
                                    infoMessage = "等待控制确认"
                                }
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
                                val takeoverAt = takeoverRequestedAt
                                if (takeoverAt != null && ready &&
                                    now - takeoverAt < 800L && !isInBackground) {
                                    takeoverRequestedAt = null
                                    claimed = true
                                    paused = false
                                    infoMessage = "等待控制确认"
                                }
                                if (owner == C50cProtocol.OWNER_NX && (claimed || !paused)) {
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
                                firmwareV13 = d.supportsV13
                                damiaoValid = d.valid
                                damiaoAngleRad = d.angleRad
                                damiaoReplyCount = d.replyCount
                                if (!d.valid && isJoggingLocked()) {
                                    clearGestureLocked()
                                    bleClient.clearPending()
                                } else if (d.valid &&
                                    (damiaoAutoState == DamiaoAutoState.HOMING ||
                                        damiaoAutoState == DamiaoAutoState.MOVING_TO_TARGET)
                                ) {
                                    val err = goalAngleRad - damiaoAngleRad
                                    if (abs(err) <= C50cProtocol.DAMIAO_TARGET_DEADBAND_RAD ||
                                        (pulseDir != 0 && err * pulseDir <= 0f)
                                    ) {
                                        val wasHome = damiaoAutoState == DamiaoAutoState.HOMING
                                        clearGestureLocked()
                                        bleClient.clearPending()
                                        infoMessage = if (wasHome) {
                                            "云台已归零"
                                        } else {
                                            String.format(
                                                Locale.US,
                                                "云台已到位 %+.1f°",
                                                C50cProtocol.radToDeg(damiaoAngleRad)
                                            )
                                        }
                                        isErrorInfo = false
                                        if (connected && !paused && claimed) {
                                            sendImmediateZeroEpoch = connectionEpoch
                                        }
                                    }
                                }
                                shouldPublish = true
                            }
                        }
                    }
                }
                sendImmediateZeroEpoch?.let { ep ->
                    bleClient.enqueueWrite(C50cProtocol.buildBleFrame(0, 0, 0, false), ep)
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
                (isJoggingLocked() && !dmFreshAndValid)
            ) {
                val wasJog = isJoggingLocked()
                clearGestureLocked()
                bleClient.clearPending()
                lastStopRequestedAtMs = now
                lastStopWasDamiao = wasJog
                changed = true
            }
        }
        publishUiState(forceNumbers = changed)
    }

    // --- Tab & Mode Selection ---

    fun selectControlTab(tab: ControlTab) {
        if (_uiState.value.selectedTab != tab) {
            if (synchronized(stateLock) { isAnyMotionActiveLocked() }) {
                stopHeld()
            }
            _uiState.update { it.copy(selectedTab = tab) }
        }
    }

    fun selectDamiaoMode(mode: DamiaoControlMode) {
        if (_uiState.value.damiaoMode != mode) {
            if (synchronized(stateLock) { isJoggingLocked() }) {
                stopDamiaoMotion()
            }
            _uiState.update { it.copy(damiaoMode = mode) }
        }
    }

    fun updateDamiaoSpeed(speed: Int) {
        synchronized(stateLock) {
            if (!firmwareV13 || isJoggingLocked()) return
            _uiState.update { it.copy(damiaoSpeed = speed.coerceIn(250, 750)) }
        }
    }

    fun updateDamiaoTargetInputDeg(deg: Float) {
        val clamped = deg.coerceIn(-165f, 165f)
        _uiState.update { it.copy(damiaoTargetInputDeg = clamped) }
    }

    fun updateDamiaoSweepSpanDeg(spanDeg: Int) {
        val clamped = spanDeg.coerceIn(15, 120)
        _uiState.update { it.copy(damiaoSweepSpanDeg = clamped) }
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
        synchronized(stateLock) { takeoverRequestedAt = null }
        val wasConnected: Boolean
        val epoch: Long
        synchronized(stateLock) {
            val wasJog = isJoggingLocked()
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

    fun emergencyTakeover() {
        synchronized(stateLock) {
            val now = nowMs()
            if (!connected || isInBackground || !firmwareV13 || !damiaoFreshLocked(now) ||
                !ownerFreshLocked(now) || owner != C50cProtocol.OWNER_NX) return
            clearGestureLocked()
            bleClient.clearPending()
            takeoverRequestedAt = now
            infoMessage = "正在请求蓝牙接管"
            isErrorInfo = false
            bleClient.enqueueWrite(C50cProtocol.buildTakeoverFrame(), connectionEpoch)
        }
        publishUiState(forceNumbers = false)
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

    // --- Motion, Lift & Multi-Mode Damiao Handlers (Strict 3-Way Mutual Exclusion) ---

    private fun isDrivingLocked(): Boolean =
        activeDpad != DpadDirection.NONE || jx != 0f || jy != 0f

    private fun isLiftingLocked(): Boolean =
        activeLift != LiftDirection.NONE || liftCmd != C50cProtocol.LIFT_STOP_CMD

    private fun isJoggingLocked(): Boolean =
        damiaoAutoState != DamiaoAutoState.IDLE || damiaoJog != 0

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

    /** Mode 1: Single-step momentary jog (±5 deg per hold). */
    fun setDamiaoJog(direction: Int) {
        if (direction == 0) {
            val wasStep = synchronized(stateLock) {
                damiaoAutoState == DamiaoAutoState.HOLDING_STEP || damiaoJog != 0
            }
            if (wasStep) stopHeldInternal(fromDamiao = true)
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
            damiaoAutoState = DamiaoAutoState.HOLDING_STEP
            damiaoJog = direction
            lastStopRequestedAtMs = 0L
            lastStopWasDamiao = false
            epochToSend = connectionEpoch
            accepted = true
        }
        if (accepted) {
            synchronized(stateLock) {
                bleClient.enqueueWrite(damiaoControlFrameLocked(direction), epochToSend)
            }
            publishUiState(forceNumbers = false)
        }
    }

    /** Mode 2: Hold-to-cruise continuous rotation (auto-pulsed closed-loop, instant stop on release). */
    fun setDamiaoContinuousHold(direction: Int) {
        if (direction == 0) {
            val wasContinuous = synchronized(stateLock) {
                damiaoAutoState == DamiaoAutoState.CONTINUOUS_CRUISE
            }
            if (wasContinuous) stopHeldInternal(fromDamiao = true)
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
            if ((direction > 0 && damiaoAngleRad >= C50cProtocol.DAMIAO_SAFE_LIMIT_RAD) ||
                (direction < 0 && damiaoAngleRad <= -C50cProtocol.DAMIAO_SAFE_LIMIT_RAD)
            ) {
                infoMessage = "已达云台行程边界"
                isErrorInfo = true
            } else {
                clearGestureLocked()
                bleClient.clearPending()
                damiaoAutoState = DamiaoAutoState.CONTINUOUS_CRUISE
                pulseDir = direction
                inGapPhase = false
                phaseStartedAtMs = now
                pulseAnchorRad = damiaoAngleRad
                stallCount = 0
                damiaoJog = direction
                lastStopRequestedAtMs = 0L
                lastStopWasDamiao = false
                epochToSend = connectionEpoch
                accepted = true
            }
        }
        if (accepted) {
            synchronized(stateLock) {
                bleClient.enqueueWrite(damiaoControlFrameLocked(direction), epochToSend)
            }
        }
        publishUiState(forceNumbers = false)
    }

    /** One-tap Return-to-Zero (0.0 deg / 0.0 rad CAN origin). */
    fun startDamiaoHome() {
        startDamiaoGotoDeg(0f, isHome = true)
    }

    /** Mode 3: Move to selected target angle in degrees. */
    fun startDamiaoGotoSelected() {
        startDamiaoGotoDeg(_uiState.value.damiaoTargetInputDeg, isHome = false)
    }

    fun startDamiaoGotoDeg(targetDeg: Float, isHome: Boolean = abs(targetDeg) < 0.05f) {
        var epochToSend = 0L
        var dirToSend = 0
        synchronized(stateLock) {
            val now = nowMs()
            if (!canDriveLocked(now) ||
                isDrivingLocked() ||
                isLiftingLocked() ||
                !damiaoValid ||
                !damiaoFreshLocked(now)
            ) {
                return
            }
            val goalRad = C50cProtocol.degToRad(targetDeg)
                .coerceIn(-C50cProtocol.DAMIAO_SAFE_LIMIT_RAD, C50cProtocol.DAMIAO_SAFE_LIMIT_RAD)
            val err = goalRad - damiaoAngleRad
            if (abs(err) <= C50cProtocol.DAMIAO_TARGET_DEADBAND_RAD) {
                clearGestureLocked()
                infoMessage = if (isHome) "云台已在零位" else "云台已在目标角度"
                isErrorInfo = false
            } else {
                val dir = if (err > 0f) 1 else -1
                clearGestureLocked()
                bleClient.clearPending()
                damiaoAutoState = if (isHome) DamiaoAutoState.HOMING else DamiaoAutoState.MOVING_TO_TARGET
                goalAngleRad = goalRad
                pulseDir = dir
                inGapPhase = false
                phaseStartedAtMs = now
                pulseAnchorRad = damiaoAngleRad
                stallCount = 0
                damiaoJog = dir
                lastStopRequestedAtMs = 0L
                lastStopWasDamiao = false
                infoMessage = if (isHome) {
                    "云台归零中..."
                } else {
                    String.format(Locale.US, "云台转向 %+.0f°", C50cProtocol.radToDeg(goalRad))
                }
                isErrorInfo = false
                epochToSend = connectionEpoch
                dirToSend = dir
            }
        }
        if (dirToSend != 0) {
            synchronized(stateLock) {
                bleClient.enqueueWrite(damiaoControlFrameLocked(dirToSend), epochToSend)
            }
        }
        publishUiState(forceNumbers = false)
    }

    /** Mode 4: Reciprocating mapping sweep (±spanDeg around 0 deg). */
    fun toggleDamiaoSweep() {
        val alreadySweeping = synchronized(stateLock) {
            damiaoAutoState == DamiaoAutoState.SWEEPING
        }
        if (alreadySweeping) {
            stopDamiaoMotion()
            return
        }
        val spanDeg = _uiState.value.damiaoSweepSpanDeg
        var epochToSend = 0L
        var dirToSend = 0
        synchronized(stateLock) {
            val now = nowMs()
            if (!canDriveLocked(now) ||
                isDrivingLocked() ||
                isLiftingLocked() ||
                !damiaoValid ||
                !damiaoFreshLocked(now)
            ) {
                return
            }
            val spanRad = C50cProtocol.degToRad(spanDeg.toFloat())
                .coerceIn(0.20f, C50cProtocol.DAMIAO_SAFE_LIMIT_RAD)
            val initialLeg = if (damiaoAngleRad <= 0f) 1 else -1
            val firstGoal = initialLeg * spanRad
            val dir = if (firstGoal >= damiaoAngleRad) 1 else -1

            clearGestureLocked()
            bleClient.clearPending()
            damiaoAutoState = DamiaoAutoState.SWEEPING
            sweepSpanRad = spanRad
            sweepLegDir = initialLeg
            sweepPauseUntilMs = 0L
            goalAngleRad = firstGoal
            pulseDir = dir
            inGapPhase = false
            phaseStartedAtMs = now
            pulseAnchorRad = damiaoAngleRad
            stallCount = 0
            damiaoJog = dir
            lastStopRequestedAtMs = 0L
            lastStopWasDamiao = false
            infoMessage = "往复摆扫 ±${spanDeg}°"
            isErrorInfo = false
            epochToSend = connectionEpoch
            dirToSend = dir
        }
        if (dirToSend != 0) {
            synchronized(stateLock) {
                bleClient.enqueueWrite(damiaoControlFrameLocked(dirToSend), epochToSend)
            }
        }
        publishUiState(forceNumbers = false)
    }

    fun stopDamiaoMotion() {
        stopHeldInternal(fromDamiao = true)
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
        synchronized(stateLock) { takeoverRequestedAt = null }
        var sendZeroNow = false
        synchronized(stateLock) {
            val wasDamiao = fromDamiao || isJoggingLocked()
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
            takeoverRequestedAt = null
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

    // --- Closed-Loop Damiao Pulse Sequencer & Protocol Dispatch ---

    private fun advanceDamiaoSequencerLocked(now: Long): Int {
        if (damiaoAutoState == DamiaoAutoState.IDLE) return 0
        if (!canDriveLocked(now) || !damiaoValid || !damiaoFreshLocked(now)) {
            clearGestureLocked()
            bleClient.clearPending()
            return 0
        }

        when (damiaoAutoState) {
            DamiaoAutoState.IDLE -> return 0

            DamiaoAutoState.HOLDING_STEP -> return damiaoJog

            DamiaoAutoState.CONTINUOUS_CRUISE -> {
                if ((pulseDir > 0 && damiaoAngleRad >= C50cProtocol.DAMIAO_SAFE_LIMIT_RAD) ||
                    (pulseDir < 0 && damiaoAngleRad <= -C50cProtocol.DAMIAO_SAFE_LIMIT_RAD)
                ) {
                    clearGestureLocked()
                    infoMessage = "已达云台行程边界"
                    isErrorInfo = false
                    return 0
                }
                return stepPulseCycleLocked(now, nextDirection = pulseDir)
            }

            DamiaoAutoState.HOMING, DamiaoAutoState.MOVING_TO_TARGET -> {
                val wasHome = damiaoAutoState == DamiaoAutoState.HOMING
                val err = goalAngleRad - damiaoAngleRad
                if (abs(err) <= C50cProtocol.DAMIAO_TARGET_DEADBAND_RAD ||
                    (pulseDir != 0 && err * pulseDir <= 0f)
                ) {
                    clearGestureLocked()
                    infoMessage = if (wasHome) {
                        "云台已归零"
                    } else {
                        String.format(
                            Locale.US,
                            "云台已到位 %+.1f°",
                            C50cProtocol.radToDeg(damiaoAngleRad)
                        )
                    }
                    isErrorInfo = false
                    return 0
                }
                val desiredDir = if (err > 0f) 1 else -1
                return stepPulseCycleLocked(now, nextDirection = desiredDir)
            }

            DamiaoAutoState.SWEEPING -> {
                if (sweepPauseUntilMs > 0L) {
                    if (now < sweepPauseUntilMs) {
                        damiaoJog = 0
                        return 0
                    }
                    sweepPauseUntilMs = 0L
                    sweepLegDir = -sweepLegDir
                    goalAngleRad = sweepLegDir * sweepSpanRad
                    val nextErr = goalAngleRad - damiaoAngleRad
                    pulseDir = if (nextErr >= 0f) 1 else -1
                    pulseAnchorRad = damiaoAngleRad
                    stallCount = 0
                    inGapPhase = false
                    phaseStartedAtMs = now
                    damiaoJog = pulseDir
                    return pulseDir
                }

                val err = goalAngleRad - damiaoAngleRad
                if (abs(err) <= C50cProtocol.DAMIAO_TARGET_DEADBAND_RAD ||
                    (pulseDir != 0 && err * pulseDir <= 0f)
                ) {
                    sweepPauseUntilMs = now + C50cProtocol.DAMIAO_SWEEP_PAUSE_MS
                    inGapPhase = true
                    damiaoJog = 0
                    return 0
                }
                val desiredDir = if (err > 0f) 1 else -1
                return stepPulseCycleLocked(now, nextDirection = desiredDir)
            }
        }
    }

    private fun stepPulseCycleLocked(now: Long, nextDirection: Int): Int {
        if (!inGapPhase) {
            if (now - phaseStartedAtMs < C50cProtocol.DAMIAO_PULSE_HOLD_MS) {
                damiaoJog = pulseDir
                return pulseDir
            }
            inGapPhase = true
            phaseStartedAtMs = now
            damiaoJog = 0
            return 0
        } else {
            if (now - phaseStartedAtMs < C50cProtocol.DAMIAO_PULSE_GAP_MS) {
                damiaoJog = 0
                return 0
            }
            val moved = (damiaoAngleRad - pulseAnchorRad) * pulseDir
            if (moved < C50cProtocol.DAMIAO_STALL_MIN_PROGRESS_RAD) {
                stallCount++
            } else {
                stallCount = 0
            }
            if (stallCount >= C50cProtocol.DAMIAO_MAX_STALL_PULSES) {
                clearGestureLocked()
                bleClient.clearPending()
                infoMessage = "云台角度未变化，已自动停止"
                isErrorInfo = true
                return 0
            }
            pulseDir = nextDirection
            pulseAnchorRad = damiaoAngleRad
            inGapPhase = false
            phaseStartedAtMs = now
            damiaoJog = pulseDir
            return pulseDir
        }
    }

    private fun damiaoControlFrameLocked(direction: Int): ByteArray {
        if (firmwareV13 && direction != 0) {
            return when (damiaoAutoState) {
                DamiaoAutoState.HOMING, DamiaoAutoState.MOVING_TO_TARGET, DamiaoAutoState.SWEEPING ->
                    C50cProtocol.buildGimbalPositionFrame(goalAngleRad)
                DamiaoAutoState.CONTINUOUS_CRUISE -> C50cProtocol.buildGimbalVelocityFrame(direction, _uiState.value.damiaoSpeed)
                else -> C50cProtocol.buildBleFrame(0, 0, jog = direction)
            }
        }
        return C50cProtocol.buildBleFrame(0, 0, jog = direction)
    }

    private fun tickSend() {
        val vx: Int
        val wz: Int
        val lift: Int
        var sendJogFrame = false
        var jogDir = 0
        var jogFrame = C50cProtocol.buildBleFrame(0, 0)
        var epochNow = 0L
        var stateChanged = false

        synchronized(stateLock) {
            if (!connected || paused || !claimed) return
            if (isInBackground) {
                clearGestureLocked()
                return
            }
            val now = nowMs()
            val driveAllowed = canDriveLocked(now)
            if (isJoggingLocked()) {
                val prevAuto = damiaoAutoState
                jogDir = advanceDamiaoSequencerLocked(now)
                val nativeDirection = if (firmwareV13 && inGapPhase && sweepPauseUntilMs == 0L &&
                    damiaoAutoState != DamiaoAutoState.IDLE) pulseDir else jogDir
                jogFrame = damiaoControlFrameLocked(nativeDirection)
                stateChanged = (prevAuto != damiaoAutoState)
                epochNow = connectionEpoch
                if (damiaoAutoState != DamiaoAutoState.IDLE) {
                    sendJogFrame = true
                    vx = 0
                    wz = 0
                    lift = C50cProtocol.LIFT_STOP_CMD
                } else {
                    vx = 0
                    wz = 0
                    lift = C50cProtocol.LIFT_STOP_CMD
                }
            } else {
                if (!driveAllowed) {
                    clearGestureLocked()
                }
                vx = if (driveAllowed) C50cProtocol.computeTargetVx(jy, maxV) else 0
                wz = if (driveAllowed) C50cProtocol.computeTargetWz(jx, maxW) else 0
                lift = if (driveAllowed) liftCmd else C50cProtocol.LIFT_STOP_CMD
            }
        }

        if (sendJogFrame) {
            bleClient.enqueueWrite(jogFrame, epochNow)
            publishUiState(forceNumbers = false)
            return
        }

        sendCommand(vx, wz, lift)
        if (stateChanged) {
            publishUiState(forceNumbers = true)
        }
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
        damiaoAutoState = DamiaoAutoState.IDLE
        damiaoJog = 0
        pulseDir = 0
        inGapPhase = false
        phaseStartedAtMs = 0L
        stallCount = 0
        sweepPauseUntilMs = 0L
        jx = 0f
        jy = 0f
        activeDpad = DpadDirection.NONE
        liftCmd = C50cProtocol.LIFT_STOP_CMD
        activeLift = LiftDirection.NONE
        targetCmdVx = 0
        targetCmdWz = 0
    }

    private fun resetFeedbackLocked() {
        liftEstimatedAtStart = null
        firmwareV13 = false
        takeoverRequestedAt = null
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
            if (!driveOk) liftEstimatedAtStart = null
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

            val activeGoal = when (damiaoAutoState) {
                DamiaoAutoState.HOMING,
                DamiaoAutoState.MOVING_TO_TARGET,
                DamiaoAutoState.SWEEPING -> goalAngleRad
                else -> null
            }

            val dmTaskText = when (damiaoAutoState) {
                DamiaoAutoState.IDLE -> null
                DamiaoAutoState.HOLDING_STEP -> if (damiaoJog < 0) "点动 -5°" else "点动 +5°"
                DamiaoAutoState.CONTINUOUS_CRUISE -> if (pulseDir < 0) "连续左旋" else "连续右旋"
                DamiaoAutoState.HOMING -> "归零中 → 0.0°"
                DamiaoAutoState.MOVING_TO_TARGET -> String.format(
                    Locale.US,
                    "转向 %+.0f°",
                    C50cProtocol.radToDeg(goalAngleRad)
                )
                DamiaoAutoState.SWEEPING -> String.format(
                    Locale.US,
                    "摆扫 → %+.0f°",
                    C50cProtocol.radToDeg(goalAngleRad)
                )
            }

            val stopBanner = if (lastStopRequestedAtMs > 0L && (now - lastStopRequestedAtMs) <= 2200L) {
                when {
                    !connected || !fbFresh -> "已请求停止 · 反馈未确认"
                    lastStopWasDamiao && !dmValidNow -> "已请求停止 · CAN 未确认"
                    lastStopWasDamiao -> "云台已停止"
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
                canTakeoverControl = connected && nxOccupied && firmwareV13 && dmFresh &&
                    takeoverRequestedAt?.let { now - it >= 800L } != false,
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
                damiaoSpeedAvailable = connected && firmwareV13 && dmValidNow,
                damiaoContinuousDirection = if (damiaoAutoState == DamiaoAutoState.CONTINUOUS_CRUISE) pulseDir else 0,
                canJogDamiao = canJog,
                damiaoAutoState = damiaoAutoState,
                damiaoActiveGoalRad = activeGoal,
                damiaoTaskLabel = dmTaskText,
                maxV = maxV,
                maxW = maxW,
                activeDpad = activeDpad,
                activeLift = activeLift,
                liftEstimatedFraction = estimateLiftLocked(now),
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
