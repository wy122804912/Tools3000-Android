package com.tools3000.android.feature.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ScreenshotMonitor
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tools3000.android.sync.ChannelKind
import com.tools3000.android.sync.ConnectionState
import com.tools3000.android.sync.RemoteAction
import com.tools3000.android.theme.CodeBadge
import com.tools3000.android.theme.SectionHeader
import com.tools3000.android.theme.TabularNumberStyle
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme

@Composable
fun RemoteControlScreen(
    connectionState: ConnectionState,
    onSendAction: (RemoteAction) -> Unit,
    onReconnect: () -> Unit,
    onOpenTransfer: () -> Unit,
) {
    val colors = ToolsTheme.colors
    val haptic = LocalHapticFeedback.current
    val connected = connectionState as? ConnectionState.Connected
    val isOnline = connected != null
    var showLockConfirm by remember { mutableStateOf(false) }

    fun trigger(action: RemoteAction) {
        if (!isOnline) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (action == RemoteAction.LOCK_SCREEN) {
            showLockConfirm = true
        } else {
            onSendAction(action)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(modifier = Modifier.height(2.dp))

        ToolsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(
                                (if (isOnline) colors.accent else colors.textMuted)
                                    .copy(alpha = if (colors.isDark) 0.22f else 0.12f),
                                RoundedCornerShape(10.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Computer,
                            contentDescription = null,
                            tint = if (isOnline) colors.accent else colors.textMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when (connectionState) {
                                is ConnectionState.Connected -> connectionState.deviceName
                                is ConnectionState.Connecting -> "正在连接 ${connectionState.deviceName}"
                                is ConnectionState.Disconnected -> connectionState.deviceName
                                ConnectionState.Unpaired -> "尚未配对电脑"
                            },
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = when (connectionState) {
                                is ConnectionState.Connected -> "${connectionState.channel.label} · ${connectionState.host}:${connectionState.port}"
                                is ConnectionState.Connecting -> "正在建立加密通道..."
                                is ConnectionState.Disconnected -> "当前离线，遥控指令不会入队"
                                ConnectionState.Unpaired -> "请先在「设备」页扫码配对桌面端"
                            },
                            color = colors.textMuted,
                            style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (connected != null) {
                    CodeBadge(
                        text = "${connected.channel.label}在线",
                        color = if (connected.channel == ChannelKind.LAN) colors.success else colors.accent,
                    )
                } else {
                    ToolsPill(
                        label = "重连",
                        icon = Icons.Outlined.Refresh,
                        selected = true,
                        onClick = onReconnect,
                    )
                }
            }
        }

        SectionHeader(title = "媒体与音量")
        ToolsCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RemoteActionTile(
                        icon = Icons.Outlined.SkipPrevious,
                        label = "上一曲",
                        enabled = isOnline,
                        modifier = Modifier.weight(1f),
                        onClick = { trigger(RemoteAction.MEDIA_PREV) },
                    )
                    RemoteActionTile(
                        icon = Icons.Outlined.PlayArrow,
                        label = "播放 / 暂停",
                        enabled = isOnline,
                        highlighted = true,
                        modifier = Modifier.weight(1.25f),
                        onClick = { trigger(RemoteAction.MEDIA_PLAY_PAUSE) },
                    )
                    RemoteActionTile(
                        icon = Icons.Outlined.SkipNext,
                        label = "下一曲",
                        enabled = isOnline,
                        modifier = Modifier.weight(1f),
                        onClick = { trigger(RemoteAction.MEDIA_NEXT) },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RemoteActionTile(
                        icon = Icons.AutoMirrored.Outlined.VolumeDown,
                        label = "音量 -",
                        enabled = isOnline,
                        modifier = Modifier.weight(1f),
                        onClick = { trigger(RemoteAction.VOLUME_DOWN) },
                    )
                    RemoteActionTile(
                        icon = Icons.AutoMirrored.Outlined.VolumeOff,
                        label = "静音",
                        enabled = isOnline,
                        modifier = Modifier.weight(1f),
                        onClick = { trigger(RemoteAction.VOLUME_MUTE) },
                    )
                    RemoteActionTile(
                        icon = Icons.AutoMirrored.Outlined.VolumeUp,
                        label = "音量 +",
                        enabled = isOnline,
                        modifier = Modifier.weight(1f),
                        onClick = { trigger(RemoteAction.VOLUME_UP) },
                    )
                }
            }
        }

        SectionHeader(title = "演示与翻页")
        ToolsCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RemoteActionTile(
                        icon = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        label = "上一页",
                        subtitle = "PageUp",
                        enabled = isOnline,
                        tall = true,
                        modifier = Modifier.weight(1f),
                        onClick = { trigger(RemoteAction.SLIDE_PREV) },
                    )
                    RemoteActionTile(
                        icon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        label = "下一页",
                        subtitle = "PageDown",
                        enabled = isOnline,
                        highlighted = true,
                        tall = true,
                        modifier = Modifier.weight(1f),
                        onClick = { trigger(RemoteAction.SLIDE_NEXT) },
                    )
                }
                RemoteActionTile(
                    icon = Icons.Outlined.CloseFullscreen,
                    label = "退出全屏（Esc）",
                    enabled = isOnline,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { trigger(RemoteAction.ESC) },
                )
            }
        }

        SectionHeader(
            title = "快捷动作",
            trailing = {
                ToolsPill(
                    label = "查看互传",
                    icon = Icons.Outlined.SwapHoriz,
                    onClick = onOpenTransfer,
                )
            },
        )
        ToolsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RemoteActionTile(
                    icon = Icons.Outlined.ScreenshotMonitor,
                    label = "截取电脑屏幕",
                    subtitle = "自动传回互传页",
                    enabled = isOnline,
                    highlighted = true,
                    tall = true,
                    modifier = Modifier.weight(1f),
                    onClick = { trigger(RemoteAction.SCREENSHOT_TO_PHONE) },
                )
                RemoteActionTile(
                    icon = Icons.Outlined.Lock,
                    label = "锁定电脑",
                    subtitle = "需二次确认",
                    enabled = isOnline,
                    tint = colors.danger,
                    tall = true,
                    modifier = Modifier.weight(1f),
                    onClick = { trigger(RemoteAction.LOCK_SCREEN) },
                )
            }
        }

        Text(
            text = "安全边界：仅开放 11 项白名单固定动作，不支持远程执行任意命令；离线时指令不会进入待发送队列，避免重连后误触发。",
            color = colors.textMuted,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 2.dp),
        )

        Spacer(modifier = Modifier.height(20.dp))
    }

    if (showLockConfirm) {
        val targetName = connected?.deviceName ?: "目标电脑"
        AlertDialog(
            onDismissRequest = { showLockConfirm = false },
            containerColor = colors.cardBg,
            title = { Text("确认锁定电脑", color = colors.textPrimary) },
            text = {
                Text(
                    text = "即将锁定「$targetName」的 Windows 会话，锁定后需在电脑上输入密码或 PIN 解锁。",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLockConfirm = false
                        onSendAction(RemoteAction.LOCK_SCREEN)
                    },
                ) {
                    Text("确认锁屏", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLockConfirm = false }) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun RemoteActionTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    tall: Boolean = false,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    val colors = ToolsTheme.colors
    val effectiveTint = tint ?: if (highlighted) colors.accent else colors.textPrimary
    val bg = when {
        tint != null -> tint.copy(alpha = if (colors.isDark) 0.16f else 0.09f)
        highlighted -> colors.accent.copy(alpha = if (colors.isDark) 0.20f else 0.10f)
        else -> colors.secondaryBg
    }
    val border = when {
        tint != null -> tint.copy(alpha = 0.45f)
        highlighted -> colors.accent.copy(alpha = 0.45f)
        else -> colors.borderHairline
    }
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = if (tall) 16.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = effectiveTint,
            modifier = Modifier.size(if (tall) 26.dp else 22.dp),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = effectiveTint,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = colors.textMuted,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
