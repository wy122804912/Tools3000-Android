package com.tools3000.android.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.tools3000.android.data.AppRepository
import com.tools3000.android.data.HashUtils
import com.tools3000.android.data.crypto.KeystoreCipher
import com.tools3000.android.data.db.PairedDeviceEntity
import com.tools3000.android.feature.qr.ParsedQrPayload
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class IncomingClipEvent(
    val text: String,
    val originName: String,
    val contentHash: String,
)

class SyncEngine(
    private val context: Context,
    private val repository: AppRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    // WebSocket 专用客户端：必须 readTimeout=0，避免空闲期间被 OkHttp 主动超时断开
    private val wsClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    val echoGuard = EchoGuard(3000L)

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unpaired)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _incomingEvents = MutableSharedFlow<IncomingClipEvent>(extraBufferCapacity = 32)
    val incomingEvents: SharedFlow<IncomingClipEvent> = _incomingEvents.asSharedFlow()

    @Volatile
    private var activeWs: WebSocket? = null

    @Volatile
    private var activeSessionKey: ByteArray? = null

    @Volatile
    private var activeDevice: PairedDeviceEntity? = null

    @Volatile
    private var activeEndpoint: ResolvedEndpoint? = null

    private var reconnectJob: Job? = null
    private var networkRegistered = false
    private val pendingAckOutbox = ConcurrentHashMap<String, Long>()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            triggerReconnect()
        }

        override fun onLost(network: Network) {
            triggerReconnect()
        }
    }

    fun start() {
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
        triggerReconnect()
    }

    fun stop() {
        if (networkRegistered) {
            runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(networkCallback)
            }
            networkRegistered = false
        }
        reconnectJob?.cancel()
        closeActiveSocket()
    }

    fun triggerReconnect() {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            var attempt = 0
            while (true) {
                val devices = repository.getPairedDevicesSnapshot()
                val target = devices.firstOrNull { it.protectedSecret.isNotBlank() }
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
                attempt = (attempt + 1).coerceAtMost(5)
                delay((1500L * attempt).coerceAtMost(10_000L))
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
                val vpnHost = candidates.firstOrNull { it.startsWith("10.") && it != lanHost }.orEmpty()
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
                triggerReconnect()
                return@withContext Result.success(entity)
            }
        }
        Result.failure(IllegalStateException(lastError))
    }

    suspend fun sendClipboardText(rawText: String, sourceDevice: String = "本机"): Boolean {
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
                    _connectionState.value = ConnectionState.Connected(
                        deviceId = device.deviceId,
                        deviceName = device.name,
                        host = endpoint.host,
                        port = endpoint.port,
                        channel = endpoint.channel,
                    )
                    scope.launch {
                        pullDelta(endpoint, sessionKey, mobileId, device.name)
                        flushOutbox(webSocket, sessionKey, mobileId)
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val plain = LanCrypto.decryptEnvelope(text, sessionKey).getOrNull() ?: return
                    val obj = runCatching { json.parseToJsonElement(plain) as? JsonObject }.getOrNull() ?: return
                    when (obj["type"]?.jsonPrimitive?.content) {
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
                            val hash = HashUtils.sha256Hex(clipText)
                            scope.launch {
                                repository.saveClipboardText(clipText, sourceDevice = originName, enqueueSend = false)
                                _incomingEvents.tryEmit(IncomingClipEvent(clipText, originName, hash))
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (activeWs === webSocket) {
                        activeWs = null
                        _connectionState.value = ConnectionState.Disconnected(device.name)
                        scope.launch {
                            delay(2500L)
                            triggerReconnect()
                        }
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (activeWs === webSocket) {
                        activeWs = null
                        _connectionState.value = ConnectionState.Disconnected(device.name)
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
                val items = root["items"] as? JsonArray ?: return@use
                for (el in items) {
                    val obj = el as? JsonObject ?: continue
                    val text = obj["text"]?.jsonPrimitive?.content.orEmpty()
                    if (text.isNotBlank()) {
                        repository.saveClipboardText(text, sourceDevice = deviceName, enqueueSend = false)
                    }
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

    private fun closeActiveSocket() {
        val old = activeWs
        activeWs = null
        activeEndpoint = null
        old?.close(1000, "reconnect")
    }
}
