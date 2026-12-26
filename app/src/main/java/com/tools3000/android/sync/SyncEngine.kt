package com.tools3000.android.sync

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import com.tools3000.android.data.AppRepository
import com.tools3000.android.data.HashUtils
import com.tools3000.android.data.crypto.KeystoreCipher
import com.tools3000.android.data.db.PairedDeviceEntity
import com.tools3000.android.data.db.TransferEntity
import com.tools3000.android.feature.clipboard.ClipboardSmartDetector
import com.tools3000.android.feature.qr.ParsedQrPayload
import com.tools3000.android.feature.vault.PasswordVaultStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class IncomingClipEvent(
    val text: String,
    val originName: String,
    val contentHash: String,
)

data class IncomingFileEvent(
    val fileName: String,
    val originName: String,
    val localUri: String,
)

internal data class HeartbeatEvalResult(
    val missedHeartbeats: Int,
    val shouldReconnect: Boolean,
)

internal object HeartbeatPolicy {
    const val PING_INTERVAL_MS = 30_000L
    const val MIN_PING_GAP_MS = 25_000L
    const val PING_TIMEOUT_MS = 12_000L
    const val MAX_MISSED_HEARTBEATS = 2
    const val PROBE_IDLE_THRESHOLD_MS = 5_000L
    const val PROBE_TIMEOUT_MS = 4_500L
    const val MAX_AUTO_RECONNECT_ATTEMPTS = 6
    private val RECONNECT_BACKOFF_MS = longArrayOf(1_500L, 3_000L, 5_000L, 8_000L, 10_000L, 15_000L)

    fun evaluateMissedHeartbeat(
        nowMs: Long,
        lastPingSentMs: Long,
        lastActivityMs: Long,
        currentMissed: Int,
        timeoutMs: Long = PING_TIMEOUT_MS,
        maxMissed: Int = MAX_MISSED_HEARTBEATS,
    ): HeartbeatEvalResult {
        val awaitingPong = lastPingSentMs > 0L && lastPingSentMs > lastActivityMs && (nowMs - lastPingSentMs) >= timeoutMs
        val nextMissed = if (awaitingPong) currentMissed + 1 else currentMissed
        return HeartbeatEvalResult(
            missedHeartbeats = nextMissed,
            shouldReconnect = nextMissed >= maxMissed,
        )
    }

    fun shouldSendPingNow(
        nowMs: Long,
        lastPingSentMs: Long,
        minGapMs: Long = MIN_PING_GAP_MS,
    ): Boolean = lastPingSentMs == 0L || (nowMs - lastPingSentMs) >= minGapMs

    fun isProbeTimedOut(
        probeSentAtMs: Long,
        lastActivityMs: Long,
    ): Boolean = lastActivityMs < probeSentAtMs

    fun shouldAutoReconnect(
        stopped: Boolean,
        screenInteractive: Boolean,
    ): Boolean = !stopped && screenInteractive

    fun nextReconnectDelayMs(attempt: Int): Long? {
        if (attempt < 1 || attempt > MAX_AUTO_RECONNECT_ATTEMPTS) return null
        return RECONNECT_BACKOFF_MS[attempt - 1]
    }
}

