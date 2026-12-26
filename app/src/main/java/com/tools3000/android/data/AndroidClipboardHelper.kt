package com.tools3000.android.data

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object AndroidClipboardHelper {
    private const val SHARED_COPY_PREFIX = "clip_copy_"
    private const val EXTRA_IS_SENSITIVE_COMPAT = "android.content.extra.IS_SENSITIVE"
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingClearRunnable: Runnable? = null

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

    fun copySensitiveText(
        context: Context,
        text: String,
        label: String = "Tools3000 Password",
        autoClearMs: Long = 30_000L,
    ) {
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text)
        clip.description.extras = PersistableBundle().apply {
            val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ClipDescription.EXTRA_IS_SENSITIVE
            } else {
                EXTRA_IS_SENSITIVE_COMPAT
            }
            putBoolean(key, true)
        }
        cm.setPrimaryClip(clip)
        val expectedHash = HashUtils.sha256Hex(text)
        pendingClearRunnable?.let { mainHandler.removeCallbacks(it) }
        val clearTask = Runnable {
            pendingClearRunnable = null
            val current = readText(appContext) ?: return@Runnable
            if (HashUtils.sha256Hex(current) == expectedHash) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { cm.clearPrimaryClip() }
                } else {
                    runCatching { cm.setPrimaryClip(ClipData.newPlainText("", "")) }
                }
            }
        }
        pendingClearRunnable = clearTask
        mainHandler.postDelayed(clearTask, autoClearMs)
        val seconds = (autoClearMs / 1000L).coerceAtLeast(1L)
        Toast.makeText(appContext, "已复制密码（${seconds} 秒后自动清空剪贴板）", Toast.LENGTH_SHORT).show()
    }

    suspend fun copyImage(
        context: Context,
        uriString: String,
        mimeType: String,
        fileName: String,
    ): Boolean {
        val appContext = context.applicationContext
        val contentUri = withContext(Dispatchers.IO) {
            runCatching {
                val srcUri = Uri.parse(uriString)
                val sharedDir = File(appContext.cacheDir, "shared").apply { mkdirs() }
                sharedDir.listFiles { f -> f.isFile && f.name.startsWith(SHARED_COPY_PREFIX) }
                    ?.forEach { old -> runCatching { old.delete() } }

                val ext = resolveImageExtension(mimeType, fileName)
                val destFile = File(sharedDir, "$SHARED_COPY_PREFIX${System.currentTimeMillis()}.$ext")
                val inputStream = if (srcUri.scheme.equals("file", ignoreCase = true)) {
                    val path = srcUri.path ?: return@runCatching null
                    File(path).inputStream()
                } else {
                    appContext.contentResolver.openInputStream(srcUri)
                } ?: return@runCatching null

                inputStream.use { input ->
                    destFile.outputStream().use { out ->
                        input.copyTo(out, 32 * 1024)
                    }
                }
                FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", destFile)
            }.getOrNull()
        }

        return withContext(Dispatchers.Main) {
            if (contentUri == null) {
                Toast.makeText(appContext, "无法读取图片文件", Toast.LENGTH_SHORT).show()
                return@withContext false
            }
            val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return@withContext false
            val clip = ClipData.newUri(
                appContext.contentResolver,
                fileName.ifBlank { "Tools3000 Image" },
                contentUri,
            )
            cm.setPrimaryClip(clip)
            Toast.makeText(appContext, "已复制图片到剪贴板", Toast.LENGTH_SHORT).show()
            true
        }
    }

    private fun resolveImageExtension(mimeType: String, fileName: String): String {
        val fromName = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (fromName in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif")) {
            return fromName
        }
        return when (mimeType.lowercase(Locale.US)) {
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/bmp" -> "bmp"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            else -> "png"
        }
    }
}
