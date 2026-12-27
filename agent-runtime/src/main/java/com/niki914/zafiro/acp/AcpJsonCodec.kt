package com.niki914.zafiro.acp

import android.util.Base64
import com.niki914.okia.message.ContentBlock
import com.niki914.zafiro.api.model.FileRef
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

internal object AcpJsonCodec {

    fun buildRpcRequest(id: Long, method: String, params: JsonObject): JsonObject = JsonObject(
        mapOf(
            "jsonrpc" to JsonPrimitive("2.0"),
            "id" to JsonPrimitive(id),
            "method" to JsonPrimitive(method),
            "params" to params,
        ),
    )

    fun buildRpcNotification(method: String, params: JsonObject): JsonObject = JsonObject(
        mapOf(
            "jsonrpc" to JsonPrimitive("2.0"),
            "method" to JsonPrimitive(method),
            "params" to params,
        ),
    )

    fun buildInitializeParams(): JsonObject = JsonObject(
        mapOf(
            "protocolVersion" to JsonPrimitive(1),
            "clientCapabilities" to JsonObject(
                mapOf(
                    "fs" to JsonObject(
                        mapOf(
                            "readTextFile" to JsonPrimitive(false),
                            "writeTextFile" to JsonPrimitive(false),
                        ),
                    ),
                    "terminal" to JsonPrimitive(false),
                ),
            ),
            "clientInfo" to JsonObject(
                mapOf(
                    "name" to JsonPrimitive("Zafiro"),
                    "version" to JsonPrimitive("1.0.0"),
                ),
            ),
        ),
    )

    fun buildPromptBlocks(
        text: String,
        images: List<ContentBlock.Image>,
        files: List<FileRef>,
    ): JsonArray = JsonArray(
        buildList<JsonElement> {
            if (text.isNotBlank()) {
                add(JsonObject(mapOf("type" to JsonPrimitive("text"), "text" to JsonPrimitive(text))))
            }
            images.forEach { img ->
                val file = File(img.path)
                if (file.isFile && file.canRead()) {
                    val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                    add(
                        JsonObject(
                            mapOf(
                                "type" to JsonPrimitive("image"),
                                "data" to JsonPrimitive(b64),
                                "mimeType" to JsonPrimitive(img.mimeType),
                            ),
                        ),
                    )
                }
            }
            files.forEach { ref ->
                add(
                    JsonObject(
                        mapOf(
                            "type" to JsonPrimitive("text"),
                            "text" to JsonPrimitive("[Attached file: ${ref.path}]"),
                        ),
                    ),
                )
            }
        },
    )

    fun buildPermissionResponse(rpcId: Long, optionId: String?): JsonObject {
        val outcome = if (optionId != null) {
            JsonObject(mapOf("outcome" to JsonPrimitive("selected"), "optionId" to JsonPrimitive(optionId)))
        } else {
            JsonObject(mapOf("outcome" to JsonPrimitive("cancelled")))
        }
        return JsonObject(
            mapOf(
                "jsonrpc" to JsonPrimitive("2.0"),
                "id" to JsonPrimitive(rpcId),
                "result" to JsonObject(mapOf("outcome" to outcome)),
            ),
        )
    }

    fun buildDeclineElicitation(rpcId: Long): JsonObject = JsonObject(
        mapOf(
            "jsonrpc" to JsonPrimitive("2.0"),
            "id" to JsonPrimitive(rpcId),
            "result" to JsonObject(mapOf("action" to JsonPrimitive("decline"))),
        ),
    )

    fun buildMethodNotFound(rpcId: Long, method: String): JsonObject = JsonObject(
        mapOf(
            "jsonrpc" to JsonPrimitive("2.0"),
            "id" to JsonPrimitive(rpcId),
            "error" to JsonObject(
                mapOf(
                    "code" to JsonPrimitive(-32601),
                    "message" to JsonPrimitive("Method not supported: $method"),
                ),
            ),
        ),
    )

    fun checkError(res: JsonObject) {
        val err = res["error"]?.asObj() ?: return
        val code = err["code"]?.jsonPrimitive?.intOrNull ?: -1
        val msg = err["message"]?.asStr().orEmpty().ifBlank { "Unknown ACP error" }
        throw AcpRpcException(code, msg)
    }

    fun extractText(content: JsonObject?): String {
        return content?.get("text")?.asStr().orEmpty()
    }

    fun parseToolCall(update: JsonObject): AcpToolCallInfo {
        val contentText = StringBuilder()
        update["content"]?.asArr().orEmpty().forEach { item ->
            val obj = item.asObj() ?: return@forEach
            when (obj["type"]?.asStr()) {
                "content" -> {
                    val t = extractText(obj["content"]?.asObj())
                    if (t.isNotEmpty()) {
                        if (contentText.isNotEmpty()) contentText.append('\n')
                        contentText.append(t)
                    }
                }

                "diff" -> {
                    val path = obj["path"]?.asStr().orEmpty()
                    if (path.isNotEmpty()) {
                        if (contentText.isNotEmpty()) contentText.append('\n')
                        contentText.append("diff: ").append(path)
                    }
                }
            }
        }
        val rawOut = update["rawOutput"]?.takeIf { it !is JsonNull }?.toString().orEmpty()
        val combinedOut = when {
            contentText.isNotBlank() -> contentText.toString()
            rawOut.isNotBlank() && rawOut != "{}" && rawOut != "null" -> rawOut
            else -> ""
        }
        val rawIn = update["rawInput"]?.takeIf { it !is JsonNull }?.toString().orEmpty()
            .takeUnless { it == "{}" }.orEmpty()
        val title = update["title"]?.asStr().orEmpty().ifBlank { update["name"]?.asStr().orEmpty() }
        return AcpToolCallInfo(
            toolCallId = update["toolCallId"]?.asStr().orEmpty(),
            title = title,
            kind = update["kind"]?.asStr().orEmpty(),
            status = update["status"]?.asStr().orEmpty(),
            rawInput = rawIn,
            outputText = combinedOut,
        )
    }

