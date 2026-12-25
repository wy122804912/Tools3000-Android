package com.tools3000.android.feature.devtools

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tools3000.android.data.AndroidClipboardHelper
import com.tools3000.android.feature.devtools.engine.TimestampConversion
import com.tools3000.android.feature.devtools.engine.TimestampEngine
import com.tools3000.android.theme.CodeBadge
import com.tools3000.android.theme.TabularHeroStyle
import com.tools3000.android.theme.TabularNumberStyle
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme
import kotlinx.coroutines.delay
import java.time.Instant

@Composable
fun TimestampToolScreen(
    initialText: String = "",
    onSendToPc: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    var running by remember { mutableStateOf(true) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var epochInput by remember(initialText) {
        mutableStateOf(initialText.trim().ifBlank { (System.currentTimeMillis() / 1000L).toString() })
    }
    var dateInput by remember { mutableStateOf(TimestampEngine.formatInstantLocal(Instant.now())) }
    var conversion by remember { mutableStateOf<TimestampConversion?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialText) {
        val seed = initialText.trim()
        if (seed.isNotBlank()) {
            TimestampEngine.fromEpochInput(seed)
                .onSuccess {
                    conversion = it
                    dateInput = it.localText
                    errorMsg = null
                }
                .onFailure { errorMsg = it.message }
        }
    }

    LaunchedEffect(running) {
        while (running) {
            nowMs = System.currentTimeMillis()
            delay(100L)
        }
    }

    val nowSec = nowMs / 1000L

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        ToolsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("当前 Unix 秒级时间戳", color = colors.textSecondary, style = MaterialTheme.typography.labelLarge)
                ToolsPill(
                    label = if (running) "暂停" else "继续",
                    icon = if (running) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    selected = running,
                    onClick = { running = !running },
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = nowSec.toString(), color = colors.accent, style = TabularHeroStyle)
            Text(
                text = "毫秒：$nowMs",
                color = colors.textSecondary,
                style = TabularNumberStyle,
            )
            Text(
                text = "本地：${TimestampEngine.formatInstantLocal(Instant.ofEpochMilli(nowMs))}",
                color = colors.textMuted,
                style = TabularNumberStyle,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolsActionChip(
                    icon = Icons.Outlined.ContentCopy,
                    label = "复制秒",
                    tint = colors.accent,
                    onClick = { AndroidClipboardHelper.copyText(context, nowSec.toString()) },
                )
                ToolsActionChip(
                    icon = Icons.Outlined.ContentCopy,
                    label = "复制毫秒",
                    onClick = { AndroidClipboardHelper.copyText(context, nowMs.toString()) },
                )
                ToolsActionChip(
                    icon = Icons.AutoMirrored.Outlined.Send,
                    label = "发电脑",
                    onClick = { onSendToPc(nowSec.toString()) },
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        ToolsCard {
            Text("时间戳 -> 日期时间", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = epochInput,
                onValueChange = { epochInput = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = TabularNumberStyle.copy(color = colors.textPrimary),
                shape = RoundedCornerShape(10.dp),
                placeholder = { Text("10 位秒或 13 位毫秒", color = colors.textMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.borderHairline,
                ),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ToolsPill(label = "转换", selected = true) {
                    TimestampEngine.fromEpochInput(epochInput)
                        .onSuccess {
                            conversion = it
                            dateInput = it.localText
                            errorMsg = null
                        }
                        .onFailure { errorMsg = it.message }
                }
                ToolsPill(label = "今天 0 点") {
                    val ms = TimestampEngine.startOfTodayEpochMillis()
                    epochInput = (ms / 1000L).toString()
                    conversion = TimestampEngine.fromEpochInput(epochInput).getOrNull()
                    errorMsg = null
                }
                ToolsPill(label = "-1 小时") {
                    val sec = (epochInput.toLongOrNull() ?: nowSec) - 3600L
                    epochInput = sec.toString()
                    conversion = TimestampEngine.fromEpochInput(epochInput).getOrNull()
                }
                ToolsPill(label = "+1 天") {
                    val sec = (epochInput.toLongOrNull() ?: nowSec) + 86400L
                    epochInput = sec.toString()
                    conversion = TimestampEngine.fromEpochInput(epochInput).getOrNull()
                }
                ToolsPill(label = "+7 天") {
                    val sec = (epochInput.toLongOrNull() ?: nowSec) + 7 * 86400L
                    epochInput = sec.toString()
                    conversion = TimestampEngine.fromEpochInput(epochInput).getOrNull()
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        ToolsCard {
            Text("日期时间 -> 时间戳", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = dateInput,
                onValueChange = { dateInput = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = TabularNumberStyle.copy(color = colors.textPrimary),
                shape = RoundedCornerShape(10.dp),
                placeholder = { Text("yyyy-MM-dd HH:mm:ss", color = colors.textMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.borderHairline,
                ),
            )
            Spacer(modifier = Modifier.height(8.dp))
            ToolsPill(label = "转换为时间戳", selected = true) {
                TimestampEngine.fromDateTimeInput(dateInput)
                    .onSuccess {
                        conversion = it
                        epochInput = it.epochSeconds.toString()
                        errorMsg = null
                    }
                    .onFailure { errorMsg = it.message }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        errorMsg?.let { msg ->
            ToolsCard(borderColor = colors.danger.copy(alpha = 0.6f)) {
                Text(msg, color = colors.danger, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        conversion?.let { res ->
            ToolsCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("转换结果", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                    CodeBadge("识别为${res.unitDetected}")
                }
                Spacer(modifier = Modifier.height(8.dp))
                ResultLine("本地时间", res.localText)
                ResultLine("UTC 时间", res.utcText)
                ResultLine("ISO-8601", res.isoUtc)
                ResultLine("Unix 秒", res.epochSeconds.toString())
                ResultLine("Unix 毫秒", res.epochMillis.toString())
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolsActionChip(
                        icon = Icons.Outlined.ContentCopy,
                        label = "复制本地时间",
                        tint = colors.accent,
                        onClick = { AndroidClipboardHelper.copyText(context, res.localText) },
                    )
                    ToolsActionChip(
                        icon = Icons.AutoMirrored.Outlined.Send,
                        label = "发电脑",
                        onClick = { onSendToPc("${res.epochSeconds} (${res.localText})") },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun ResultLine(label: String, value: String) {
    val colors = ToolsTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
        Text(value, color = colors.textPrimary, style = TabularNumberStyle)
    }
}
