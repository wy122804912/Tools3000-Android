package com.tools3000.android.feature.vault

import android.app.Activity
import android.content.Intent
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tools3000.android.data.AndroidClipboardHelper
import com.tools3000.android.data.prefs.UserSettings
import com.tools3000.android.sync.ConnectionState
import com.tools3000.android.sync.RemoteVaultBackupInfo
import com.tools3000.android.theme.CodeBadge
import com.tools3000.android.theme.EmptyStateCard
import com.tools3000.android.theme.MonospaceCodeStyle
import com.tools3000.android.theme.SectionHeader
import com.tools3000.android.theme.TabularNumberStyle
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

private val vaultTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private enum class VaultFilter {
    COMMON,
    PINNED,
    HIDDEN,
}

private const val CATEGORY_ALL_KEY = "__t3k_all__"
private const val CATEGORY_UNCATEGORIZED_KEY = "__t3k_none__"

@Composable
fun PasswordVaultScreen(
    vaultStore: PasswordVaultStore,
    vaultAccess: MobilePasswordAccess,
    settings: UserSettings,
    connectionState: ConnectionState,
    onSetLeaseOneHourEnabled: (Boolean) -> Unit,
    onSetAutoBackupToPc: (Boolean) -> Unit,
    onBackupNow: () -> Unit,
    onListRemoteBackups: suspend () -> Result<List<RemoteVaultBackupInfo>>,
    onRestoreBackup: suspend (backupId: String, mode: VaultRestoreMode) -> Result<VaultRestoreSummary>,
    onAfterVaultMutated: () -> Unit,
) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    val scope = rememberCoroutineScope()

    val entries by vaultStore.entriesMeta.collectAsState()
    val lockStatus by vaultAccess.status.collectAsState()
    val corrupted by vaultStore.corruptedFlow.collectAsState()
    val hasPendingBackup by vaultStore.hasPendingBackupFlow.collectAsState()

    var query by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(VaultFilter.COMMON) }
    var selectedCategory by remember { mutableStateOf(CATEGORY_ALL_KEY) }
    val revealedSecrets = remember { mutableStateMapOf<String, String>() }
    var showEditDialog by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<VaultEntryMeta?>(null) }
    var editingSeedSecret by remember { mutableStateOf("") }
    var metadataOnly by remember { mutableStateOf(false) }
    var deletingEntry by remember { mutableStateOf<VaultEntryMeta?>(null) }
    var showPortableBackup by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var loadingBackups by remember { mutableStateOf(false) }
    var remoteBackups by remember { mutableStateOf<List<RemoteVaultBackupInfo>>(emptyList()) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var restoring by remember { mutableStateOf(false) }
    var pendingImportResult by remember { mutableStateOf<PasswordImportParseResult?>(null) }
    var pendingImportFileName by remember { mutableStateOf("") }
    var pendingLegacyAuth by remember { mutableStateOf<Pair<Long, () -> Unit>?>(null) }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val readRes = withContext(Dispatchers.IO) {
                runCatching {
                    val cr = context.contentResolver
                    val displayName = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
                            } else {
                                null
                            }
                        }
                        .orEmpty()
                    val bytes = cr.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        val limit = PasswordImportParser.MAX_IMPORT_FILE_BYTES + 1
                        while (out.size() < limit) {
                            val n = input.read(buf, 0, minOf(buf.size, limit - out.size()))
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    } ?: throw IllegalStateException("无法读取所选文件")
                    displayName to bytes
                }
            }
            readRes.onSuccess { (fileName, bytes) ->
                val parseRes = withContext(Dispatchers.Default) {
                    PasswordImportParser.parse(bytes, fileName)
                }
                bytes.fill(0)
                parseRes.onSuccess { parsed ->
                    pendingImportFileName = fileName.ifBlank { "导入文件" }
                    pendingImportResult = parsed
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "解析导入文件失败", Toast.LENGTH_LONG).show()
                }
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "读取文件失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    val legacyAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val pending = pendingLegacyAuth
        pendingLegacyAuth = null
        if (pending == null) return@rememberLauncherForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            if (vaultAccess.markVerified(pending.first)) {
                pending.second()
            }
        } else {
            Toast.makeText(context, "已取消手机通行证验证", Toast.LENGTH_SHORT).show()
        }
    }

    // 进入密码库时防截屏 / 录屏，退出时恢复并清空内存中所有明文
    DisposableEffect(context) {
        val window = DeviceAuthHelper.findActivity(context)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        vaultAccess.refreshStatus()
        onDispose {
            revealedSecrets.clear()
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // 1 小时租期倒计时监控：到期自动锁定并清空页面上展开的明文
    LaunchedEffect(lockStatus.unlocked) {
        while (lockStatus.unlocked) {
            delay(15_000L)
            val latest = vaultAccess.refreshStatus()
            if (!latest.unlocked) {
                revealedSecrets.clear()
                break
            }
        }
    }

    fun requirePasskey(reason: String, fresh: Boolean = false, onVerified: () -> Unit) {
        if (!fresh && vaultAccess.isActive()) {
            onVerified()
            return
        }
        val reqGen = vaultAccess.generation()
        DeviceAuthHelper.authenticate(
            context = context,
            reason = reason,
            onNeedLegacyIntent = { intent ->
                pendingLegacyAuth = reqGen to onVerified
                runCatching { legacyAuthLauncher.launch(intent) }.onFailure {
                    pendingLegacyAuth = null
                    Toast.makeText(context, "无法打开系统验证页面", Toast.LENGTH_SHORT).show()
                }
            },
            onResult = { res ->
                when (res) {
                    DeviceAuthResult.Verified -> {
                        if (vaultAccess.markVerified(reqGen)) {
                            onVerified()
                        }
                    }
                    DeviceAuthResult.Cancelled -> Unit
                    DeviceAuthResult.NotConfigured -> {
                        Toast.makeText(
                            context,
                            "请先在系统设置中开启锁屏密码或生物识别作为手机通行证",
                            Toast.LENGTH_LONG,
                        ).show()
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                        }
                    }
                    is DeviceAuthResult.Failed -> {
                        Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    val commonCount = remember(entries) { entries.count { !it.hidden } }
    val pinnedCount = remember(entries) { entries.count { it.pinned && !it.hidden } }
    val hiddenCount = remember(entries) { entries.count { it.hidden } }
    val hasAnyCategorized = remember(entries) { entries.any { it.category.isNotBlank() } }
    val quickCategories = remember(entries) {
        (entries.mapNotNull { it.category.takeIf(String::isNotBlank) } + PasswordVaultValidator.PRESET_CATEGORIES)
            .distinct()
    }
    val categoryScopedEntries = remember(entries, activeFilter) {
        when (activeFilter) {
            VaultFilter.COMMON -> entries.filter { !it.hidden }
            VaultFilter.PINNED -> entries.filter { it.pinned && !it.hidden }
            VaultFilter.HIDDEN -> entries.filter { it.hidden }
        }
    }
    val categoryCounts = remember(categoryScopedEntries) {
        categoryScopedEntries
            .filter { it.category.isNotBlank() }
            .groupingBy { it.category }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
    }
    val uncategorizedCount = remember(categoryScopedEntries) {
        categoryScopedEntries.count { it.category.isBlank() }
    }
    LaunchedEffect(hasAnyCategorized, categoryCounts, uncategorizedCount) {
        if (!hasAnyCategorized && selectedCategory != CATEGORY_ALL_KEY) {
            selectedCategory = CATEGORY_ALL_KEY
        } else if (
            selectedCategory != CATEGORY_ALL_KEY &&
            selectedCategory != CATEGORY_UNCATEGORIZED_KEY &&
            entries.none { it.category == selectedCategory }
        ) {
            selectedCategory = CATEGORY_ALL_KEY
        }
    }
    val trimmedQuery = query.trim()
    val filtered = remember(categoryScopedEntries, trimmedQuery, selectedCategory) {
        val byCategory = when (selectedCategory) {
            CATEGORY_ALL_KEY -> categoryScopedEntries
            CATEGORY_UNCATEGORIZED_KEY -> categoryScopedEntries.filter { it.category.isBlank() }
            else -> categoryScopedEntries.filter { it.category == selectedCategory }
        }
        if (trimmedQuery.isEmpty()) {
            byCategory
        } else {
            byCategory.filter {
                it.description.contains(trimmedQuery, ignoreCase = true) ||
                    it.category.contains(trimmedQuery, ignoreCase = true)
            }
        }
    }
    val hiddenMatchCount = remember(entries, trimmedQuery, activeFilter) {
        if (activeFilter == VaultFilter.HIDDEN || trimmedQuery.isEmpty()) {
            0
        } else {
            entries.count {
                it.hidden && (
                    it.description.contains(trimmedQuery, ignoreCase = true) ||
                        it.category.contains(trimmedQuery, ignoreCase = true)
                    )
            }
        }
    }
    val remainingMinutes = remember(lockStatus.remainingMs) {
        if (lockStatus.remainingMs <= 0L) 0 else ceil(lockStatus.remainingMs / 60_000.0).toInt()
    }
    val isConnected = connectionState is ConnectionState.Connected

    fun openRestorePicker() {
        if (!isConnected) {
            Toast.makeText(context, "请先连接已配对电脑后再从备份恢复", Toast.LENGTH_SHORT).show()
            return
        }
        requirePasskey("验证手机通行证以从电脑恢复密码库") {
            showRestoreDialog = true
            loadingBackups = true
            restoreError = null
            remoteBackups = emptyList()
            scope.launch {
                onListRemoteBackups()
                    .onSuccess { remoteBackups = it }
                    .onFailure { restoreError = it.message ?: "读取电脑备份列表失败" }
                loadingBackups = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item {
                ToolsCard(
                    borderColor = if (lockStatus.unlocked) colors.success.copy(alpha = 0.5f) else colors.borderHairline,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (lockStatus.unlocked) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = if (lockStatus.unlocked) colors.success else colors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Column {
                                Text(
                                    text = if (lockStatus.unlocked) "已通过手机通行证验证" else "密码库已锁定",
                                    color = colors.textPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = when {
                                        corrupted -> "本地密码库文件异常，已启用防泄露锁定保护"
                                        lockStatus.unlocked -> "1 小时免验证剩余约 $remainingMinutes 分钟 · 到期自动锁定"
                                        settings.vaultLeaseOneHourEnabled -> "查看/复制/修改时验证手机通行证（1 小时内有效）"
                                        else -> "已关闭 1 小时免验证，每次敏感操作均需验证通行证"
                                    },
                                    color = if (corrupted) colors.danger else colors.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        if (lockStatus.unlocked) {
                            ToolsPill(
                                label = "立即锁定",
                                accentColor = colors.danger,
                                onClick = {
                                    vaultAccess.lock()
                                    revealedSecrets.clear()
                                },
                            )
                        } else if (settings.vaultLeaseOneHourEnabled) {
                            ToolsPill(
                                label = "解锁",
                                selected = true,
                                onClick = {
                                    requirePasskey("解锁手机密码库（1 小时内免重复验证）") {
                                        Toast.makeText(context, "已解锁，1 小时内无需重复验证", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("1 小时内免重复验证", color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("与电脑一致，验证一次手机通行证后 60 分钟内不续期免验", color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                        }
                        Switch(
                            checked = settings.vaultLeaseOneHourEnabled,
                            onCheckedChange = { enabled ->
                                onSetLeaseOneHourEnabled(enabled)
                                vaultAccess.setLeaseEnabled(enabled)
                                if (!enabled) revealedSecrets.clear()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = colors.onAccent, checkedTrackColor = colors.accent),
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("自动备份到电脑", color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("手机密码库独立于电脑密码库，开启后仅将加密备份保存在电脑本地", color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                        }
                        Switch(
                            checked = settings.vaultAutoBackupToPc,
                            onCheckedChange = { enabled ->
                                onSetAutoBackupToPc(enabled)
                                if (!enabled) {
                                    vaultStore.clearPendingBackup()
                                }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = colors.onAccent, checkedTrackColor = colors.accent),
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    val backupSummary = when {
                        hasPendingBackup -> "有待备份更改，连接电脑后自动加密上传"
                        settings.vaultLastBackupAtMs > 0L -> {
                            val time = Instant.ofEpochMilli(settings.vaultLastBackupAtMs)
                                .atZone(ZoneId.systemDefault())
                                .format(vaultTimeFmt)
                            val dev = settings.vaultLastBackupDeviceName.ifBlank { "电脑" }
                            "上次备份：$time · $dev"
                        }
                        else -> "尚未备份到电脑（默认仅保存在手机本地 Keystore 加密文件）"
                    }
                    Text(
                        text = backupSummary,
                        color = if (hasPendingBackup) colors.warning else colors.textMuted,
                        style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ToolsPill(
                            label = "加密文件备份",
                            icon = Icons.Outlined.Backup,
                            onClick = { showPortableBackup = true },
                        )
                        ToolsPill(
                            label = "立即备份到电脑",
                            icon = Icons.Outlined.Backup,
                            selected = isConnected,
                            onClick = onBackupNow,
                        )
                        ToolsPill(
                            label = "从电脑恢复",
                            icon = Icons.Outlined.Restore,
                            onClick = { openRestorePicker() },
                        )
                        ToolsPill(
                            label = "文件导入",
                            icon = Icons.Outlined.FileUpload,
                            onClick = {
                                requirePasskey("验证手机通行证以导入密码文件") {
                                    runCatching { importFileLauncher.launch(arrayOf("*/*")) }
                                        .onFailure {
                                            Toast.makeText(context, "无法打开系统文件选择器", Toast.LENGTH_SHORT).show()
                                        }
                                }
                            },
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(2.dp))
                SectionHeader(
                    title = if (hiddenCount > 0) {
                        "手机本地密码（常用 $commonCount · 已隐藏 $hiddenCount）"
                    } else {
                        "手机本地密码（共 ${entries.size} 条）"
                    },
                    trailing = {
                        ToolsPill(
                            label = "新建密码",
                            icon = Icons.Outlined.Add,
                            selected = true,
                            onClick = {
                                requirePasskey("验证手机通行证以新建密码") {
                                    editingEntry = null
                                    metadataOnly = false
                                    editingSeedSecret = ""
                                    showEditDialog = true
                                }
                            },
                        )
                    },
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    placeholder = {
                        Text("搜索描述或分类（锁定态不解密密码）", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.cardBg,
                        unfocusedContainerColor = colors.cardBg,
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.borderHairline,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                    ),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ToolsPill(
                        label = "常用 ($commonCount)",
                        selected = activeFilter == VaultFilter.COMMON,
                        onClick = { activeFilter = VaultFilter.COMMON },
                    )
                    ToolsPill(
                        label = "置顶 ($pinnedCount)",
                        icon = Icons.Rounded.PushPin,
                        selected = activeFilter == VaultFilter.PINNED,
                        onClick = { activeFilter = VaultFilter.PINNED },
                    )
                    ToolsPill(
                        label = "已隐藏 ($hiddenCount)",
                        icon = Icons.Outlined.Archive,
                        selected = activeFilter == VaultFilter.HIDDEN,
                        onClick = { activeFilter = VaultFilter.HIDDEN },
                    )
                }
                if (hasAnyCategorized) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ToolsPill(
                            label = "全部分类",
                            selected = selectedCategory == CATEGORY_ALL_KEY,
                            onClick = { selectedCategory = CATEGORY_ALL_KEY },
                        )
                        categoryCounts.forEach { (cat, count) ->
                            ToolsPill(
                                label = "$cat ($count)",
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                            )
                        }
                        if (uncategorizedCount > 0) {
                            ToolsPill(
                                label = "未分类 ($uncategorizedCount)",
                                selected = selectedCategory == CATEGORY_UNCATEGORIZED_KEY,
                                onClick = { selectedCategory = CATEGORY_UNCATEGORIZED_KEY },
                            )
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    val emptyTitle = when {
                        entries.isEmpty() -> "暂无手机密码记录"
                        trimmedQuery.isNotEmpty() -> "当前筛选未匹配到记录"
                        activeFilter == VaultFilter.PINNED -> "暂无置顶密码"
                        activeFilter == VaultFilter.HIDDEN -> "暂无已隐藏密码"
                        else -> "暂无常用密码"
                    }
                    val emptySubtitle = when {
                        entries.isEmpty() -> "手机密码库与电脑密码库相互独立。点击「新建密码」添加，查看时需验证手机通行证。"
                        activeFilter == VaultFilter.PINNED -> "点击任意常用密码卡片上的「置顶」，即可固定在列表顶部。"
                        activeFilter == VaultFilter.HIDDEN -> "不常用的密码可点击「隐藏条目」收纳到这里，仍受剪贴板防泄露保护。"
                        else -> "可切换到「已隐藏」查看已收纳的密码，或点击「新建密码」添加。"
                    }
                    EmptyStateCard(
                        icon = Icons.Outlined.Lock,
                        title = emptyTitle,
                        subtitle = emptySubtitle,
                    )
                }
            } else {
                items(filtered, key = { it.id }) { entry ->
                    val revealed = revealedSecrets[entry.id]
                    val timeText = remember(entry.updatedAtMs) {
                        Instant.ofEpochMilli(entry.updatedAtMs)
                            .atZone(ZoneId.systemDefault())
                            .format(vaultTimeFmt)
                    }
                    ToolsCard(
                        borderColor = if (revealed != null || entry.pinned) colors.accent.copy(alpha = 0.55f) else colors.borderHairline,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (entry.pinned) {
                                    Icon(
                                        imageVector = Icons.Rounded.PushPin,
                                        contentDescription = "已置顶",
                                        tint = colors.accent,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                Text(
                                    text = entry.description,
                                    color = colors.textPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (entry.category.isNotBlank()) {
                                    CodeBadge(text = entry.category, color = colors.accent)
                                }
                                if (entry.hidden) {
                                    CodeBadge(text = "已隐藏", color = colors.textMuted)
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = timeText,
                                color = colors.textMuted,
                                style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize),
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        if (revealed != null) {
                            SelectionContainer {
                                Text(
                                    text = revealed,
                                    color = colors.textPrimary,
                                    style = MonospaceCodeStyle,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colors.codeBg, RoundedCornerShape(8.dp))
                                        .border(1.dp, colors.borderHairline, RoundedCornerShape(8.dp))
                                        .padding(10.dp),
                                )
                            }
                        } else {
                            Text(
                                text = "••••••••••••",
                                color = colors.textMuted,
                                style = MonospaceCodeStyle,
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ToolsActionChip(
                                icon = if (revealed != null) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                label = if (revealed != null) "收起" else "查看",
                                tint = colors.accent,
                                onClick = {
                                    if (revealed != null) {
                                        revealedSecrets.remove(entry.id)
                                    } else {
                                        requirePasskey("查看「${entry.description}」") {
                                            val secret = vaultStore.revealSecret(entry.id)
                                            if (secret != null) {
                                                revealedSecrets[entry.id] = secret
                                            } else {
                                                Toast.makeText(context, "解密失败", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                            )
                            ToolsActionChip(
                                icon = Icons.Outlined.ContentCopy,
                                label = "复制",
                                tint = colors.accent,
                                onClick = {
                                    requirePasskey("复制「${entry.description}」") {
                                        val secret = vaultStore.revealSecret(entry.id)
                                        if (secret != null) {
                                            AndroidClipboardHelper.copySensitiveText(context, secret, autoClearMs = 30_000L)
                                        } else {
                                            Toast.makeText(context, "解密失败", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            )
                            ToolsActionChip(
                                icon = Icons.Outlined.Edit,
                                label = "编辑条目",
                                onClick = {
                                    requirePasskey("修改密码条目描述和分类") {
                                        revealedSecrets.remove(entry.id)
                                        metadataOnly = true
                                        editingEntry = entry
                                        editingSeedSecret = ""
                                        showEditDialog = true
                                    }
                                },
                            )
                            ToolsActionChip(
                                icon = if (entry.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                                label = if (entry.pinned) "取消置顶" else "置顶",
                                tint = if (entry.pinned) colors.accent else colors.textSecondary,
                                onClick = {
                                    val actionLabel = if (entry.pinned) "取消置顶" else "置顶"
                                    requirePasskey("${actionLabel}「${entry.description}」") {
                                        vaultStore.togglePin(entry.id)
                                            .onSuccess { updated ->
                                                onAfterVaultMutated()
                                                Toast.makeText(
                                                    context,
                                                    if (updated.pinned) "已置顶" else "已取消置顶",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                            .onFailure { err ->
                                                Toast.makeText(context, err.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                                            }
                                    }
                                },
                            )
                            ToolsActionChip(
                                icon = if (entry.hidden) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                label = if (entry.hidden) "恢复常用" else "隐藏条目",
                                onClick = {
                                    val actionLabel = if (entry.hidden) "恢复常用" else "隐藏"
                                    requirePasskey("${actionLabel}「${entry.description}」") {
                                        vaultStore.toggleHidden(entry.id)
                                            .onSuccess { updated ->
                                                if (updated.hidden) {
                                                    revealedSecrets.remove(entry.id)
                                                }
                                                onAfterVaultMutated()
                                                Toast.makeText(
                                                    context,
                                                    if (updated.hidden) "已移入已隐藏（仍受防泄露保护）" else "已恢复到常用列表",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                            .onFailure { err ->
                                                Toast.makeText(context, err.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                                            }
                                    }
                                },
                            )
                            ToolsActionChip(
                                icon = Icons.Outlined.Edit,
                                label = "修改密码",
                                onClick = {
                                    requirePasskey("编辑「${entry.description}」") {
                                        val secret = vaultStore.revealSecret(entry.id)
                                        if (secret != null) {
                                            editingEntry = entry
                                            metadataOnly = false
                                            editingSeedSecret = secret
                                            showEditDialog = true
                                        } else {
                                            Toast.makeText(context, "解密失败", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            )
                            ToolsActionChip(
                                icon = Icons.Outlined.DeleteOutline,
                                label = "删除",
                                tint = colors.danger,
                                onClick = {
                                    requirePasskey("删除「${entry.description}」") {
                                        deletingEntry = entry
                                    }
                                },
                            )
                        }
                    }
                }
            }

            if (hiddenMatchCount > 0) {
                item {
                    ToolsCard(
                        borderColor = colors.accent.copy(alpha = 0.4f),
                        onClick = { activeFilter = VaultFilter.HIDDEN },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "另有 $hiddenMatchCount 条已隐藏密码匹配当前搜索",
                                color = colors.textSecondary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = "点击查看",
                                color = colors.accent,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        val target = editingEntry
        var description by remember(target?.id) { mutableStateOf(target?.description.orEmpty()) }
        var category by remember(target?.id) { mutableStateOf(target?.category.orEmpty()) }
        var secret by remember(target?.id, editingSeedSecret) { mutableStateOf(editingSeedSecret) }
        var showSecret by remember { mutableStateOf(false) }
        var errorText by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = {
                editingSeedSecret = ""
                showEditDialog = false
            },
            containerColor = colors.cardBg,
            title = {
                Text(
                    when {
                        target == null -> "新建手机密码"
                        metadataOnly -> "编辑条目"
                        else -> "修改密码"
                    },
                    color = colors.textPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = description,
                        onValueChange = {
                            description = it
                            errorText = null
                        },
                        label = { Text("描述 / 账号用途") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = {
                            category = it
                            errorText = null
                        },
                        label = { Text("分类（可选，如工作 / 金融）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ToolsPill(
                            label = "未分类",
                            selected = category.isBlank(),
                            onClick = {
                                category = ""
                                errorText = null
                            },
                        )
                        quickCategories.forEach { preset ->
                            val isSelected = category.trim() == preset
                            ToolsPill(
                                label = preset,
                                selected = isSelected,
                                onClick = {
                                    category = if (isSelected) "" else preset
                                    errorText = null
                                },
                            )
                        }
                    }
                    if (!metadataOnly) {
                        OutlinedTextField(
                            value = secret,
                            onValueChange = {
                                secret = it
                                errorText = null
                            },
                            label = { Text("密码") },
                            modifier = Modifier.fillMaxWidth(),
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (showSecret) "隐藏密码" else "显示密码",
                                        tint = colors.textMuted,
                                    )
                                }
                            },
                        )
                    }
                    if (errorText != null) {
                        Text(errorText!!, color = colors.danger, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("描述与分类中请勿包含密码明文，保存后仅以本机 Keystore 密文存放。", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !metadataOnly || (description.isNotBlank() &&
                        (description.trim() != target?.description || category.trim() != target?.category)),
                    onClick = {
                        requirePasskey("保存密码库条目") {
                            if (!showEditDialog || editingEntry?.id != target?.id) return@requirePasskey
                            val result = when {
                                target == null -> vaultStore.add(description, secret, category)
                                metadataOnly -> vaultStore.updateMetadata(target.id, description, category)
                                else -> vaultStore.update(target.id, description, secret, category)
                            }
                            result.onSuccess { updated ->
                                if (!metadataOnly && revealedSecrets.containsKey(updated.id)) {
                                    revealedSecrets[updated.id] = secret
                                }
                                editingSeedSecret = ""
                                showEditDialog = false
                                onAfterVaultMutated()
                                Toast.makeText(context, if (target == null) "已保存到手机密码库" else "已更新", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                errorText = err.message ?: "保存失败"
                            }
                        }
                    },
                ) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        editingSeedSecret = ""
                        showEditDialog = false
                    },
                ) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }

    pendingImportResult?.let { parsed ->
        var defaultCategory by remember(parsed) { mutableStateOf("") }
        var importing by remember(parsed) { mutableStateOf(false) }
        var importError by remember(parsed) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!importing) pendingImportResult = null },
            containerColor = colors.cardBg,
            title = { Text("确认导入密码", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "$pendingImportFileName · ${parsed.formatLabel}",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "可导入 ${parsed.candidates.size} 条 · 跳过异常 ${parsed.skippedCount} 条",
                        color = colors.textSecondary,
                        style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                    )
                    if (parsed.skippedReasons.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            parsed.skippedReasons.forEach { reason ->
                                Text(
                                    text = reason,
                                    color = colors.warning,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = defaultCategory,
                        onValueChange = {
                            defaultCategory = it
                            importError = null
                        },
                        label = { Text("默认分类（仅补齐无分类条目）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        quickCategories.forEach { preset ->
                            val isSelected = defaultCategory.trim() == preset
                            ToolsPill(
                                label = preset,
                                selected = isSelected,
                                onClick = {
                                    defaultCategory = if (isSelected) "" else preset
                                    importError = null
                                },
                            )
                        }
                    }
                    if (parsed.candidates.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.secondaryBg, RoundedCornerShape(8.dp))
                                .border(1.dp, colors.borderHairline, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "预览前 ${minOf(5, parsed.candidates.size)} 条（不显示明文密码）",
                                color = colors.textMuted,
                                style = MaterialTheme.typography.labelMedium,
                            )
                            parsed.candidates.take(5).forEach { cand ->
                                val catText = cand.category.ifBlank { defaultCategory.trim() }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = cand.description,
                                        color = colors.textPrimary,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (catText.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        CodeBadge(text = catText, color = colors.accent)
                                    }
                                }
                            }
                        }
                    }
                    if (importError != null) {
                        Text(importError!!, color = colors.danger, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(
                            text = "导入后请及时删除手机中的原明文 CSV / JSON 文件。",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !importing && parsed.candidates.isNotEmpty(),
                    onClick = {
                        importing = true
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                vaultStore.importCandidates(parsed.candidates, defaultCategory)
                            }
                            importing = false
                            res.onSuccess { summary ->
                                pendingImportResult = null
                                if (summary.addedCount > 0) {
                                    onAfterVaultMutated()
                                }
                                Toast.makeText(
                                    context,
                                    "导入完成：新增 ${summary.addedCount} 条，重复 ${summary.duplicateCount} 条，跳过 ${summary.invalidCount} 条；请记得删除原明文文件",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }.onFailure { err ->
                                importError = err.message ?: "导入失败"
                            }
                        }
                    },
                ) {
                    Text(if (importing) "导入中..." else "确认导入", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !importing,
                    onClick = { pendingImportResult = null },
                ) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }

    deletingEntry?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingEntry = null },
            containerColor = colors.cardBg,
            title = { Text("确认删除密码", color = colors.textPrimary) },
            text = {
                Text("将从手机密码库永久删除「${target.description}」。若开启了自动备份，下次备份将同步更新。", color = colors.textSecondary)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingEntry = null
                        if (vaultStore.remove(target.id)) {
                            revealedSecrets.remove(target.id)
                            onAfterVaultMutated()
                            Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "删除失败", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text("删除", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingEntry = null }) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }

    if (showPortableBackup) {
        PortableBackupDialog(
            verify = { reason, verified -> requirePasskey(reason, fresh = true, onVerified = verified) },
            onRestored = {
                revealedSecrets.clear()
                onAfterVaultMutated()
            },
            onDismiss = { showPortableBackup = false },
        )
    }

    if (showRestoreDialog) {
        var restoreMode by remember { mutableStateOf(VaultRestoreMode.MERGE) }
        AlertDialog(
            onDismissRequest = { if (!restoring) showRestoreDialog = false },
            containerColor = colors.cardBg,
            title = { Text("从电脑恢复密码库备份", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolsPill(
                            label = "合并恢复（推荐）",
                            selected = restoreMode == VaultRestoreMode.MERGE,
                            onClick = { restoreMode = VaultRestoreMode.MERGE },
                        )
                        ToolsPill(
                            label = "覆盖恢复",
                            selected = restoreMode == VaultRestoreMode.REPLACE,
                            accentColor = colors.warning,
                            onClick = { restoreMode = VaultRestoreMode.REPLACE },
                        )
                    }
                    when {
                        loadingBackups -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.accent)
                            Text("正在读取电脑备份列表...", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        restoreError != null -> Text(restoreError!!, color = colors.danger, style = MaterialTheme.typography.bodySmall)
                        remoteBackups.isEmpty() -> Text("电脑端暂无手机密码库备份。", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                        else -> remoteBackups.forEach { info ->
                            val ts = Instant.ofEpochMilli(info.backedUpAtMs)
                                .atZone(ZoneId.systemDefault())
                                .format(vaultTimeFmt)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.secondaryBg, RoundedCornerShape(10.dp))
                                    .border(1.dp, colors.borderHairline, RoundedCornerShape(10.dp))
                                    .clickable(enabled = !restoring) {
                                        restoring = true
                                        scope.launch {
                                            onRestoreBackup(info.backupId, restoreMode)
                                                .onSuccess { summary ->
                                                    revealedSecrets.clear()
                                                    showRestoreDialog = false
                                                    Toast.makeText(
                                                        context,
                                                        "恢复完成：新增 ${summary.addedCount} 条，更新 ${summary.updatedCount} 条，共 ${summary.totalCount} 条",
                                                        Toast.LENGTH_LONG,
                                                    ).show()
                                                }
                                                .onFailure { err ->
                                                    restoreError = err.message ?: "恢复失败"
                                                }
                                            restoring = false
                                        }
                                    }
                                    .padding(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(info.deviceName, color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    if (info.isCurrentDevice) {
                                        CodeBadge(text = "本机", color = colors.accent)
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${info.entryCount} 条 · 修订 v${info.revision} · $ts",
                                    color = colors.textMuted,
                                    style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showRestoreDialog = false },
                    enabled = !restoring,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(if (restoring) "恢复中..." else "关闭", color = colors.onAccent)
                }
            },
        )
    }
}