    fun parseConfigOptions(
        arr: JsonArray?,
        modesObj: JsonObject?,
    ): List<AcpConfigOption> {
        val result = mutableListOf<AcpConfigOption>()
        arr.orEmpty().forEach { el ->
            val o = el.asObj() ?: return@forEach
            val type = o["type"]?.asStr().orEmpty().ifBlank { "select" }
            if (type != "select") return@forEach
            val choices = mutableListOf<AcpConfigChoice>()
            o["options"]?.asArr().orEmpty().forEach { entryEl ->
                val entry = entryEl.asObj() ?: return@forEach
                val sub = entry["options"]?.asArr()
                if (sub != null) {
                    val groupName = entry["name"]?.asStr().orEmpty()
                    sub.forEach { seEl ->
                        val se = seEl.asObj() ?: return@forEach
                        choices.add(
                            AcpConfigChoice(
                                value = se["value"]?.asStr().orEmpty(),
                                name = se["name"]?.asStr().orEmpty(),
                                description = se["description"]?.asStr().orEmpty(),
                                group = groupName,
                            ),
                        )
                    }
                } else {
                    choices.add(
                        AcpConfigChoice(
                            value = entry["value"]?.asStr().orEmpty(),
                            name = entry["name"]?.asStr().orEmpty(),
                            description = entry["description"]?.asStr().orEmpty(),
                        ),
                    )
                }
            }
            result.add(
                AcpConfigOption(
                    id = o["id"]?.asStr().orEmpty(),
                    name = o["name"]?.asStr().orEmpty(),
                    category = o["category"]?.asStr().orEmpty(),
                    currentValue = o["currentValue"]?.asStr().orEmpty(),
                    choices = choices,
                ),
            )
        }
        if (modesObj != null && result.none { it.id == "mode" || it.category == "mode" }) {
            val avail = modesObj["availableModes"]?.asArr().orEmpty()
            val cur = modesObj["currentModeId"]?.asStr().orEmpty()
            if (avail.isNotEmpty()) {
                val choices = avail.mapNotNull { mEl ->
                    val m = mEl.asObj() ?: return@mapNotNull null
                    AcpConfigChoice(
                        value = m["id"]?.asStr().orEmpty(),
                        name = m["name"]?.asStr().orEmpty(),
                        description = m["description"]?.asStr().orEmpty(),
                    )
                }
                result.add(AcpConfigOption("mode", "Mode", "mode", cur, choices))
            }
        }
        return result
    }

    fun parsePermissionRequest(rpcId: Long, params: JsonObject): AcpPermissionRequest {
        val sid = params["sessionId"]?.asStr().orEmpty()
        val tc = params["toolCall"]?.asObj() ?: JsonObject(emptyMap())
        val options = params["options"]?.asArr().orEmpty().mapNotNull { el ->
            val o = el.asObj() ?: return@mapNotNull null
            AcpPermissionOption(
                optionId = o["optionId"]?.asStr().orEmpty(),
                name = o["name"]?.asStr().orEmpty(),
                kind = o["kind"]?.asStr().orEmpty(),
            )
        }
        return AcpPermissionRequest(
            rpcId = rpcId,
            sessionId = sid,
            title = tc["title"]?.asStr()?.ifBlank { null }
                ?: tc["name"]?.asStr().orEmpty().ifBlank { "Tool execution" },
            kind = tc["kind"]?.asStr().orEmpty().ifBlank { "other" },
            rawInput = tc["rawInput"]?.takeIf { it !is JsonNull }?.toString().orEmpty(),
            options = options,
        )
    }

    fun parsePromptResult(res: JsonObject): AcpPromptResult {
        val resultObj = res["result"] as? JsonObject
        val usageObj = resultObj?.get("usage")?.asObj()
        return AcpPromptResult(
            stopReason = resultObj?.get("stopReason")?.asStr().orEmpty().ifBlank { "end_turn" },
            inputTokens = usageObj?.optLongAny("inputTokens", "input_tokens") ?: 0L,
            outputTokens = usageObj?.optLongAny("outputTokens", "output_tokens") ?: 0L,
            cachedReadTokens = usageObj?.optLongAny("cachedReadTokens", "cached_read_tokens") ?: 0L,
            thoughtTokens = usageObj?.optLongAny("thoughtTokens", "thought_tokens") ?: 0L,
            totalTokens = usageObj?.optLongAny("totalTokens", "total_tokens") ?: 0L,
        )
    }

    fun JsonObject.optLongAny(vararg keys: String): Long {
        for (k in keys) {
            val v = this[k]?.jsonPrimitive?.longOrNull
            if (v != null && v >= 0L) return v
        }
        return 0L
    }

    fun JsonElement.asObj(): JsonObject? = this as? JsonObject

    fun JsonElement.asArr(): JsonArray? = this as? JsonArray

    fun JsonElement.asStr(): String? = (this as? JsonPrimitive)?.contentOrNull
}
