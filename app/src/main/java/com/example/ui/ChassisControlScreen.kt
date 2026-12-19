package com.example.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.AppUpdateDialog
import com.example.ui.components.BleScannerBottomSheet
import com.example.ui.components.ChassisStickyHeader
import com.example.ui.components.ControlDeckCard
import com.example.ui.components.Robot3dPreviewCard
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.isSystemReduceMotionEnabled
import com.example.viewmodel.ChassisUiState
import com.example.viewmodel.ChassisViewModel

@Composable
fun ChassisControlScreen(
    viewModel: ChassisViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var systemCalm by remember(context) { mutableStateOf(isSystemReduceMotionEnabled(context)) }
    LifecycleResumeEffect(context) {
        systemCalm = isSystemReduceMotionEnabled(context)
        onPauseOrDispose { }
    }
    CompositionLocalProvider(LocalReducedMotion provides (state.reduceMotion || systemCalm)) {
        ChassisContent(viewModel, state, modifier)
    }
}

@Composable
private fun ChassisContent(viewModel: ChassisViewModel, state: ChassisUiState, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val pressedKeys = remember { mutableStateMapOf<Key, Pair<Float, Float>>() }

    LaunchedEffect(state.canDrive) {
        if (!state.canDrive) {
            pressedKeys.clear()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    pressedKeys.clear()
                    viewModel.onAppBackgrounded()
                }
                Lifecycle.Event.ON_RESUME -> viewModel.onAppForegrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            pressedKeys.clear()
            viewModel.onAppBackgrounded()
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
            viewModel.setInfo("蓝牙未开启", isError = true)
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
                    viewModel.setInfo("请在设置中开启蓝牙", isError = true)
                }
            }
        } else {
            pendingBleScanAll = null
            viewModel.setInfo("缺少蓝牙权限", isError = true)
        }
    }

    fun requestBleScanWithPermissions(scanAll: Boolean) {
        if (!viewModel.isBluetoothSupported()) {
            viewModel.setInfo("设备不支持蓝牙", isError = true)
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
                viewModel.setInfo("请先开启蓝牙", isError = true)
            }
            return
        }
        viewModel.openBleScanner(scanAll)
    }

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
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        val header: @Composable () -> Unit = {
            ChassisStickyHeader(
                state = state,
                onConnectBle = { requestBleScanWithPermissions(scanAll = false) },
                onScanAllBle = { requestBleScanWithPermissions(scanAll = true) },
                onDisconnect = viewModel::disconnect,
                onClaimControl = viewModel::rearm,
                onEmergencyTakeover = viewModel::emergencyTakeover,
                onReleaseControl = viewModel::releaseControl,
                onEmergencyStop = {
                    pressedKeys.clear()
                    viewModel.stopHeld()
                },
                onOpenUpdate = viewModel::openUpdateDialog
            )
        }
        val preview: @Composable (Modifier) -> Unit = { sizing ->
            Robot3dPreviewCard(
                state = state,
                onToggleVisible = viewModel::setShow3dPreview,
                fillAvailableHeight = state.show3dPreview,
                modifier = sizing.padding(horizontal = 12.dp)
            )
        }
        val controls: @Composable (Modifier) -> Unit = { sizing ->
            ControlDeckCard(
                state = state,
                onSelectTab = viewModel::selectControlTab,
                onToggleControlMode = viewModel::setUseJoystick,
                onDpadChange = viewModel::setDpadInput,
                onJoystickChange = viewModel::setJoystickInput,
                onLiftChange = viewModel::setLiftInput,
                onLiftStop = viewModel::stopLift,
                onMarkLiftAtBottom = viewModel::markLiftAtBottom,
                onSelectDamiaoMode = viewModel::selectDamiaoMode,
                onDamiaoStepJog = viewModel::setDamiaoJog,
                onDamiaoContinuousHold = viewModel::setDamiaoContinuousHold,
                onDamiaoSpeedChange = viewModel::updateDamiaoSpeed,
                onDamiaoHomeZero = viewModel::startDamiaoHome,
                onDamiaoTargetDegChange = viewModel::updateDamiaoTargetInputDeg,
                onDamiaoStartGotoTarget = viewModel::startDamiaoGotoSelected,
                onDamiaoSweepSpanChange = viewModel::updateDamiaoSweepSpanDeg,
                onDamiaoToggleSweep = viewModel::toggleDamiaoSweep,
                onDamiaoStop = viewModel::stopDamiaoMotion,
                onStopHeld = viewModel::stopHeld,
                onMultiTouchConflict = viewModel::onMultiTouchConflict,
                onMaxVChange = viewModel::updateMaxV,
                onMaxWChange = viewModel::updateMaxW,
                onToggleReduceMotion = viewModel::setReduceMotion,
                modifier = sizing
            )
        }

        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            if (maxWidth >= 720.dp || (maxWidth >= 640.dp && maxWidth > maxHeight)) {
                // Keep the entire right pane available for paging on short landscape displays.
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).fillMaxHeight().padding(bottom = 8.dp)) {
                        header()
                        preview(if (state.show3dPreview) Modifier.weight(1f) else Modifier)
                    }
                    controls(Modifier.weight(1f).padding(top = 8.dp, bottom = 8.dp, end = 12.dp))
                }
            } else {
                // Reserve space for all four direction keys on short phones.
                val previewShare = if (maxHeight < 700.dp) 0.25f else 0.34f
                Column(
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxSize().padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    header()
                    preview(if (state.show3dPreview) Modifier.weight(previewShare) else Modifier)
                    controls(Modifier.weight(1f - previewShare).padding(horizontal = 12.dp))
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

    if (state.showUpdateDialog) {
        AppUpdateDialog(
            currentVersionName = state.currentVersionName,
            updateState = state.updateCheckState,
            fallbackReleasesUrl = viewModel.fallbackReleasesUrl,
            onCheckAgain = { viewModel.checkForUpdates(openDialog = true) },
            onOpenReleaseUrl = { url ->
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    context.startActivity(intent)
                } catch (_: Exception) {
                    viewModel.setInfo("无法打开浏览器", isError = true)
                }
            },
            onDismiss = viewModel::dismissUpdateDialog
        )
    }
}
