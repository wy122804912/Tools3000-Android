package com.tools3000.android.feature.clipboard

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tools3000.android.data.AndroidClipboardHelper
import com.tools3000.android.data.HashUtils
import com.tools3000.android.data.db.ClipboardEntity
import com.tools3000.android.theme.CodeBadge
import com.tools3000.android.theme.EmptyStateCard
import com.tools3000.android.theme.MonospaceCodeStyle
import com.tools3000.android.theme.TabularNumberStyle
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class ClipFilter(val label: String) {
    ALL("全部"),
    TEXT("文本"),
    COLOR("颜色"),
    PINNED("置顶"),
}

private val clipTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@Composable
fun ClipboardScreen(
    items: List<ClipboardEntity>,
    detectedClipboardBanner: String? = null,
    onSendDetectedClipboard: () -> Unit = {},
    onDismissDetectedClipboard: () -> Unit = {},
    onReadSystemClipboard: () -> Unit,
    onAddText: (String) -> Unit,
    onTogglePin: (ClipboardEntity) -> Unit,
    onUpdateNote: (ClipboardEntity, String) -> Unit,
    onSendToPc: (ClipboardEntity) -> Unit,
    onDelete: (ClipboardEntity) -> Unit,
    onClearUnpinned: () -> Unit,
    onOpenQr: (String) -> Unit,
    onOpenJson: (String) -> Unit,
    onOpenJwt: (String) -> Unit,
    onOpenTimestamp: (String) -> Unit,
    onOpenUrlOnPc: (String) -> Unit,
    onOpenPasswordVault: () -> Unit = {},
) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ClipFilter.ALL) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingNoteItem by remember { mutableStateOf<ClipboardEntity?>(null) }

    val filtered = remember(items, query, filter) {
        items.filter { item ->
            val matchFilter = when (filter) {
                ClipFilter.ALL -> true
                ClipFilter.TEXT -> item.kind == "text"
                ClipFilter.COLOR -> item.kind == "color"
                ClipFilter.PINNED -> item.pinned
            }
            val q = query.trim()
            val matchQuery = q.isEmpty() ||
                item.text.contains(q, ignoreCase = true) ||
                item.note.contains(q, ignoreCase = true)
            matchFilter && matchQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))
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
                Text("搜索正文或备注", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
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

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolsPill(
                label = "读取剪贴板",
                icon = Icons.Outlined.ContentPaste,
                accentColor = colors.accent,
                selected = true,
                onClick = onReadSystemClipboard,
            )
            ToolsPill(
                label = "新建",
                icon = Icons.Outlined.Add,
                onClick = { showAddDialog = true },
            )
            ToolsPill(
                label = "密码库",
                icon = Icons.Outlined.Lock,
                onClick = onOpenPasswordVault,
            )
            ClipFilter.entries.forEach { tab ->
                ToolsPill(
                    label = tab.label,
                    selected = filter == tab,
                    onClick = { filter = tab },
                )
            }
            if (items.any { !it.pinned }) {
                ToolsPill(
                    label = "清空非置顶",
                    accentColor = colors.danger,
                    onClick = onClearUnpinned,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (!detectedClipboardBanner.isNullOrBlank()) {
            val bannerUrl = remember(detectedClipboardBanner) {
                ClipboardSmartDetector.extractFirstHttpUrl(detectedClipboardBanner)
            }
            ToolsCard(
                borderColor = colors.accent.copy(alpha = 0.55f),
            ) {
                Text(
                    text = "检测到系统剪贴板新内容",
                    color = colors.accent,
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = detectedClipboardBanner.replace('\n', ' '),
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (bannerUrl != null) {
                        ToolsPill(
                            label = "电脑打开",
                            icon = Icons.Outlined.Computer,
                            onClick = { onOpenUrlOnPc(bannerUrl) },
                        )
                    }
                    ToolsPill(
                        label = "发电脑",
                        icon = Icons.AutoMirrored.Outlined.Send,
                        selected = true,
                        onClick = onSendDetectedClipboard,
                    )
                    ToolsPill(
                        label = "忽略",
                        onClick = onDismissDetectedClipboard,
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.ContentPaste,
                title = if (items.isEmpty()) "暂无剪贴板记录" else "未匹配到记录",
                subtitle = "点击「读取剪贴板」或「新建」开始收集，配对电脑后将自动双向同步。",
                action = {
                    Button(
                        onClick = onReadSystemClipboard,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("读取系统剪贴板", color = colors.onAccent)
                    }
                },
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(filtered, key = { it.id }) { item ->
                    ClipboardItemCard(
                        item = item,
                        onCopy = { AndroidClipboardHelper.copyText(context, item.text) },
                        onTogglePin = { onTogglePin(item) },
                        onEditNote = { editingNoteItem = item },
                        onSendToPc = { onSendToPc(item) },
                        onOpenQr = { onOpenQr(item.text) },
                        onOpenJson = onOpenJson,
                        onOpenJwt = onOpenJwt,
                        onOpenTimestamp = onOpenTimestamp,
                        onOpenUrlOnPc = onOpenUrlOnPc,
                        onDelete = { onDelete(item) },
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        var input by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = colors.cardBg,
            title = { Text("新建剪贴板条目", color = colors.textPrimary) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    placeholder = { Text("输入文本或 #RRGGBB 色值", color = colors.textMuted) },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (input.isNotBlank()) {
                            onAddText(input)
                            showAddDialog = false
                        }
                    },
                ) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }

    editingNoteItem?.let { target ->
        var note by remember(target.id) { mutableStateOf(target.note) }
        AlertDialog(
            onDismissRequest = { editingNoteItem = null },
            containerColor = colors.cardBg,
            title = { Text("编辑备注", color = colors.textPrimary) },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("例如：测试账号 / 常用接口", color = colors.textMuted) },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateNote(target, note)
                        editingNoteItem = null
                    },
                ) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingNoteItem = null }) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun ClipboardItemCard(
    item: ClipboardEntity,
    onCopy: () -> Unit,
    onTogglePin: () -> Unit,
    onEditNote: () -> Unit,
    onSendToPc: () -> Unit,
    onOpenQr: () -> Unit,
    onOpenJson: (String) -> Unit,
    onOpenJwt: (String) -> Unit,
    onOpenTimestamp: (String) -> Unit,
    onOpenUrlOnPc: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    val timeText = remember(item.updatedAtMs) {
        Instant.ofEpochMilli(item.updatedAtMs).atZone(ZoneId.systemDefault()).format(clipTimeFmt)
    }
    val insight = remember(item.id, item.text) { ClipboardSmartDetector.detect(item.text) }
    val argb = if (item.kind == "color" || insight?.type == SmartClipType.COLOR) {
        HashUtils.parseColorArgb(item.text)
    } else {
        null
    }

    ToolsCard(
        borderColor = if (item.pinned) colors.accent.copy(alpha = 0.55f) else colors.borderHairline,
        onClick = onCopy,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (item.pinned) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(14.dp),
                    )
                }
                CodeBadge(
                    text = insight?.type?.badge ?: if (item.kind == "color") "COLOR" else "TEXT",
                    color = if (insight != null) colors.accent else colors.textSecondary,
                )
                Text(
                    text = item.sourceDevice,
                    color = colors.textMuted,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Text(
                text = timeText,
                color = colors.textMuted,
                style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (argb != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(Color(argb), RoundedCornerShape(8.dp))
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(8.dp)),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = item.text.uppercase(),
                    color = colors.textPrimary,
                    style = MonospaceCodeStyle,
                )
            }
        } else {
            Text(
                text = item.text,
                color = colors.textPrimary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (insight != null && insight.summary.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            CodeBadge(
                text = insight.summary,
                color = if (insight.type == SmartClipType.JWT && insight.summary.startsWith("已过期")) {
                    colors.danger
                } else {
                    colors.accent
                },
            )
        }

        if (item.note.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "备注：${item.note}",
                color = colors.accent,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (insight?.type) {
                SmartClipType.URL -> {
                    ToolsActionChip(
                        icon = Icons.AutoMirrored.Outlined.OpenInNew,
                        label = "打开链接",
                        tint = colors.accent,
                        onClick = {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(insight.actionValue))
                                context.startActivity(intent)
                            }.onFailure {
                                Toast.makeText(context, "未找到可打开此链接的应用", Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                    ToolsActionChip(
                        icon = Icons.Outlined.Computer,
                        label = "电脑打开",
                        tint = colors.accent,
                        onClick = { onOpenUrlOnPc(insight.actionValue) },
                    )
                }
                SmartClipType.JSON -> ToolsActionChip(
                    icon = Icons.Outlined.DataObject,
                    label = "JSON 格式化",
                    tint = colors.accent,
                    onClick = { onOpenJson(insight.actionValue) },
                )
                SmartClipType.JWT -> ToolsActionChip(
                    icon = Icons.Outlined.Code,
                    label = "解析 JWT",
                    tint = colors.accent,
                    onClick = { onOpenJwt(insight.actionValue) },
                )
                SmartClipType.TIMESTAMP -> ToolsActionChip(
                    icon = Icons.Outlined.Schedule,
                    label = "时间戳",
                    tint = colors.accent,
                    onClick = { onOpenTimestamp(insight.actionValue) },
                )
                SmartClipType.OTP -> ToolsActionChip(
                    icon = Icons.Outlined.ContentCopy,
                    label = "复制验证码",
                    tint = colors.accent,
                    onClick = { AndroidClipboardHelper.copyText(context, insight.actionValue) },
                )
                SmartClipType.COLOR, null -> Unit
            }
            ToolsActionChip(
                icon = Icons.Outlined.ContentCopy,
                label = "复制",
                onClick = onCopy,
                tint = colors.accent,
            )
            ToolsActionChip(
                icon = Icons.AutoMirrored.Outlined.Send,
                label = "发电脑",
                onClick = onSendToPc,
            )
            ToolsActionChip(
                icon = if (item.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                label = if (item.pinned) "取消置顶" else "置顶",
                onClick = onTogglePin,
            )
            ToolsActionChip(
                icon = Icons.Outlined.EditNote,
                label = "备注",
                onClick = onEditNote,
            )
            ToolsActionChip(
                icon = Icons.Outlined.QrCode2,
                label = "二维码",
                onClick = onOpenQr,
            )
            ToolsActionChip(
                icon = Icons.Outlined.DeleteOutline,
                label = "删除",
                onClick = onDelete,
                tint = colors.danger,
            )
        }
    }
}
