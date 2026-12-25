package com.tools3000.android.feature.transfer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tools3000.android.data.HashUtils
import com.tools3000.android.data.db.TransferEntity
import com.tools3000.android.theme.CodeBadge
import com.tools3000.android.theme.EmptyStateCard
import com.tools3000.android.theme.SectionHeader
import com.tools3000.android.theme.TabularNumberStyle
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val transferTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@Composable
fun TransferScreen(
    transfers: List<TransferEntity>,
    onQueueUris: (List<Uri>) -> Unit,
    onDeleteTransfer: (Long) -> Unit,
    onClearAll: () -> Unit,
    onSendImageToOcr: (Uri) -> Unit,
) {
    val colors = ToolsTheme.colors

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

        Spacer(modifier = Modifier.height(14.dp))

        SectionHeader(
            title = "传输记录（${transfers.size}）",
            trailing = {
                if (transfers.isNotEmpty()) {
                    ToolsPill(label = "清空", accentColor = colors.danger, onClick = onClearAll)
                }
            },
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (transfers.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.SwapHoriz,
                title = "暂无互传任务",
                subtitle = "支持从此处多选或直接从相册/微信系统分享菜单发送图片与文件。连接桌面端后将通过局域网 HTTP 流式直传。",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(transfers, key = { it.id }) { item ->
                    val isImage = item.mimeType.startsWith("image/")
                    val timeText = remember(item.createdAtMs) {
                        Instant.ofEpochMilli(item.createdAtMs).atZone(ZoneId.systemDefault()).format(transferTimeFmt)
                    }
                    ToolsCard {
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
                            CodeBadge(
                                text = when (item.status) {
                                    "done" -> "已完成"
                                    "failed" -> "失败"
                                    else -> "待同步"
                                },
                                color = when (item.status) {
                                    "done" -> colors.success
                                    "failed" -> colors.danger
                                    else -> colors.warning
                                },
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${HashUtils.formatBytes(item.sizeBytes)} · $timeText",
                                color = colors.textMuted,
                                style = TabularNumberStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize),
                            )
                            if (item.sha256.isNotBlank()) {
                                CodeBadge(text = "SHA256 ${item.sha256.take(8)}")
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isImage) {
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
                                onClick = { onDeleteTransfer(item.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}
