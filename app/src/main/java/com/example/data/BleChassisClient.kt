package com.example.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import com.example.protocol.C50cProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class BleDeviceItem(
    val address: String,
    val name: String,
    val rssi: Int,
    val isLikelyC50c: Boolean
)

interface BleClientListener {
    fun onScanResults(devices: List<BleDeviceItem>)
    fun onScanError(message: String)
    fun onBleConnected(epoch: Long, deviceName: String)
    fun onBleDisconnected(epoch: Long, message: String)
    fun onBleConnectFailed(epoch: Long, message: String)
    fun onBleBytesReceived(epoch: Long, bytes: ByteArray)
    fun onBleWriteFailed(epoch: Long, message: String)
}

interface BleTransport {
    fun setListener(clientListener: BleClientListener?)
    fun isBluetoothSupported(): Boolean
    fun isBluetoothEnabled(): Boolean
    fun startScan(scanAll: Boolean)
    fun stopScan()
    fun connect(address: String, epoch: Long)
    fun enqueueWrite(bytes: ByteArray, epoch: Long)
    suspend fun sendReleaseSequence(epoch: Long)
    fun clearPending()
    fun disconnect(newEpoch: Long)
}

private data class PendingBleWrite(
    val bytes: ByteArray,
    val epoch: Long,
    val createdAtMs: Long
)

