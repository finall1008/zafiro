package com.niki914.zafiro.acp

sealed interface AcpKernelState {
    data object Missing : AcpKernelState

    data class Installed(
        val version: String,
        val binaryPath: String,
    ) : AcpKernelState

    data class Unsupported(
        val reason: String,
    ) : AcpKernelState
}

sealed interface AcpDownloadState {
    data object Idle : AcpDownloadState

    data class Downloading(
        val progress: Float,
        val stage: String,
    ) : AcpDownloadState

    data class Failed(
        val message: String,
    ) : AcpDownloadState
}

sealed interface AcpAuthState {
    data object SignedOut : AcpAuthState

    data class SigningIn(
        val authUrl: String? = null,
    ) : AcpAuthState

    data class SignedIn(
        val tierName: String = "",
    ) : AcpAuthState
}

data class AcpConfigChoice(
    val value: String,
    val name: String,
    val description: String = "",
    val group: String = "",
)

data class AcpConfigOption(
    val id: String,
    val name: String,
    val category: String,
    val currentValue: String,
    val choices: List<AcpConfigChoice>,
)

data class AcpPermissionOption(
    val optionId: String,
    val name: String,
    val kind: String,
)

data class AcpPermissionRequest(
    val rpcId: Long,
    val sessionId: String,
    val title: String,
    val kind: String,
    val rawInput: String,
    val options: List<AcpPermissionOption>,
)

data class AcpToolCallInfo(
    val toolCallId: String,
    val title: String,
    val kind: String,
    val status: String,
    val rawInput: String = "",
    val outputText: String = "",
)

data class AcpPromptResult(
    val stopReason: String = "end_turn",
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val cachedReadTokens: Long = 0L,
    val thoughtTokens: Long = 0L,
    val totalTokens: Long = 0L,
)

data class AcpSessionOpenResult(
    val sessionId: String,
    val configOptions: List<AcpConfigOption>,
    val tierName: String = "",
)

sealed interface AcpEvent {
    data class AgentTextChunk(val sessionId: String, val text: String) : AcpEvent
    data class AgentThoughtChunk(val sessionId: String, val text: String) : AcpEvent
    data class ToolCallUpdate(
        val sessionId: String,
        val isUpdate: Boolean,
        val call: AcpToolCallInfo,
    ) : AcpEvent
    data class UsageUpdated(
        val sessionId: String,
        val usedTokens: Long,
        val maxTokens: Long,
    ) : AcpEvent
    data class ConfigOptionsUpdated(
        val sessionId: String,
        val options: List<AcpConfigOption>,
    ) : AcpEvent
    data class PermissionRequested(val request: AcpPermissionRequest) : AcpEvent
    data class AuthUrlDetected(val url: String) : AcpEvent
    data class ProcessExited(val exitCode: Int, val tailLog: String) : AcpEvent
}

class AcpRpcException(
    val code: Int,
    message: String,
) : Exception(message)

data class AcpKernelManifest(
    val version: String,
    val url: String,
    val sha512: String,
)
