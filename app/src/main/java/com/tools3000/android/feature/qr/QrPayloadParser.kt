package com.tools3000.android.feature.qr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

sealed class ParsedQrPayload {
    abstract val raw: String

    data class Tools3000Pair(
        override val raw: String,
        val deviceId: String,
        val name: String,
        val hosts: List<String>,
        val port: Int,
        val pairCode: String,
        val pubKey: String,
        val fingerprint: String,
        val secret: String = "",
    ) : ParsedQrPayload()

    data class Url(override val raw: String) : ParsedQrPayload()

    data class Wifi(
        override val raw: String,
        val ssid: String,
        val password: String,
        val authType: String,
    ) : ParsedQrPayload()

    data class PlainText(override val raw: String) : ParsedQrPayload()
}

object QrPayloadParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(rawInput: String): ParsedQrPayload {
        val raw = rawInput.trim()
        if (raw.startsWith("{") && raw.endsWith("}")) {
            parsePairJson(raw)?.let { return it }
        }
        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            return ParsedQrPayload.Url(raw)
        }
        if (raw.startsWith("WIFI:", ignoreCase = true)) {
            parseWifi(raw)?.let { return it }
        }
        return ParsedQrPayload.PlainText(raw)
    }

    private fun parsePairJson(raw: String): ParsedQrPayload.Tools3000Pair? {
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val deviceId = obj["deviceId"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return null
        val port = obj["port"]?.jsonPrimitive?.intOrNull ?: 18300
        val pairCode = obj["pairCode"]?.jsonPrimitive?.content ?: return null
        val name = obj["name"]?.jsonPrimitive?.content ?: "Tools3000 PC"
        val pubKey = obj["pubKey"]?.jsonPrimitive?.content.orEmpty()
        val fp = obj["fp"]?.jsonPrimitive?.content.orEmpty()
        val secret = obj["secret"]?.jsonPrimitive?.content.orEmpty()
        val hosts = (obj["hosts"] as? JsonArray)
            ?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        return ParsedQrPayload.Tools3000Pair(
            raw = raw,
            deviceId = deviceId,
            name = name,
            hosts = hosts,
            port = port,
            pairCode = pairCode,
            pubKey = pubKey,
            fingerprint = fp,
            secret = secret,
        )
    }

    private fun parseWifi(raw: String): ParsedQrPayload.Wifi? {
        val body = raw.substring(5).removeSuffix(";;").removeSuffix(";")
        val map = mutableMapOf<String, String>()
        body.split(";").forEach { part ->
            val idx = part.indexOf(':')
            if (idx > 0) {
                map[part.substring(0, idx).uppercase()] = part.substring(idx + 1)
            }
        }
        val ssid = map["S"]?.takeIf { it.isNotBlank() } ?: return null
        return ParsedQrPayload.Wifi(
            raw = raw,
            ssid = ssid,
            password = map["P"].orEmpty(),
            authType = map["T"].orEmpty().ifBlank { "WPA" },
        )
    }
}
