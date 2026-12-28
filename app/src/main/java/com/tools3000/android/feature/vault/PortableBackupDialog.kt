package com.tools3000.android.feature.vault

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.tools3000.android.Tools3000App
import com.tools3000.android.theme.ToolsTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.UUID

@Composable
internal fun PortableBackupDialog(
    verify: (String, () -> Unit) -> Unit,
    onRestored: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val service = (context.applicationContext as Tools3000App).portableBackup
    val state by service.statusFlow.collectAsState()
    val scope = rememberCoroutineScope()
    var action by remember { mutableStateOf<PortableAction?>(null) }
    var target by remember { mutableStateOf<Uri?>(null) }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val colors = ToolsTheme.colors

    fun select(next: PortableAction?, uri: Uri? = null) {
        password = ""
        confirmation = ""
        error = ""
        target = uri
        action = next
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) select(PortableAction.SETUP, it)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) select(PortableAction.RESTORE, it)
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) select(PortableAction.EXPORT, it)
    }
    fun launchPicker(block: () -> Unit) {
        runCatching(block).onFailure { error = "无法打开系统文件选择器" }
    }
    val op = action
    val newKey = op == PortableAction.SETUP || op == PortableAction.EXPORT
    val restoring = op == PortableAction.RESTORE
    val title = when (op) {
        null -> "加密文件备份"
        PortableAction.SETUP -> "设置自动备份"
        PortableAction.EXPORT -> "导出加密文件"
        PortableAction.RESTORE -> "从加密文件恢复"
        PortableAction.SAVE -> "立即备份"
        PortableAction.DISABLE -> "关闭自动备份"
    }
    fun cancel() {
        if (!busy) {
            if (op == null) onDismiss() else select(null)
        }
    }
    AlertDialog(
        onDismissRequest = ::cancel,
        title = { Text(title, color = colors.textPrimary) },
        containerColor = colors.cardBg,
        textContentColor = colors.textSecondary,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (op == null) {
                    Text(
                        if (state.enabled) {
                            "自动备份已开启 · 最近写入 " + DateFormat.getDateTimeInstance().format(Date(state.lastBackup))
                        } else "尚未开启自动备份",
                        color = colors.textPrimary,
                    )
                    state.error?.let { Text(it, color = colors.warning) }
                    Text("选择能同步到 Google Drive 的文件夹。密码库变更后自动写入，保留此设备最近 30 份。若 Drive 不支持选择文件夹，请使用同步目录或单次导出。")
                    Button(
                        onClick = { launchPicker { folder.launch(null) } },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (state.enabled) "重设目录和主密码" else "选择自动备份目录") }
                    if (state.enabled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { select(PortableAction.SAVE) }) { Text("立即备份") }
                            TextButton(onClick = { select(PortableAction.DISABLE) }) { Text("关闭自动备份") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            val source = UUID.randomUUID().toString().replace("-", "")
                            launchPicker { save.launch("t3kvault-$source-${System.currentTimeMillis()}.t3kvault") }
                        }) { Text("单次导出") }
                        TextButton(onClick = { launchPicker { open.launch(arrayOf("*/*")) } }) { Text("从文件恢复") }
                    }
                    Text("电脑和手机可互相恢复 .t3kvault 文件。主密码只用于文件加密与恢复，日常解锁仍使用手机通行证。", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(when (op) {
                        PortableAction.SETUP -> "自动备份密钥由本机 Keystore 保护。更改主密码只影响新备份，旧文件仍需原主密码。"
                        PortableAction.EXPORT -> "请为本次导出设置主密码。单次导出不参与自动清理。"
                        PortableAction.RESTORE -> "输入创建这份文件时的主密码。只新增缺少的记录，保留现有密码。"
                        PortableAction.SAVE -> "将完整密码库加密保存到已授权的目录。"
                        PortableAction.DISABLE -> "移除本机自动备份密钥，保留已写入的备份文件。"
                    })
                    if (newKey) Text("请单独妥善保存主密码，遗忘后无法找回备份。", color = colors.warning)
                    if (newKey || restoring) {
                        BackupPasswordField(if (newKey) "主密码（至少 12 个字符）" else "主密码", password, !busy) { password = it }
                    }
                    if (newKey) BackupPasswordField("再次输入主密码", confirmation, !busy) { confirmation = it }
                }
                if (error.isNotBlank()) Text(error, color = colors.warning)
                if (busy) Text("正在处理，请稍候…")
            }
        },
        confirmButton = {
            if (op != null) Button(
                enabled = !busy && (!restoring || password.isNotEmpty()) &&
                    (!newKey || (password.isNotBlank() && password.codePointCount(0, password.length) >= 12 && password == confirmation)),
                onClick = {
                    verify("验证手机通行证以$title") {
                        if (action != op || busy) return@verify
                        busy = true
                        error = ""
                        val key = password.toCharArray()
                        password = ""
                        confirmation = ""
                        scope.launch {
                            try {
                                val message = service.run(op, target, key)
                                if (restoring) onRestored()
                                select(null)
                                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                error = if (restoring) "恢复失败，请核对主密码、文件内容与条目限制。"
                                    else "操作失败，请检查目录权限、可用空间与备份大小（上限 16 MiB）。"
                            } finally {
                                key.fill(0.toChar())
                                busy = false
                            }
                        }
                    }
                },
            ) { Text(if (restoring) "合并恢复" else "确认") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = ::cancel) { Text(if (op == null) "完成" else "取消") }
        },
    )
}

@Composable
private fun BackupPasswordField(label: String, value: String, enabled: Boolean, change: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = change, label = { Text(label) }, singleLine = true,
        enabled = enabled, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(),
    )
}
