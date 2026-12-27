package com.niki914.zafiro.acp

import android.content.Context
import com.niki914.logging.Logger
import com.niki914.xposed.api.util.ContextProvider
import com.niki914.zafiro.api.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlin.time.Duration.Companion.seconds

object AcpRuntimeManager {
    private const val LOG_TAG = "niki914_zafiro_AcpRuntimeManager"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val daemonMutex = Mutex()
    private val authMutex = Mutex()
    private val downloadMutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    private var client: AcpProcessClient? = null
    private var activeProxyUrl: String = ""
    private var activeApiKey: String = ""

    internal val internalMcpBridge = AcpInternalMcpBridge()

    private val _kernelState = MutableStateFlow<AcpKernelState>(AcpKernelState.Missing)
    val kernelState: StateFlow<AcpKernelState> = _kernelState.asStateFlow()

    private val _downloadState = MutableStateFlow<AcpDownloadState>(AcpDownloadState.Idle)
    val downloadState: StateFlow<AcpDownloadState> = _downloadState.asStateFlow()

    private val _authState = MutableStateFlow<AcpAuthState>(AcpAuthState.SignedOut)
    val authState: StateFlow<AcpAuthState> = _authState.asStateFlow()

    private val _configOptions = MutableStateFlow<List<AcpConfigOption>>(emptyList())
    val configOptions: StateFlow<List<AcpConfigOption>> = _configOptions.asStateFlow()

    private val _openBrowserUrls = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val openBrowserUrls: SharedFlow<String> = _openBrowserUrls.asSharedFlow()

