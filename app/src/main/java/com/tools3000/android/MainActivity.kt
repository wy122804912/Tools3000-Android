package com.tools3000.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import com.tools3000.android.data.prefs.UserSettings
import com.tools3000.android.service.SyncForegroundService
import com.tools3000.android.theme.Tools3000Theme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val sharedIncoming = mutableStateOf<SharedIncoming?>(null)
    private val clipboardResumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleShareIntent(intent)

        val app = application as Tools3000App
        setContent {
            val settings by app.repository.settings.collectAsState(initial = UserSettings())
            Tools3000Theme(
                themeMode = settings.themeMode,
                material = settings.material,
                accentPreset = settings.accentPreset,
            ) {
                ToolsAppShell(
                    repository = app.repository,
                    vaultStore = app.vaultStore,
                    vaultAccess = app.vaultAccess,
                    syncEngine = app.syncEngine,
                    appUpdater = app.appUpdater,
                    sharedIncoming = sharedIncoming.value,
                    onConsumeShared = { sharedIncoming.value = null },
                    clipboardResumeTick = clipboardResumeTick.intValue,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as Tools3000App
        app.appUpdater.refreshInstallPermissionFlag()
        lifecycleScope.launch {
            val enabled = app.repository.settings.first().lanSyncEnabled
            val hasPaired = app.repository.getPairedDevicesSnapshot().any { it.protectedSecret.isNotBlank() }
            if (enabled && hasPaired) {
                SyncForegroundService.start(this@MainActivity)
                app.syncEngine.onScreenOn()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            clipboardResumeTick.intValue += 1
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> {
                val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim()
                if (!text.isNullOrBlank()) {
                    sharedIncoming.value = SharedIncoming(inspectText = text)
                }
            }
            Intent.ACTION_SEND -> {
                val type = intent.type.orEmpty()
                if (type.startsWith("text/")) {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (!text.isNullOrBlank()) {
                        sharedIncoming.value = SharedIncoming(text = text)
                    }
                } else {
                    val uri = extractStreamUri(intent)
                    if (uri != null) {
                        sharedIncoming.value = SharedIncoming(uris = listOf(uri))
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = extractStreamUriList(intent)
                if (uris.isNotEmpty()) {
                    sharedIncoming.value = SharedIncoming(uris = uris)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractStreamUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    @Suppress("DEPRECATION")
    private fun extractStreamUriList(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }
}
