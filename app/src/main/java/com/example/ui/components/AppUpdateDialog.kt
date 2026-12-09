package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.UpdateCheckState
import com.example.ui.theme.LocalSemanticStatusColors
import com.example.ui.theme.TelemetryNumberSmall
import java.util.Locale

@Composable
fun AppUpdateDialog(
    currentVersionName: String,
    updateState: UpdateCheckState,
    fallbackReleasesUrl: String,
    onCheckAgain: () -> Unit,
    onOpenReleaseUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = LocalSemanticStatusColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("app_update_dialog"),
        shape = RoundedCornerShape(24.dp),
        icon = {
            Icon(
                imageVector = when (updateState) {
                    is UpdateCheckState.Ready -> if (updateState.release.hasUpdate) {
                        Icons.Rounded.SystemUpdate
                    } else {
                        Icons.Rounded.CheckCircleOutline
                    }
                    is UpdateCheckState.Error -> Icons.Rounded.ErrorOutline
                    else -> Icons.Rounded.SystemUpdate
                },
                contentDescription = null,
                tint = when (updateState) {
                    is UpdateCheckState.Ready -> if (updateState.release.hasUpdate) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        semantic.online
                    }
                    is UpdateCheckState.Error -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                }
            )
        },
        title = {
            Text(
                text = when (updateState) {
                    is UpdateCheckState.Checking -> "正在检查更新"
                    is UpdateCheckState.Ready -> if (updateState.release.hasUpdate) "发现新版本" else "已是最新版本"
                    is UpdateCheckState.Error -> "检查更新失败"
                    UpdateCheckState.Idle -> "应用更新"
                },
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "当前版本",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "v$currentVersionName",
                            style = TelemetryNumberSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                when (updateState) {
                    UpdateCheckState.Idle, UpdateCheckState.Checking -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "正在从 GitHub Releases 获取版本信息...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    is UpdateCheckState.Error -> {
                        Text(
                            text = updateState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    is UpdateCheckState.Ready -> {
                        val release = updateState.release
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = release.tagName,
                                        style = TelemetryNumberSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (release.publishedAt.isNotBlank()) {
                                        Text(
                                            text = release.publishedAt,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                if (release.apkAssetName != null) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        val sizeLabel = release.apkSizeBytes?.let { formatBytes(it) }
                                        Text(
                                            text = if (sizeLabel != null) {
                                                "${release.apkAssetName} · $sizeLabel"
                                            } else {
                                                release.apkAssetName
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 160.dp)
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = release.notes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (release.hasUpdate) {
                            Text(
                                text = "点击下方按钮将在系统浏览器打开 GitHub Release 页面下载新版 APK，下载完成后点击通知即可覆盖安装。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (updateState) {
                is UpdateCheckState.Ready -> {
                    Button(
                        onClick = { onOpenReleaseUrl(updateState.release.releasePageUrl) },
                        modifier = Modifier.testTag("open_release_download_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (updateState.release.hasUpdate) "前往下载更新" else "查看 Release")
                    }
                }
                is UpdateCheckState.Error -> {
                    Button(
                        onClick = onCheckAgain,
                        modifier = Modifier.testTag("retry_update_check_button")
                    ) {
                        Text("重试")
                    }
                }
                else -> Unit
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (updateState is UpdateCheckState.Error) {
                    TextButton(
                        onClick = { onOpenReleaseUrl(fallbackReleasesUrl) },
                        modifier = Modifier.testTag("fallback_open_releases_button")
                    ) {
                        Text("打开页面")
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("dismiss_update_dialog_button")
                ) {
                    Text("关闭")
                }
            }
        }
    )
}

private fun formatBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}
