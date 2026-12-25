package com.tools3000.android.feature.transfer

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tools3000.android.data.AndroidClipboardHelper
import com.tools3000.android.data.HashUtils
import com.tools3000.android.data.StorageCleanupPolicy
import com.tools3000.android.data.StorageSummary
import com.tools3000.android.data.db.TransferEntity
import com.tools3000.android.theme.CodeBadge
import com.tools3000.android.theme.EmptyStateCard
import com.tools3000.android.theme.SectionHeader
import com.tools3000.android.theme.TabularNumberStyle
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val transferTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@Composable
fun TransferScreen(
    transfers: List<TransferEntity>,
    progressMap: Map<Long, Float>,
    storageSummary: StorageSummary,
    onQueueUris: (List<Uri>) -> Unit,
    onRetryUpload: (TransferEntity) -> Unit,
    onDeleteTransfer: (TransferEntity, Boolean) -> Unit,
    onClearAll: () -> Unit,
    onOpenStorageCleanup: () -> Unit,
    onSendImageToOcr: (Uri) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = ToolsTheme.colors
    var pendingDeleteItem by remember { mutableStateOf<TransferEntity?>(null) }
    var previewItem by remember { mutableStateOf<TransferEntity?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (uris.isNotEmpty()) onQueueUris(uris)
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onQueueUris(uris)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    imagePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
            ) {
                Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("选图片", color = colors.onAccent)
            }
            OutlinedButton(
                onClick = { filePicker.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Outlined.AttachFile, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("选文件", color = colors.textPrimary)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        ToolsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "本地已接收：${storageSummary.receivedTotalCount} 项 · ${HashUtils.formatBytes(storageSummary.receivedTotalBytes)}",
                        color = colors.textPrimary,
                        style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                    )
                    if (storageSummary.cacheTotalBytes > 0L) {
                        Text(
                            text = "更新包与临时缓存：${HashUtils.formatBytes(storageSummary.cacheTotalBytes)}",
                            color = colors.textMuted,
                            style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize),
                        )
                    }
                }
                ToolsPill(label = "管理清理", onClick = onOpenStorageCleanup)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        SectionHeader(
            title = "传输记录（${transfers.size}）",
            trailing = {
                if (transfers.isNotEmpty()) {
                    ToolsPill(label = "清空记录", accentColor = colors.danger, onClick = onClearAll)
                }
            },
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (transfers.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.SwapHoriz,
                title = "暂无互传任务",
                subtitle = "支持多选或从相册/微信系统分享菜单直发，连接桌面端后自动通过局域网 HTTP 流式互传。",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(transfers, key = { it.id }) { item ->
                    val isImage = item.mimeType.startsWith("image/")
                    val isReceive = item.direction == "receive"
                    val progress = progressMap[item.id]
                    val timeText = remember(item.createdAtMs) {
                        Instant.ofEpochMilli(item.createdAtMs).atZone(ZoneId.systemDefault()).format(transferTimeFmt)
                    }
                    ToolsCard {
                        val badgeText = when (item.status) {
                            "done" -> "已完成"
                            "uploading" -> "上传中"
                            "downloading" -> "下载中"
                            "failed" -> "失败"
                            else -> "待同步"
                        }
                        val badgeColor = when (item.status) {
                            "done" -> colors.success
                            "uploading", "downloading" -> colors.accent
                            "failed" -> colors.danger
                            else -> colors.warning
                        }
                        if (isImage && item.localUri.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                TransferImageThumbnail(
                                    uriString = item.localUri,
                                    onClick = { previewItem = item },
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = item.fileName,
                                            color = colors.textPrimary,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        CodeBadge(text = badgeText, color = badgeColor)
                                    }
                                    Text(
                                        text = "${if (isReceive) "来自电脑" else "发往电脑"} · ${HashUtils.formatBytes(item.sizeBytes)} · $timeText",
                                        color = colors.textMuted,
                                        style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (item.sha256.isNotBlank()) {
                                        CodeBadge(text = "SHA ${item.sha256.take(6)}")
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = if (isImage) Icons.Outlined.Image else Icons.Outlined.AttachFile,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = item.fileName,
                                        color = colors.textPrimary,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                CodeBadge(text = badgeText, color = badgeColor)
                            }
                        }

                        if (progress != null || item.status == "uploading" || item.status == "downloading") {
                            Spacer(modifier = Modifier.height(8.dp))
                            if (progress != null && progress > 0f) {
                                LinearProgressIndicator(
                                    progress = { progress.coerceIn(0f, 1f) },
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
                        }

                        if (!(isImage && item.localUri.isNotBlank())) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${if (isReceive) "来自电脑" else "发往电脑"} · ${HashUtils.formatBytes(item.sizeBytes)} · $timeText",
                                    color = colors.textMuted,
                                    style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize),
                                )
                                if (item.sha256.isNotBlank()) {
                                    CodeBadge(text = "SHA ${item.sha256.take(6)}")
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!isReceive && (item.status == "queued" || item.status == "failed")) {
                                ToolsActionChip(
                                    icon = Icons.Outlined.Refresh,
                                    label = if (item.status == "failed") "重试" else "立即发送",
                                    tint = colors.accent,
                                    onClick = { onRetryUpload(item) },
                                )
                            }
                            if (isImage && item.localUri.isNotBlank()) {
                                ToolsActionChip(
                                    icon = Icons.Outlined.ContentCopy,
                                    label = "复制图片",
                                    tint = colors.accent,
                                    onClick = {
                                        scope.launch {
                                            AndroidClipboardHelper.copyImage(
                                                context = context,
                                                uriString = item.localUri,
                                                mimeType = item.mimeType,
                                                fileName = item.fileName,
                                            )
                                        }
                                    },
                                )
                            }
                            if (item.localUri.isNotBlank() && item.status == "done") {
                                ToolsActionChip(
                                    icon = Icons.Outlined.OpenInNew,
                                    label = "打开",
                                    tint = colors.accent,
                                    onClick = {
                                        runCatching {
                                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(Uri.parse(item.localUri), item.mimeType)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(viewIntent)
                                        }.onFailure {
                                            Toast.makeText(context, "未找到可打开此文件的应用", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                )
                                ToolsActionChip(
                                    icon = Icons.Outlined.Share,
                                    label = "分享",
                                    onClick = {
                                        runCatching {
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = item.mimeType
                                                putExtra(Intent.EXTRA_STREAM, Uri.parse(item.localUri))
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "分享文件"))
                                        }
                                    },
                                )
                            }
                            if (isImage && item.localUri.isNotBlank()) {
                                ToolsActionChip(
                                    icon = Icons.Outlined.DocumentScanner,
                                    label = "送去 OCR",
                                    tint = colors.accent,
                                    onClick = { onSendImageToOcr(Uri.parse(item.localUri)) },
                                )
                            }
                            ToolsActionChip(
                                icon = Icons.Outlined.DeleteOutline,
                                label = "移除",
                                tint = colors.danger,
                                onClick = {
                                    if (StorageCleanupPolicy.canDeleteLocalFileForTransfer(item.direction, item.localUri)) {
                                        pendingDeleteItem = item
                                    } else {
                                        onDeleteTransfer(item, false)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    previewItem?.let { item ->
        TransferImagePreviewDialog(
            fileName = item.fileName,
            uriString = item.localUri,
            onDismiss = { previewItem = null },
            onCopyImage = {
                scope.launch {
                    AndroidClipboardHelper.copyImage(
                        context = context,
                        uriString = item.localUri,
                        mimeType = item.mimeType,
                        fileName = item.fileName,
                    )
                }
            },
            onShare = {
                runCatching {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = item.mimeType
                        putExtra(Intent.EXTRA_STREAM, Uri.parse(item.localUri))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "分享图片"))
                }
            },
            onSendToOcr = {
                previewItem = null
                onSendImageToOcr(Uri.parse(item.localUri))
            },
        )
    }

    pendingDeleteItem?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDeleteItem = null },
            containerColor = colors.cardBg,
            title = { Text("移除接收记录", color = colors.textPrimary) },
            text = {
                Text(
                    text = "「${item.fileName}」已保存到手机本地（${HashUtils.formatBytes(item.sizeBytes)}）。是否同时删除本地文件以释放空间？",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            pendingDeleteItem = null
                            onDeleteTransfer(item, false)
                        },
                    ) {
                        Text("仅删记录", color = colors.textPrimary)
                    }
                    TextButton(
                        onClick = {
                            pendingDeleteItem = null
                            onDeleteTransfer(item, true)
                        },
                    ) {
                        Text("删除记录和文件", color = colors.danger, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteItem = null }) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }
}
