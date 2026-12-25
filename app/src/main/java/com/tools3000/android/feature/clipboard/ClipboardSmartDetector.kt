package com.tools3000.android.feature.clipboard

import com.tools3000.android.data.HashUtils
import com.tools3000.android.feature.devtools.engine.CodecEngine
import com.tools3000.android.feature.devtools.engine.JsonEngine
import com.tools3000.android.feature.devtools.engine.JsonResult
import com.tools3000.android.feature.devtools.engine.TimestampEngine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.net.URI

enum class SmartClipType(val badge: String) {
    URL("URL"),
    JSON("JSON"),
    JWT("JWT"),
    TIMESTAMP("TIME"),
    COLOR("COLOR"),
    OTP("CODE"),
}

data class SmartClipInsight(
    val type: SmartClipType,
    val summary: String = "",
    val actionValue: String,
)

object ClipboardSmartDetector {
    private val HTTP_URL_REGEX = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+""", RegexOption.IGNORE_CASE)
    private val TRAILING_PUNCTUATION = setOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '。', '，', '；', '：', '！', '？', '）', '】', '」', '』', '”', '’', '、')
    private val PURE_DIGITS_OTP_REGEX = Regex("""^\d{4,8}$""")
    private val PURE_EPOCH_SEC_REGEX = Regex("""^\d{10}$""")
    private val PURE_EPOCH_MS_REGEX = Regex("""^\d{13}$""")
    private val OTP_KEYWORD_REGEX = Regex(
        """(?:验证码|校验码|动态码|动态密码|verification\s*code|security\s*code|one[-\s]?time\s*password|\botp\b|\bcode\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val OTP_NEARBY_CODE_REGEX = Regex("""(?<!\d)(\d{4,8})(?!\d)""")

    // 2000-01-01T00:00:00Z ~ 2100-01-01T00:00:00Z
    private const val MIN_EPOCH_SEC = 946_684_800L
    private const val MAX_EPOCH_SEC = 4_102_444_800L
    private const val MIN_EPOCH_MS = 946_684_800_000L
    private const val MAX_EPOCH_MS = 4_102_444_800_000L

    fun extractFirstHttpUrl(raw: String): String? {
        val match = HTTP_URL_REGEX.find(raw) ?: return null
        var candidate = match.value
        while (candidate.isNotEmpty() && candidate.last() in TRAILING_PUNCTUATION) {
            candidate = candidate.dropLast(1)
        }
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return candidate
    }

    fun detect(raw: String): SmartClipInsight? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // 1. 颜色
        if (HashUtils.isHexColor(trimmed)) {
            val argb = HashUtils.parseColorArgb(trimmed)
            val summary = if (argb != null) {
                val r = (argb shr 16) and 0xFF
                val g = (argb shr 8) and 0xFF
                val b = argb and 0xFF
                "RGB($r, $g, $b)"
            } else {
                ""
            }
            return SmartClipInsight(SmartClipType.COLOR, summary, trimmed.uppercase())
        }

        // 2. JWT
        val jwtCandidate = trimmed.removePrefix("Bearer ").trim()
        if (jwtCandidate.count { it == '.' } == 2 && !jwtCandidate.any { it.isWhitespace() }) {
            val jwt = CodecEngine.decodeJwt(jwtCandidate).getOrNull()
            if (jwt != null) {
                val summary = when (jwt.isExpired) {
                    true -> "已过期 · ${jwt.expiresAt.orEmpty()}"
                    false -> "有效 · 过期 ${jwt.expiresAt.orEmpty()}"
                    null -> "JWT 令牌"
                }
                return SmartClipInsight(SmartClipType.JWT, summary, jwtCandidate)
            }
        }

        // 3. JSON
        if ((trimmed.startsWith('{') && trimmed.endsWith('}')) ||
            (trimmed.startsWith('[') && trimmed.endsWith(']'))
        ) {
            val formatted = JsonEngine.format(trimmed)
            if (formatted is JsonResult.Success) {
                val summary = when (val root = formatted.root) {
                    is JsonObject -> "JSON 对象 · ${root.size} 个字段"
                    is JsonArray -> "JSON 数组 · ${root.size} 项"
                    else -> "JSON"
                }
                return SmartClipInsight(SmartClipType.JSON, summary, trimmed)
            }
        }

        // 4. 时间戳（10 位秒 / 13 位毫秒）
        if (PURE_EPOCH_SEC_REGEX.matches(trimmed)) {
            val sec = trimmed.toLongOrNull()
            if (sec != null && sec in MIN_EPOCH_SEC..MAX_EPOCH_SEC) {
                val conv = TimestampEngine.fromEpochInput(trimmed).getOrNull()
                if (conv != null) {
                    return SmartClipInsight(SmartClipType.TIMESTAMP, "${conv.localText}（秒）", trimmed)
                }
            }
        } else if (PURE_EPOCH_MS_REGEX.matches(trimmed)) {
            val ms = trimmed.toLongOrNull()
            if (ms != null && ms in MIN_EPOCH_MS..MAX_EPOCH_MS) {
                val conv = TimestampEngine.fromEpochInput(trimmed).getOrNull()
                if (conv != null) {
                    return SmartClipInsight(SmartClipType.TIMESTAMP, "${conv.localText}（毫秒）", trimmed)
                }
            }
        }

        // 5. URL（仅放行 http / https）
        extractFirstHttpUrl(trimmed)?.let { url ->
            val host = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
            return SmartClipInsight(SmartClipType.URL, host, url)
        }

        // 6. 验证码
        if (PURE_DIGITS_OTP_REGEX.matches(trimmed)) {
            return SmartClipInsight(SmartClipType.OTP, "验证码：$trimmed", trimmed)
        }
        val keywordMatch = OTP_KEYWORD_REGEX.find(trimmed)
        if (keywordMatch != null) {
            val after = trimmed.substring(keywordMatch.range.first)
            val code = OTP_NEARBY_CODE_REGEX.find(after)?.groupValues?.getOrNull(1)
                ?: OTP_NEARBY_CODE_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
            if (code != null) {
                return SmartClipInsight(SmartClipType.OTP, "验证码：$code", code)
            }
        }

        return null
    }
}
