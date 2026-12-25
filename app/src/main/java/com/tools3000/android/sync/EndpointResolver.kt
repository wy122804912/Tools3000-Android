package com.tools3000.android.sync

import com.tools3000.android.data.db.PairedDeviceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object EndpointResolver {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun resolve(
        device: PairedDeviceEntity,
        discovered: List<DiscoveredHost>,
    ): ResolvedEndpoint? = withContext(Dispatchers.IO) {
        val candidates = ArrayList<ResolvedEndpoint>()
        val seen = HashSet<String>()

        fun add(host: String, port: Int, channel: ChannelKind) {
            val h = host.trim()
            if (h.isEmpty()) return
            val key = "$h:$port"
            if (seen.add(key)) candidates.add(ResolvedEndpoint(h, port, channel))
        }

        // 1. UDP 自动发现的最新局域网地址
        discovered.firstOrNull { it.deviceId == device.deviceId }?.let { d ->
            d.hosts.forEach { ip ->
                val ch = if (ip.startsWith("192.168.")) ChannelKind.LAN else ChannelKind.VPN
                add(ip, d.port, ch)
            }
        }
        // 2. 上次保存的局域网地址
        parseHostAndPort(device.lanHost, device.port)?.let { (host, port) ->
            add(host, port, ChannelKind.LAN)
        }
        // 3. OpenVPN / 端口转发地址（支持 IP 或 IP:端口）
        parseHostAndPort(device.vpnHost, device.port)?.let { (host, port) ->
            add(host, port, ChannelKind.VPN)
        }

        for (ep in candidates) {
            val timeoutMs = if (ep.channel == ChannelKind.LAN) 500L else 1500L
            if (probeHealth(ep.host, ep.port, device.deviceId, timeoutMs)) {
                return@withContext ep
            }
        }
        null
    }

    fun parseHostAndPort(raw: String, defaultPort: Int): Pair<String, Int>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val withoutScheme = trimmed
            .replace(Regex("^(?i)(https?|wss?)://"), "")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .trim()
        if (withoutScheme.isEmpty()) return null
        val colonCount = withoutScheme.count { it == ':' }
        if (colonCount == 1) {
            val host = withoutScheme.substringBefore(':').trim()
            val portStr = withoutScheme.substringAfter(':').trim()
            if (host.isEmpty()) return null
            val parsedPort = portStr.toIntOrNull()?.takeIf { it in 1..65535 } ?: defaultPort
            return host to parsedPort
        }
        return withoutScheme to defaultPort
    }

    fun probeHealth(host: String, port: Int, expectedDeviceId: String?, timeoutMs: Long): Boolean {
        val client = OkHttpClient.Builder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val req = Request.Builder()
            .url("http://$host:$port/api/v1/health")
            .get()
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val body = resp.body?.string() ?: return@use false
                val obj = json.parseToJsonElement(body) as? JsonObject ?: return@use false
                if (obj["ok"]?.jsonPrimitive?.booleanOrNull != true) return@use false
                if (!expectedDeviceId.isNullOrBlank()) {
                    val actualId = obj["deviceId"]?.jsonPrimitive?.content.orEmpty()
                    if (actualId != expectedDeviceId) return@use false
                }
                true
            }
        }.getOrDefault(false)
    }
}
