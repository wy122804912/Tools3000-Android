package com.tools3000.android.feature.vault

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.net.URI
import java.util.Locale

data class PasswordImportParseResult(
    val formatLabel: String,
    val candidates: List<ImportedPasswordCandidate>,
    val skippedCount: Int,
    val skippedReasons: List<String>,
)

/**
 * 双端统一通用密码导入解析器（纯 Kotlin，无 Android UI 依赖）：
 * 支持 Tools3000 JSON、Bitwarden JSON、通用 JSON 数组、
 * Chrome/Edge CSV、Bitwarden CSV、通用带表头 CSV 及无表头 2/3 列 CSV。
 */
object PasswordImportParser {
    const val MAX_IMPORT_FILE_BYTES = 4 * 1024 * 1024
    const val MAX_IMPORT_ENTRIES = 5000
    private const val MAX_SKIPPED_REASONS = 3

    private val json = Json { ignoreUnknownKeys = true }

    private val DESC_ALIASES = setOf("description", "title", "name", "label", "描述", "标题", "名称", "账号用途", "备注")
    private val SECRET_ALIASES = setOf("secret", "password", "pass", "pwd", "密码", "口令")
    private val CATEGORY_ALIASES = setOf("category", "folder", "group", "tag", "分类", "分组", "标签")
    private val USERNAME_ALIASES = setOf("username", "user", "account", "login_username", "用户名", "账号", "账户")
    private val URL_ALIASES = setOf("url", "uri", "website", "login_uri", "网址", "链接")
    private val PINNED_ALIASES = setOf("pinned", "favorite", "fav", "置顶", "收藏")
    private val HIDDEN_ALIASES = setOf("hidden", "archived", "隐藏")

    fun parse(rawBytes: ByteArray, fileName: String = ""): Result<PasswordImportParseResult> {
        if (rawBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("导入文件为空"))
        }
        if (rawBytes.size > MAX_IMPORT_FILE_BYTES) {
            return Result.failure(IllegalArgumentException("文件超过 4 MiB 上限，已拒绝读取"))
        }

