package com.example.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BleDeviceItem
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.TelemetryNumberSmall

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BleScannerBottomSheet(
    scanAll: Boolean,
    scanning: Boolean,
    devices: List<BleDeviceItem>,
    scanError: String?,
    onToggleScanAll: (Boolean) -> Unit,
    onRescan: () -> Unit,
    onSelectDevice: (BleDeviceItem) -> Unit,
    onDismiss: () -> Unit
) {
    val feedback = rememberControlFeedback()
    val calm = LocalReducedMotion.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.testTag("ble_scanner_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (scanning && calm) "正在扫描蓝牙设备" else "选择蓝牙底盘",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    if (scanning && !calm) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
                Row {
                    IconButton(
                        onClick = { feedback.tap(); onRescan() },
                        modifier = Modifier.testTag("ble_rescan_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_rescan_ble)
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("ble_close_sheet_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close_sheet)
                        )
                    }
                }
            }

            ChoiceRow {
                ControlChoice(
                    label = "C50C / JDY",
                    selected = !scanAll,
                    onSelect = { onToggleScanAll(false) },
                    modifier = Modifier.testTag("ble_filter_c50c_button")
                )
                ControlChoice(
                    label = "全部蓝牙设备",
                    selected = scanAll,
                    onSelect = { onToggleScanAll(true) },
                    modifier = Modifier.testTag("ble_filter_all_button")
                )
            }

            if (scanError != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = scanError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.testTag("ble_scan_error").padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }

            if (devices.isEmpty() && scanError == null) {
                Surface(
                    shape = PanelShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BluetoothSearching,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = if (scanning) "正在扫描附近蓝牙设备..." else "未发现可连接设备",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = if (scanAll) {
                                "请确认底盘已通电且未被其他手机占用"
                            } else {
                                "筛选 FFE0 服务与 JDY 前缀设备，可切换到“全部蓝牙设备”查看"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    itemsIndexed(devices, key = { _, item -> item.address }) { index, item ->
                        BleDeviceRow(
                            item = item,
                            shape = groupedShape(index, devices.size),
                            onClick = { feedback.tap(); onSelectDevice(item) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BleDeviceRow(
    item: BleDeviceItem,
    shape: RoundedCornerShape,
    onClick: () -> Unit
) {
    val source = remember(item.address) { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = shape,
        color = colors.surfaceContainer,
        interactionSource = source,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("ble_device_${item.address}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Rounded.Bluetooth, null, tint = colors.primary, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.name.ifBlank { "未命名设备" },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(item.address, style = TelemetryNumberSmall, color = colors.onSurfaceVariant)
                Text(
                    text = if (item.isLikelyC50c) "底盘候选 · ${item.rssi} dBm" else "${item.rssi} dBm",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            StateMark(
                source = source,
                icon = Icons.Rounded.ChevronRight,
                background = if (item.isLikelyC50c) colors.primary else colors.surfaceContainerHighest,
                foreground = if (item.isLikelyC50c) colors.onPrimary else colors.onSurfaceVariant
            )
        }
    }
}
