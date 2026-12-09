package com.example.viewmodel

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BleChassisClient
import com.example.data.BleClientListener
import com.example.data.BleDeviceItem
import com.example.data.ChassisPreferences
import com.example.data.NxClientListener
import com.example.data.NxWebSocketClient
import com.example.protocol.BleFrameParser
import com.example.protocol.C50cProtocol
import com.example.protocol.ConnectionMode
import com.example.protocol.ImuVector
import com.example.protocol.ParsedBleFrame
import com.example.protocol.ParsedNxMessage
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

data class ChassisUiState(
    val mode: ConnectionMode = ConnectionMode.BLE,
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val paused: Boolean = true,
    val claimed: Boolean = false,
    val connectedDeviceLabel: String = "",
    val nxAddress: String = C50cProtocol.DEFAULT_NX_ADDRESS,
    val nxToken: String = "",
    val nxOrigin: String = "",
    val infoMessage: String = "选择设备后连接",
    val isErrorInfo: Boolean = false,
    // Derived status labels (1:1 with web/index.html)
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
    // Control inputs & settings
    val useJoystick: Boolean = false,
    val maxV: Int = C50cProtocol.DEFAULT_MAX_V,
    val maxW: Int = C50cProtocol.DEFAULT_MAX_W,
    val activeDpad: DpadDirection = DpadDirection.NONE,
    val joyX: Float = 0f,
    val joyY: Float = 0f,
    // BLE scanner sheet state
    val showBleSheet: Boolean = false,
    val bleScanAll: Boolean = false,
    val bleScanning: Boolean = false,
    val bleDevices: List<BleDeviceItem> = emptyList(),
    val bleScanError: String? = null
)

class ChassisViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = ChassisPreferences(application.applicationContext)
    private val bleClient = BleChassisClient(application.applicationContext)
    private val nxClient = NxWebSocketClient()
    private val bleParser = BleFrameParser()

    private val _uiState = MutableStateFlow(ChassisUiState())
    val uiState: StateFlow<ChassisUiState> = _uiState.asStateFlow()

    // Core mutable state guarded by synchronized(stateLock) for thread safety across
    // BLE GATT callbacks, OkHttp WebSocket callbacks, and Main Compose gestures.
    private val stateLock = Any()
    private var mode: ConnectionMode = ConnectionMode.BLE
    private var connected: Boolean = false
    private var connecting: Boolean = false
    private var paused: Boolean = true
    private var claimed: Boolean = false
    private var connectedDeviceLabel: String = ""
    private var connectionEpoch: Long = 0L
    private var seq: Long = 0L
    private var latestLease: String? = null
    private var latestLeaseAtMs: Long = 0L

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
    private var maxV: Int = C50cProtocol.DEFAULT_MAX_V
    private var maxW: Int = C50cProtocol.DEFAULT_MAX_W
    private var isInBackground: Boolean = false

    private var infoMessage: String = "选择设备后连接"
    private var isErrorInfo: Boolean = false

    private var connectTimeoutJob: Job? = null
    private var lastPublishedNumberAtMs: Long = 0L

    init {
        attachListeners()
        loadSavedPreferences()
        startCommandAndWatchdogLoops()
    }

    private fun nowMs(): Long = SystemClock.elapsedRealtime()

    private fun loadSavedPreferences() {
        viewModelScope.launch {
            val saved = preferences.configFlow.first()
            synchronized(stateLock) {
                if (!connected && !connecting) {
                    mode = saved.mode
                    infoMessage = if (mode == ConnectionMode.BLE) {
                        if (bleClient.isBluetoothSupported()) "选择设备后连接" else "此设备不支持蓝牙，可选择 NX"
                    } else {
                        "输入设备地址后连接"
                    }
                }
                maxV = saved.maxV
                maxW = saved.maxW
            }
            _uiState.update {
                it.copy(
                    mode = saved.mode,
                    nxAddress = saved.nxAddress,
                    nxToken = saved.nxToken,
                    nxOrigin = saved.nxOrigin,
                    maxV = saved.maxV,
                    maxW = saved.maxW,
                    useJoystick = saved.useJoystick,
                    infoMessage = infoMessage
                )
            }
            publishUiState(forceNumbers = true)
        }
    }

    private fun attachListeners() {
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
                    if (epoch != connectionEpoch || mode != ConnectionMode.BLE) return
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
                    if (epoch != connectionEpoch || mode != ConnectionMode.BLE) return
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

        nxClient.setListener(object : NxClientListener {
            override fun onNxOpen(epoch: Long) {
                synchronized(stateLock) {
                    if (epoch != connectionEpoch) return
                    infoMessage = "正在认证..."
                    isErrorInfo = false
                }
                publishUiState(forceNumbers = false)
            }

            override fun onNxMessage(epoch: Long, message: ParsedNxMessage) {
                var shouldTick = false
                var forceNumbers = false
                synchronized(stateLock) {
                    if (epoch != connectionEpoch || mode != ConnectionMode.NX) return
                    val now = nowMs()
                    when (message) {
                        is ParsedNxMessage.Hello -> {
                            connectTimeoutJob?.cancel()
                            connected = true
                            connecting = false
                            seq = 0L
                            nxClient.sendIfIdle(C50cProtocol.buildNxClaimJson(), epoch)
                            infoMessage = "正在申请控制"
                            isErrorInfo = false
                            forceNumbers = true
                        }
                        is ParsedNxMessage.Claimed -> {
                            latestLease = message.lease
                            latestLeaseAtMs = now
                            claimed = true
                            paused = false
                            clearGestureLocked()
                            infoMessage = "已连接，按住方向键控制"
                            isErrorInfo = false
                            shouldTick = true
                            forceNumbers = true
                        }
                        is ParsedNxMessage.Released -> {
                            claimed = false
                            paused = true
                            clearGestureLocked()
                            infoMessage = if (message.confirmed) "已释放控制" else "已释放控制（未确认停车）"
                            isErrorInfo = !message.confirmed
                            forceNumbers = true
                        }
                        is ParsedNxMessage.Telemetry -> {
                            latestLease = message.lease
                            latestLeaseAtMs = now
                            owner = message.owner
                            ownerStatus = message.state
                            statusByte = message.statusByte
                            ready = message.ready
                            enabled = message.enabled
                            fresh = message.fresh
                            lastRxAtMs = now
                            hasTelemetry = true
                            targetVoltageV = message.voltageV
                            targetLeftMms = message.leftMms
                            targetRightMms = message.rightMms
                            hasImu = message.hasImu
                            if (message.hasImu) {
                                targetAcc = message.acc
                                targetGyro = message.gyro
                            }
                            if (!canDriveLocked(now)) clearGestureLocked()
                            shouldTick = true
                        }
                        is ParsedNxMessage.Error -> {
                            clearGestureLocked()
                            claimed = false
                            paused = true
                            infoMessage = message.message
                            isErrorInfo = true
                            forceNumbers = true
                        }
                    }
                }
                if (shouldTick) tickSend()
                publishUiState(forceNumbers = forceNumbers)
            }

            override fun onNxError(epoch: Long, message: String) {
                synchronized(stateLock) {
                    if (epoch != connectionEpoch) return
                    infoMessage = message
                    isErrorInfo = true
                }
                publishUiState(forceNumbers = true)
            }

            override fun onNxClosed(epoch: Long, reason: String?) {
                synchronized(stateLock) {
                    if (epoch != connectionEpoch) return
                    connectTimeoutJob?.cancel()
                    connected = false
                    connecting = false
                    claimed = false
                    paused = true
                    connectedDeviceLabel = ""
                    clearGestureLocked()
                    resetFeedbackLocked()
                    if (!reason.isNullOrBlank()) {
                        infoMessage = reason
                        isErrorInfo = true
                    } else if (!isErrorInfo) {
                        infoMessage = "连接已断开"
                    }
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
        // 10Hz freshness watchdog (100ms) matching setInterval(if(!feedbackFresh())clearGesture(), 100)
        viewModelScope.launch {
            while (isActive) {
                delay(C50cProtocol.WATCHDOG_INTERVAL_MS)
                var changed = false
                synchronized(stateLock) {
                    val now = nowMs()
                    if (!feedbackFreshLocked(now) && (jx != 0f || jy != 0f || activeDpad != DpadDirection.NONE)) {
                        clearGestureLocked()
                        changed = true
                    }
                }
                publishUiState(forceNumbers = changed)
            }
        }
    }

    fun selectMode(nextMode: ConnectionMode) {
        if (nextMode == _uiState.value.mode) return
        viewModelScope.launch {
            disconnectInternal(customMessage = null)
            synchronized(stateLock) {
                mode = nextMode
                infoMessage = if (nextMode == ConnectionMode.BLE) {
                    if (bleClient.isBluetoothSupported()) "选择设备后连接" else "此设备不支持蓝牙，可选择 NX"
                } else {
                    "输入设备地址后连接"
                }
                isErrorInfo = false
            }
            preferences.saveMode(nextMode)
            publishUiState(forceNumbers = true)
        }
    }

    fun updateNxAddress(value: String) {
        _uiState.update { it.copy(nxAddress = value) }
    }

    fun updateNxToken(value: String) {
        _uiState.update { it.copy(nxToken = value) }
    }

    fun updateNxOrigin(value: String) {
        _uiState.update { it.copy(nxOrigin = value) }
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
            setInfo("此设备不支持蓝牙，可选择 NX", isError = true)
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

    // --- Jetson NX WebSocket Connection ---

    fun connectNx() {
        val current = _uiState.value
        val endpointResult = C50cProtocol.normalizeSocketAddress(current.nxAddress)
        val endpoint = endpointResult.getOrElse { err ->
            setInfo(err.message ?: "请检查设备地址", isError = true)
            return
        }

        viewModelScope.launch {
            preferences.saveNxCredentials(current.nxAddress.trim(), current.nxToken, current.nxOrigin.trim())
        }

        val epoch: Long
        synchronized(stateLock) {
            epoch = ++connectionEpoch
            connecting = true
            connected = false
            paused = true
            claimed = false
            connectedDeviceLabel = current.nxAddress.trim()
            resetFeedbackLocked()
            clearGestureLocked()
            infoMessage = "正在连接 ${endpoint.wsUrl}..."
            isErrorInfo = false
        }
        publishUiState(forceNumbers = true)

        connectTimeoutJob?.cancel()
        connectTimeoutJob = viewModelScope.launch {
            delay(C50cProtocol.NX_CONNECT_TIMEOUT_MS)
            val timedOut: Boolean
            synchronized(stateLock) {
                timedOut = (epoch == connectionEpoch && connecting)
                if (timedOut) {
                    connecting = false
                    connected = false
                    claimed = false
                    paused = true
                    infoMessage = "连接超时，请检查地址"
                    isErrorInfo = true
                }
            }
            if (timedOut) {
                nxClient.close(connectionEpoch + 1)
                publishUiState(forceNumbers = true)
            }
        }

        nxClient.connect(
            endpoint = endpoint,
            token = current.nxToken,
            customOrigin = current.nxOrigin,
            epoch = epoch
        )
    }

    // --- Control Ownership Actions ---

    fun releaseControl() {
        viewModelScope.launch {
            releaseControlInternal()
        }
    }

    private suspend fun releaseControlInternal() {
        val wasConnected: Boolean
        val currentMode: ConnectionMode
        val epoch: Long
        synchronized(stateLock) {
            clearGestureLocked()
            bleClient.clearPending()
            wasConnected = connected
            currentMode = mode
            epoch = connectionEpoch
            paused = true
            claimed = false
        }
        publishUiState(forceNumbers = true)
        if (!wasConnected) return

        if (currentMode == ConnectionMode.BLE) {
            bleClient.sendReleaseSequence(epoch)
            synchronized(stateLock) {
                if (epoch == connectionEpoch) {
                    infoMessage = "已释放控制"
                    isErrorInfo = false
                }
            }
            publishUiState(forceNumbers = true)
        } else {
            val sent = nxClient.sendIfIdle(C50cProtocol.buildNxReleaseJson(), epoch)
            if (!sent) {
                nxClient.close(epoch + 1)
                synchronized(stateLock) {
                    connected = false
                    connecting = false
                    claimed = false
                    paused = true
                    resetFeedbackLocked()
                    infoMessage = "连接已关闭"
                    isErrorInfo = false
                }
                publishUiState(forceNumbers = true)
            }
        }
    }

    fun rearm() {
        val epoch: Long
        val currentMode: ConnectionMode
        synchronized(stateLock) {
            clearGestureLocked()
            bleClient.clearPending()
            if (!connected) return
            epoch = connectionEpoch
            currentMode = mode
            if (currentMode == ConnectionMode.BLE) {
                paused = false
                claimed = true
                infoMessage = "已申请蓝牙控制"
                isErrorInfo = false
            } else {
                paused = true
                claimed = false
                infoMessage = "正在申请控制"
                isErrorInfo = false
            }
        }
        if (currentMode == ConnectionMode.BLE) {
            bleClient.enqueueWrite(C50cProtocol.buildBleFrame(0, 0, false), epoch)
        } else {
            nxClient.sendIfIdle(C50cProtocol.buildNxClaimJson(), epoch)
        }
        publishUiState(forceNumbers = true)
    }

    fun disconnect() {
        viewModelScope.launch {
            disconnectInternal(customMessage = "连接已断开")
        }
    }

    private suspend fun disconnectInternal(customMessage: String?) {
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
            if (customMessage != null) {
                infoMessage = customMessage
                isErrorInfo = false
            }
        }
        nxClient.close(nextEpoch)
        bleClient.disconnect(nextEpoch)
        publishUiState(forceNumbers = true)
    }

    // --- Motion Input Handlers ---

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

    fun stopHeld() {
        var sendZeroNow = false
        synchronized(stateLock) {
            clearGestureLocked()
            bleClient.clearPending()
            sendZeroNow = connected && !paused && claimed
        }
        if (sendZeroNow) {
            sendCommand(0, 0)
        }
        publishUiState(forceNumbers = true)
    }

    fun onAppBackgrounded() {
        val shouldReleaseNx: Boolean
        synchronized(stateLock) {
            isInBackground = true
            shouldReleaseNx = (mode == ConnectionMode.NX && connected)
        }
        stopHeld()
        if (shouldReleaseNx) {
            releaseControl()
        }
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
        synchronized(stateLock) {
            if (!connected || paused || !claimed) return
            if (isInBackground) {
                clearGestureLocked()
                return
            }
            val now = nowMs()
            // Exact 2026-11-03 rule: on brief NX lease expiration, do NOT send stale command
            // and do NOT clear a still-held gesture; resume once a fresh lease arrives.
            if (mode == ConnectionMode.NX &&
                (latestLease == null || (now - latestLeaseAtMs) >= C50cProtocol.NX_LEASE_MAX_AGE_MS)
            ) {
                return
            }
            val driveAllowed = canDriveLocked(now)
            if (!driveAllowed) {
                clearGestureLocked()
            }
            vx = if (driveAllowed) C50cProtocol.computeTargetVx(jy, maxV) else 0
            wz = if (driveAllowed) C50cProtocol.computeTargetWz(jx, maxW) else 0
        }
        sendCommand(vx, wz)
    }

    private fun sendCommand(vx: Int, wz: Int) {
        val currentMode: ConnectionMode
        val epoch: Long
        val lease: String?
        val nextSeq: Long
        synchronized(stateLock) {
            targetCmdVx = vx
            targetCmdWz = wz
            currentMode = mode
            epoch = connectionEpoch
            lease = latestLease
            nextSeq = if (currentMode == ConnectionMode.NX) ++seq else seq
        }

        if (currentMode == ConnectionMode.BLE) {
            bleClient.enqueueWrite(C50cProtocol.buildBleFrame(vx, wz, false), epoch)
        } else {
            val activeLease = lease
            if (activeLease == null || !nxClient.sendIfIdle(
                    C50cProtocol.buildNxCmdJson(nextSeq, vx, wz, activeLease),
                    epoch
                )
            ) {
                synchronized(stateLock) { clearGestureLocked() }
            }
        }
    }

    private fun feedbackFreshLocked(now: Long): Boolean =
        hasTelemetry && fresh && (now - lastRxAtMs) < C50cProtocol.FEEDBACK_FRESH_MS

    private fun canDriveLocked(now: Long): Boolean =
        C50cProtocol.canDrive(
            mode = mode,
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
        jx = 0f
        jy = 0f
        activeDpad = DpadDirection.NONE
        targetCmdVx = 0
        targetCmdWz = 0
    }

    private fun resetFeedbackLocked() {
        owner = 0
        ownerStatus = 0
        statusByte = 0
        lastRxAtMs = 0L
        ownerAtMs = 0L
        latestLease = null
        latestLeaseAtMs = 0L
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
            val connText = when {
                connecting -> "连接中"
                connected -> if (mode == ConnectionMode.BLE) "蓝牙已连接" else "NX 已连接"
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
                mode = mode,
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
                maxV = maxV,
                maxW = maxW,
                activeDpad = activeDpad,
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
        nxClient.close(nextEpoch)
    }
}
