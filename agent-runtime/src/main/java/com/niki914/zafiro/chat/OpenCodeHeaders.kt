package com.niki914.zafiro.chat

import java.net.URI
import java.util.UUID

/**
 * OpenCode Zen / Go（opencode.ai）要求第三方客户端在每个请求上带稳定的 `x-opencode-session`，
 * 同一会话的请求用同一个值（路由与提示词缓存亲和）；缺失时 Go 端点直接返回 MissingSessionID。
 * 只对 opencode.ai 的端点生效，其他服务商的请求不带这个头。
 */
internal object OpenCodeHeaders {
    const val SESSION_HEADER = "x-opencode-session"

    fun isOpenCodeEndpoint(endpoint: String): Boolean {
        val host = runCatching { URI(endpoint.trim()).host }.getOrNull()?.lowercase() ?: return false
        return host == "opencode.ai" || host.endsWith(".opencode.ai")
    }

    /** [sessionId] 为空时生成一个随机值；调用方应在同一会话内复用同一结果。 */
    fun forEndpoint(endpoint: String, sessionId: String?): Map<String, String> =
        if (isOpenCodeEndpoint(endpoint)) {
            mapOf(SESSION_HEADER to (sessionId?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()))
        } else {
            emptyMap()
        }
}
