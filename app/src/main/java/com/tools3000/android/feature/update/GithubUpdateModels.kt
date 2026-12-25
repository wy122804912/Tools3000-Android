package com.tools3000.android.feature.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.URI

data class GithubReleaseInfo(
    val tagName: String,
    val name: String,
    val body: String,
    val htmlUrl: String,
    val publishedAt: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String?,
    val sha256SumsUrl: String?,
)

sealed class UpdateUiState {
    data object Idle : UpdateUiState()
    data object Checking : UpdateUiState()
    data object UpToDate : UpdateUiState()
    data object NoRelease : UpdateUiState()
    data class Available(val info: GithubReleaseInfo) : UpdateUiState()
    data class Downloading(
        val info: GithubReleaseInfo,
        val bytesRead: Long,
        val totalBytes: Long,
    ) : UpdateUiState()
    data class ReadyToInstall(
        val info: GithubReleaseInfo,
        val apkFile: File,
        val needsInstallPermission: Boolean = false,
    ) : UpdateUiState()
    data class Error(
        val message: String,
        val fallbackUrl: String? = null,
    ) : UpdateUiState()
}

object GithubReleaseParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val trustedHosts = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    fun isTrustedDownloadUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        return host in trustedHosts
    }

    fun parseSha256Sums(text: String, fileName: String): String? {
        val target = fileName.trim()
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val match = Regex("^([0-9a-fA-F]{64})\\s+\\*?(.+)$").matchEntire(trimmed) ?: continue
            val hash = match.groupValues[1].lowercase()
            val name = match.groupValues[2].trim().substringAfterLast('/')
            if (name.equals(target, ignoreCase = true)) return hash
        }
        return null
    }

    fun parse(jsonText: String): Result<GithubReleaseInfo> = runCatching {
        val root = json.parseToJsonElement(jsonText) as? JsonObject
            ?: throw IllegalArgumentException("GitHub Release JSON 格式无效")
        val tagName = root["tag_name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Release 缺少 tag_name")
        val name = root["name"]?.jsonPrimitive?.content.orEmpty().ifBlank { tagName }
        val body = root["body"]?.jsonPrimitive?.content.orEmpty()
        val htmlUrl = root["html_url"]?.jsonPrimitive?.content.orEmpty()
        val publishedAt = root["published_at"]?.jsonPrimitive?.content.orEmpty()
        val assets = (root["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

        val apkAssets = assets.filter { asset ->
            asset["name"]?.jsonPrimitive?.content?.endsWith(".apk", ignoreCase = true) == true
        }
        require(apkAssets.isNotEmpty()) { "该 Release 未附带 APK 安装包" }

        val chosenApk = apkAssets.firstOrNull {
            val n = it["name"]?.jsonPrimitive?.content.orEmpty().lowercase()
            n.contains("release") || n.contains("universal") || n.contains("arm64")
        } ?: apkAssets.first()

        val apkName = chosenApk["name"]?.jsonPrimitive?.content.orEmpty()
        val apkUrl = chosenApk["browser_download_url"]?.jsonPrimitive?.content.orEmpty()
        require(isTrustedDownloadUrl(apkUrl)) { "下载地址不在可信 GitHub 域名白名单内" }
        val apkSize = chosenApk["size"]?.jsonPrimitive?.longOrNull ?: 0L

        val digestRaw = chosenApk["digest"]?.jsonPrimitive?.content.orEmpty()
        val expectedSha256 = if (digestRaw.startsWith("sha256:", ignoreCase = true)) {
            digestRaw.substring(7).lowercase().takeIf { it.length == 64 }
        } else {
            null
        }

        val sumsUrl = assets.firstOrNull { asset ->
            val n = asset["name"]?.jsonPrimitive?.content.orEmpty()
            n.equals("SHA256SUMS.txt", ignoreCase = true)
        }?.get("browser_download_url")?.jsonPrimitive?.content?.takeIf { isTrustedDownloadUrl(it) }

        GithubReleaseInfo(
            tagName = tagName,
            name = name,
            body = body,
            htmlUrl = htmlUrl,
            publishedAt = publishedAt,
            apkName = apkName,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkSize,
            expectedSha256 = expectedSha256,
            sha256SumsUrl = sumsUrl,
        )
    }
}
