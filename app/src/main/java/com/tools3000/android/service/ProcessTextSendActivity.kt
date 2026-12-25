package com.tools3000.android.service

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.tools3000.android.Tools3000App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 系统划词菜单（ACTION_PROCESS_TEXT）透明极速发送入口。
 * 将用户选中的文本直接推送到当前电脑剪贴板（离线自动入 outbox）后立即退出。
 */
class ProcessTextSendActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw = intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim()
        if (raw.isNullOrBlank()) {
            finish()
            return
        }
        val app = application as Tools3000App
        CoroutineScope(Dispatchers.Main).launch {
            val enabled = runCatching { app.repository.settings.first().lanSyncEnabled }.getOrDefault(false)
            val hasPaired = runCatching {
                app.repository.getPairedDevicesSnapshot().any { it.protectedSecret.isNotBlank() }
            }.getOrDefault(false)
            if (enabled && hasPaired) {
                SyncForegroundService.start(applicationContext)
            }
            val sentLive = app.syncEngine.sendClipboardText(raw, sourceDevice = "划词发送")
            Toast.makeText(
                applicationContext,
                if (sentLive) "已实时发送到电脑" else "已加入待同步队列",
                Toast.LENGTH_SHORT,
            ).show()
            finish()
        }
    }
}
