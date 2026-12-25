package com.tools3000.android.feature.devtools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tools3000.android.data.AndroidClipboardHelper
import com.tools3000.android.feature.devtools.engine.JsonEngine
import com.tools3000.android.feature.devtools.engine.JsonResult
import com.tools3000.android.theme.CodeBadge
import com.tools3000.android.theme.CodeSurface
import com.tools3000.android.theme.MonospaceCodeStyle
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme

@Composable
fun JsonToolScreen(
    initialText: String,
    onSendToPc: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    var input by remember(initialText) { mutableStateOf(initialText) }
    var output by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var viewTree by remember { mutableStateOf(false) }
    var collapsedPaths by remember { mutableStateOf(emptySet<String>()) }

    val parsedElement = remember(input, output) {
        val candidate = output.ifBlank { input }
        (JsonEngine.parse(candidate) as? JsonResult.Success)?.root
    }

    val treeNodes = remember(parsedElement, collapsedPaths) {
        parsedElement?.let { JsonEngine.flattenTree(it, collapsedPaths) }.orEmpty()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = input,
            onValueChange = {
                input = it
                errorMsg = null
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
            textStyle = MonospaceCodeStyle.copy(color = colors.textPrimary),
            shape = RoundedCornerShape(12.dp),
            placeholder = { Text("粘贴或输入 JSON / 转义字符串", color = colors.textMuted, style = MonospaceCodeStyle) },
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
                    AndroidClipboardHelper.readText(context)?.let {
                        input = it
                        errorMsg = null
                    }
                },
            )
            ToolsPill(
                label = "格式化 2",
                selected = true,
                onClick = {
                    when (val res = JsonEngine.format(input, 2)) {
                        is JsonResult.Success -> {
                            output = res.output
                            errorMsg = null
                        }
                        is JsonResult.Failure -> errorMsg = res.message
                    }
                },
            )
            ToolsPill(
                label = "格式化 4",
                onClick = {
                    when (val res = JsonEngine.format(input, 4)) {
                        is JsonResult.Success -> {
                            output = res.output
                            errorMsg = null
                        }
                        is JsonResult.Failure -> errorMsg = res.message
                    }
                },
            )
            ToolsPill(
                label = "压缩",
                onClick = {
                    when (val res = JsonEngine.minify(input)) {
                        is JsonResult.Success -> {
                            output = res.output
                            errorMsg = null
                        }
                        is JsonResult.Failure -> errorMsg = res.message
                    }
                },
            )
            ToolsPill(
                label = "转义",
                onClick = {
                    output = JsonEngine.escapeString(input)
                    errorMsg = null
                },
            )
            ToolsPill(
                label = "去转义",
                onClick = {
                    val res = JsonEngine.unescapeString(input)
                    if (res != null) {
                        output = res
                        errorMsg = null
                    } else {
                        errorMsg = "无法去转义，请确认输入为合法 JSON 字符串"
                    }
                },
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolsPill(label = "代码视图", selected = !viewTree, onClick = { viewTree = false })
                ToolsPill(label = "节点树", selected = viewTree, onClick = { viewTree = true })
            }
            val copyTarget = output.ifBlank { input }
            if (copyTarget.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolsActionChip(
                        icon = Icons.Outlined.ContentCopy,
                        label = "复制",
                        tint = colors.accent,
                        onClick = { AndroidClipboardHelper.copyText(context, copyTarget) },
                    )
                    ToolsActionChip(
                        icon = Icons.AutoMirrored.Outlined.Send,
                        label = "发电脑",
                        onClick = { onSendToPc(copyTarget) },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        errorMsg?.let { msg ->
            ToolsCard(borderColor = colors.danger.copy(alpha = 0.6f)) {
                Text("语法校验失败", color = colors.danger, style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(4.dp))
                Text(msg, color = colors.textPrimary, style = MonospaceCodeStyle)
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (!viewTree) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                CodeSurface(
                    text = output.ifBlank { "点击「格式化」或「压缩」查看结果" },
                )
                Spacer(modifier = Modifier.height(20.dp))
            }
        } else {
            if (treeNodes.isEmpty()) {
                ToolsCard {
                    Text("请输入有效 JSON 以浏览折叠节点树", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(colors.codeBg, RoundedCornerShape(12.dp))
                        .border(1.dp, colors.borderHairline, RoundedCornerShape(12.dp))
                        .padding(vertical = 6.dp),
                ) {
                    items(treeNodes, key = { it.path }) { node ->
                        val isCollapsed = node.path in collapsedPaths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (node.isContainer) {
                                        collapsedPaths = if (isCollapsed) {
                                            collapsedPaths - node.path
                                        } else {
                                            collapsedPaths + node.path
                                        }
                                    } else {
                                        AndroidClipboardHelper.copyText(context, node.copyValue)
                                    }
                                }
                                .padding(
                                    start = (10 + node.depth * 14).dp,
                                    end = 10.dp,
                                    top = 5.dp,
                                    bottom = 5.dp,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (node.isContainer) {
                                Icon(
                                    imageVector = if (isCollapsed) Icons.Outlined.ChevronRight else Icons.Outlined.ExpandMore,
                                    contentDescription = null,
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            } else {
                                Spacer(modifier = Modifier.width(16.dp))
                            }
                            Text(
                                text = node.keyLabel,
                                color = colors.accent,
                                style = MonospaceCodeStyle,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(text = ": ", color = colors.textMuted, style = MonospaceCodeStyle)
                            Text(
                                text = node.preview,
                                color = colors.textPrimary,
                                style = MonospaceCodeStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            CodeBadge(text = node.typeLabel)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
