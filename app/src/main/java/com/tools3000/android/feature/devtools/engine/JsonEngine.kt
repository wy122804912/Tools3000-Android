package com.tools3000.android.feature.devtools.engine

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

data class JsonTreeNode(
    val path: String,
    val keyLabel: String,
    val typeLabel: String,
    val preview: String,
    val copyValue: String,
    val depth: Int,
    val isContainer: Boolean,
    val childCount: Int = 0,
)

sealed class JsonResult {
    data class Success(val output: String, val root: JsonElement) : JsonResult()
    data class Failure(val message: String) : JsonResult()
}

object JsonEngine {
    private val compactJson = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
    }

    @OptIn(ExperimentalSerializationApi::class)
    private val prettyJson2 = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    @OptIn(ExperimentalSerializationApi::class)
    private val prettyJson4 = Json {
        prettyPrint = true
        prettyPrintIndent = "    "
    }

    fun parse(input: String): JsonResult {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return JsonResult.Failure("请输入 JSON 内容")
        return try {
            val element = compactJson.parseToJsonElement(trimmed)
            JsonResult.Success(trimmed, element)
        } catch (e: Exception) {
            JsonResult.Failure(simplifyError(e.message))
        }
    }

    fun format(input: String, indentSpaces: Int = 2): JsonResult {
        return when (val parsed = parse(input)) {
            is JsonResult.Failure -> parsed
            is JsonResult.Success -> {
                val printer = if (indentSpaces >= 4) prettyJson4 else prettyJson2
                JsonResult.Success(printer.encodeToString(JsonElement.serializer(), parsed.root), parsed.root)
            }
        }
    }

    fun minify(input: String): JsonResult {
        return when (val parsed = parse(input)) {
            is JsonResult.Failure -> parsed
            is JsonResult.Success -> {
                JsonResult.Success(compactJson.encodeToString(JsonElement.serializer(), parsed.root), parsed.root)
            }
        }
    }

    fun escapeString(input: String): String {
        return compactJson.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(input))
    }

    fun unescapeString(input: String): String? {
        val trimmed = input.trim()
        return try {
            val wrapped = if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) trimmed else "\"$trimmed\""
            compactJson.parseToJsonElement(wrapped).jsonPrimitive.content
        } catch (_: Exception) {
            null
        }
    }

    fun flattenTree(root: JsonElement, collapsedPaths: Set<String> = emptySet()): List<JsonTreeNode> {
        val out = mutableListOf<JsonTreeNode>()
        walk(root, path = "$", keyLabel = "$", depth = 0, collapsedPaths = collapsedPaths, out = out)
        return out
    }

    private fun walk(
        element: JsonElement,
        path: String,
        keyLabel: String,
        depth: Int,
        collapsedPaths: Set<String>,
        out: MutableList<JsonTreeNode>,
    ) {
        when (element) {
            is JsonObject -> {
                val collapsed = path in collapsedPaths
                out += JsonTreeNode(
                    path = path,
                    keyLabel = keyLabel,
                    typeLabel = "Object",
                    preview = if (collapsed) "{ ${element.size} 个字段 }" else "{ ${element.size} }",
                    copyValue = compactJson.encodeToString(JsonElement.serializer(), element),
                    depth = depth,
                    isContainer = true,
                    childCount = element.size,
                )
                if (!collapsed) {
                    for ((k, v) in element) {
                        val childPath = if (k.matches(Regex("[a-zA-Z_][a-zA-Z0-9_]*"))) "$path.$k" else "$path[\"$k\"]"
                        walk(v, childPath, k, depth + 1, collapsedPaths, out)
                    }
                }
            }
            is JsonArray -> {
                val collapsed = path in collapsedPaths
                out += JsonTreeNode(
                    path = path,
                    keyLabel = keyLabel,
                    typeLabel = "Array",
                    preview = if (collapsed) "[ ${element.size} 项 ]" else "[ ${element.size} ]",
                    copyValue = compactJson.encodeToString(JsonElement.serializer(), element),
                    depth = depth,
                    isContainer = true,
                    childCount = element.size,
                )
                if (!collapsed) {
                    element.forEachIndexed { index, v ->
                        walk(v, "$path[$index]", "[$index]", depth + 1, collapsedPaths, out)
                    }
                }
            }
            is JsonNull -> {
                out += JsonTreeNode(
                    path = path,
                    keyLabel = keyLabel,
                    typeLabel = "null",
                    preview = "null",
                    copyValue = "null",
                    depth = depth,
                    isContainer = false,
                )
            }
            is JsonPrimitive -> {
                val typeLabel = when {
                    element.isString -> "String"
                    element.content == "true" || element.content == "false" -> "Boolean"
                    else -> "Number"
                }
                val preview = if (element.isString) "\"${element.content}\"" else element.content
                out += JsonTreeNode(
                    path = path,
                    keyLabel = keyLabel,
                    typeLabel = typeLabel,
                    preview = preview,
                    copyValue = element.content,
                    depth = depth,
                    isContainer = false,
                )
            }
        }
    }

    private fun simplifyError(raw: String?): String {
        if (raw.isNullOrBlank()) return "JSON 语法错误"
        return raw.lineSequence().firstOrNull()?.take(180) ?: "JSON 语法错误"
    }
}
