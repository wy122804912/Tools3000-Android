package com.tools3000.android

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tools3000.android.data.AndroidClipboardHelper
import com.tools3000.android.data.AppRepository
import com.tools3000.android.data.HashUtils
import com.tools3000.android.data.StorageSummary
import com.tools3000.android.feature.qr.ParsedQrPayload
import com.tools3000.android.feature.update.AppUpdater
import com.tools3000.android.feature.update.InstallLaunchResult
import com.tools3000.android.service.SyncForegroundService
import com.tools3000.android.sync.ChannelKind
import com.tools3000.android.sync.ConnectionState
import com.tools3000.android.sync.SyncEngine
import com.tools3000.android.feature.clipboard.ClipboardScreen
import com.tools3000.android.feature.devtools.CodecToolScreen
import com.tools3000.android.feature.devtools.JsonToolScreen
import com.tools3000.android.feature.devtools.TimestampToolScreen
import com.tools3000.android.feature.devtools.ToolRoute
import com.tools3000.android.feature.devtools.ToolboxHubScreen
import com.tools3000.android.feature.ocr.OcrToolScreen
import com.tools3000.android.feature.qr.QrToolScreen
import com.tools3000.android.feature.settings.SettingsScreen
import com.tools3000.android.feature.transfer.TransferScreen
import com.tools3000.android.theme.StatusCapsule
import com.tools3000.android.theme.ToolsTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class MainTab(val label: String, val icon: ImageVector) {
    CLIPBOARD("剪贴板", Icons.Outlined.ContentPaste),
    TRANSFER("互传", Icons.Outlined.SwapHoriz),
    TOOLBOX("工具箱", Icons.Outlined.Build),
    SETTINGS("设备", Icons.Outlined.Settings),
}

data class SharedIncoming(
    val text: String? = null,
    val uris: List<Uri> = emptyList(),
)

