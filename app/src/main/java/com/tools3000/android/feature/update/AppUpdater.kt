package com.tools3000.android.feature.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

sealed class InstallLaunchResult {
    data object Launched : InstallLaunchResult()
    data class NeedPermission(val settingsIntent: Intent) : InstallLaunchResult()
    data class Failed(val message: String) : InstallLaunchResult()
}

class AppUpdater(private val appContext: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private var downloadJob: Job? = null

    fun checkForUpdate(currentVersion: String) {
        if (_state.value is UpdateUiState.Checking || _state.value is UpdateUiState.Downloading) return
        _state.value = UpdateUiState.Checking
        scope.launch {
            val req = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Tools3000-Android/$currentVersion")
                .get()
                .build()

            val next = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    when (resp.code) {
                        404 -> UpdateUiState.NoRelease
                        403, 429 -> checkViaGitHubWeb(currentVersion)
                        in 200..299 -> {
                            val body = resp.body?.string().orEmpty()
                            val info = GithubReleaseParser.parse(body).getOrElse { err ->
                                return@use UpdateUiState.Error(
                                    message = err.message ?: "解析版本信息失败",
                                    fallbackUrl = RELEASES_PAGE_URL,
                                )
                            }
                            if (VersionComparator.isNewer(info.tagName, currentVersion)) {
                                UpdateUiState.Available(info)
                            } else {
                                UpdateUiState.UpToDate
                            }
                        }
                        else -> UpdateUiState.Error(
                            message = "GitHub 返回 HTTP ${resp.code}",
                            fallbackUrl = RELEASES_PAGE_URL,
                        )
                    }
                }
            }.getOrElse { err ->
                UpdateUiState.Error(
                    message = "检查更新失败：${err.message ?: "网络异常"}",
                    fallbackUrl = RELEASES_PAGE_URL,
                )
            }
            _state.value = next
        }
    }

    fun startDownload(info: GithubReleaseInfo, onReady: (File) -> Unit = {}) {
        downloadJob?.cancel()
        _state.value = UpdateUiState.Downloading(info, 0L, info.apkSizeBytes)
        downloadJob = scope.launch {
            val result = downloadApk(info) { read, total ->
                _state.value = UpdateUiState.Downloading(info, read, total)
            }
            result.onSuccess { file ->
                val needsPerm = !appContext.packageManager.canRequestPackageInstalls()
                _state.value = UpdateUiState.ReadyToInstall(info, file, needsInstallPermission = needsPerm)
                withContext(Dispatchers.Main) {
                    onReady(file)
                }
            }.onFailure { err ->
                if (err is CancellationException) {
                    _state.value = UpdateUiState.Available(info)
                } else {
                    _state.value = UpdateUiState.Error(
                        message = err.message ?: "下载安装包失败",
                        fallbackUrl = info.htmlUrl.ifBlank { RELEASES_PAGE_URL },
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    fun refreshInstallPermissionFlag() {
        val current = _state.value
        if (current is UpdateUiState.ReadyToInstall) {
            val needsPerm = !appContext.packageManager.canRequestPackageInstalls()
            _state.value = current.copy(needsInstallPermission = needsPerm)
        }
    }

    fun installApk(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.exists()) {
            return InstallLaunchResult.Failed("安装包文件不存在，请重新下载")
        }
        if (!context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return InstallLaunchResult.NeedPermission(settingsIntent)
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            InstallLaunchResult.Launched
        }.getOrElse { err ->
            InstallLaunchResult.Failed(err.message ?: "拉起系统安装器失败")
        }
    }

    private suspend fun downloadApk(
        info: GithubReleaseInfo,
        onProgress: (Long, Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        var tmpFile: File? = null
        try {
            if (!GithubReleaseParser.isTrustedDownloadUrl(info.apkDownloadUrl)) {
                return@withContext Result.failure(IllegalArgumentException("拒绝非可信 GitHub 下载地址"))
            }

            val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old ->
                if (old.name.endsWith(".apk") || old.name.endsWith(".tmp")) old.delete()
            }

            val safeName = info.apkName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .ifBlank { "tools3000-update.apk" }
            val finalFile = File(updatesDir, safeName)
            tmpFile = File(updatesDir, "$safeName.tmp")

            val expectedHash = info.expectedSha256 ?: fetchExpectedSha256(info)

            val req = Request.Builder()
                .url(info.apkDownloadUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "Tools3000-Android")
                .get()
                .build()

            val digest = MessageDigest.getInstance("SHA-256")
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("下载失败：HTTP ${resp.code}"))
                }
                val body = resp.body ?: return@withContext Result.failure(IllegalStateException("响应体为空"))
                val total = if (body.contentLength() > 0) body.contentLength() else info.apkSizeBytes
                var readTotal = 0L
                var lastReportMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            readTotal += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 120L || readTotal == total) {
                                lastReportMs = now
                                onProgress(readTotal, total)
                            }
                        }
                    }
                }
                onProgress(readTotal, total)
            }

            val actualHash = digest.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
            if (!expectedHash.isNullOrBlank() && !actualHash.equals(expectedHash, ignoreCase = true)) {
                tmpFile.delete()
                return@withContext Result.failure(IllegalStateException("安装包 SHA-256 校验失败，已自动删除"))
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }
            Result.success(finalFile)
        } catch (ce: CancellationException) {
            tmpFile?.delete()
            throw ce
        } catch (e: Exception) {
            tmpFile?.delete()
            Result.failure(e)
        }
    }

    private fun checkViaGitHubWeb(currentVersion: String): UpdateUiState {
        val latestReq = Request.Builder()
            .url(WEB_LATEST_RELEASE_URL)
            .header("Accept", "application/json")
            .header("User-Agent", "Tools3000-Android/$currentVersion")
            .get()
            .build()

        val tagName = runCatching {
            httpClient.newCall(latestReq).execute().use { resp ->
                if (resp.code == 404) return UpdateUiState.NoRelease
                if (!resp.isSuccessful) {
                    return UpdateUiState.Error(
                        message = "GitHub API 已限流 (403)，备用检测返回 HTTP ${resp.code}",
                        fallbackUrl = RELEASES_PAGE_URL,
                    )
                }
                val body = resp.body?.string().orEmpty()
                GithubReleaseParser.parseWebLatestTag(body, resp.request.url.toString())
            }
        }.getOrElse { err ->
            return UpdateUiState.Error(
                message = "GitHub API 已限流 (403)，备用检测失败：${err.message ?: "网络异常"}",
                fallbackUrl = RELEASES_PAGE_URL,
            )
        } ?: return UpdateUiState.NoRelease

        if (!VersionComparator.isNewer(tagName, currentVersion)) {
            return UpdateUiState.UpToDate
        }

        val encodedTag = URLEncoder.encode(tagName, StandardCharsets.UTF_8.name()).replace("+", "%20")
        val assetsReq = Request.Builder()
            .url("$WEB_EXPANDED_ASSETS_PREFIX$encodedTag")
            .header("Accept", "text/html")
            .header("User-Agent", "Tools3000-Android/$currentVersion")
            .get()
            .build()

        return runCatching {
            httpClient.newCall(assetsReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@use UpdateUiState.Error(
                        message = "GitHub API 已限流 (403)，解析资产列表返回 HTTP ${resp.code}",
                        fallbackUrl = RELEASES_PAGE_URL,
                    )
                }
                val html = resp.body?.string().orEmpty()
                val info = GithubReleaseParser.parseExpandedAssets(html, tagName, REPO_FULL_NAME)
                    .getOrElse { err ->
                        return@use UpdateUiState.Error(
                            message = err.message ?: "解析版本资产失败",
                            fallbackUrl = RELEASES_PAGE_URL,
                        )
                    }
                UpdateUiState.Available(info)
            }
        }.getOrElse { err ->
            UpdateUiState.Error(
                message = "GitHub API 已限流 (403)，读取安装包列表失败：${err.message ?: "网络异常"}",
                fallbackUrl = RELEASES_PAGE_URL,
            )
        }
    }

    private fun fetchExpectedSha256(info: GithubReleaseInfo): String? {
        val url = info.sha256SumsUrl ?: return null
        if (!GithubReleaseParser.isTrustedDownloadUrl(url)) return null
        val req = Request.Builder().url(url).get().build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val text = resp.body?.string().orEmpty()
                GithubReleaseParser.parseSha256Sums(text, info.apkName)
            }
        }.getOrNull()
    }

    companion object {
        const val REPO_OWNER = "wy122804912"
        const val REPO_NAME = "Tools3000-Android"
        const val REPO_FULL_NAME = "$REPO_OWNER/$REPO_NAME"
        const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO_FULL_NAME/releases/latest"
        const val WEB_LATEST_RELEASE_URL = "https://github.com/$REPO_FULL_NAME/releases/latest"
        const val WEB_EXPANDED_ASSETS_PREFIX = "https://github.com/$REPO_FULL_NAME/releases/expanded_assets/"
        const val RELEASES_PAGE_URL = "https://github.com/$REPO_FULL_NAME/releases"
    }
}
