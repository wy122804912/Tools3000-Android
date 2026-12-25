package com.tools3000.android.feature.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun versionComparatorHandlesPrereleaseAndTags() {
        assertTrue(VersionComparator.isNewer("v0.2.0", "0.1.9"))
        assertTrue(VersionComparator.isNewer("0.1.0", "0.1.0-m1"))
        assertTrue(VersionComparator.isNewer("v0.1.0-m2", "0.1.0-m1"))
        assertFalse(VersionComparator.isNewer("v0.1.0", "0.1.0"))
        assertFalse(VersionComparator.isNewer("0.1.0-m1", "0.1.0"))
    }

    @Test
    fun releaseParserSelectsApkAndChecksTrustedHosts() {
        val sampleJson = """
            {
              "tag_name": "v0.2.0",
              "name": "M3 Release",
              "body": "支持文件互传与优化",
              "html_url": "https://github.com/wy122804912/Tools3000-Android/releases/tag/v0.2.0",
              "published_at": "2026-12-25T06:00:00Z",
              "assets": [
                {
                  "name": "SHA256SUMS.txt",
                  "browser_download_url": "https://github.com/wy122804912/Tools3000-Android/releases/download/v0.2.0/SHA256SUMS.txt",
                  "size": 120
                },
                {
                  "name": "Tools3000-Android-v0.2.0-release.apk",
                  "browser_download_url": "https://github.com/wy122804912/Tools3000-Android/releases/download/v0.2.0/Tools3000-Android-v0.2.0-release.apk",
                  "size": 88000000,
                  "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
                }
              ]
            }
        """.trimIndent()

        val info = GithubReleaseParser.parse(sampleJson).getOrThrow()
        assertEquals("v0.2.0", info.tagName)
        assertEquals("Tools3000-Android-v0.2.0-release.apk", info.apkName)
        assertEquals("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", info.expectedSha256)
        assertTrue(info.sha256SumsUrl!!.endsWith("SHA256SUMS.txt"))

        assertTrue(GithubReleaseParser.isTrustedDownloadUrl("https://objects.githubusercontent.com/a/b.apk"))
        assertFalse(GithubReleaseParser.isTrustedDownloadUrl("http://github.com/a/b.apk"))
        assertFalse(GithubReleaseParser.isTrustedDownloadUrl("https://evil.example.com/a.apk"))
    }

    @Test
    fun parseSha256SumsExtractsMatchingFile() {
        val hash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val sums = "$hash  Tools3000-Android-v0.2.0.apk\n"
        assertEquals(hash, GithubReleaseParser.parseSha256Sums(sums, "Tools3000-Android-v0.2.0.apk"))
        assertNull(GithubReleaseParser.parseSha256Sums(sums, "other.apk"))
    }
}
