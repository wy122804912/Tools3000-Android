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
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tools3000.android.data.AndroidClipboardHelper
import com.tools3000.android.feature.devtools.engine.CodecEngine
import com.tools3000.android.theme.CodeBadge
import com.tools3000.android.theme.CodeSurface
import com.tools3000.android.theme.MonospaceCodeStyle
import com.tools3000.android.theme.TabularNumberStyle
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme

enum class CodecMode(val label: String) {
    BASE64("Base64"),
    URL("URL"),
    JWT("JWT"),
    UNICODE("Unicode"),
    HASH("Hash"),
}

@Composable
fun CodecToolScreen(
    initialText: String,
    initialMode: CodecMode = CodecMode.BASE64,
    onSendToPc: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    var mode by remember(initialText, initialMode) { mutableStateOf(initialMode) }
    var input by remember(initialText) { mutableStateOf(initialText) }
    var output by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val jwtResult = remember(input, mode) {
        if (mode == CodecMode.JWT && input.isNotBlank()) CodecEngine.decodeJwt(input) else null
    }
    val hashBundle = remember(input, mode) {
        if (mode == CodecMode.HASH && input.isNotEmpty()) CodecEngine.computeHashes(input) else null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CodecMode.entries.forEach { tab ->
                ToolsPill(
                    label = tab.label,
                    selected = mode == tab,
                    onClick = {
                        mode = tab
                        errorMsg = null
                    },
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = input,
            onValueChange = {
                input = it
                errorMsg = null
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp),
            textStyle = MonospaceCodeStyle.copy(color = colors.textPrimary),
            shape = RoundedCornerShape(12.dp),
            placeholder = {
                Text(
                    when (mode) {
                        CodecMode.BASE64 -> "输入明文或 Base64 字符串"
                        CodecMode.URL -> "输入 URL 或编码串"
                        CodecMode.JWT -> "粘贴 JWT Token（可带 Bearer 前缀）"
                        CodecMode.UNICODE -> "输入中文或 \\uXXXX 序列"
                        CodecMode.HASH -> "输入需要计算摘要的文本"
                    },
                    color = colors.textMuted,
                    style = MonospaceCodeStyle,
                )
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
        ) {
            ToolsPill(
                label = "粘贴",
                icon = Icons.Outlined.ContentPaste,
                onClick = {
                    AndroidClipboardHelper.readText(context)?.let { input = it }
                },
            )
            when (mode) {
                CodecMode.BASE64 -> {
                    ToolsPill(label = "编码", selected = true) {
                        output = CodecEngine.encodeBase64(input, urlSafe = false)
                        errorMsg = null
                    }
                    ToolsPill(label = "解码") {
                        CodecEngine.decodeBase64(input, urlSafe = false)
                            .onSuccess { output = it; errorMsg = null }
                            .onFailure { errorMsg = "Base64 解码失败：${it.message}" }
                    }
                    ToolsPill(label = "URL-Safe 编") {
                        output = CodecEngine.encodeBase64(input, urlSafe = true)
                        errorMsg = null
                    }
                    ToolsPill(label = "URL-Safe 解") {
                        CodecEngine.decodeBase64(input, urlSafe = true)
                            .onSuccess { output = it; errorMsg = null }
                            .onFailure { errorMsg = "URL-Safe 解码失败：${it.message}" }
                    }
                }
                CodecMode.URL -> {
                    ToolsPill(label = "编码", selected = true) {
                        output = CodecEngine.encodeUrl(input)
                        errorMsg = null
                    }
                    ToolsPill(label = "解码") {
                        CodecEngine.decodeUrl(input)
                            .onSuccess { output = it; errorMsg = null }
                            .onFailure { errorMsg = "URL 解码失败" }
                    }
                }
                CodecMode.UNICODE -> {
                    ToolsPill(label = "编码", selected = true) {
                        output = CodecEngine.encodeUnicode(input)
                        errorMsg = null
                    }
                    ToolsPill(label = "解码") {
                        CodecEngine.decodeUnicode(input)
                            .onSuccess { output = it; errorMsg = null }
                            .onFailure { errorMsg = "Unicode 解码失败" }
                    }
                }
                CodecMode.JWT, CodecMode.HASH -> Unit
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        errorMsg?.let { msg ->
            ToolsCard(borderColor = colors.danger.copy(alpha = 0.6f)) {
                Text(msg, color = colors.danger, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        when (mode) {
            CodecMode.JWT -> {
                if (jwtResult == null) {
                    ToolsCard {
                        Text("粘贴 JWT 后自动实时解码 Header 与 Payload，并标注过期状态。", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    jwtResult.onSuccess { jwt ->
                        ToolsCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("过期状态", color = colors.textSecondary, style = MaterialTheme.typography.labelLarge)
                                when (jwt.isExpired) {
                                    true -> CodeBadge("已过期", color = colors.danger)
                                    false -> CodeBadge("有效", color = colors.success)
                                    null -> CodeBadge("未含 exp")
                                }
                            }
                            jwt.issuedAt?.let {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("签发 (iat)：$it", color = colors.textSecondary, style = TabularNumberStyle)
                            }
                            jwt.notBefore?.let {
                                Text("生效 (nbf)：$it", color = colors.textSecondary, style = TabularNumberStyle)
                            }
                            jwt.expiresAt?.let {
                                Text("过期 (exp)：$it", color = colors.textSecondary, style = TabularNumberStyle)
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Header", color = colors.textSecondary, style = MaterialTheme.typography.labelLarge)
                        Spacer(modifier = Modifier.height(4.dp))
                        CodeSurface(jwt.headerJson)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Payload", color = colors.textSecondary, style = MaterialTheme.typography.labelLarge)
                        Spacer(modifier = Modifier.height(4.dp))
                        CodeSurface(jwt.payloadJson)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ToolsActionChip(
                                icon = Icons.Outlined.ContentCopy,
                                label = "复制 Payload",
                                tint = colors.accent,
                                onClick = { AndroidClipboardHelper.copyText(context, jwt.payloadJson) },
                            )
                            ToolsActionChip(
                                icon = Icons.AutoMirrored.Outlined.Send,
                                label = "发电脑",
                                onClick = { onSendToPc(jwt.payloadJson) },
                            )
                        }
                    }.onFailure {
                        ToolsCard(borderColor = colors.danger.copy(alpha = 0.6f)) {
                            Text(it.message ?: "JWT 格式错误", color = colors.danger, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            CodecMode.HASH -> {
                if (hashBundle == null) {
                    ToolsCard {
                        Text("输入内容后实时计算 MD5 / SHA-1 / SHA-256。", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HashRow("MD5", hashBundle.md5, onSendToPc)
                        HashRow("SHA-1", hashBundle.sha1, onSendToPc)
                        HashRow("SHA-256", hashBundle.sha256, onSendToPc)
                    }
                }
            }
            else -> {
                CodeSurface(output.ifBlank { "执行编码或解码后在此显示结果" })
                if (output.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolsActionChip(
                            icon = Icons.Outlined.ContentCopy,
                            label = "复制结果",
                            tint = colors.accent,
                            onClick = { AndroidClipboardHelper.copyText(context, output) },
                        )
                        ToolsActionChip(
                            icon = Icons.AutoMirrored.Outlined.Send,
                            label = "发电脑",
                            onClick = { onSendToPc(output) },
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun HashRow(
    label: String,
    value: String,
    onSendToPc: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    ToolsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            CodeBadge(label)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToolsActionChip(
                    icon = Icons.Outlined.ContentCopy,
                    label = "复制",
                    tint = colors.accent,
                    onClick = { AndroidClipboardHelper.copyText(context, value) },
                )
                ToolsActionChip(
                    icon = Icons.AutoMirrored.Outlined.Send,
                    label = "发电脑",
                    onClick = { onSendToPc(value) },
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(value, color = colors.textPrimary, style = MonospaceCodeStyle)
    }
}
