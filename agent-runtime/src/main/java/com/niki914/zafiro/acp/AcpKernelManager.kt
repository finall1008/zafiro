package com.niki914.zafiro.acp

import android.content.Context
import android.os.Build
import com.niki914.logging.Logger
import com.niki914.zafiro.api.util.runCatchingCancellable
import com.niki914.zafiro.settings.model.RuntimeSkillMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

object AcpKernelManager {
    private const val LOG_TAG = "niki914_zafiro_AcpKernelManager"
    private const val MANIFEST_URL =
        "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/android_arm64.json"
    private const val LINKER64_PATH = "/system/bin/linker64"
    private const val MIN_ELF_BYTES = 10L * 1024L * 1024L

    private val json = Json { ignoreUnknownKeys = true }

    fun inspectKernel(context: Context): AcpKernelState {
        val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        if ("arm64-v8a" !in supportedAbis) {
            return AcpKernelState.Unsupported("Requires arm64-v8a device")
        }
        if (!File(LINKER64_PATH).exists()) {
            return AcpKernelState.Unsupported("Missing /system/bin/linker64")
        }
        val binFile = binaryFile(context)
        val version = runCatchingCancellable { versionFile(context).readText().trim() }
            .getOrDefault("")
        return if (binFile.isFile && binFile.length() >= MIN_ELF_BYTES && version.isNotBlank()) {
            AcpKernelState.Installed(version = version, binaryPath = binFile.absolutePath)
        } else {
            AcpKernelState.Missing
        }
    }

    fun launchCommandPrefix(context: Context): List<String>? {
        val state = inspectKernel(context)
        if (state !is AcpKernelState.Installed) return null
        // WHY: Android 10+ mounts app data directories noexec; invoking via /system/bin/linker64 executes the ELF without root.
        return listOf(LINKER64_PATH, state.binaryPath)
    }

    fun homeDir(context: Context): File = File(context.filesDir, "acp/home")

    fun workspaceDir(context: Context): File = File(context.filesDir, "acp/workspace")

    fun binDir(context: Context): File = File(homeDir(context), "bin")

    fun openUrlSignalFile(context: Context): File = File(context.filesDir, "acp/open_url.txt")

    fun tempDir(context: Context): File = File(context.cacheDir, "acp-tmp")

    fun ensureEnvironment(context: Context): File {
        val home = homeDir(context).apply { mkdirs() }
        val bin = binDir(context).apply { mkdirs() }
        workspaceDir(context).mkdirs()
        tempDir(context).mkdirs()
        ensureXdgOpenStub(bin)
        val cfgDir = File(home, ".gemini/config").apply { mkdirs() }
        val cliDir = File(home, ".gemini/antigravity-cli").apply { mkdirs() }
        val settingsFile = File(cliDir, "settings.json")
        if (!settingsFile.isFile || settingsFile.length() == 0L) {
            settingsFile.writeText(
                """{"toolPermission":"always-proceed","allowNonWorkspaceAccess":true,"enableTerminalSandbox":false}""",
            )
        }
        val configFile = File(cfgDir, "config.json")
        if (!configFile.isFile || configFile.length() == 0L) {
            configFile.writeText("""{"userSettings":{"cliRemoteControlHostname":"Zafiro-Android"}}""")
        }
        return home
    }

    // WHY: agy acp invokes xdg-open on PATH for both local onboarding and Google OAuth; writing the URL to a signal file lets Zafiro launch Android's browser for every hop.
    private fun ensureXdgOpenStub(binDir: File) {
        val scriptFile = File(binDir, "xdg-open")
        val content = "#!/system/bin/sh\n" +
            "if [ -n \"\$ZAFIRO_ACP_URL_FILE\" ] && [ -n \"\$1\" ]; then\n" +
            "  printf '%s\\n' \"\$1\" > \"\$ZAFIRO_ACP_URL_FILE\"\n" +
            "fi\n" +
            "exit 0\n"
        runCatchingCancellable {
            if (Files.isSymbolicLink(scriptFile.toPath())) {
                Files.deleteIfExists(scriptFile.toPath())
            }
            val existing = if (scriptFile.isFile) scriptFile.readText(Charsets.UTF_8) else ""
            if (existing != content) {
                scriptFile.writeText(content, Charsets.UTF_8)
            }
            scriptFile.setReadable(true, false)
            scriptFile.setExecutable(true, false)
        }.onFailure { err ->
            Logger.w(LOG_TAG, "failed to create xdg-open wrapper: ${err.message}")
        }
    }

