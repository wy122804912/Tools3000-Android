package com.tools3000.android.feature.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordImportParserTest {
    @Test
    fun parsesChromeEdgeCsvWithQuotesCommasAndDomainFallback() {
        val csv = """
            name,url,username,password
            "GitHub, Main",https://github.com/login,alice@example.com,"P@ss,word""123"
            ,https://portal.example.org/auth,bob,SimplePass!
        """.trimIndent()

        val result = PasswordImportParser.parse(csv.toByteArray(Charsets.UTF_8), "chrome_passwords.csv").getOrThrow()
        assertEquals("Chrome / Edge CSV", result.formatLabel)
        assertEquals(0, result.skippedCount)
        assertEquals(2, result.candidates.size)

        assertEquals("GitHub, Main (alice@example.com)", result.candidates[0].description)
        assertEquals("P@ss,word\"123", result.candidates[0].secret)
        assertEquals("portal.example.org (bob)", result.candidates[1].description)
        assertEquals("SimplePass!", result.candidates[1].secret)
    }

    @Test
    fun parsesBitwardenCsvAndJsonWithFoldersAndFavorites() {
        val csv = """
            folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp
            工作,1,login,Jira,,,0,https://jira.company.com,admin,BwCsvPass123,
            社交,0,login,Weibo,,,0,https://weibo.com,user1,,
        """.trimIndent()
        val csvRes = PasswordImportParser.parse(csv.toByteArray(Charsets.UTF_8), "bitwarden.csv").getOrThrow()
        assertEquals("Bitwarden CSV", csvRes.formatLabel)
        assertEquals(1, csvRes.candidates.size)
        assertEquals(1, csvRes.skippedCount)
        assertEquals("工作", csvRes.candidates[0].category)
        assertTrue(csvRes.candidates[0].pinned)
        assertEquals("Jira (admin)", csvRes.candidates[0].description)

        val bwJson = """
            {
              "folders": [{"id": "f1", "name": "金融"}],
              "items": [
                {
                  "folderId": "f1",
                  "favorite": true,
                  "name": "MyBank",
                  "login": {
                    "username": "u_bank",
                    "password": "BankSecret99!",
                    "uris": [{"uri": "https://bank.example.com"}]
                  }
                },
                {
                  "name": "Secure Note Only"
                }
              ]
            }
        """.trimIndent()
        val jsonRes = PasswordImportParser.parse(bwJson.toByteArray(Charsets.UTF_8), "bw_export.json").getOrThrow()
        assertEquals("Bitwarden JSON", jsonRes.formatLabel)
        assertEquals(1, jsonRes.candidates.size)
        assertEquals(1, jsonRes.skippedCount)
        assertEquals("金融", jsonRes.candidates[0].category)
        assertTrue(jsonRes.candidates[0].pinned)
        assertEquals("MyBank (u_bank)", jsonRes.candidates[0].description)
        assertEquals("BankSecret99!", jsonRes.candidates[0].secret)
    }

    @Test
    fun parsesGenericChineseCsvHeaderlessCsvAndBom() {
        val csv = "\uFEFF分类,描述,密码,置顶\n服务器,Prod SSH,SshSecret#1,是\n生活,Home WiFi,WifiPass#2,否\n"
        val res = PasswordImportParser.parse(csv.toByteArray(Charsets.UTF_8), "custom.csv").getOrThrow()
        assertEquals("通用 CSV", res.formatLabel)
        assertEquals(2, res.candidates.size)
        assertEquals("服务器", res.candidates[0].category)
        assertTrue(res.candidates[0].pinned)
        assertEquals("生活", res.candidates[1].category)
        assertFalse(res.candidates[1].pinned)

        val twoCol = "Router,RoutePass1\nNAS,NasPass2\n"
        val twoRes = PasswordImportParser.parse(twoCol.toByteArray(Charsets.UTF_8), "simple.txt").getOrThrow()
        assertEquals(2, twoRes.candidates.size)
        assertEquals("", twoRes.candidates[0].category)

        val threeCol = "工作,VPN,VpnPass1\n金融,Card,CardPass2\n"
        val threeRes = PasswordImportParser.parse(threeCol.toByteArray(Charsets.UTF_8), "simple3.csv").getOrThrow()
        assertEquals(2, threeRes.candidates.size)
        assertEquals("工作", threeRes.candidates[0].category)
        assertEquals("VPN", threeRes.candidates[0].description)
        assertEquals("VpnPass1", threeRes.candidates[0].secret)
    }

    @Test
    fun parsesTools3000JsonAndGenericJsonArray() {
        val t3kJson = """
            {
              "version": 1,
              "entries": [
                {"description": "Email", "secret": "MailPass1!", "category": "工作", "pinned": true, "hidden": false},
                {"description": "Old Forum", "secret": "OldPass2!", "category": "社交", "pinned": true, "hidden": true}
              ]
            }
        """.trimIndent()
        val res = PasswordImportParser.parse(t3kJson.toByteArray(Charsets.UTF_8), "backup.json").getOrThrow()
        assertEquals("Tools3000 JSON", res.formatLabel)
        assertEquals(2, res.candidates.size)
        assertTrue(res.candidates[0].pinned)
        // hidden 与 pinned 互斥规范
        assertTrue(res.candidates[1].hidden)
        assertFalse(res.candidates[1].pinned)

        val arrJson = """[{"title":"API Key","pass":"Key-999","group":"服务器"}]"""
        val arrRes = PasswordImportParser.parse(arrJson.toByteArray(Charsets.UTF_8), "arr.json").getOrThrow()
        assertEquals("通用 JSON 数组", arrRes.formatLabel)
        assertEquals(1, arrRes.candidates.size)
        assertEquals("服务器", arrRes.candidates[0].category)
        assertEquals("API Key", arrRes.candidates[0].description)
        assertEquals("Key-999", arrRes.candidates[0].secret)
    }

    @Test
    fun skipsInvalidRowsWithoutLeakingSecretAndRejectsOversizedFile() {
        val badSecret = "NeverLeakThisSecret!"
        val csv = """
            category,description,password
            $badSecret,Good Label,$badSecret
            工作,Empty Pass,
            工作,Valid Item,GoodPass123
        """.trimIndent()

        val res = PasswordImportParser.parse(csv.toByteArray(Charsets.UTF_8), "bad.csv").getOrThrow()
        assertEquals(1, res.candidates.size)
        assertEquals(2, res.skippedCount)
        assertTrue(res.skippedReasons.none { it.contains(badSecret) })

        val oversized = ByteArray(PasswordImportParser.MAX_IMPORT_FILE_BYTES + 1) { 'a'.code.toByte() }
        assertTrue(PasswordImportParser.parse(oversized, "huge.csv").isFailure)
    }
}