        val rawText = String(rawBytes, Charsets.UTF_8).removePrefix("\uFEFF")
        val trimmed = rawText.trimStart()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("导入文件内容为空"))
        }

        val looksJson = trimmed.startsWith("{") ||
            trimmed.startsWith("[") ||
            fileName.lowercase(Locale.US).endsWith(".json")

        return runCatching {
            if (looksJson) {
                parseJson(trimmed)
            } else {
                parseCsv(rawText)
            }
        }
    }

    private fun parseJson(text: String): PasswordImportParseResult {
        val root = json.parseToJsonElement(text)
        val candidates = ArrayList<ImportedPasswordCandidate>()
        var skipped = 0
        val reasons = ArrayList<String>()

        fun recordSkip(lineLabel: String, reason: String) {
            skipped += 1
            if (reasons.size < MAX_SKIPPED_REASONS) {
                reasons.add("$lineLabel：$reason")
            }
        }

        fun addCandidate(label: String, descRaw: String, secret: String, categoryRaw: String, pinned: Boolean, hidden: Boolean) {
            if (candidates.size >= MAX_IMPORT_ENTRIES) {
                recordSkip(label, "超过单次 $MAX_IMPORT_ENTRIES 条上限，已跳过")
                return
            }
            val desc = sanitizeSingleLine(descRaw)
            val category = sanitizeSingleLine(categoryRaw)
            val normalizedHidden = hidden
            val normalizedPinned = if (normalizedHidden) false else pinned
            when {
                secret.isEmpty() -> recordSkip(label, "密码为空，已跳过")
                desc.isBlank() -> recordSkip(label, "描述为空，已跳过")
                !PasswordVaultValidator.isValid(desc, secret) -> recordSkip(label, "描述或密码不符合校验规则，已跳过")
                !PasswordVaultValidator.isValidCategory(category, secret) -> recordSkip(label, "分类不符合校验规则，已跳过")
                else -> candidates.add(
                    ImportedPasswordCandidate(
                        description = desc,
                        secret = secret,
                        category = category,
                        pinned = normalizedPinned,
                        hidden = normalizedHidden,
                    ),
                )
            }
        }

        val formatLabel: String
        when (root) {
            is JsonObject -> {
                when {
                    root["entries"] is JsonArray -> {
                        formatLabel = "Tools3000 JSON"
                        val arr = root["entries"] as JsonArray
                        arr.forEachIndexed { idx, el ->
                            val row = el as? JsonObject ?: run {
                                recordSkip("第 ${idx + 1} 项", "条目格式无效，已跳过")
                                return@forEachIndexed
                            }
                            val secret = firstString(row, "secret", "password", "pass", "pwd").orEmpty()
                            val title = firstString(row, "description", "name", "title", "label").orEmpty()
                            val username = firstString(row, "username", "user", "account").orEmpty()
                            val desc = combineDescription(title, "", username)
                            val category = firstString(row, "category", "folder", "group", "tag").orEmpty()
                            val pinned = firstBoolean(row, "pinned", "favorite") ?: false
                            val hidden = firstBoolean(row, "hidden", "archived") ?: false
                            addCandidate("第 ${idx + 1} 项", desc, secret, category, pinned, hidden)
                        }
                    }
                    root["items"] is JsonArray -> {
                        formatLabel = "Bitwarden JSON"
                        val folderMap = HashMap<String, String>()
                        (root["folders"] as? JsonArray)?.forEach { f ->
                            val fo = f as? JsonObject ?: return@forEach
                            val fid = fo.stringOrNull("id") ?: return@forEach
                            val fname = fo.stringOrNull("name") ?: return@forEach
                            folderMap[fid] = fname
                        }
                        val items = root["items"] as JsonArray
                        items.forEachIndexed { idx, el ->
                            val item = el as? JsonObject ?: run {
                                recordSkip("第 ${idx + 1} 项", "条目格式无效，已跳过")
                                return@forEachIndexed
                            }
                            val login = item["login"] as? JsonObject ?: run {
                                recordSkip("第 ${idx + 1} 项", "非登录密码条目，已跳过")
                                return@forEachIndexed
                            }
                            val secret = login.stringOrNull("password").orEmpty()
                            val name = item.stringOrNull("name").orEmpty()
                            val username = login.stringOrNull("username").orEmpty()
                            val firstUri = (login["uris"] as? JsonArray)
                                ?.firstOrNull()
                                ?.let { (it as? JsonObject)?.stringOrNull("uri") }
                                .orEmpty()
                            val desc = combineDescription(name, firstUri, username)
                            val folderId = item.stringOrNull("folderId").orEmpty()
                            val category = folderMap[folderId].orEmpty()
                            val pinned = item.boolOrNull("favorite") ?: false
                            addCandidate("第 ${idx + 1} 项", desc, secret, category, pinned, false)
                        }
                    }
                    else -> throw IllegalArgumentException("无法识别的 JSON 结构（缺少 entries 或 items 数组）")
                }
            }
            is JsonArray -> {
                formatLabel = "通用 JSON 数组"
                root.forEachIndexed { idx, el ->
                    val row = el as? JsonObject ?: run {
                        recordSkip("第 ${idx + 1} 项", "条目格式无效，已跳过")
                        return@forEachIndexed
                    }
                    val secret = firstString(row, "secret", "password", "pass", "pwd", "密码", "口令").orEmpty()
                    val title = firstString(row, "description", "title", "name", "label", "描述", "标题", "名称").orEmpty()
                    val username = firstString(row, "username", "user", "account", "用户名", "账号").orEmpty()
                    val url = firstString(row, "url", "uri", "website", "网址").orEmpty()
                    val desc = combineDescription(title, url, username)
                    val category = firstString(row, "category", "folder", "group", "tag", "分类", "分组").orEmpty()
                    val pinned = firstBoolean(row, "pinned", "favorite", "置顶") ?: false
                    val hidden = firstBoolean(row, "hidden", "archived", "隐藏") ?: false
                    addCandidate("第 ${idx + 1} 项", desc, secret, category, pinned, hidden)
                }
            }
            else -> throw IllegalArgumentException("JSON 根节点必须是对象或数组")
        }

        if (candidates.isEmpty() && skipped == 0) {
            throw IllegalArgumentException("文件中没有可导入的密码条目")
        }
        return PasswordImportParseResult(
            formatLabel = formatLabel,
            candidates = candidates,
            skippedCount = skipped,
            skippedReasons = reasons,
        )
    }

    private fun parseCsv(text: String): PasswordImportParseResult {
        val rows = parseRfc4180Csv(text).filter { row -> row.any { it.isNotBlank() } }
        if (rows.isEmpty()) {
            throw IllegalArgumentException("CSV 文件为空")
        }

        val candidates = ArrayList<ImportedPasswordCandidate>()
        var skipped = 0
        val reasons = ArrayList<String>()

        fun recordSkip(lineNum: Int, reason: String) {
            skipped += 1
            if (reasons.size < MAX_SKIPPED_REASONS) {
                reasons.add("第 $lineNum 行：$reason")
            }
        }

        fun addRow(lineNum: Int, descRaw: String, secret: String, categoryRaw: String, pinned: Boolean, hidden: Boolean) {
            if (candidates.size >= MAX_IMPORT_ENTRIES) {
                recordSkip(lineNum, "超过单次 $MAX_IMPORT_ENTRIES 条上限，已跳过")
                return
            }
            val desc = sanitizeSingleLine(descRaw)
            val category = sanitizeSingleLine(categoryRaw)
            val normalizedHidden = hidden
            val normalizedPinned = if (normalizedHidden) false else pinned
            when {
                secret.isEmpty() -> recordSkip(lineNum, "密码为空，已跳过")
                desc.isBlank() -> recordSkip(lineNum, "描述为空，已跳过")
                !PasswordVaultValidator.isValid(desc, secret) -> recordSkip(lineNum, "描述或密码不符合校验规则，已跳过")
                !PasswordVaultValidator.isValidCategory(category, secret) -> recordSkip(lineNum, "分类不符合校验规则，已跳过")
                else -> candidates.add(
                    ImportedPasswordCandidate(
                        description = desc,
                        secret = secret,
                        category = category,
                        pinned = normalizedPinned,
                        hidden = normalizedHidden,
                    ),
                )
            }
        }

        val headerNorm = rows[0].map { it.trim().lowercase(Locale.US) }
        val isBitwardenCsv = "login_password" in headerNorm
        val isChromeEdgeCsv = "url" in headerNorm && "password" in headerNorm && !isBitwardenCsv
        val hasGenericHeader = headerNorm.any { it in SECRET_ALIASES }

        val formatLabel: String
        if (isBitwardenCsv) {
            formatLabel = "Bitwarden CSV"
            val idxFolder = headerNorm.indexOf("folder")
            val idxFavorite = headerNorm.indexOf("favorite")
            val idxName = headerNorm.indexOf("name")
            val idxUser = headerNorm.indexOf("login_username")
            val idxPass = headerNorm.indexOf("login_password")
            val idxUri = headerNorm.indexOf("login_uri")
            for (i in 1 until rows.size) {
                val r = rows[i]
                val secret = r.getOrElse(idxPass) { "" }
                val desc = combineDescription(
                    title = if (idxName >= 0) r.getOrElse(idxName) { "" } else "",
                    url = if (idxUri >= 0) r.getOrElse(idxUri) { "" } else "",
                    username = if (idxUser >= 0) r.getOrElse(idxUser) { "" } else "",
                )
                val category = if (idxFolder >= 0) r.getOrElse(idxFolder) { "" } else ""
                val pinned = if (idxFavorite >= 0) parseBoolFlag(r.getOrElse(idxFavorite) { "" }) else false
                addRow(i + 1, desc, secret, category, pinned, false)
            }
        } else if (isChromeEdgeCsv) {
            formatLabel = "Chrome / Edge CSV"
            val idxName = headerNorm.indexOf("name")
            val idxUrl = headerNorm.indexOf("url")
            val idxUser = headerNorm.indexOf("username")
            val idxPass = headerNorm.indexOf("password")
            val idxCat = headerNorm.indexOfFirst { it in CATEGORY_ALIASES }
            for (i in 1 until rows.size) {
                val r = rows[i]
                val secret = r.getOrElse(idxPass) { "" }
                val desc = combineDescription(
                    title = if (idxName >= 0) r.getOrElse(idxName) { "" } else "",
                    url = if (idxUrl >= 0) r.getOrElse(idxUrl) { "" } else "",
                    username = if (idxUser >= 0) r.getOrElse(idxUser) { "" } else "",
                )
                val category = if (idxCat >= 0) r.getOrElse(idxCat) { "" } else ""
                addRow(i + 1, desc, secret, category, false, false)
            }
        } else if (hasGenericHeader) {
            formatLabel = "通用 CSV"
            val idxPass = headerNorm.indexOfFirst { it in SECRET_ALIASES }
            val idxDesc = headerNorm.indexOfFirst { it in DESC_ALIASES }
            val idxUser = headerNorm.indexOfFirst { it in USERNAME_ALIASES }
            val idxUrl = headerNorm.indexOfFirst { it in URL_ALIASES }
            val idxCat = headerNorm.indexOfFirst { it in CATEGORY_ALIASES }
            val idxPin = headerNorm.indexOfFirst { it in PINNED_ALIASES }
            val idxHide = headerNorm.indexOfFirst { it in HIDDEN_ALIASES }
            for (i in 1 until rows.size) {
                val r = rows[i]
                val secret = r.getOrElse(idxPass) { "" }
                val desc = combineDescription(
                    title = if (idxDesc >= 0) r.getOrElse(idxDesc) { "" } else "",
                    url = if (idxUrl >= 0) r.getOrElse(idxUrl) { "" } else "",
                    username = if (idxUser >= 0) r.getOrElse(idxUser) { "" } else "",
                )
                val category = if (idxCat >= 0) r.getOrElse(idxCat) { "" } else ""
                val pinned = if (idxPin >= 0) parseBoolFlag(r.getOrElse(idxPin) { "" }) else false
                val hidden = if (idxHide >= 0) parseBoolFlag(r.getOrElse(idxHide) { "" }) else false
                addRow(i + 1, desc, secret, category, pinned, hidden)
            }
        } else {
            val colCount = rows[0].size
            if (colCount != 2 && colCount != 3) {
                throw IllegalArgumentException("无法识别的 CSV 表头，请使用 2 列（描述,密码）、3 列（分类,描述,密码）或标准导出文件")
            }
            formatLabel = if (colCount == 3) "简单 CSV（分类,描述,密码）" else "简单 CSV（描述,密码）"
            rows.forEachIndexed { idx, r ->
                if (colCount == 3 && r.size >= 3) {
                    addRow(idx + 1, r[1], r[2], r[0], false, false)
                } else if (colCount == 2 && r.size >= 2) {
                    addRow(idx + 1, r[0], r[1], "", false, false)
                } else {
                    recordSkip(idx + 1, "列数不足，已跳过")
                }
            }
        }

        if (candidates.isEmpty() && skipped == 0) {
            throw IllegalArgumentException("CSV 文件中没有可导入的密码条目")
        }
        return PasswordImportParseResult(
            formatLabel = formatLabel,
            candidates = candidates,
            skippedCount = skipped,
            skippedReasons = reasons,
        )
    }

    internal fun parseRfc4180Csv(input: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var currentRow = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = input.length

        while (i < len) {
            val ch = input[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && input[i + 1] == '"') {
                        field.append('"')
                        i += 2
                    } else {
                        inQuotes = false
                        i += 1
                    }
                } else {
                    field.append(ch)
                    i += 1
                }
            } else {
                when (ch) {
                    '"' -> {
                        if (field.isEmpty()) {
                            inQuotes = true
                        } else {
                            field.append(ch)
                        }
                        i += 1
                    }
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        i += 1
                    }
                    '\r' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = ArrayList()
                        i += if (i + 1 < len && input[i + 1] == '\n') 2 else 1
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = ArrayList()
                        i += 1
                    }
                    else -> {
                        field.append(ch)
                        i += 1
                    }
                }
            }
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow)
        }
        return rows
    }

    private fun combineDescription(title: String, url: String, username: String): String {
        val baseTitle = sanitizeSingleLine(title)
        val cleanUser = sanitizeSingleLine(username)
        val fallbackFromUrl = if (baseTitle.isBlank() && url.isNotBlank()) {
            extractHostOrClean(url)
        } else {
            baseTitle
        }
        val base = fallbackFromUrl.ifBlank { cleanUser }
        if (cleanUser.isNotEmpty() && !base.contains(cleanUser, ignoreCase = true)) {
            return "$base ($cleanUser)"
        }
        return base
    }

    private fun extractHostOrClean(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val host = runCatching {
            val normalized = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            URI(normalized).host
        }.getOrNull()
        return sanitizeSingleLine(host?.takeIf { it.isNotBlank() } ?: trimmed)
    }

    private fun sanitizeSingleLine(raw: String): String =
        raw.replace('\t', ' ')
            .replace('\r', ' ')
            .replace('\n', ' ')
            .replace(Regex(" {2,}"), " ")
            .trim()

    private fun parseBoolFlag(raw: String): Boolean {
        val v = raw.trim().lowercase(Locale.US)
        return v == "1" || v == "true" || v == "yes" || v == "y" || v == "是"
    }

    private fun firstString(obj: JsonObject, vararg keys: String): String? {
        for (k in keys) {
            val v = obj.stringOrNull(k)
            if (!v.isNullOrEmpty()) return v
        }
        return null
    }

    private fun firstBoolean(obj: JsonObject, vararg keys: String): Boolean? {
        for (k in keys) {
            val v = obj.boolOrNull(k)
            if (v != null) return v
        }
        return null
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.boolOrNull(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull
}
