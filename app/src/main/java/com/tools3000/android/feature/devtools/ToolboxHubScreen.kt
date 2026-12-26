package com.tools3000.android.feature.devtools

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.tools3000.android.theme.SectionHeader
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsTheme

enum class ToolRoute {
    REMOTE,
    PASSWORD_VAULT,
    JSON,
    CODEC,
    TIMESTAMP,
    QR_GENERATE,
    QR_SCAN,
    OCR,
}

private data class ToolEntry(
    val route: ToolRoute,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
)

@Composable
fun ToolboxHubScreen(onOpenTool: (ToolRoute) -> Unit) {
    val colors = ToolsTheme.colors
    val pcLinkTools = listOf(
        ToolEntry(ToolRoute.REMOTE, "电脑遥控板", "媒体音量、PPT 翻页、远程截屏回传与一键锁屏", Icons.Outlined.SettingsRemote, colors.accent),
    )
    val devTools = listOf(
        ToolEntry(ToolRoute.JSON, "JSON 工坊", "格式化、压缩、转义、校验与节点折叠树", Icons.Outlined.DataObject, colors.accent),
        ToolEntry(ToolRoute.CODEC, "编解码 / 哈希", "Base64、URL、JWT 过期解析、Unicode、MD5/SHA", Icons.Outlined.Code, Color(0xFF0891B2)),
        ToolEntry(ToolRoute.TIMESTAMP, "时间戳转换", "实时秒/毫秒、双向互转、UTC 与快捷偏移", Icons.Outlined.Schedule, Color(0xFF7C3AED)),
    )
    val hardwareTools = listOf(
        ToolEntry(ToolRoute.PASSWORD_VAULT, "手机密码库", "独立加密存储，手机通行证解锁（可选 1 小时免验）与备份到电脑", Icons.Outlined.Lock, Color(0xFF0F766E)),
        ToolEntry(ToolRoute.QR_SCAN, "扫码识别", "配对桌面端、识别 URL / Wi-Fi / 文本一键发电脑", Icons.Outlined.QrCodeScanner, Color(0xFF059669)),
        ToolEntry(ToolRoute.QR_GENERATE, "生成二维码", "文本或剪贴板转白底高对比二维码，支持保存分享", Icons.Outlined.QrCode2, Color(0xFFD97706)),
        ToolEntry(ToolRoute.OCR, "拍照 OCR", "本地中英文离线识别，结果编辑后直发电脑剪贴板", Icons.Outlined.DocumentScanner, Color(0xFFE11D48)),
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
    ) {
        item {
            SectionHeader(title = "电脑联动（连接电脑可用）")
            Spacer(modifier = Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                pcLinkTools.forEach { entry ->
                    ToolEntryCard(entry = entry, onClick = { onOpenTool(entry.route) })
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(title = "手机原生效率工具（离线可用）")
            Spacer(modifier = Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                hardwareTools.forEach { entry ->
                    ToolEntryCard(entry = entry, onClick = { onOpenTool(entry.route) })
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(title = "开发工具箱（离线可用）")
            Spacer(modifier = Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                devTools.forEach { entry ->
                    ToolEntryCard(entry = entry, onClick = { onOpenTool(entry.route) })
                }
            }
        }
    }
}

@Composable
private fun ToolEntryCard(
    entry: ToolEntry,
    onClick: () -> Unit,
) {
    val colors = ToolsTheme.colors
    ToolsCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(entry.accent.copy(alpha = if (colors.isDark) 0.22f else 0.12f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = null,
                    tint = entry.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = entry.subtitle,
                    color = colors.textMuted,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}