class BleChassisClient(
    private val context: Context
) : BleTransport {
    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    @Volatile
    private var activeGatt: BluetoothGatt? = null
    @Volatile
    private var activeEpoch: Long = 0L
    @Volatile
    private var writeChar: BluetoothGattCharacteristic? = null
    @Volatile
    private var notifyChar: BluetoothGattCharacteristic? = null
    @Volatile
    private var listener: BleClientListener? = null
    @Volatile
    private var activeScanCallback: ScanCallback? = null
    @Volatile
    private var scanStopJob: Job? = null

    private val discoveredDevices = linkedMapOf<String, Pair<BluetoothDevice, BleDeviceItem>>()

    @Volatile
    private var pendingWrite: PendingBleWrite? = null
    @Volatile
    private var isDraining = false
    @Volatile
    private var writeCompleteDeferred: CompletableDeferred<Boolean>? = null
    @Volatile
    private var cccdDeferred: CompletableDeferred<Boolean>? = null

    override fun setListener(clientListener: BleClientListener?) {
        listener = clientListener
    }

    override fun isBluetoothSupported(): Boolean = bluetoothAdapter != null

    override fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    override fun startScan(scanAll: Boolean) {
        stopScan()
        val adapter = bluetoothAdapter
        if (adapter == null) {
            listener?.onScanError("此设备不支持蓝牙")
            return
        }
        if (!adapter.isEnabled) {
            listener?.onScanError("请先开启手机蓝牙")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            listener?.onScanError("无法启动蓝牙扫描")
            return
        }

        discoveredDevices.clear()
        listener?.onScanResults(emptyList())

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleScanResult(result, scanAll)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { handleScanResult(it, scanAll) }
            }

            override fun onScanFailed(errorCode: Int) {
                listener?.onScanError("蓝牙扫描失败（错误码 $errorCode）")
            }
        }

        activeScanCallback = callback
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            // We scan unfiltered at OS level and filter in callback so JDY name-prefix
            // OR FFE0 service UUID matching mirrors Web Bluetooth filters reliably across vendors.
            scanner.startScan(null, settings, callback)
        } catch (_: SecurityException) {
            listener?.onScanError("缺少蓝牙扫描权限")
            activeScanCallback = null
            return
        } catch (_: Exception) {
            listener?.onScanError("启动蓝牙扫描失败")
            activeScanCallback = null
            return
        }

        scanStopJob = scope.launch {
            delay(12_000L)
            stopScan()
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleScanResult(result: ScanResult, scanAll: Boolean) {
        val device = result.device ?: return
        val address = device.address ?: return
        val advertisedName = result.scanRecord?.deviceName?.takeIf { it.isNotBlank() }
        val deviceName = advertisedName ?: try {
            device.name?.takeIf { it.isNotBlank() }
        } catch (_: SecurityException) {
            null
        } ?: ""

        val serviceUuids = result.scanRecord?.serviceUuids.orEmpty()
        val hasFfe0 = serviceUuids.any { it == ParcelUuid(C50cProtocol.SERVICE_UUID) }
        val isJdy = deviceName.startsWith("JDY", ignoreCase = true)
        val isLikelyC50c = hasFfe0 || isJdy

        if (!scanAll && !isLikelyC50c) return

        val displayName = deviceName.ifBlank { "未知蓝牙设备" }
        synchronized(discoveredDevices) {
            discoveredDevices[address] = device to BleDeviceItem(
                address = address,
                name = displayName,
                rssi = result.rssi,
                isLikelyC50c = isLikelyC50c
            )
            val sorted = discoveredDevices.values
                .map { it.second }
                .sortedWith(
                    compareByDescending<BleDeviceItem> { it.isLikelyC50c }
                        .thenByDescending { it.rssi }
                )
            listener?.onScanResults(sorted)
        }
    }

    @SuppressLint("MissingPermission")
    override fun stopScan() {
        scanStopJob?.cancel()
        scanStopJob = null
        val cb = activeScanCallback ?: return
        activeScanCallback = null
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb)
        } catch (_: Exception) {
            // Ignore scanner teardown errors when Bluetooth is off or permission revoked.
        }
    }

    @SuppressLint("MissingPermission")
    override fun connect(address: String, epoch: Long) {
        stopScan()
        closeGattInternal()
        activeEpoch = epoch
        pendingWrite = null

        val device = synchronized(discoveredDevices) {
            discoveredDevices[address]?.first
        } ?: try {
            bluetoothAdapter?.getRemoteDevice(address)
        } catch (_: Exception) {
            null
        }

        if (device == null) {
            listener?.onBleConnectFailed(epoch, "未找到所选设备")
            return
        }

        val deviceLabel = try {
            device.name?.takeIf { it.isNotBlank() } ?: address
        } catch (_: SecurityException) {
            address
        }

        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (epoch != activeEpoch) {
                    safeClose(gatt)
                    return
                }
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    try {
                        if (!gatt.discoverServices()) {
                            safeClose(gatt)
                            listener?.onBleConnectFailed(epoch, "无法发现设备服务")
                        }
                    } catch (_: SecurityException) {
                        safeClose(gatt)
                        listener?.onBleConnectFailed(epoch, "缺少蓝牙连接权限")
                    }
                } else {
                    val wasReady = writeChar != null && notifyChar != null
                    clearConnectionHandles()
                    safeClose(gatt)
                    if (wasReady) {
                        listener?.onBleDisconnected(epoch, "连接已断开")
                    } else {
                        listener?.onBleConnectFailed(epoch, "连接失败，请重试")
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (epoch != activeEpoch) {
                    safeClose(gatt)
                    return
                }
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    safeClose(gatt)
                    listener?.onBleConnectFailed(epoch, "服务发现失败")
                    return
                }
                val service = gatt.getService(C50cProtocol.SERVICE_UUID)
                if (service == null) {
                    safeClose(gatt)
                    listener?.onBleConnectFailed(epoch, "无法连接此设备（缺少 FFE0 服务）")
                    return
                }
                val chars = service.characteristics.orEmpty()
                val writer = chars.firstOrNull {
                    it.uuid.toString().lowercase().contains("ffe1") && it.isWritable()
                } ?: chars.firstOrNull { it.isWritable() }

                val notifier = chars.firstOrNull {
                    it.uuid.toString().lowercase().contains("ffe2") && it.isNotifiable()
                } ?: chars.firstOrNull { it.isNotifiable() }

                if (writer == null || notifier == null) {
                    safeClose(gatt)
                    listener?.onBleConnectFailed(epoch, "无法连接此设备（特征值不兼容）")
                    return
                }

                scope.launch {
                    val enabled = enableNotifications(gatt, notifier, epoch)
                    if (epoch != activeEpoch) {
                        safeClose(gatt)
                        return@launch
                    }
                    if (!enabled) {
                        safeClose(gatt)
                        listener?.onBleConnectFailed(epoch, "开启遥测通知失败")
                        return@launch
                    }
                    writeChar = writer
                    notifyChar = notifier
                    listener?.onBleConnected(epoch, deviceLabel)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && epoch == activeEpoch) {
                    @Suppress("DEPRECATION")
                    val bytes = characteristic.value ?: return
                    listener?.onBleBytesReceived(epoch, bytes.copyOf())
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                if (epoch == activeEpoch) {
                    listener?.onBleBytesReceived(epoch, value.copyOf())
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                writeCompleteDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                cccdDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }
        }

        try {
            activeGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(context, false, gattCallback)
            }
        } catch (_: SecurityException) {
            listener?.onBleConnectFailed(epoch, "缺少蓝牙连接权限")
        } catch (_: Exception) {
            listener?.onBleConnectFailed(epoch, "连接失败，请重试")
        }
    }

    /**
     * At most one in-flight write and one latest pending replacement; stale queued commands
     * older than 150ms are never replayed.
     */
    override fun enqueueWrite(bytes: ByteArray, epoch: Long) {
        if (writeChar == null || activeGatt == null || epoch != activeEpoch) return
        pendingWrite = PendingBleWrite(
            bytes = bytes.copyOf(),
            epoch = epoch,
            createdAtMs = SystemClock.elapsedRealtime()
        )
        if (isDraining) return
        isDraining = true
        scope.launch {
            drainWrites()
        }
    }

    /**
     * Sends zero-velocity frame followed by release frame (0x10) so STM32 stops
     * holding Bluetooth UART control heartbeat.
     */
    override suspend fun sendReleaseSequence(epoch: Long) {
        clearPending()
        if (writeChar == null || activeGatt == null || epoch != activeEpoch) return
        writeSingleFrame(C50cProtocol.buildBleFrame(0, 0, 0, false), epoch)
        writeSingleFrame(C50cProtocol.buildBleFrame(0, 0, 0, true), epoch)
    }

    override fun clearPending() {
        pendingWrite = null
    }

    override fun disconnect(newEpoch: Long) {
        activeEpoch = newEpoch
        pendingWrite = null
        stopScan()
        closeGattInternal()
    }

    private suspend fun drainWrites() {
        try {
            while (true) {
                val item = pendingWrite ?: break
                pendingWrite = null
                if (item.epoch != activeEpoch) continue
                val ageMs = SystemClock.elapsedRealtime() - item.createdAtMs
                if (ageMs > C50cProtocol.BLE_PENDING_MAX_AGE_MS) continue
                val ok = writeSingleFrame(item.bytes, item.epoch)
                if (!ok && item.epoch == activeEpoch) {
                    pendingWrite = null
                    listener?.onBleWriteFailed(item.epoch, "连接异常，请重新连接")
                    break
                }
            }
        } finally {
            isDraining = false
            if (pendingWrite != null && writeChar != null && activeGatt != null) {
                isDraining = true
                scope.launch { drainWrites() }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun writeSingleFrame(bytes: ByteArray, epoch: Long): Boolean = writeMutex.withLock {
        val gatt = activeGatt ?: return false
        val characteristic = writeChar ?: return false
        if (epoch != activeEpoch) return false

        val writeType = if (characteristic.supportsWriteNoResponse()) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        val deferred = CompletableDeferred<Boolean>()
        writeCompleteDeferred = deferred

        val initiated = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(characteristic, bytes, writeType) ==
                    android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType = writeType
                @Suppress("DEPRECATION")
                characteristic.value = bytes
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(characteristic)
            }
        } catch (_: Exception) {
            false
        }

        if (!initiated) {
            writeCompleteDeferred = null
            return false
        }

        val result = withTimeoutOrNull(500L) { deferred.await() }
        writeCompleteDeferred = null
        // Some JDY modules complete WRITE_TYPE_NO_RESPONSE immediately without firing callback;
        // if timeout happens on NO_RESPONSE while still connected, treat as transmitted.
        result ?: (writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE && epoch == activeEpoch)
    }

    @SuppressLint("MissingPermission")
    private suspend fun enableNotifications(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        epoch: Long
    ): Boolean {
        return try {
            if (!gatt.setCharacteristicNotification(characteristic, true)) return false
            val descriptor = characteristic.getDescriptor(C50cProtocol.CCCD_UUID) ?: return true
            val enableValue = if ((characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else {
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            }
            val deferred = CompletableDeferred<Boolean>()
            cccdDeferred = deferred
            val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, enableValue) ==
                    android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = enableValue
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
            if (!started) {
                cccdDeferred = null
                return false
            }
            val ok = withTimeoutOrNull(3000L) { deferred.await() } ?: false
            cccdDeferred = null
            ok && epoch == activeEpoch
        } catch (_: Exception) {
            cccdDeferred = null
            false
        }
    }

    private fun clearConnectionHandles() {
        writeChar = null
        notifyChar = null
        pendingWrite = null
        writeCompleteDeferred?.complete(false)
        writeCompleteDeferred = null
        cccdDeferred?.complete(false)
        cccdDeferred = null
    }

    private fun closeGattInternal() {
        val gatt = activeGatt
        activeGatt = null
        clearConnectionHandles()
        if (gatt != null) {
            safeClose(gatt)
        }
    }

    @SuppressLint("MissingPermission")
    private fun safeClose(gatt: BluetoothGatt) {
        try {
            gatt.disconnect()
        } catch (_: Exception) {
        }
        try {
            gatt.close()
        } catch (_: Exception) {
        }
    }

    private fun BluetoothGattCharacteristic.isWritable(): Boolean =
        (properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0

    private fun BluetoothGattCharacteristic.supportsWriteNoResponse(): Boolean =
        (properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0

    private fun BluetoothGattCharacteristic.isNotifiable(): Boolean =
        (properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
            BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0
}
