package com.tools3000.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.tools3000.android.MainActivity
import com.tools3000.android.Tools3000App
import com.tools3000.android.data.AndroidClipboardHelper
import com.tools3000.android.data.HashUtils
import com.tools3000.android.feature.clipboard.ClipboardSmartDetector
import com.tools3000.android.sync.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SyncForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val app = application as Tools3000App
            when (intent.action) {
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT,
                -> app.syncEngine.onScreenOn()
                Intent.ACTION_SCREEN_OFF -> app.syncEngine.onScreenOff()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        val app = application as Tools3000App
        val initial = buildStatusNotification("正在连接桌面端 Tools3000...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(STATUS_NOTIFY_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(STATUS_NOTIFY_ID, initial)
        }
        registerScreenReceiver()
        app.syncEngine.start()

        scope.launch {
            app.syncEngine.connectionState.collect { state ->
                val text = when (state) {
                    ConnectionState.Unpaired -> "尚未配对电脑"
                    is ConnectionState.Connecting -> "正在连接 ${state.deviceName}..."
                    is ConnectionState.Disconnected -> "已断开：${state.deviceName}（等待重连）"
                    is ConnectionState.Connected -> "已连接 ${state.deviceName}（${state.channel.label} · ${state.host}）"
                }
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(STATUS_NOTIFY_ID, buildStatusNotification(text))
            }
        }

        scope.launch {
            app.syncEngine.incomingEvents.collect { evt ->
                val notifyEnabled = app.repository.settings.first().notifyOnReceive
                if (notifyEnabled) {
                    showIncomingClipNotification(evt.text, evt.originName)
                }
            }
        }

        scope.launch {
            app.syncEngine.incomingFileEvents.collect { evt ->
                showIncomingFileNotification(evt.fileName, evt.originName)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            unregisterScreenReceiver()
            (application as Tools3000App).syncEngine.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        (application as Tools3000App).syncEngine.start()
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        unregisterScreenReceiver()
        scope.cancel()
        super.onDestroy()
    }

    private fun registerScreenReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    private fun unregisterScreenReceiver() {
        if (!receiverRegistered) return
        runCatching {
            unregisterReceiver(screenReceiver)
        }
        receiverRegistered = false
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val statusChannel = NotificationChannel(
            CHANNEL_STATUS,
            "局域网同步连接状态",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            description = "维持与 Tools3000 桌面端的实时连接"
        }
        val incomingChannel = NotificationChannel(
            CHANNEL_INCOMING,
            "电脑剪贴板推送",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            setSound(null, null)
            enableVibration(false)
            description = "收到电脑新复制内容时提供一键复制按钮"
        }
        nm.createNotificationChannel(statusChannel)
        nm.createNotificationChannel(incomingChannel)
    }

    private fun buildStatusNotification(content: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Tools3000 实时同步")
            .setContentText(content)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun showIncomingClipNotification(text: String, originName: String) {
        val copyIntent = Intent(this, CopyClipReceiver::class.java).apply {
            action = CopyClipReceiver.ACTION_COPY_CLIP
            putExtra(CopyClipReceiver.EXTRA_TEXT, text)
        }
        val copyPending = PendingIntent.getBroadcast(
            this,
            text.hashCode(),
            copyIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val preview = text.replace('\n', ' ').take(120)
        val builder = NotificationCompat.Builder(this, CHANNEL_INCOMING)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("来自 $originName")
            .setContentText(preview)
            .setAutoCancel(true)
            .setSilent(true)
            .addAction(0, "复制", copyPending)
        ClipboardSmartDetector.extractFirstHttpUrl(text)?.let { url ->
            val openUrlIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val openUrlPending = PendingIntent.getActivity(
                this,
                url.hashCode() xor 0x55AA,
                openUrlIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, "打开", openUrlPending)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(INCOMING_NOTIFY_ID, builder.build())
    }

    private fun showIncomingFileNotification(fileName: String, originName: String) {
        val openIntent = PendingIntent.getActivity(
            this,
            fileName.hashCode(),
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_INCOMING)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("已收到来自 $originName 的文件")
            .setContentText(fileName)
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(FILE_NOTIFY_ID, notification)
    }

    companion object {
        const val CHANNEL_STATUS = "tools3000_sync_status"
        const val CHANNEL_INCOMING = "tools3000_sync_incoming"
        const val STATUS_NOTIFY_ID = 3001
        const val INCOMING_NOTIFY_ID = 3002
        const val FILE_NOTIFY_ID = 3003
        const val ACTION_STOP = "com.tools3000.android.ACTION_STOP_SYNC"

        fun start(context: Context) {
            val intent = Intent(context, SyncForegroundService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SyncForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching {
                context.startService(intent)
            }
        }
    }
}

class CopyClipReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_COPY_CLIP) return
        val text = intent.getStringExtra(EXTRA_TEXT) ?: return
        val app = context.applicationContext as? Tools3000App
        app?.syncEngine?.echoGuard?.mark(HashUtils.sha256Hex(text))
        AndroidClipboardHelper.copyText(context, text, showToast = true)
    }

    companion object {
        const val ACTION_COPY_CLIP = "com.tools3000.android.ACTION_COPY_CLIP"
        const val EXTRA_TEXT = "extra_text"
    }
}