class SyncEngine(
    private val context: Context,
    private val repository: AppRepository,
    private val vaultStore: PasswordVaultStore? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    // WebSocket 专用客户端：禁用 readTimeout 与 OkHttp 短周期 Ping，改由可控应用层心跳保活
    private val wsClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(0, TimeUnit.MILLISECONDS)
        .build()

    // 流式文件传输客户端：禁用写入超时，支持大文件 64KB 分块传输
    private val fileClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(0, TimeUnit.MILLISECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    val echoGuard = EchoGuard(3000L)

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unpaired)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _incomingEvents = MutableSharedFlow<IncomingClipEvent>(extraBufferCapacity = 32)
    val incomingEvents: SharedFlow<IncomingClipEvent> = _incomingEvents.asSharedFlow()

    private val _incomingFileEvents = MutableSharedFlow<IncomingFileEvent>(extraBufferCapacity = 16)
    val incomingFileEvents: SharedFlow<IncomingFileEvent> = _incomingFileEvents.asSharedFlow()

    private val _transferProgress = MutableStateFlow<Map<Long, Float>>(emptyMap())
    val transferProgress: StateFlow<Map<Long, Float>> = _transferProgress.asStateFlow()

    @Volatile
    private var activeWs: WebSocket? = null

    @Volatile
    private var activeSessionKey: ByteArray? = null

    @Volatile
    private var activeDevice: PairedDeviceEntity? = null

    @Volatile
    private var activeEndpoint: ResolvedEndpoint? = null

    @Volatile
    private var stopped = true

    @Volatile
    private var screenInteractive = true

    @Volatile
    private var lastActivityMs = 0L

    @Volatile
    private var lastPingSentMs = 0L

    @Volatile
    private var missedHeartbeats = 0

    private var reconnectJob: Job? = null
    private var heartbeatJob: Job? = null
    private var probeCheckJob: Job? = null
    private var networkRegistered = false
    private val pendingAckOutbox = ConcurrentHashMap<String, Long>()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive)) {
                probeOrReconnect()
            }
        }

        override fun onLost(network: Network) {
            if (HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive)) {
                probeOrReconnect()
            }
        }
    }

    private fun isDeviceInteractive(): Boolean =
        runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isInteractive ?: true
        }.getOrDefault(true)

    fun start() {
        stopped = false
        screenInteractive = isDeviceInteractive()
        if (!networkRegistered) {
            runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val req = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm?.registerNetworkCallback(req, networkCallback)
                networkRegistered = true
            }
        }
        if (screenInteractive) {
            ensureConnected()
        }
    }

    fun stop() {
        stopped = true
        if (networkRegistered) {
            runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(networkCallback)
            }
            networkRegistered = false
        }
        heartbeatJob?.cancel()
        heartbeatJob = null
        probeCheckJob?.cancel()
        probeCheckJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        closeActiveSocket()
    }

    fun onScreenOff() {
        screenInteractive = false
        heartbeatJob?.cancel()
        heartbeatJob = null
        probeCheckJob?.cancel()
        probeCheckJob = null
        reconnectJob?.cancel()
        reconnectJob = null
    }

    fun onScreenOn() {
        screenInteractive = true
        if (stopped) return
        val ws = activeWs
        if (ws != null && _connectionState.value is ConnectionState.Connected && heartbeatJob?.isActive != true) {
            startHeartbeatLoop(ws)
        }
        probeOrReconnect()
    }

    fun ensureConnected() {
        if (!HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive)) return
        if (activeWs != null && _connectionState.value is ConnectionState.Connected) return
        if (activeWs != null) return
        if (reconnectJob?.isActive == true) return
        triggerReconnect()
    }

    fun onHeartbeatTick() {
        if (!HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive)) return
        val ws = activeWs
        val key = activeSessionKey
        if (ws == null || key == null || _connectionState.value !is ConnectionState.Connected) {
            ensureConnected()
            return
        }
        val now = System.currentTimeMillis()
        val eval = HeartbeatPolicy.evaluateMissedHeartbeat(
            nowMs = now,
            lastPingSentMs = lastPingSentMs,
            lastActivityMs = lastActivityMs,
            currentMissed = missedHeartbeats,
        )
        missedHeartbeats = eval.missedHeartbeats
        if (eval.shouldReconnect) {
            forceReconnectNow()
            return
        }
        if (!sendAppPing(ws, key, now)) {
            forceReconnectNow()
            return
        }
        lastPingSentMs = now
    }

    fun probeOrReconnect() {
        if (stopped) return
        val ws = activeWs
        val key = activeSessionKey
        if (ws == null || key == null || _connectionState.value !is ConnectionState.Connected) {
            triggerReconnect()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastActivityMs < HeartbeatPolicy.PROBE_IDLE_THRESHOLD_MS) {
            return
        }
        if (!sendAppPing(ws, key, now)) {
            forceReconnectNow()
            return
        }
        lastPingSentMs = now
        val probeSentAt = now
        probeCheckJob?.cancel()
        probeCheckJob = scope.launch {
            delay(HeartbeatPolicy.PROBE_TIMEOUT_MS)
            if (stopped) return@launch
            if (activeWs === ws && HeartbeatPolicy.isProbeTimedOut(probeSentAt, lastActivityMs)) {
                forceReconnectNow()
            }
        }
    }

    private fun startHeartbeatLoop(webSocket: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive) && activeWs === webSocket) {
                delay(HeartbeatPolicy.PING_INTERVAL_MS)
                if (!HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive) || activeWs !== webSocket) break
                if (HeartbeatPolicy.shouldSendPingNow(System.currentTimeMillis(), lastPingSentMs)) {
                    onHeartbeatTick()
                }
            }
        }
    }

    private fun sendAppPing(ws: WebSocket, sessionKey: ByteArray, nowMs: Long): Boolean {
        val plain = buildJsonObject {
            put("type", "ping")
            put("ts", nowMs)
        }.toString()
        val env = LanCrypto.encryptEnvelope(plain, sessionKey)
        return ws.send(env)
    }

    private fun forceReconnectNow() {
        val devName = activeDevice?.name
        heartbeatJob?.cancel()
        heartbeatJob = null
        probeCheckJob?.cancel()
        probeCheckJob = null
        closeActiveSocket()
        if (!devName.isNullOrBlank()) {
            _connectionState.value = ConnectionState.Disconnected(devName)
        }
        if (HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive)) {
            triggerReconnect()
        }
    }

    fun selectActiveDevice(deviceId: String) {
        scope.launch {
            repository.settingsStore.setActiveDeviceId(deviceId)
            closeActiveSocket()
            triggerReconnect(manual = true)
        }
    }

    fun handleDeviceRemoved(deviceId: String) {
        scope.launch {
            val preferredId = repository.settings.first().activeDeviceId
            if (activeDevice?.deviceId == deviceId || preferredId == deviceId) {
                repository.settingsStore.setActiveDeviceId("")
                activeDevice = null
                closeActiveSocket()
                triggerReconnect(manual = true)
            } else {
                triggerReconnect()
            }
        }
    }

    fun triggerReconnect(manual: Boolean = false) {
        if (manual) {
            screenInteractive = true
        }
        if (stopped) return
        if (!manual && !HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive)) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            var attempt = 0
            while (!stopped && (manual || screenInteractive)) {
                val devices = repository.getPairedDevicesSnapshot()
                val preferredId = repository.settings.first().activeDeviceId
                val target = selectTargetDevice(devices, preferredId)
                if (target == null) {
                    _connectionState.value = ConnectionState.Unpaired
                    return@launch
                }
                val secretBytes = KeystoreCipher.decryptFromString(target.protectedSecret)
                if (secretBytes == null || secretBytes.size != 32) {
                    _connectionState.value = ConnectionState.Disconnected(target.name)
                    return@launch
                }
                val sessionKey = LanCrypto.deriveSessionKey(secretBytes)
                _connectionState.value = ConnectionState.Connecting(target.name)

                val discovered = DiscoveryManager.discover(timeoutMs = 700)
                val endpoint = EndpointResolver.resolve(target, discovered)
                if (endpoint != null) {
                    if (endpoint.channel == ChannelKind.LAN && endpoint.host != target.lanHost) {
                        repository.updateDeviceLanEndpoint(target.deviceId, endpoint.host, endpoint.port)
                    }
                    openWebSocket(target, sessionKey, endpoint)
                    return@launch
                }

                _connectionState.value = ConnectionState.Disconnected(target.name)
                attempt += 1
                val waitMs = HeartbeatPolicy.nextReconnectDelayMs(attempt) ?: return@launch
                delay(waitMs)
            }
        }
    }

    suspend fun pairWithQr(pair: ParsedQrPayload.Tools3000Pair): Result<PairedDeviceEntity> = withContext(Dispatchers.IO) {
        if (pair.secret.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("配对码缺少密钥字段，请使用桌面端最新 Tools3000 生成"))
        }
        val secretBytes = runCatching { Base64.getDecoder().decode(pair.secret) }.getOrNull()
        if (secretBytes == null || secretBytes.size != 32) {
            return@withContext Result.failure(IllegalArgumentException("配对密钥格式无效"))
        }
        val sessionKey = LanCrypto.deriveSessionKey(secretBytes)
        val mobileId = repository.settingsStore.getOrCreateMobileDeviceId()
        val mobileName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }
        val ts = System.currentTimeMillis().toString()
        val sig = LanCrypto.signPairRequest(sessionKey, pair.pairCode, mobileId, ts)

        val bodyJson = buildJsonObject {
            put("deviceId", mobileId)
            put("name", mobileName)
            put("pairCode", pair.pairCode)
            put("ts", ts)
            put("sig", sig)
        }.toString()

        val candidates = pair.hosts.ifEmpty { listOf("192.168.3.1") }
        var lastError = "无法连接到桌面端，请确认同一局域网或已连接 OpenVPN"
        for (host in candidates) {
            val req = Request.Builder()
                .url("http://$host:${pair.port}/api/v1/pair")
                .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            val ok = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    val respBody = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        lastError = "配对被拒绝 (${resp.code})：$respBody"
                        return@use false
                    }
                    val obj = json.parseToJsonElement(respBody) as? JsonObject ?: return@use false
                    obj["ok"]?.jsonPrimitive?.booleanOrNull == true
                }
            }.getOrElse {
                lastError = it.message ?: lastError
                false
            }
            if (ok) {
                val protectedSecret = KeystoreCipher.encryptToString(secretBytes)
                val lanHost = if (host.startsWith("192.168.")) host else (candidates.firstOrNull { it.startsWith("192.168.") } ?: host)
                val existingVpnHost = repository.getPairedDevicesSnapshot()
                    .firstOrNull { it.deviceId == pair.deviceId }
                    ?.vpnHost
                    .orEmpty()
                val vpnHost = candidates.firstOrNull { it.startsWith("10.") && it != lanHost }
                    .orEmpty()
                    .ifBlank { existingVpnHost }
                val entity = PairedDeviceEntity(
                    deviceId = pair.deviceId,
                    name = pair.name,
                    lanHost = lanHost,
                    vpnHost = vpnHost,
                    port = pair.port,
                    fingerprint = pair.fingerprint,
                    protectedSecret = protectedSecret,
                    lastSeenMs = System.currentTimeMillis(),
                )
                repository.upsertDevice(entity)
                repository.settingsStore.setActiveDeviceId(entity.deviceId)
                closeActiveSocket()
                triggerReconnect(manual = true)
                return@withContext Result.success(entity)
            }
        }
        Result.failure(IllegalStateException(lastError))
    }

    suspend fun sendClipboardText(rawText: String, sourceDevice: String = "本机"): Boolean {
        if (vaultStore?.isProtectedText(rawText) == true) return false
        val saved = repository.saveClipboardText(rawText, sourceDevice = sourceDevice, enqueueSend = false)
            ?: return false
        val ws = activeWs
        val key = activeSessionKey
        if (ws != null && key != null && _connectionState.value is ConnectionState.Connected) {
            val msgId = UUID.randomUUID().toString()
            val mobileId = repository.settingsStore.getOrCreateMobileDeviceId()
            val mobileName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }
            val plain = buildJsonObject {
                put("type", "clipboard.upsert")
                put("msgId", msgId)
                put("originDeviceId", mobileId)
                put("originName", mobileName)
                put("sentAtMs", System.currentTimeMillis())
                put(
                    "payload",
                    buildJsonObject {
                        put("kind", saved.kind)
                        put("text", saved.text)
                        put("contentHash", saved.contentHash)
                        put("pinned", saved.pinned)
                        put("note", saved.note)
                        put("updatedAtMs", saved.updatedAtMs)
                    },
                )
            }.toString()
            val env = LanCrypto.encryptEnvelope(plain, key)
            if (ws.send(env)) {
                scope.launch { flushOutbox(ws, key, mobileId) }
                return true
            }
        }
        repository.enqueueClipboard(saved)
        return false
    }

    suspend fun openUrlOnPc(rawUrl: String): Result<String> {
        val url = ClipboardSmartDetector.extractFirstHttpUrl(rawUrl)
            ?: return Result.failure(IllegalArgumentException("仅支持 http/https 链接"))
        val state = _connectionState.value as? ConnectionState.Connected
        val ws = activeWs
        val key = activeSessionKey
        if (state == null || ws == null || key == null) {
            return Result.failure(IllegalStateException("电脑未连接，无法在电脑打开链接"))
        }
        val mobileId = repository.settingsStore.getOrCreateMobileDeviceId()
        val mobileName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }
        val plain = buildOpenUrlMessagePlain(
            url = url,
            msgId = UUID.randomUUID().toString(),
            originDeviceId = mobileId,
            originName = mobileName,
            sentAtMs = System.currentTimeMillis(),
        )
        val env = LanCrypto.encryptEnvelope(plain, key)
        return if (ws.send(env)) {
            Result.success(state.deviceName)
        } else {
            Result.failure(IllegalStateException("发送失败，请重试"))
        }
    }

    suspend fun sendRemoteAction(action: RemoteAction): Result<String> {
        val state = _connectionState.value as? ConnectionState.Connected
        val ws = activeWs
        val key = activeSessionKey
        if (state == null || ws == null || key == null) {
            return Result.failure(IllegalStateException("电脑未连接，无法执行遥控动作"))
        }
        val mobileId = repository.settingsStore.getOrCreateMobileDeviceId()
        val mobileName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }
        val plain = buildRemoteActionMessagePlain(
            action = action.wireId,
            msgId = UUID.randomUUID().toString(),
            originDeviceId = mobileId,
            originName = mobileName,
            sentAtMs = System.currentTimeMillis(),
        )
        val env = LanCrypto.encryptEnvelope(plain, key)
        return if (ws.send(env)) {
            Result.success(state.deviceName)
        } else {
            Result.failure(IllegalStateException("指令发送失败，请重试"))
        }
    }

    suspend fun uploadVaultBackup(backupPlainJson: String, revision: Long): Result<VaultBackupUploadResult> =
        withContext(Dispatchers.IO) {
            val state = _connectionState.value as? ConnectionState.Connected
            val ep = activeEndpoint
            val key = activeSessionKey
            if (state == null || ep == null || key == null) {
                return@withContext Result.failure(IllegalStateException("电脑未连接，无法上传备份"))
            }
            val mobileId = repository.settingsStore.getOrCreateMobileDeviceId()
            val path = "/api/v1/vault/backup"
            val ts = System.currentTimeMillis().toString()
            val sig = LanCrypto.signRequest(key, "POST", path, ts)
            val env = LanCrypto.encryptEnvelope(backupPlainJson, key)
            val req = Request.Builder()
                .url("http://${ep.host}:${ep.port}$path")
                .addHeader("X-T3K-Device", mobileId)
                .addHeader("X-T3K-Ts", ts)
                .addHeader("X-T3K-Sig", sig)
                .post(env.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            runCatching {
                fileClient.newCall(req).execute().use { resp ->
                    val respBody = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("备份失败 (${resp.code})：$respBody")
                    }
                    val parsed = parseVaultBackupUploadResponse(respBody).getOrThrow()
                    vaultStore?.clearPendingBackup()
                    val backedAt = if (parsed.backedUpAtMs > 0L) parsed.backedUpAtMs else System.currentTimeMillis()
                    repository.settingsStore.setVaultLastBackupMeta(
                        atMs = backedAt,
                        revision = if (parsed.revision > 0L) parsed.revision else revision,
                        deviceName = state.deviceName,
                    )
                    parsed
                }
            }
        }

    fun triggerAutoVaultBackupIfNeeded() {
        val store = vaultStore ?: return
        scope.launch {
            val currentSettings = repository.settings.first()
            if (!currentSettings.vaultAutoBackupToPc) return@launch
            if (_connectionState.value !is ConnectionState.Connected) return@launch
            val pending = store.readPendingBackup()
            if (pending != null) {
                uploadVaultBackup(pending.first, pending.second)
            }
        }
    }

    suspend fun listRemoteVaultBackups(): Result<List<RemoteVaultBackupInfo>> = withContext(Dispatchers.IO) {
        val ep = activeEndpoint
        val key = activeSessionKey
        if (_connectionState.value !is ConnectionState.Connected || ep == null || key == null) {
            return@withContext Result.failure(IllegalStateException("电脑未连接，无法读取备份列表"))
        }
        val mobileId = repository.settingsStore.getOrCreateMobileDeviceId()
        val path = "/api/v1/vault/backups"
        val ts = System.currentTimeMillis().toString()
        val sig = LanCrypto.signRequest(key, "GET", path, ts)
        val req = Request.Builder()
            .url("http://${ep.host}:${ep.port}$path")
            .addHeader("X-T3K-Device", mobileId)
            .addHeader("X-T3K-Ts", ts)
            .addHeader("X-T3K-Sig", sig)
            .get()
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("读取备份列表失败 (${resp.code})")
                }
                val envText = resp.body?.string().orEmpty()
                val plain = LanCrypto.decryptEnvelope(envText, key).getOrThrow()
                parseRemoteVaultBackupsList(plain).getOrThrow()
            }
        }
    }

    suspend fun downloadRemoteVaultBackup(backupId: String): Result<String> = withContext(Dispatchers.IO) {
        val ep = activeEndpoint
        val key = activeSessionKey
        if (_connectionState.value !is ConnectionState.Connected || ep == null || key == null) {
            return@withContext Result.failure(IllegalStateException("电脑未连接，无法下载备份"))
        }
        val safeId = backupId.trim()
        if (safeId.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("备份标识无效"))
        }
        val mobileId = repository.settingsStore.getOrCreateMobileDeviceId()
        val path = "/api/v1/vault/backup/$safeId"
        val ts = System.currentTimeMillis().toString()
        val sig = LanCrypto.signRequest(key, "GET", path, ts)
        val req = Request.Builder()
            .url("http://${ep.host}:${ep.port}$path")
            .addHeader("X-T3K-Device", mobileId)
            .addHeader("X-T3K-Ts", ts)
            .addHeader("X-T3K-Sig", sig)
            .get()
            .build()
        runCatching {
            fileClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("下载备份失败 (${resp.code})")
                }
                val envText = resp.body?.string().orEmpty()
                LanCrypto.decryptEnvelope(envText, key).getOrThrow()
            }
        }
    }

    private suspend fun openWebSocket(
        device: PairedDeviceEntity,
        sessionKey: ByteArray,
        endpoint: ResolvedEndpoint,
    ) {
        closeActiveSocket()
        val mobileId = repository.settingsStore.getOrCreateMobileDeviceId()
        val path = "/ws/v1"
        val ts = System.currentTimeMillis().toString()
        val sig = LanCrypto.signRequest(sessionKey, "GET", path, ts)
        val req = Request.Builder()
            .url("ws://${endpoint.host}:${endpoint.port}$path")
            .addHeader("X-T3K-Device", mobileId)
            .addHeader("X-T3K-Ts", ts)
            .addHeader("X-T3K-Sig", sig)
            .build()

        activeDevice = device
        activeSessionKey = sessionKey
        activeEndpoint = endpoint

        activeWs = wsClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (activeWs !== webSocket) return
                    val now = System.currentTimeMillis()
                    lastActivityMs = now
                    lastPingSentMs = 0L
                    missedHeartbeats = 0
                    _connectionState.value = ConnectionState.Connected(
                        deviceId = device.deviceId,
                        deviceName = device.name,
                        host = endpoint.host,
                        port = endpoint.port,
                        channel = endpoint.channel,
                    )
                    if (screenInteractive) {
                        startHeartbeatLoop(webSocket)
                    }
                    scope.launch {
                        pullDelta(endpoint, sessionKey, mobileId, device.name)
                        flushOutbox(webSocket, sessionKey, mobileId)
                        uploadPendingTransfers()
                        triggerAutoVaultBackupIfNeeded()
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val plain = LanCrypto.decryptEnvelope(text, sessionKey).getOrNull() ?: return
                    val obj = runCatching { json.parseToJsonElement(plain) as? JsonObject }.getOrNull() ?: return
                    lastActivityMs = System.currentTimeMillis()
                    missedHeartbeats = 0
                    when (obj["type"]?.jsonPrimitive?.content) {
                        "pong" -> Unit
                        "ack" -> {
                            val msgId = obj["msgId"]?.jsonPrimitive?.content.orEmpty()
                            val outboxId = pendingAckOutbox.remove(msgId)
                            if (outboxId != null) {
                                scope.launch { repository.deleteOutboxById(outboxId) }
                            }
                        }
                        "clipboard.upsert" -> {
                            val originName = obj["originName"]?.jsonPrimitive?.content ?: device.name
                            val payload = obj["payload"] as? JsonObject ?: return
                            val clipText = payload["text"]?.jsonPrimitive?.content.orEmpty()
                            if (clipText.isBlank()) return
                            val pinned = payload["pinned"]?.jsonPrimitive?.booleanOrNull ?: false
                            val note = payload["note"]?.jsonPrimitive?.content.orEmpty()
                            val rawTs = payload["updatedAtMs"]?.jsonPrimitive?.longOrNull
                            val tsMs = normalizeRemoteTimestampMs(rawTs, System.currentTimeMillis())
                            val hash = HashUtils.sha256Hex(clipText)
                            scope.launch {
                                val changed = repository.mergeRemoteDeltaClipboard(
                                    rawText = clipText,
                                    sourceDevice = originName,
                                    remoteUpdatedAtMs = tsMs,
                                    remotePinned = pinned,
                                    remoteNote = note,
                                )
                                if (changed) {
                                    _incomingEvents.tryEmit(IncomingClipEvent(clipText, originName, hash))
                                }
                            }
                        }
                        "file.offer" -> {
                            val originName = obj["originName"]?.jsonPrimitive?.content ?: device.name
                            val payload = obj["payload"] as? JsonObject ?: return
                            val fileId = payload["fileId"]?.jsonPrimitive?.content.orEmpty()
                            val fileName = payload["fileName"]?.jsonPrimitive?.content.orEmpty()
                            val mimeType = payload["mimeType"]?.jsonPrimitive?.content ?: "application/octet-stream"
                            val sizeBytes = payload["sizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L
                            val sha256 = payload["sha256"]?.jsonPrimitive?.content.orEmpty()
                            if (fileId.isNotBlank() && fileName.isNotBlank() && sizeBytes > 0L) {
                                scope.launch {
                                    downloadOfferedFile(
                                        endpoint = endpoint,
                                        sessionKey = sessionKey,
                                        mobileId = mobileId,
                                        originName = originName,
                                        fileId = fileId,
                                        fileName = fileName,
                                        mimeType = mimeType,
                                        sizeBytes = sizeBytes,
                                        expectedSha256 = sha256,
                                    )
                                }
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (activeWs === webSocket) {
                        heartbeatJob?.cancel()
                        heartbeatJob = null
                        probeCheckJob?.cancel()
                        probeCheckJob = null
                        activeWs = null
                        activeEndpoint = null
                        _connectionState.value = ConnectionState.Disconnected(device.name)
                        if (HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive)) {
                            scope.launch {
                                delay(2500L)
                                if (HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive) && activeWs == null) {
                                    triggerReconnect()
                                }
                            }
                        }
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (activeWs === webSocket) {
                        heartbeatJob?.cancel()
                        heartbeatJob = null
                        probeCheckJob?.cancel()
                        probeCheckJob = null
                        activeWs = null
                        activeEndpoint = null
                        _connectionState.value = ConnectionState.Disconnected(device.name)
                        if (HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive)) {
                            scope.launch {
                                delay(2500L)
                                if (HeartbeatPolicy.shouldAutoReconnect(stopped, screenInteractive) && activeWs == null) {
                                    triggerReconnect()
                                }
                            }
                        }
                    }
                }
            },
        )
    }

    private suspend fun pullDelta(
        endpoint: ResolvedEndpoint,
        sessionKey: ByteArray,
        mobileId: String,
        deviceName: String,
    ) {
        val path = "/api/v1/sync/delta"
        val ts = System.currentTimeMillis().toString()
        val sig = LanCrypto.signRequest(sessionKey, "GET", path, ts)
        val req = Request.Builder()
            .url("http://${endpoint.host}:${endpoint.port}$path")
            .addHeader("X-T3K-Device", mobileId)
            .addHeader("X-T3K-Ts", ts)
            .addHeader("X-T3K-Sig", sig)
            .get()
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val envText = resp.body?.string() ?: return@use
                val plain = LanCrypto.decryptEnvelope(envText, sessionKey).getOrNull() ?: return@use
                val root = json.parseToJsonElement(plain) as? JsonObject ?: return@use
                val serverTimeMs = root["serverTimeMs"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                val items = root["items"] as? JsonArray ?: return@use
                items.forEachIndexed { idx, el ->
                    val obj = el as? JsonObject ?: return@forEachIndexed
                    val text = obj["text"]?.jsonPrimitive?.content.orEmpty()
                    if (text.isBlank()) return@forEachIndexed
                    val pinned = obj["pinned"]?.jsonPrimitive?.booleanOrNull ?: false
                    val note = obj["note"]?.jsonPrimitive?.content.orEmpty()
                    val rawTs = obj["updatedAtMs"]?.jsonPrimitive?.longOrNull
                    val tsMs = normalizeRemoteTimestampMs(rawTs, serverTimeMs - idx * 1000L)
                    repository.mergeRemoteDeltaClipboard(
                        rawText = text,
                        sourceDevice = deviceName,
                        remoteUpdatedAtMs = tsMs,
                        remotePinned = pinned,
                        remoteNote = note,
                    )
                }
            }
        }
    }

    private suspend fun flushOutbox(ws: WebSocket, sessionKey: ByteArray, mobileId: String) {
        val mobileName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }
        val items = repository.getOutboxSnapshot()
        for (item in items) {
            if (item.type != "clipboard.upsert") continue
            val payloadEl = runCatching { json.parseToJsonElement(item.payloadJson) }.getOrNull() ?: continue
            val msgId = UUID.randomUUID().toString()
            pendingAckOutbox[msgId] = item.id
            val plain = buildJsonObject {
                put("type", "clipboard.upsert")
                put("msgId", msgId)
                put("originDeviceId", mobileId)
                put("originName", mobileName)
                put("sentAtMs", System.currentTimeMillis())
                put("payload", payloadEl)
            }.toString()
            val env = LanCrypto.encryptEnvelope(plain, sessionKey)
            if (!ws.send(env)) {
                pendingAckOutbox.remove(msgId)
                break
            }
        }
    }

    fun triggerUploadPending() {
        scope.launch { uploadPendingTransfers() }
    }

    fun retryUpload(item: TransferEntity) {
        scope.launch { uploadTransfer(item) }
    }

    private val activeUploadIds = ConcurrentHashMap.newKeySet<Long>()

    private suspend fun uploadPendingTransfers() {
        val pending = repository.getPendingUploads()
        for (item in pending) {
            uploadTransfer(item)
        }
    }

    private suspend fun uploadTransfer(item: TransferEntity) = withContext(Dispatchers.IO) {
        val ep = activeEndpoint ?: return@withContext
        val key = activeSessionKey ?: return@withContext
        if (_connectionState.value !is ConnectionState.Connected) return@withContext
        if (!activeUploadIds.add(item.id)) return@withContext

        try {
            repository.updateTransferStatus(item.id, "uploading")
            setProgress(item.id, 0f)

            val uri = Uri.parse(item.localUri)
            val total = item.sizeBytes
            val mediaType = item.mimeType.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()
            val body = object : RequestBody() {
                override fun contentType(): MediaType = mediaType
                override fun contentLength(): Long = if (total > 0L) total else -1L
                override fun writeTo(sink: BufferedSink) {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("无法读取源文件")
                    stream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        var sent = 0L
                        var lastReport = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            sink.write(buf, 0, n)
                            sent += n
                            val now = System.currentTimeMillis()
                            if (total > 0L && (now - lastReport >= 120L || sent == total)) {
                                lastReport = now
                                setProgress(item.id, (sent.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }

            val mobileId = repository.settingsStore.getOrCreateMobileDeviceId()
            val path = "/api/v1/files"
            val ts = System.currentTimeMillis().toString()
            val sig = LanCrypto.signRequest(key, "POST", path, ts)
            val nameB64 = Base64.getEncoder().encodeToString(item.fileName.toByteArray(Charsets.UTF_8))

            val req = Request.Builder()
                .url("http://${ep.host}:${ep.port}$path")
                .addHeader("X-T3K-Device", mobileId)
                .addHeader("X-T3K-Ts", ts)
                .addHeader("X-T3K-Sig", sig)
                .addHeader("X-T3K-Filename-B64", nameB64)
                .addHeader("X-T3K-Mime", item.mimeType)
                .apply {
                    if (item.sha256.isNotBlank()) addHeader("X-T3K-Sha256", item.sha256)
                }
                .post(body)
                .build()

            val ok = runCatching {
                fileClient.newCall(req).execute().use { resp -> resp.isSuccessful }
            }.getOrDefault(false)

            repository.updateTransferStatus(item.id, if (ok) "done" else "failed")
        } catch (_: Exception) {
            repository.updateTransferStatus(item.id, "failed")
        } finally {
            clearProgress(item.id)
            activeUploadIds.remove(item.id)
        }
    }

    private suspend fun downloadOfferedFile(
        endpoint: ResolvedEndpoint,
        sessionKey: ByteArray,
        mobileId: String,
        originName: String,
        fileId: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        expectedSha256: String,
    ) = withContext(Dispatchers.IO) {
        val rowId = repository.insertIncomingTransfer(
            fileName = fileName,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            sha256 = expectedSha256,
            status = "downloading",
        )
        setProgress(rowId, 0f)
        val tmpFile = File(context.cacheDir, "dl_${rowId}_${System.currentTimeMillis()}.tmp")
        try {
            val path = "/api/v1/files/$fileId"
            val ts = System.currentTimeMillis().toString()
            val sig = LanCrypto.signRequest(sessionKey, "GET", path, ts)
            val req = Request.Builder()
                .url("http://${endpoint.host}:${endpoint.port}$path")
                .addHeader("X-T3K-Device", mobileId)
                .addHeader("X-T3K-Ts", ts)
                .addHeader("X-T3K-Sig", sig)
                .get()
                .build()

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastReport = 0L
            fileClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                val body = resp.body ?: throw IllegalStateException("empty")
                val total = if (body.contentLength() > 0) body.contentLength() else sizeBytes
                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (total > 0L && (now - lastReport >= 120L || downloaded == total)) {
                                lastReport = now
                                setProgress(rowId, (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            val actualSha = digest.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
            if (expectedSha256.isNotBlank() && !actualSha.equals(expectedSha256, ignoreCase = true)) {
                throw IllegalStateException("sha256_mismatch")
            }
            val savedUri = saveDownloadedFile(tmpFile, fileName, mimeType)
            repository.updateTransferDownloaded(rowId, savedUri.toString(), actualSha, "done")
            _incomingFileEvents.tryEmit(IncomingFileEvent(fileName, originName, savedUri.toString()))
        } catch (_: Exception) {
            repository.updateTransferStatus(rowId, "failed")
        } finally {
            tmpFile.delete()
            clearProgress(rowId)
        }
    }

    private fun saveDownloadedFile(tmpFile: File, fileName: String, mimeType: String): Uri {
        val isImage = mimeType.startsWith("image/")
        val cr = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isImage) {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val relPath = if (isImage) {
                "${Environment.DIRECTORY_PICTURES}/Tools3000"
            } else {
                "${Environment.DIRECTORY_DOWNLOADS}/Tools3000"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            }
            val uri = cr.insert(collection, values) ?: throw IllegalStateException("insert_failed")
            cr.openOutputStream(uri)?.use { out ->
                tmpFile.inputStream().use { it.copyTo(out, 64 * 1024) }
            } ?: throw IllegalStateException("open_output_failed")
            return uri
        }
        val dir = context.getExternalFilesDir(if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        val dest = File(File(dir, "Tools3000").apply { mkdirs() }, fileName)
        tmpFile.copyTo(dest, overwrite = true)
        return Uri.fromFile(dest)
    }

    private fun setProgress(id: Long, progress: Float) {
        _transferProgress.value = _transferProgress.value + (id to progress)
    }

    private fun clearProgress(id: Long) {
        _transferProgress.value = _transferProgress.value - id
    }

    private fun closeActiveSocket() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        probeCheckJob?.cancel()
        probeCheckJob = null
        lastPingSentMs = 0L
        missedHeartbeats = 0
        val old = activeWs
        activeWs = null
        activeEndpoint = null
        old?.close(1000, "reconnect")
    }
}
