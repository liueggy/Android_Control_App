package com.example.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.protocol.ConnectionMode
import com.example.ui.components.BleScannerBottomSheet
import com.example.ui.components.ChassisTopAppBar
import com.example.ui.components.ConnectionCard
import com.example.ui.components.ControlDeckCard
import com.example.ui.components.StatusOverviewCard
import com.example.ui.components.TelemetryCard
import com.example.viewmodel.ChassisViewModel

@Composable
fun ChassisControlScreen(
    viewModel: ChassisViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Stop motion and release NX control immediately when app leaves foreground
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded()
                Lifecycle.Event.ON_RESUME -> viewModel.onAppForegrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var pendingBleScanAll by remember { mutableStateOf<Boolean?>(null) }

    val enableBtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val scanAll = pendingBleScanAll
        pendingBleScanAll = null
        if (scanAll != null && viewModel.isBluetoothEnabled()) {
            viewModel.openBleScanner(scanAll)
        } else if (scanAll != null) {
            viewModel.setInfo("蓝牙未开启，无法扫描设备", isError = true)
        }
    }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val scanAll = pendingBleScanAll
        val granted = results.values.all { it }
        if (granted && scanAll != null) {
            if (viewModel.isBluetoothEnabled()) {
                pendingBleScanAll = null
                viewModel.openBleScanner(scanAll)
            } else {
                try {
                    enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                } catch (_: Exception) {
                    pendingBleScanAll = null
                    viewModel.setInfo("请在系统设置中开启蓝牙", isError = true)
                }
            }
        } else {
            pendingBleScanAll = null
            viewModel.setInfo("需要蓝牙权限才能搜索并连接底盘", isError = true)
        }
    }

    fun requestBleScanWithPermissions(scanAll: Boolean) {
        if (!viewModel.isBluetoothSupported()) {
            viewModel.setInfo("此设备不支持蓝牙，可选择 NX", isError = true)
            return
        }
        val requiredPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            pendingBleScanAll = scanAll
            blePermissionLauncher.launch(missing.toTypedArray())
            return
        }
        if (!viewModel.isBluetoothEnabled()) {
            pendingBleScanAll = scanAll
            try {
                enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (_: Exception) {
                pendingBleScanAll = null
                viewModel.setInfo("请先开启手机蓝牙", isError = true)
            }
            return
        }
        viewModel.openBleScanner(scanAll)
    }

    // Hardware keyboard support (WASD / Arrow keys / Spacebar) matching web/index.html
    val pressedKeys = remember { mutableStateMapOf<Key, Pair<Float, Float>>() }
    fun dispatchKeyboardVector() {
        var x = 0f
        var y = 0f
        pressedKeys.values.forEach { (kx, ky) ->
            x += kx
            y += ky
        }
        viewModel.setKeyboardVector(x.coerceIn(-1f, 1f), y.coerceIn(-1f, 1f))
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .onPreviewKeyEvent { keyEvent ->
                val vec = when (keyEvent.key) {
                    Key.DirectionUp, Key.W -> 0f to -1f
                    Key.DirectionDown, Key.S -> 0f to 1f
                    Key.DirectionLeft, Key.A -> -1f to 0f
                    Key.DirectionRight, Key.D -> 1f to 0f
                    else -> null
                }
                if (keyEvent.key == Key.Spacebar && keyEvent.type == KeyEventType.KeyDown) {
                    pressedKeys.clear()
                    viewModel.stopHeld()
                    return@onPreviewKeyEvent true
                }
                if (vec != null && state.canDrive) {
                    when (keyEvent.type) {
                        KeyEventType.KeyDown -> {
                            if (!pressedKeys.containsKey(keyEvent.key)) {
                                pressedKeys[keyEvent.key] = vec
                                dispatchKeyboardVector()
                            }
                            true
                        }
                        KeyEventType.KeyUp -> {
                            pressedKeys.remove(keyEvent.key)
                            dispatchKeyboardVector()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            ChassisTopAppBar(state = state)
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isExpanded = maxWidth >= 720.dp

            if (isExpanded) {
                // Canonical 2-pane landscape/tablet dashboard
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1.05f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ConnectionCard(
                            state = state,
                            onSelectMode = viewModel::selectMode,
                            onNxAddressChange = viewModel::updateNxAddress,
                            onNxTokenChange = viewModel::updateNxToken,
                            onNxOriginChange = viewModel::updateNxOrigin,
                            onConnectPrimary = {
                                if (state.mode == ConnectionMode.BLE) {
                                    requestBleScanWithPermissions(scanAll = false)
                                } else {
                                    viewModel.connectNx()
                                }
                            },
                            onScanAllBle = { requestBleScanWithPermissions(scanAll = true) },
                            onDisconnect = viewModel::disconnect
                        )
                        StatusOverviewCard(state = state)
                        TelemetryCard(state = state)
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.95f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ControlDeckCard(
                            state = state,
                            onToggleControlMode = viewModel::setUseJoystick,
                            onDpadChange = viewModel::setDpadInput,
                            onJoystickChange = viewModel::setJoystickInput,
                            onStopHeld = viewModel::stopHeld,
                            onMaxVChange = viewModel::updateMaxV,
                            onMaxWChange = viewModel::updateMaxW,
                            onReleaseControl = viewModel::releaseControl,
                            onRearmControl = viewModel::rearm
                        )
                    }
                }
            } else {
                // Compact portrait mobile-first flow
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 560.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ConnectionCard(
                            state = state,
                            onSelectMode = viewModel::selectMode,
                            onNxAddressChange = viewModel::updateNxAddress,
                            onNxTokenChange = viewModel::updateNxToken,
                            onNxOriginChange = viewModel::updateNxOrigin,
                            onConnectPrimary = {
                                if (state.mode == ConnectionMode.BLE) {
                                    requestBleScanWithPermissions(scanAll = false)
                                } else {
                                    viewModel.connectNx()
                                }
                            },
                            onScanAllBle = { requestBleScanWithPermissions(scanAll = true) },
                            onDisconnect = viewModel::disconnect
                        )

                        StatusOverviewCard(state = state)

                        ControlDeckCard(
                            state = state,
                            onToggleControlMode = viewModel::setUseJoystick,
                            onDpadChange = viewModel::setDpadInput,
                            onJoystickChange = viewModel::setJoystickInput,
                            onStopHeld = viewModel::stopHeld,
                            onMaxVChange = viewModel::updateMaxV,
                            onMaxWChange = viewModel::updateMaxW,
                            onReleaseControl = viewModel::releaseControl,
                            onRearmControl = viewModel::rearm
                        )

                        TelemetryCard(state = state)
                    }
                }
            }
        }
    }

    if (state.showBleSheet) {
        BleScannerBottomSheet(
            scanAll = state.bleScanAll,
            scanning = state.bleScanning,
            devices = state.bleDevices,
            scanError = state.bleScanError,
            onToggleScanAll = viewModel::toggleBleScanAll,
            onRescan = viewModel::rescanBle,
            onSelectDevice = viewModel::connectBleDevice,
            onDismiss = viewModel::closeBleScanner
        )
    }
}