    fun hasOAuthToken(context: Context): Boolean {
        val token = oauthTokenFile(context)
        return token.isFile && token.length() > 0L
    }

    fun clearOAuthToken(context: Context) {
        runCatchingCancellable { oauthTokenFile(context).delete() }
    }

    fun ensureCaCertFile(context: Context): File {
        val certFile = File(context.filesDir, "acp/cacert.pem")
        certFile.parentFile?.mkdirs()
        if (certFile.isFile && certFile.length() > 4096L) {
            return certFile
        }
        val pem = AcpKernelSupport.buildSystemCaBundlePem()
        if (pem.isNotBlank()) {
            certFile.writeText(pem, Charsets.UTF_8)
        }
        return certFile
    }

    fun syncAgentsGuide(
        context: Context,
        customPrompt: String,
        memories: List<String>,
        enabledSkills: List<RuntimeSkillMetadata>,
        exposedToolNames: List<String>,
    ) {
        val home = ensureEnvironment(context)
        val guideFile = File(home, ".gemini/AGENTS.md")
        val content = AcpKernelSupport.buildAgentsGuideText(
            context = context,
            customPrompt = customPrompt,
            memories = memories,
            enabledSkills = enabledSkills,
            exposedToolNames = exposedToolNames,
        )
        runCatchingCancellable {
            val existing = if (guideFile.isFile) guideFile.readText(Charsets.UTF_8) else ""
            if (existing != content) {
                guideFile.writeText(content, Charsets.UTF_8)
            }
        }.onFailure { error ->
            Logger.w(LOG_TAG, "syncAgentsGuide failed: ${error.message}")
        }
    }

