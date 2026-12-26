package com.tools3000.android.feature.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tools3000.android.BuildConfig
import com.tools3000.android.data.HashUtils
import com.tools3000.android.data.StorageSummary
import com.tools3000.android.data.db.PairedDeviceEntity
import com.tools3000.android.data.prefs.UserSettings
import com.tools3000.android.feature.update.AppUpdater
import com.tools3000.android.feature.update.GithubReleaseInfo
import com.tools3000.android.feature.update.UpdateUiState
import com.tools3000.android.sync.ChannelKind
import com.tools3000.android.sync.ConnectionState
import java.io.File
import com.tools3000.android.theme.AccentPreset
import com.tools3000.android.theme.CodeBadge
import com.tools3000.android.theme.SectionHeader
import com.tools3000.android.theme.SurfaceMaterial
import com.tools3000.android.theme.TabularNumberStyle
import com.tools3000.android.theme.ThemeMode
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme
import java.util.UUID

@Composable
fun SettingsScreen(
    settings: UserSettings,
    devices: List<PairedDeviceEntity>,
    connectionState: ConnectionState,
    updateState: UpdateUiState,
    outboxCount: Int,
    storageSummary: StorageSummary,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetMaterial: (SurfaceMaterial) -> Unit,
    onSetAccent: (AccentPreset) -> Unit,
    onSetLanSyncEnabled: (Boolean) -> Unit,
    onSetNotifyOnReceive: (Boolean) -> Unit,
    onReconnect: () -> Unit,
    activeDeviceId: String,
    onSelectActiveDevice: (String) -> Unit,
    onAddDevice: (PairedDeviceEntity) -> Unit,
    onUpdateDeviceEndpoints: (deviceId: String, lanHost: String, vpnHost: String, port: Int) -> Unit,
    onRemoveDevice: (String) -> Unit,
    onClearOutbox: () -> Unit,
    onRefreshStorage: () -> Unit,
    onClearAppCaches: () -> Unit,
    onClearReceivedFiles: (olderThanDays: Int?) -> Unit,
    onOpenQrScan: () -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (GithubReleaseInfo) -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallUpdate: (File) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = ToolsTheme.colors
    var showAddDevice by remember { mutableStateOf(false) }
    var editingDevice by remember { mutableStateOf<PairedDeviceEntity?>(null) }
    var pendingClearReceivedDays by remember { mutableStateOf<Int?>(null) }
    var showClearReceivedConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        onRefreshStorage()
    }
    val powerManager = remember(context) {
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    }
    var ignoringBatteryOpt by remember {
        mutableStateOf(powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: true)
    }
    DisposableEffect(lifecycleOwner, powerManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ignoringBatteryOpt = powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        onSetLanSyncEnabled(true)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
    ) {
        item {
            SectionHeader(title = "已配对电脑")
            Spacer(modifier = Modifier.height(6.dp))
            ToolsCard {
                if (devices.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Computer,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("尚未配对桌面端 Tools3000", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "支持局域网 mDNS 自动发现（如 192.168.3.*）与 OpenVPN 地址自动回落；桌面端同步网关将在 M2 接入。",
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                } else {
                    val validDeviceCount = devices.count { it.protectedSecret.isNotBlank() }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        devices.forEach { dev ->
                            val isTarget = validDeviceCount >= 2 &&
                                dev.protectedSecret.isNotBlank() &&
                                dev.deviceId == activeDeviceId
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.secondaryBg, RoundedCornerShape(10.dp))
                                    .border(
                                        1.dp,
                                        if (isTarget) colors.accent.copy(alpha = 0.55f) else colors.borderHairline,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .padding(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(dev.name, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                                        if (isTarget) {
                                            CodeBadge(text = "当前目标", color = colors.accent)
                                        }
                                    }
                                    val connectedHere = connectionState as? ConnectionState.Connected
                                    if (connectedHere != null && connectedHere.deviceId == dev.deviceId) {
                                        CodeBadge(
                                            text = "${connectedHere.channel.label}在线",
                                            color = if (connectedHere.channel == ChannelKind.LAN) colors.success else colors.accent,
                                        )
                                    } else if (dev.protectedSecret.isBlank()) {
                                        CodeBadge(text = "待扫码配对", color = colors.warning)
                                    } else {
                                        CodeBadge(text = "离线")
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (dev.lanHost.isBlank()) {
                                        "局域网：未配置"
                                    } else if (dev.lanHost.contains(':')) {
                                        "局域网：${dev.lanHost}"
                                    } else {
                                        "局域网：${dev.lanHost}:${dev.port}"
                                    },
                                    color = colors.textSecondary,
                                    style = TabularNumberStyle,
                                )
                                if (dev.vpnHost.isNotBlank()) {
                                    Text(
                                        text = if (dev.vpnHost.contains(':')) {
                                            "OpenVPN：${dev.vpnHost}"
                                        } else {
                                            "OpenVPN：${dev.vpnHost}:${dev.port}"
                                        },
                                        color = colors.textSecondary,
                                        style = TabularNumberStyle,
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (validDeviceCount >= 2 && dev.protectedSecret.isNotBlank() && !isTarget) {
                                        ToolsActionChip(
                                            icon = Icons.Outlined.Computer,
                                            label = "设为当前目标",
                                            tint = colors.accent,
                                            onClick = { onSelectActiveDevice(dev.deviceId) },
                                        )
                                    }
                                    ToolsActionChip(
                                        icon = Icons.Outlined.Edit,
                                        label = "编辑地址",
                                        tint = colors.accent,
                                        onClick = { editingDevice = dev },
                                    )
                                    ToolsActionChip(
                                        icon = Icons.Outlined.DeleteOutline,
                                        label = "移除设备",
                                        tint = colors.danger,
                                        onClick = { onRemoveDevice(dev.deviceId) },
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onOpenQrScan,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                    ) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("扫码配对", color = colors.onAccent)
                    }
                    OutlinedButton(
                        onClick = { showAddDevice = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("手动添加", color = colors.textPrimary)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    ToolsPill(
                        label = "立即重连 / 扫描",
                        selected = true,
                        onClick = onReconnect,
                    )
                    ToolsPill(
                        label = if (settings.lanSyncEnabled) "后台同步：开" else "后台同步：关",
                        selected = settings.lanSyncEnabled,
                        onClick = {
                            if (!settings.lanSyncEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onSetLanSyncEnabled(!settings.lanSyncEnabled)
                            }
                        },
                    )
                    ToolsPill(
                        label = if (settings.notifyOnReceive) "收信通知：开" else "收信通知：关",
                        selected = settings.notifyOnReceive,
                        onClick = { onSetNotifyOnReceive(!settings.notifyOnReceive) },
                    )
                    ToolsPill(
                        label = if (ignoringBatteryOpt) "后台保活：已放行" else "电池白名单：未放行",
                        selected = ignoringBatteryOpt,
                        accentColor = if (ignoringBatteryOpt) colors.success else colors.warning,
                        onClick = {
                            val reqIntent = Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}"),
                            )
                            val opened = runCatching { context.startActivity(reqIntent) }.isSuccess
                            if (!opened) {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                }
                            }
                        },
                    )
                }
                if (!ignoringBatteryOpt) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "默认采用零功耗省电模式：息屏不主动唤醒，亮屏或切回应用时自动秒连并补齐剪贴板；如需防后台被杀可放行电池优化。",
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        item {
            SectionHeader(title = "离线发送队列")
            Spacer(modifier = Modifier.height(6.dp))
            ToolsCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("待补推条目", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (outboxCount == 0) "队列为空" else "共 $outboxCount 条记录等待连接桌面端后自动同步",
                            color = colors.textMuted,
                            style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                        )
                    }
                    if (outboxCount > 0) {
                        ToolsPill(label = "清空队列", accentColor = colors.danger, onClick = onClearOutbox)
                    }
                }
            }
        }

        item {
            SectionHeader(title = "存储空间与清理")
            Spacer(modifier = Modifier.height(6.dp))
            ToolsCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("本地总占用", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        CodeBadge(
                            text = HashUtils.formatBytes(storageSummary.totalBytes),
                            color = if (storageSummary.totalBytes > 0L) colors.accent else colors.textMuted,
                        )
                    }
                    ToolsPill(label = "刷新", onClick = onRefreshStorage)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "已接收图片：${storageSummary.receivedImageCount} 张 · ${HashUtils.formatBytes(storageSummary.receivedImageBytes)}",
                        color = colors.textSecondary,
                        style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                    )
                    Text(
                        text = "已接收文件：${storageSummary.receivedFileCount} 个 · ${HashUtils.formatBytes(storageSummary.receivedFileBytes)}",
                        color = colors.textSecondary,
                        style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                    )
                    Text(
                        text = "安装包与临时缓存：${HashUtils.formatBytes(storageSummary.cacheTotalBytes)}",
                        color = colors.textSecondary,
                        style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    ToolsPill(
                        label = "清理缓存",
                        selected = storageSummary.cacheTotalBytes > 0L,
                        onClick = onClearAppCaches,
                    )
                    ToolsPill(
                        label = "清理 7 天前文件",
                        onClick = {
                            pendingClearReceivedDays = 7
                            showClearReceivedConfirm = true
                        },
                    )
                    ToolsPill(
                        label = "清空已接收文件",
                        accentColor = colors.danger,
                        onClick = {
                            pendingClearReceivedDays = null
                            showClearReceivedConfirm = true
                        },
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "仅清理 Tools3000 接收目录（Pictures/Tools3000、Download/Tools3000）与应用缓存，绝不删除手机原有文件。",
                    color = colors.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        item {
            SectionHeader(title = "外观与表面材质")
            Spacer(modifier = Modifier.height(6.dp))
            ToolsCard {
                Text("明暗模式", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        ToolsPill(
                            label = mode.label,
                            selected = settings.themeMode == mode,
                            onClick = { onSetThemeMode(mode) },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text("表面材质（对齐 Tools3000 桌面端）", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SurfaceMaterial.entries.forEach { mat ->
                        val selected = settings.material == mat
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) colors.accentContainer else colors.secondaryBg)
                                .border(
                                    1.dp,
                                    if (selected) colors.accent.copy(alpha = 0.6f) else colors.borderHairline,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable { onSetMaterial(mat) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mat.label, color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(mat.desc, color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                            }
                            if (selected) {
                                Icon(Icons.Outlined.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text("强调色（6 款宝石色盘）", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    AccentPreset.entries.forEach { preset ->
                        val swatch = if (colors.isDark) preset.dark else preset.light
                        val selected = settings.accentPreset == preset
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSetAccent(preset) }
                                .padding(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .background(swatch, CircleShape)
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) colors.textPrimary else colors.borderHairline,
                                        shape = CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(Icons.Outlined.Check, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(15.dp))
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = preset.label.take(2),
                                color = if (selected) colors.textPrimary else colors.textMuted,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(title = "应用更新与隐私")
            Spacer(modifier = Modifier.height(6.dp))
            ToolsCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tools3000-Android", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        Text(AppUpdater.REPO_FULL_NAME, color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                    }
                    CodeBadge(text = "v${BuildConfig.VERSION_NAME}")
                }

                Spacer(modifier = Modifier.height(10.dp))

                when (updateState) {
                    UpdateUiState.Idle -> Unit
                    UpdateUiState.Checking -> {
                        Text("正在从 GitHub Releases 检查更新...", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    UpdateUiState.UpToDate -> {
                        CodeBadge(text = "已是最新版本", color = colors.success)
                    }
                    UpdateUiState.NoRelease -> {
                        Text(
                            text = "GitHub 仓库暂未发布 Release，发版后可在此直接拉取 APK 更新。",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    is UpdateUiState.Available -> {
                        val info = updateState.info
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.secondaryBg, RoundedCornerShape(10.dp))
                                .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("发现新版本 ${info.tagName}", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                                if (info.apkSizeBytes > 0) {
                                    CodeBadge(text = HashUtils.formatBytes(info.apkSizeBytes), color = colors.accent)
                                }
                            }
                            if (info.body.isNotBlank()) {
                                Text(info.body.take(240), color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onDownloadUpdate(info) },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                                ) {
                                    Text("下载并安装", color = colors.onAccent)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val url = info.htmlUrl.ifBlank { AppUpdater.RELEASES_PAGE_URL }
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text("浏览器查看", color = colors.textPrimary)
                                }
                            }
                        }
                    }
                    is UpdateUiState.Downloading -> {
                        val total = updateState.totalBytes
                        val read = updateState.bytesRead
                        val progress = if (total > 0L) (read.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "正在下载 ${updateState.info.tagName}（${HashUtils.formatBytes(read)}${if (total > 0L) " / ${HashUtils.formatBytes(total)}" else ""}）",
                                color = colors.textSecondary,
                                style = TabularNumberStyle,
                            )
                            if (total > 0L) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = colors.accent,
                                    trackColor = colors.borderHairline,
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = colors.accent,
                                    trackColor = colors.borderHairline,
                                )
                            }
                            ToolsPill(label = "取消下载", accentColor = colors.danger, onClick = onCancelUpdateDownload)
                        }
                    }
                    is UpdateUiState.ReadyToInstall -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (updateState.needsInstallPermission) {
                                    "${updateState.info.tagName} 已下载完成，请先允许「安装未知应用」后点击安装。"
                                } else {
                                    "${updateState.info.tagName} 已下载完成并通过校验，可以安装。"
                                },
                                color = colors.success,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Button(
                                onClick = { onInstallUpdate(updateState.apkFile) },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                            ) {
                                Text(if (updateState.needsInstallPermission) "授权并安装" else "立即安装", color = colors.onAccent)
                            }
                        }
                    }
                    is UpdateUiState.Error -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(updateState.message, color = colors.danger, style = MaterialTheme.typography.bodySmall)
                            updateState.fallbackUrl?.let { url ->
                                ToolsPill(
                                    label = "打开 GitHub Releases",
                                    onClick = {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                    },
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolsPill(
                        label = if (updateState is UpdateUiState.Checking) "检查中..." else "检查更新",
                        selected = true,
                        onClick = onCheckUpdate,
                    )
                    ToolsPill(
                        label = "Releases 页面",
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.RELEASES_PAGE_URL)))
                            }
                        },
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Outlined.Shield, contentDescription = null, tint = colors.success, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "默认零第三方云服务依赖。手机密码库与电脑密码库相互独立并本地加密存储，默认不自动上传；仅在显式开启「自动备份到电脑」时通过局域网加密信道备份至已配对电脑。",
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }

    if (showAddDevice) {
        var name by remember { mutableStateOf("WORK-PC") }
        var lanHost by remember { mutableStateOf("192.168.3.") }
        var vpnHost by remember { mutableStateOf("") }
        var portText by remember { mutableStateOf(settings.defaultPort.toString()) }
        AlertDialog(
            onDismissRequest = { showAddDevice = false },
            containerColor = colors.cardBg,
            title = { Text("手动添加电脑", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("设备名") }, singleLine = true)
                    OutlinedTextField(value = lanHost, onValueChange = { lanHost = it }, label = { Text("局域网 IP（如 192.168.3.52）") }, singleLine = true)
                    OutlinedTextField(value = vpnHost, onValueChange = { vpnHost = it }, label = { Text("OpenVPN IP（可选）") }, singleLine = true)
                    OutlinedTextField(value = portText, onValueChange = { portText = it }, label = { Text("端口") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val port = portText.toIntOrNull()?.coerceIn(1024, 65535) ?: 18300
                        onAddDevice(
                            PairedDeviceEntity(
                                deviceId = "manual-${UUID.randomUUID()}",
                                name = name.trim().ifBlank { "WORK-PC" },
                                lanHost = lanHost.trim(),
                                vpnHost = vpnHost.trim(),
                                port = port,
                                lastSeenMs = System.currentTimeMillis(),
                            ),
                        )
                        showAddDevice = false
                    },
                ) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDevice = false }) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }

    editingDevice?.let { dev ->
        var lanHost by remember(dev.deviceId) { mutableStateOf(dev.lanHost) }
        var vpnHost by remember(dev.deviceId) { mutableStateOf(dev.vpnHost) }
        var portText by remember(dev.deviceId) { mutableStateOf(dev.port.toString()) }
        AlertDialog(
            onDismissRequest = { editingDevice = null },
            containerColor = colors.cardBg,
            title = { Text("编辑连接地址 · ${dev.name}", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = lanHost,
                        onValueChange = { lanHost = it },
                        label = { Text("局域网 IP（如 192.168.3.2）") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = vpnHost,
                        onValueChange = { vpnHost = it },
                        label = { Text("OpenVPN / 转发地址（如 10.10.0.52）") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it },
                        label = { Text("默认端口") },
                        singleLine = true,
                    )
                    Text(
                        text = "仅更新连接地址并保留已有配对密钥，保存后将立即重连；也支持直接填写 IP:端口。",
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val port = portText.toIntOrNull()?.coerceIn(1024, 65535) ?: dev.port
                        onUpdateDeviceEndpoints(dev.deviceId, lanHost.trim(), vpnHost.trim(), port)
                        editingDevice = null
                    },
                ) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingDevice = null }) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }

    if (showClearReceivedConfirm) {
        val days = pendingClearReceivedDays
        AlertDialog(
            onDismissRequest = { showClearReceivedConfirm = false },
            containerColor = colors.cardBg,
            title = {
                Text(
                    text = if (days != null) "清理 $days 天前的接收文件" else "清空全部已接收文件",
                    color = colors.textPrimary,
                )
            },
            text = {
                Text(
                    text = if (days != null) {
                        "将删除 Tools3000 接收目录中修改时间超过 $days 天的图片/文件及对应接收记录，不影响手机原有文件。"
                    } else {
                        "将删除 Tools3000 接收目录（Pictures/Tools3000、Download/Tools3000）中的全部图片/文件及对应接收记录，操作不可恢复。"
                    },
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearReceivedConfirm = false
                        onClearReceivedFiles(days)
                    },
                ) {
                    Text("确认清理", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearReceivedConfirm = false }) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }
}
