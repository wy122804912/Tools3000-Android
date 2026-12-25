package com.tools3000.android.feature.devtools.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonEngineTest {
    @Test
    fun formatAndMinifyRoundTrip() {
        val raw = """{"a":1,"b":[true,null,"hi"]}"""
        val formatted = JsonEngine.format(raw, 2)
        assertTrue(formatted is JsonResult.Success)
        val pretty = (formatted as JsonResult.Success).output
        assertTrue(pretty.contains("\n  \"a\": 1"))

        val minified = JsonEngine.minify(pretty)
        assertTrue(minified is JsonResult.Success)
        assertEquals(raw, (minified as JsonResult.Success).output)
    }

    @Test
    fun escapeAndUnescape() {
        val src = "hello\n\"world\""
        val escaped = JsonEngine.escapeString(src)
        assertEquals(src, JsonEngine.unescapeString(escaped))
    }

    @Test
    fun invalidJsonReportsFailure() {
        val res = JsonEngine.format("{bad json}")
        assertTrue(res is JsonResult.Failure)
    }

    @Test
    fun flattenTreeIncludesPathsAndRespectsCollapse() {
        val parsed = JsonEngine.parse("""{"user":{"name":"neo","age":20},"tags":["a","b"]}""") as JsonResult.Success
        val full = JsonEngine.flattenTree(parsed.root)
        assertNotNull(full.firstOrNull { it.path == "$.user.name" })
        assertNotNull(full.firstOrNull { it.path == "$.tags[1]" })

        val collapsed = JsonEngine.flattenTree(parsed.root, collapsedPaths = setOf("$.user"))
        assertTrue(collapsed.none { it.path == "$.user.name" })
        assertNotNull(collapsed.firstOrNull { it.path == "$.tags[0]" })
    }
}