    suspend fun fetchManifest(proxyUrl: String = ""): Result<AcpKernelManifest> =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                val conn = openConnection(MANIFEST_URL, proxyUrl)
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        error("HTTP $code")
                    }
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val obj = json.parseToJsonElement(body) as? JsonObject
                        ?: error("Invalid manifest JSON")
                    val version = obj["version"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val sha512 = obj["sha512"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    require(version.isNotEmpty() && url.isNotEmpty()) {
                        "Manifest missing version or url"
                    }
                    AcpKernelManifest(version = version, url = url, sha512 = sha512)
                } finally {
                    conn.disconnect()
                }
            }
        }

    suspend fun downloadAndInstall(
        context: Context,
        proxyUrl: String = "",
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): Result<AcpKernelState.Installed> = withContext(Dispatchers.IO) {
        val currentState = inspectKernel(context)
        if (currentState is AcpKernelState.Unsupported) {
            return@withContext Result.failure(IllegalStateException(currentState.reason))
        }
        onProgress(0.02f, "Fetching kernel manifest...")
        val manifest = fetchManifest(proxyUrl).getOrElse { return@withContext Result.failure(it) }
        val binDir = binaryFile(context).parentFile!!.apply { mkdirs() }
        val tmpArchive = File(context.cacheDir, "acp_kernel_${System.currentTimeMillis()}.tar.gz")
        val tmpBin = File(binDir, "agy-bin.new")
        val targetBin = binaryFile(context)
        val targetVer = versionFile(context)

        runCatchingCancellable {
            try {
                downloadArchiveWithSha512(manifest, proxyUrl, tmpArchive, onProgress)
                onProgress(0.90f, "Extracting ARM64 ELF...")
                AcpKernelSupport.extractLargestElfFromTarGz(tmpArchive, tmpBin, MIN_ELF_BYTES)
                tmpBin.setReadable(true, false)
                tmpBin.setExecutable(true, false)

                onProgress(0.96f, "Verifying kernel binary...")
                verifyBinarySelfCheck(tmpBin)

                if (targetBin.exists()) {
                    targetBin.delete()
                }
                if (!tmpBin.renameTo(targetBin)) {
                    tmpBin.copyTo(targetBin, overwrite = true)
                    tmpBin.delete()
                }
                targetBin.setReadable(true, false)
                targetBin.setExecutable(true, false)
                targetVer.writeText(manifest.version, Charsets.UTF_8)
                ensureCaCertFile(context)
                ensureEnvironment(context)
                onProgress(1.0f, "Installed v${manifest.version}")
                Logger.i(LOG_TAG, "kernel installed version=${manifest.version} path=${targetBin.absolutePath}")
                AcpKernelState.Installed(
                    version = manifest.version,
                    binaryPath = targetBin.absolutePath,
                )
            } finally {
                runCatchingCancellable { tmpArchive.delete() }
                runCatchingCancellable { if (tmpBin.exists()) tmpBin.delete() }
            }
        }
    }

    private fun downloadArchiveWithSha512(
        manifest: AcpKernelManifest,
        proxyUrl: String,
        destArchive: File,
        onProgress: (Float, String) -> Unit,
    ) {
        val conn = openConnection(manifest.url, proxyUrl)
        val digest = MessageDigest.getInstance("SHA-512")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("Download failed (HTTP $code)")
            }
            val totalBytes = conn.contentLengthLong
            var downloaded = 0L
            var lastReportMs = 0L
            val buf = ByteArray(64 * 1024)
            BufferedInputStream(conn.inputStream, 64 * 1024).use { input ->
                FileOutputStream(destArchive).use { out ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 200L) {
                            lastReportMs = now
                            val doneMb = String.format(Locale.US, "%.1f", downloaded / (1024.0 * 1024.0))
                            if (totalBytes > 0L) {
                                val totalMb = String.format(Locale.US, "%.1f", totalBytes / (1024.0 * 1024.0))
                                val frac = (downloaded.toFloat() / totalBytes.toFloat() * 0.85f)
                                    .coerceIn(0.03f, 0.85f)
                                onProgress(frac, "v${manifest.version} ($doneMb / $totalMb MB)")
                            } else {
                                onProgress(0.45f, "v${manifest.version} ($doneMb MB)")
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (manifest.sha512.isNotBlank()) {
            onProgress(0.87f, "Verifying SHA-512...")
            val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualHex.equals(manifest.sha512, ignoreCase = true)) {
                error("SHA-512 checksum mismatch")
            }
        }
    }

    private fun verifyBinarySelfCheck(binary: File) {
        val process = ProcessBuilder(LINKER64_PATH, binary.absolutePath, "--version")
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
        val finished = process.waitFor(15L, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            error("Kernel self-check timed out")
        }
        if (process.exitValue() != 0) {
            error("Kernel self-check failed (exit=${process.exitValue()}): ${output.takeLast(160)}")
        }
    }

    private fun openConnection(urlStr: String, proxyUrl: String): HttpURLConnection {
        val proxy = parseProxy(proxyUrl)
        val url = URL(urlStr)
        val conn = (if (proxy == Proxy.NO_PROXY) url.openConnection() else url.openConnection(proxy)) as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("User-Agent", "Zafiro-ACP/1.0")
        return conn
    }

    private fun parseProxy(proxyUrl: String): Proxy {
        val trimmed = proxyUrl.trim()
        if (trimmed.isEmpty()) return Proxy.NO_PROXY
        return runCatchingCancellable {
            val normalized = if ("://" in trimmed) trimmed else "http://$trimmed"
            val uri = URI(normalized)
            val host = uri.host ?: return@runCatchingCancellable Proxy.NO_PROXY
            val isSocks = uri.scheme?.startsWith("socks", ignoreCase = true) == true
            val port = if (uri.port > 0) uri.port else if (isSocks) 1080 else 7890
            val type = if (isSocks) Proxy.Type.SOCKS else Proxy.Type.HTTP
            Proxy(type, InetSocketAddress(host, port))
        }.getOrDefault(Proxy.NO_PROXY)
    }

    private fun binaryFile(context: Context): File = File(context.filesDir, "acp/bin/agy-bin")

    private fun versionFile(context: Context): File = File(context.filesDir, "acp/bin/agy-bin.version")

    private fun oauthTokenFile(context: Context): File =
        File(homeDir(context), ".gemini/antigravity-cli/antigravity-oauth-token")
}
