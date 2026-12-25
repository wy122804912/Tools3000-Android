package com.tools3000.android.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

object AndroidClipboardHelper {
    fun readText(context: Context): String? {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
    }

    fun copyText(context: Context, text: String, label: String = "Tools3000", showToast: Boolean = true) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        if (showToast) {
            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
        }
    }
}
