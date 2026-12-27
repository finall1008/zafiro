package com.niki914.zafiro.acp

import android.content.Context
import com.niki914.logging.Logger
import com.niki914.zafiro.acp.AcpJsonCodec.asObj
import com.niki914.zafiro.acp.AcpJsonCodec.asStr
import com.niki914.zafiro.api.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

internal object AcpOAuthBridge {
    private const val LOG_TAG = "niki914_zafiro_AcpOAuthBridge"
    private const val LOGIN_RPC_PATH = "/exa.language_server_pb.LanguageServerService/Login"
    private const val GET_SESSION_RPC_PATH = "/exa.language_server_pb.LanguageServerService/GetLoginSession"
    private const val LOGIN_RPC_TIMEOUT_MS = 185_000
    private const val SESSION_POLL_ATTEMPTS = 25
    private const val SESSION_POLL_INTERVAL_MS = 200L

    private val LOG_AUTH_URL_REGEX = Regex(
        """Opening browser for Google sign-in:\s*(https?://[^\s"'<>]+)|https://accounts\.google\.com/[^\s"'<>]+""",
    )
    private val CSRF_TOKEN_REGEX = Regex(""""csrfToken"\s*:\s*"([^"]+)"""")
    private val LOOPBACK_ORIGIN_REGEX = Regex("""^(http://127\.0\.0\.1:\d+)""")
    private val json = Json { ignoreUnknownKeys = true }

    fun snapshotLogOffsets(context: Context): Map<String, Long> {
        val logDir = logDir(context)
        return runCatchingCancellable {
            logDir.listFiles { f -> isAcpLogFile(f) }
                ?.associate { it.name to it.length() }
                .orEmpty()
        }.getOrDefault(emptyMap())
    }

    fun findNewAuthUrlInLogs(
        context: Context,
        initialOffsets: Map<String, Long>,
    ): String? = findNewAuthUrlInLogDir(logDir(context), initialOffsets)

    internal fun findNewAuthUrlInLogDir(
        logDir: File,
        initialOffsets: Map<String, Long>,
    ): String? {
        val candidates = runCatchingCancellable {
            logDir.listFiles { f -> isAcpLogFile(f) }
                ?.sortedByDescending { it.lastModified() }
                .orEmpty()
        }.getOrDefault(emptyList())

        for (file in candidates) {
            val startOffset = initialOffsets[file.name] ?: 0L
            val tail = readAppendedText(file, startOffset) ?: continue
            val match = LOG_AUTH_URL_REGEX.findAll(tail).lastOrNull() ?: continue
            val url = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: match.value
            if (url.startsWith("http")) {
                return url.trim()
            }
        }
        return null
    }

    suspend fun resolveBrowserUrl(
        detectedUrl: String,
        loginScope: CoroutineScope,
        onLoginTriggerJob: (Job) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val origin = LOOPBACK_ORIGIN_REGEX.find(detectedUrl)?.groupValues?.getOrNull(1)
            ?: return@withContext detectedUrl
        val csrfToken = fetchOnboardingCsrfToken(detectedUrl) ?: return@withContext detectedUrl

        queryActiveGoogleAuthUrl(origin, csrfToken)?.let { return@withContext it }

        // WHY: hold the loopback Login RPC open for the full OAuth lifecycle so agy keeps its callback listener alive; caller cancels this job on finish.
        val loginJob = loginScope.launch(Dispatchers.IO) {
            runCatchingCancellable {
                postLoopbackRpc(
                    urlStr = origin + LOGIN_RPC_PATH,
                    csrfToken = csrfToken,
                    readTimeoutMs = LOGIN_RPC_TIMEOUT_MS,
                )
            }.onFailure { err ->
                Logger.d(LOG_TAG, "loopback Login RPC ended: ${err.message}")
            }
        }
        onLoginTriggerJob(loginJob)

        repeat(SESSION_POLL_ATTEMPTS) {
            if (!isActive) return@withContext detectedUrl
            delay(SESSION_POLL_INTERVAL_MS)
            queryActiveGoogleAuthUrl(origin, csrfToken)?.let { googleUrl ->
                Logger.i(LOG_TAG, "upgraded onboarding URL to direct Google OAuth URL")
                return@withContext googleUrl
            }
        }
        Logger.w(LOG_TAG, "GetLoginSession did not yield Google authUrl in time; falling back to onboarding URL")
        detectedUrl
    }

    internal fun extractCsrfToken(html: String): String? =
        CSRF_TOKEN_REGEX.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }

    internal fun extractGoogleAuthUrl(sessionJson: String): String? {
        val obj = runCatchingCancellable { json.parseToJsonElement(sessionJson).asObj() }.getOrNull()
            ?: return null
        val url = obj["authUrl"]?.asStr()?.trim().orEmpty()
        return url.takeIf { it.startsWith("https://") }
    }

    private fun fetchOnboardingCsrfToken(onboardingUrl: String): String? =
        runCatchingCancellable {
            val conn = openLoopbackConnection(onboardingUrl, method = "GET", readTimeoutMs = 5_000)
            try {
                if (conn.responseCode !in 200..299) return@runCatchingCancellable null
                val html = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                extractCsrfToken(html)
            } finally {
                conn.disconnect()
            }
        }.onFailure { err ->
            Logger.w(LOG_TAG, "failed to fetch onboarding CSRF token: ${err.message}")
        }.getOrNull()

    private fun queryActiveGoogleAuthUrl(origin: String, csrfToken: String): String? =
        runCatchingCancellable {
            val body = postLoopbackRpc(
                urlStr = origin + GET_SESSION_RPC_PATH,
                csrfToken = csrfToken,
                readTimeoutMs = 5_000,
            ) ?: return@runCatchingCancellable null
            extractGoogleAuthUrl(body)
        }.getOrNull()

    private fun postLoopbackRpc(
        urlStr: String,
        csrfToken: String,
        readTimeoutMs: Int,
    ): String? {
        val conn = openLoopbackConnection(urlStr, method = "POST", readTimeoutMs = readTimeoutMs)
        return try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("X-Codeium-Csrf-Token", csrfToken)
            conn.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun openLoopbackConnection(
        urlStr: String,
        method: String,
        readTimeoutMs: Int,
    ): HttpURLConnection {
        // WHY: bypass system/VPN proxies so 127.0.0.1 loopback onboarding RPCs never get hijacked by Clash/TUN proxies.
        val conn = URL(urlStr).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 5_000
        conn.readTimeout = readTimeoutMs
        return conn
    }

    private fun readAppendedText(file: File, startOffset: Long): String? =
        runCatchingCancellable {
            val length = file.length()
            if (length <= startOffset) return@runCatchingCancellable null
            val bytesToRead = (length - startOffset).coerceAtMost(512L * 1024L).toInt()
            val buf = ByteArray(bytesToRead)
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(length - bytesToRead)
                raf.readFully(buf)
            }
            String(buf, Charsets.UTF_8)
        }.getOrNull()

    private fun logDir(context: Context): File =
        File(AcpKernelManager.homeDir(context), ".gemini/antigravity-cli/log")

    private fun isAcpLogFile(file: File): Boolean =
        file.isFile && file.name.startsWith("acp-server-") && file.name.endsWith(".log")
}
