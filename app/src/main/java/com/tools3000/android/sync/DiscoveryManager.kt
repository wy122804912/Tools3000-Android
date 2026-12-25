package com.tools3000.android.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.UUID

object DiscoveryManager {
    private const val DISCOVERY_PORT = 18301
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun discover(timeoutMs: Int = 700): List<DiscoveredHost> = withContext(Dispatchers.IO) {
        val nonce = UUID.randomUUID().toString().replace("-", "").take(16)
        val probeBytes = """{"t":"discover","v":1,"nonce":"$nonce"}""".toByteArray(Charsets.UTF_8)
        val found = LinkedHashMap<String, DiscoveredHost>()

        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 250
                val targets = collectBroadcastAddresses()
                for (target in targets) {
                    runCatching {
                        val packet = DatagramPacket(probeBytes, probeBytes.size, target, DISCOVERY_PORT)
                        socket.send(packet)
                    }
                }
                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val reply = DatagramPacket(buf, buf.size)
                    val got = runCatching { socket.receive(reply); true }.getOrDefault(false)
                    if (!got) continue
                    val text = String(reply.data, 0, reply.length, Charsets.UTF_8)
                    val parsed = parseAnnounce(text, nonce, reply.address.hostAddress)
                    if (parsed != null) {
                        found[parsed.deviceId] = parsed
                    }
                }
            }
        }
        found.values.toList()
    }

    private fun parseAnnounce(text: String, expectedNonce: String, senderIp: String?): DiscoveredHost? {
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        if (obj["t"]?.jsonPrimitive?.content != "announce") return null
        val nonce = obj["nonce"]?.jsonPrimitive?.content.orEmpty()
        if (nonce.isNotEmpty() && nonce != expectedNonce) return null
        val deviceId = obj["deviceId"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return null
        val name = obj["name"]?.jsonPrimitive?.content ?: "Tools3000 PC"
        val port = obj["port"]?.jsonPrimitive?.intOrNull ?: 18300
        val hosts = LinkedHashSet<String>()
        if (!senderIp.isNullOrBlank()) hosts.add(senderIp)
        (obj["hosts"] as? JsonArray)?.forEach { el ->
            runCatching { el.jsonPrimitive.content }.getOrNull()?.takeIf { it.isNotBlank() }?.let { hosts.add(it) }
        }
        return DiscoveredHost(deviceId = deviceId, name = name, port = port, hosts = hosts.toList())
    }

    private fun collectBroadcastAddresses(): List<InetAddress> {
        val set = LinkedHashSet<InetAddress>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            for (nif in interfaces) {
                if (!nif.isUp || nif.isLoopback) continue
                for (ia in nif.interfaceAddresses) {
                    val addr = ia.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        ia.broadcast?.let { set.add(it) }
                    }
                }
            }
        }
        runCatching { set.add(InetAddress.getByName("255.255.255.255")) }
        return set.toList()
    }
}