    private var activeAuthJob: Job? = null

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        appContext = app
        refreshLocalStateSync(app)
    }

    suspend fun context(): Context {
        appContext?.let { return it }
        val resolved = ContextProvider.await(2.seconds)
        init(resolved)
        return appContext ?: resolved
    }

    fun refreshLocalStateSync(context: Context, forceResetSigningIn: Boolean = false) {
        _kernelState.value = AcpKernelManager.inspectKernel(context)
        val hasToken = AcpKernelManager.hasOAuthToken(context)
        if (hasToken) {
            val prevTier = (_authState.value as? AcpAuthState.SignedIn)?.tierName.orEmpty()
            _authState.value = AcpAuthState.SignedIn(
                tierName = prevTier.ifBlank { client?.accountTierName.orEmpty() },
            )
            return
        }
        if (forceResetSigningIn || activeAuthJob?.isActive != true) {
            _authState.value = AcpAuthState.SignedOut
        }
    }

    suspend fun refreshLocalState() {
        val ctx = context()
        refreshLocalStateSync(ctx)
    }

    suspend fun downloadKernel(proxyUrl: String = ""): Result<AcpKernelState.Installed> =
        downloadMutex.withLock {
            val ctx = context()
            val inspect = AcpKernelManager.inspectKernel(ctx)
            if (inspect is AcpKernelState.Unsupported) {
                _kernelState.value = inspect
                _downloadState.value = AcpDownloadState.Failed(inspect.reason)
                return@withLock Result.failure(IllegalStateException(inspect.reason))
            }
            stopDaemon()
            _downloadState.value = AcpDownloadState.Downloading(0.01f, "Starting download...")
            val result = AcpKernelManager.downloadAndInstall(ctx, proxyUrl) { progress, stage ->
                _downloadState.value = AcpDownloadState.Downloading(progress, stage)
            }
            result.onSuccess { installed ->
                _kernelState.value = installed
                _downloadState.value = AcpDownloadState.Idle
            }.onFailure { error ->
                _downloadState.value = AcpDownloadState.Failed(error.message ?: "Download failed")
                refreshLocalStateSync(ctx)
            }
            result
        }

    internal suspend fun ensureClientReady(
        proxyUrl: String,
        apiKey: String,
    ): Result<AcpProcessClient> = daemonMutex.withLock {
        val ctx = context()
        val normalizedProxy = proxyUrl.trim()
        val normalizedKey = apiKey.trim()
        val existing = client
        if (existing != null && existing.isAlive &&
            activeProxyUrl == normalizedProxy &&
            activeApiKey == normalizedKey
        ) {
            return@withLock Result.success(existing)
        }
        val state = AcpKernelManager.inspectKernel(ctx)
        _kernelState.value = state
        if (state !is AcpKernelState.Installed) {
            val msg = when (state) {
                is AcpKernelState.Unsupported -> state.reason
                AcpKernelState.Missing -> "Antigravity ACP kernel is not installed"
                is AcpKernelState.Installed -> ""
            }
            return@withLock Result.failure(IllegalStateException(msg))
        }
        existing?.stop()
        val fresh = AcpProcessClient(ctx)
        val started = fresh.start(proxyUrl = normalizedProxy, apiKey = normalizedKey)
        started.fold(
            onSuccess = {
                client = fresh
                activeProxyUrl = normalizedProxy
                activeApiKey = normalizedKey
                Result.success(fresh)
            },
            onFailure = { error ->
                client = null
                Result.failure(error)
            },
        )
    }

    fun launchOAuthLogin(
        proxyUrl: String = "",
        apiKey: String = "",
        onFinished: (Result<List<AcpConfigOption>>) -> Unit = {},
    ) {
        if (activeAuthJob?.isActive == true) {
            val pendingUrl = (_authState.value as? AcpAuthState.SigningIn)?.authUrl
            if (!pendingUrl.isNullOrBlank()) {
                _openBrowserUrls.tryEmit(pendingUrl)
            }
            return
        }
        activeAuthJob = scope.launch {
            val result = startOAuthLogin(proxyUrl = proxyUrl, apiKey = apiKey)
            onFinished(result)
        }
    }

    suspend fun startOAuthLogin(
        proxyUrl: String = "",
        apiKey: String = "",
        onAuthUrl: (String) -> Unit = {},
    ): Result<List<AcpConfigOption>> = authMutex.withLock {
        val ctx = context()
        AcpKernelManager.ensureEnvironment(ctx)
        _authState.value = AcpAuthState.SigningIn(authUrl = null)
        val readyClient = ensureClientReady(proxyUrl, apiKey).getOrElse { error ->
            refreshLocalStateSync(ctx, forceResetSigningIn = true)
            return@withLock Result.failure(error)
        }
        val initialLogOffsets = AcpOAuthBridge.snapshotLogOffsets(ctx)
        var lastDeliveredUrl = ""
        fun deliverAuthUrl(url: String) {
            val trimmed = url.trim()
            if (trimmed.isNotEmpty() && trimmed != lastDeliveredUrl) {
                lastDeliveredUrl = trimmed
                Logger.i(LOG_TAG, "auth_url_detected=$trimmed")
                _authState.value = AcpAuthState.SigningIn(authUrl = trimmed)
                _openBrowserUrls.tryEmit(trimmed)
                onAuthUrl(trimmed)
            }
        }
        var urlJob: Job? = null
        var logWatchJob: Job? = null
        var loginTriggerJob: Job? = null
        try {
            urlJob = scope.launch {
                readyClient.events.collect { event ->
                    if (event is AcpEvent.AuthUrlDetected) {
                        deliverAuthUrl(event.url)
                    }
                }
            }
            logWatchJob = scope.launch {
                watchAuthUrls(ctx, initialLogOffsets, { loginTriggerJob = it }, ::deliverAuthUrl)
            }
            val authRes = readyClient.authenticate("oauth-personal")
            urlJob.cancel()
            logWatchJob.cancel()
            loginTriggerJob?.cancel()
            authRes.onFailure { error ->
                Logger.w(LOG_TAG, "OAuth sign-in failed: ${error.message}")
                refreshLocalStateSync(ctx, forceResetSigningIn = true)
                return@withLock Result.failure(error)
            }
            val options = probeConfigOptionsInternal(readyClient, ctx)
            _authState.value = AcpAuthState.SignedIn(tierName = readyClient.accountTierName)
            Result.success(options)
        } finally {
            urlJob?.cancel()
            logWatchJob?.cancel()
            loginTriggerJob?.cancel()
            if (_authState.value is AcpAuthState.SigningIn) {
                refreshLocalStateSync(ctx, forceResetSigningIn = true)
            }
        }
    }

    private suspend fun watchAuthUrls(
        context: Context,
        initialOffsets: Map<String, Long>,
        onLoginTriggerJob: (Job) -> Unit,
        onFound: (String) -> Unit,
    ) {
        val deadlineMs = System.currentTimeMillis() + 180_000L
        while (scope.isActive && System.currentTimeMillis() < deadlineMs) {
            val detected = AcpOAuthBridge.findNewAuthUrlInLogs(context, initialOffsets)
            if (!detected.isNullOrBlank()) {
                val resolved = AcpOAuthBridge.resolveBrowserUrl(
                    detectedUrl = detected,
                    loginScope = scope,
                    onLoginTriggerJob = onLoginTriggerJob,
                )
                onFound(resolved)
                return
            }
            delay(150L)
        }
    }

    suspend fun refreshConfigOptions(
        proxyUrl: String = "",
        apiKey: String = "",
    ): Result<List<AcpConfigOption>> = runCatchingCancellable {
        val ctx = context()
        val readyClient = ensureClientReady(proxyUrl, apiKey).getOrThrow()
        val options = probeConfigOptionsInternal(readyClient, ctx)
        if (AcpKernelManager.hasOAuthToken(ctx) || apiKey.isNotBlank()) {
            _authState.value = AcpAuthState.SignedIn(tierName = readyClient.accountTierName)
        }
        options
    }

    suspend fun signOut(): Result<Unit> = authMutex.withLock {
        val ctx = context()
        runCatchingCancellable {
            val active = client
            if (active != null && active.isAlive) {
                active.logout()
            }
            stopDaemon()
            AcpKernelManager.clearOAuthToken(ctx)
            _configOptions.value = emptyList()
            _authState.value = AcpAuthState.SignedOut
            Logger.i(LOG_TAG, "ACP signed out")
        }
    }

    suspend fun stopDaemon() = daemonMutex.withLock {
        client?.stop()
        client = null
        activeProxyUrl = ""
        activeApiKey = ""
        internalMcpBridge.stop()
    }

    internal fun updateConfigOptions(options: List<AcpConfigOption>) {
        if (options.isNotEmpty()) {
            _configOptions.value = options
        }
    }

    fun availableModelChoices(options: List<AcpConfigOption> = _configOptions.value): List<AcpConfigChoice> {
        val modelOpt = options.firstOrNull {
            it.category.equals("model", ignoreCase = true) ||
                it.id.equals("model", ignoreCase = true)
        }
        return modelOpt?.choices.orEmpty()
    }

    private suspend fun probeConfigOptionsInternal(
        readyClient: AcpProcessClient,
        context: Context,
    ): List<AcpConfigOption> {
        val cwd = AcpKernelManager.workspaceDir(context).apply { mkdirs() }.absolutePath
        val openRes = readyClient.newSession(cwd = cwd, mcpServers = JsonArray(emptyList()))
        val opened = openRes.getOrElse { error ->
            Logger.w(LOG_TAG, "probe session/new failed: ${error.message}")
            return _configOptions.value
        }
        if (opened.configOptions.isNotEmpty()) {
            _configOptions.value = opened.configOptions
        }
        runCatchingCancellable { readyClient.closeSession(opened.sessionId) }
        return opened.configOptions
    }
}