@Composable
fun ToolsAppShell(
    repository: AppRepository,
    syncEngine: SyncEngine,
    appUpdater: AppUpdater,
    sharedIncoming: SharedIncoming?,
    onConsumeShared: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = ToolsTheme.colors

    val settings by repository.settings.collectAsState(initial = com.tools3000.android.data.prefs.UserSettings())
    val clipboardItems by repository.clipboardItems.collectAsState(initial = emptyList())
    val transfers by repository.transfers.collectAsState(initial = emptyList())
    val devices by repository.pairedDevices.collectAsState(initial = emptyList())
    val outboxCount by repository.outboxCount.collectAsState(initial = 0)
    val connectionState by syncEngine.connectionState.collectAsState()
    val updateState by appUpdater.state.collectAsState()
    val transferProgress by syncEngine.transferProgress.collectAsState()

    var currentTab by remember { mutableStateOf(MainTab.CLIPBOARD) }
    var activeTool by remember { mutableStateOf<ToolRoute?>(null) }
    var toolSeedText by remember { mutableStateOf("") }
    var pendingOcrUri by remember { mutableStateOf<Uri?>(null) }
    var storageSummary by remember { mutableStateOf(StorageSummary()) }

    fun refreshStorage() {
        scope.launch {
            storageSummary = repository.scanStorage()
        }
    }

    LaunchedEffect(currentTab, transfers.size) {
        if (currentTab == MainTab.TRANSFER || currentTab == MainTab.SETTINGS) {
            storageSummary = repository.scanStorage()
        }
    }

    BackHandler(enabled = activeTool != null) {
        activeTool = null
    }

    val hasPairedDevice = devices.any { it.protectedSecret.isNotBlank() }
    LaunchedEffect(hasPairedDevice, settings.lanSyncEnabled) {
        if (hasPairedDevice) {
            val persistedEnabled = repository.settings.first().lanSyncEnabled
            if (persistedEnabled) {
                SyncForegroundService.start(context)
                syncEngine.start()
            }
        }
    }

    LaunchedEffect(sharedIncoming) {
        val incoming = sharedIncoming ?: return@LaunchedEffect
        if (!incoming.text.isNullOrBlank()) {
            val sent = syncEngine.sendClipboardText(incoming.text, sourceDevice = "系统分享")
            currentTab = MainTab.CLIPBOARD
            activeTool = null
            Toast.makeText(
                context,
                if (sent) "已实时发送分享文本到电脑" else "已收录分享文本并加入待同步队列",
                Toast.LENGTH_SHORT,
            ).show()
        } else if (incoming.uris.isNotEmpty()) {
            incoming.uris.forEach { uri -> repository.queueOutgoingUri(uri) }
            syncEngine.triggerUploadPending()
            currentTab = MainTab.TRANSFER
            activeTool = null
            Toast.makeText(context, "已加入 ${incoming.uris.size} 个文件并开始传输", Toast.LENGTH_SHORT).show()
        }
        onConsumeShared()
    }

    fun sendTextToPc(text: String) {
        if (text.isBlank()) return
        scope.launch {
            val sent = syncEngine.sendClipboardText(text, sourceDevice = "本机")
            Toast.makeText(
                context,
                if (sent) "已实时发送到电脑" else "已加入待同步队列（连接电脑后自动发送）",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val topTitle = when (activeTool) {
        ToolRoute.JSON -> "JSON 工坊"
        ToolRoute.CODEC -> "编解码 / 哈希"
        ToolRoute.TIMESTAMP -> "时间戳转换"
        ToolRoute.QR_GENERATE -> "生成二维码"
        ToolRoute.QR_SCAN -> "扫码识别"
        ToolRoute.OCR -> "拍照 OCR"
        null -> when (currentTab) {
            MainTab.CLIPBOARD -> "剪贴板"
            MainTab.TRANSFER -> "文件与图片互传"
            MainTab.TOOLBOX -> "工具箱"
            MainTab.SETTINGS -> "设备与设置"
        }
    }

    val statusLabel = when (val st = connectionState) {
        is ConnectionState.Connected -> if (outboxCount > 0) "${st.channel.label} · 队列($outboxCount)" else "${st.channel.label} · ${st.host}"
        is ConnectionState.Connecting -> "连接中..."
        is ConnectionState.Disconnected -> if (outboxCount > 0) "离线队列 ($outboxCount)" else "未连接"
        ConnectionState.Unpaired -> if (outboxCount > 0) "离线队列 ($outboxCount)" else "未配对"
    }
    val statusDotColor = when (val st = connectionState) {
        is ConnectionState.Connected -> if (st.channel == ChannelKind.LAN) colors.success else colors.accent
        is ConnectionState.Connecting -> colors.warning
        is ConnectionState.Disconnected -> if (outboxCount > 0) colors.warning else colors.danger
        ConnectionState.Unpaired -> colors.textMuted
    }

    Scaffold(
        containerColor = colors.windowBg,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.windowBg)
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (activeTool != null) {
                            IconButton(
                                onClick = { activeTool = null },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "返回",
                                    tint = colors.textPrimary,
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = topTitle,
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                    StatusCapsule(
                        label = statusLabel,
                        dotColor = statusDotColor,
                        onClick = {
                            activeTool = null
                            currentTab = MainTab.SETTINGS
                        },
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
            }
        },
        bottomBar = {
            if (activeTool == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.secondaryBg),
                ) {
                    HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
                    NavigationBar(
                        containerColor = colors.secondaryBg,
                        tonalElevation = 0.dp,
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                        modifier = Modifier.size(21.dp),
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = colors.accent,
                                    selectedTextColor = colors.accent,
                                    unselectedIconColor = colors.textMuted,
                                    unselectedTextColor = colors.textMuted,
                                    indicatorColor = colors.accentContainer,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (activeTool) {
                ToolRoute.JSON -> JsonToolScreen(
                    initialText = toolSeedText,
                    onSendToPc = { sendTextToPc(it) },
                )
                ToolRoute.CODEC -> CodecToolScreen(
                    initialText = toolSeedText,
                    onSendToPc = { sendTextToPc(it) },
                )
                ToolRoute.TIMESTAMP -> TimestampToolScreen(
                    onSendToPc = { sendTextToPc(it) },
                )
                ToolRoute.QR_GENERATE, ToolRoute.QR_SCAN -> QrToolScreen(
                    initialTabScan = activeTool == ToolRoute.QR_SCAN,
                    initialText = toolSeedText,
                    onSendToPc = { sendTextToPc(it) },
                    onPairWithQr = { pair: ParsedQrPayload.Tools3000Pair ->
                        val res = syncEngine.pairWithQr(pair)
                        if (res.isSuccess) {
                            SyncForegroundService.start(context)
                        }
                        res
                    },
                    onOpenJsonWith = { raw ->
                        toolSeedText = raw
                        activeTool = ToolRoute.JSON
                    },
                )
                ToolRoute.OCR -> OcrToolScreen(
                    initialImageUri = pendingOcrUri,
                    onConsumeInitialUri = { pendingOcrUri = null },
                    onSendToPc = { sendTextToPc(it) },
                    onOpenJsonWith = { raw ->
                        toolSeedText = raw
                        activeTool = ToolRoute.JSON
                    },
                )
                null -> when (currentTab) {
                    MainTab.CLIPBOARD -> ClipboardScreen(
                        items = clipboardItems,
                        onReadSystemClipboard = {
                            val text = AndroidClipboardHelper.readText(context)
                            if (text == null) {
                                Toast.makeText(context, "系统剪贴板为空", Toast.LENGTH_SHORT).show()
                            } else {
                                scope.launch {
                                    repository.saveClipboardText(text, sourceDevice = "本机")
                                    Toast.makeText(context, "已收录到历史", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onAddText = { raw ->
                            scope.launch { repository.saveClipboardText(raw, sourceDevice = "手动新建") }
                        },
                        onTogglePin = { item ->
                            scope.launch { repository.togglePin(item) }
                        },
                        onUpdateNote = { item, note ->
                            scope.launch { repository.updateNote(item, note) }
                        },
                        onSendToPc = { item ->
                            sendTextToPc(item.text)
                        },
                        onDelete = { item ->
                            scope.launch { repository.deleteClipboard(item) }
                        },
                        onClearUnpinned = {
                            scope.launch { repository.clearUnpinnedClipboard() }
                        },
                        onOpenQr = { text ->
                            toolSeedText = text
                            activeTool = ToolRoute.QR_GENERATE
                        },
                    )
                    MainTab.TRANSFER -> TransferScreen(
                        transfers = transfers,
                        progressMap = transferProgress,
                        storageSummary = storageSummary,
                        onQueueUris = { uris ->
                            scope.launch {
                                uris.forEach { repository.queueOutgoingUri(it) }
                                syncEngine.triggerUploadPending()
                                Toast.makeText(context, "已加入 ${uris.size} 个文件并尝试传输", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onRetryUpload = { item ->
                            syncEngine.retryUpload(item)
                        },
                        onDeleteTransfer = { item, deleteLocalFile ->
                            scope.launch {
                                val deletedFile = repository.deleteTransfer(item, deleteLocalFile)
                                storageSummary = repository.scanStorage()
                                if (deleteLocalFile) {
                                    Toast.makeText(
                                        context,
                                        if (deletedFile) "已删除记录与本地文件" else "已删除记录（本地文件可能已被移除）",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        },
                        onClearAll = {
                            scope.launch {
                                repository.clearTransfers()
                                Toast.makeText(context, "已清空列表记录（本地文件已保留）", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onOpenStorageCleanup = {
                            currentTab = MainTab.SETTINGS
                        },
                        onSendImageToOcr = { uri ->
                            pendingOcrUri = uri
                            activeTool = ToolRoute.OCR
                        },
                    )
                    MainTab.TOOLBOX -> ToolboxHubScreen(
                        onOpenTool = { route ->
                            toolSeedText = ""
                            activeTool = route
                        },
                    )
                    MainTab.SETTINGS -> SettingsScreen(
                        settings = settings,
                        devices = devices,
                        connectionState = connectionState,
                        updateState = updateState,
                        outboxCount = outboxCount,
                        storageSummary = storageSummary,
                        onSetThemeMode = { mode -> scope.launch { repository.settingsStore.setThemeMode(mode) } },
                        onSetMaterial = { mat -> scope.launch { repository.settingsStore.setMaterial(mat) } },
                        onSetAccent = { accent -> scope.launch { repository.settingsStore.setAccent(accent) } },
                        onSetLanSyncEnabled = { enabled ->
                            scope.launch {
                                repository.settingsStore.setLanSyncEnabled(enabled)
                                if (enabled) SyncForegroundService.start(context) else SyncForegroundService.stop(context)
                            }
                        },
                        onSetNotifyOnReceive = { enabled ->
                            scope.launch { repository.settingsStore.setNotifyOnReceive(enabled) }
                        },
                        onReconnect = {
                            SyncForegroundService.start(context)
                            syncEngine.triggerReconnect(manual = true)
                        },
                        onAddDevice = { dev -> scope.launch { repository.upsertDevice(dev); syncEngine.triggerReconnect() } },
                        onUpdateDeviceEndpoints = { id, lanHost, vpnHost, port ->
                            scope.launch {
                                repository.updateDeviceEndpoints(id, lanHost, vpnHost, port)
                                syncEngine.triggerReconnect(manual = true)
                            }
                        },
                        onRemoveDevice = { id -> scope.launch { repository.removeDevice(id); syncEngine.triggerReconnect() } },
                        onClearOutbox = { scope.launch { repository.clearOutbox() } },
                        onRefreshStorage = { refreshStorage() },
                        onClearAppCaches = {
                            scope.launch {
                                val res = repository.clearAppCaches()
                                storageSummary = repository.scanStorage()
                                val msg = if (res.deletedCount > 0) {
                                    "已清理 ${res.deletedCount} 个缓存文件，释放 ${HashUtils.formatBytes(res.freedBytes)}"
                                } else {
                                    "暂无可清理缓存"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onClearReceivedFiles = { olderThanDays ->
                            scope.launch {
                                val res = repository.clearReceivedFiles(olderThanDays)
                                storageSummary = repository.scanStorage()
                                val msg = if (res.deletedCount > 0) {
                                    "已清理 ${res.deletedCount} 个接收文件，释放 ${HashUtils.formatBytes(res.freedBytes)}"
                                } else {
                                    "没有符合条件的接收文件"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onOpenQrScan = { activeTool = ToolRoute.QR_SCAN },
                        onCheckUpdate = { appUpdater.checkForUpdate(BuildConfig.VERSION_NAME) },
                        onDownloadUpdate = { info ->
                            appUpdater.startDownload(info) { file ->
                                when (val res = appUpdater.installApk(context, file)) {
                                    InstallLaunchResult.Launched -> Unit
                                    is InstallLaunchResult.NeedPermission -> {
                                        Toast.makeText(context, "请先允许安装未知应用，返回后点击「立即安装」", Toast.LENGTH_LONG).show()
                                        runCatching { context.startActivity(res.settingsIntent) }
                                    }
                                    is InstallLaunchResult.Failed -> {
                                        Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        },
                        onCancelUpdateDownload = { appUpdater.cancelDownload() },
                        onInstallUpdate = { file ->
                            when (val res = appUpdater.installApk(context, file)) {
                                InstallLaunchResult.Launched -> Unit
                                is InstallLaunchResult.NeedPermission -> {
                                    Toast.makeText(context, "请先允许安装未知应用权限", Toast.LENGTH_LONG).show()
                                    runCatching { context.startActivity(res.settingsIntent) }
                                }
                                is InstallLaunchResult.Failed -> {
                                    Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}
