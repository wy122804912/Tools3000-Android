package com.tools3000.android.service

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.tools3000.android.Tools3000App
import com.tools3000.android.data.AndroidClipboardHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 全透明极速中转 Activity：绕过 Android 10+ 后台禁读系统剪贴板限制。
 * 获焦瞬间读取系统剪贴板并推送到桌面端 Tools3000（离线自动进 outbox），随后立即销毁。
 */
class QuickSendActivity : Activity() {
    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || handled) return
        handled = true
        val text = AndroidClipboardHelper.readText(this)
        if (text.isNullOrBlank()) {
            Toast.makeText(this, "剪贴板为空", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val app = application as Tools3000App
        CoroutineScope(Dispatchers.Main).launch {
            val sentLive = app.syncEngine.sendClipboardText(text, sourceDevice = "快捷磁贴")
            val msg = if (sentLive) "已实时发送到电脑" else "已加入离线待发送队列"
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
