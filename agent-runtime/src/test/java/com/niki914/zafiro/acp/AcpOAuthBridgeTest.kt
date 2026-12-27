// WHY: 保护：OAuth 日志增量偏移追踪与本地 onboarding CSRF/GetLoginSession 解析，防止重试时打开历史失效端口或无法直达 Google 登录页。
package com.niki914.zafiro.acp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AcpOAuthBridgeTest {

    @Test
    fun extractCsrfToken_parsesAppConfigScriptPayload() {
        val html = """
            <script>window.__APP_CONFIG__ = {"productName":"antigravity","csrfToken":"6eef3cba-afa6-47c0-a14f-8a2ab25b18a2","appVersion":"1.6.4"};</script>
        """.trimIndent()

        assertEquals(
            "6eef3cba-afa6-47c0-a14f-8a2ab25b18a2",
            AcpOAuthBridge.extractCsrfToken(html),
        )
        assertNull(AcpOAuthBridge.extractCsrfToken("<html>no token</html>"))
    }

    @Test
    fun extractGoogleAuthUrl_acceptsOnlyHttpsAuthUrl() {
        val active = """{"active":true,"authUrl":"https://accounts.google.com/o/oauth2/auth?state=abc","mode":"LOGIN_SESSION_MODE_LOOPBACK"}"""

        assertEquals(
            "https://accounts.google.com/o/oauth2/auth?state=abc",
            AcpOAuthBridge.extractGoogleAuthUrl(active),
        )
        assertNull(AcpOAuthBridge.extractGoogleAuthUrl("{}"))
        assertNull(AcpOAuthBridge.extractGoogleAuthUrl("""{"active":true,"authUrl":"http://127.0.0.1:40829/onboarding"}"""))
    }

    @Test
    fun findNewAuthUrlInLogDir_ignoresStaleLinesRecordedBeforeOffset() {
        val dir = Files.createTempDirectory("acp-oauth-log-test").toFile()
        try {
            val log = File(dir, "acp-server-20261227_224700-1234.log")
            log.writeText(
                "I1227 22:47:01 manager.go:1259] Opening browser for Google sign-in: http://127.0.0.1:40829/onboarding?login=true\n",
                Charsets.UTF_8,
            )
            val offsets = mapOf(log.name to log.length())

            assertNull(AcpOAuthBridge.findNewAuthUrlInLogDir(dir, offsets))

            log.appendText(
                "I1227 22:48:05 manager.go:1259] Opening browser for Google sign-in: http://127.0.0.1:45512/onboarding?login=true\n",
                Charsets.UTF_8,
            )

            assertEquals(
                "http://127.0.0.1:45512/onboarding?login=true",
                AcpOAuthBridge.findNewAuthUrlInLogDir(dir, offsets),
            )
        } finally {
            dir.deleteRecursively()
        }
    }
}
