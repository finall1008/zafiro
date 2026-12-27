// WHY: 保护：ACP JSON-RPC 配置选项解析、工具更新合并、推理档位匹配及错误分类，防止协议字段变动导致模型列表丢失或流状态错乱。
package com.niki914.zafiro.acp

import com.niki914.zafiro.chat.LlmErrorCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AcpJsonCodecTest {

    @Test
    fun parseConfigOptions_flattensGroupsAndFallsBackToModes() {
        val optionsJson = Json.parseToJsonElement(
            """
            [
              {
                "id": "model",
                "name": "Model",
                "category": "model",
                "type": "select",
                "currentValue": "gemini-pro",
                "options": [
                  {
                    "name": "Gemini",
                    "options": [
                      {"value": "gemini-pro", "name": "Gemini Pro"},
                      {"value": "gemini-flash", "name": "Gemini Flash"}
                    ]
                  }
                ]
              }
            ]
            """.trimIndent(),
        ).jsonArray
        val modesJson = Json.parseToJsonElement(
            """
            {
              "currentModeId": "auto",
              "availableModes": [
                {"id": "auto", "name": "Auto"},
                {"id": "plan", "name": "Plan"}
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val parsed = AcpJsonCodec.parseConfigOptions(optionsJson, modesJson)

        assertEquals(2, parsed.size)
        assertEquals(listOf("gemini-pro", "gemini-flash"), parsed[0].choices.map { it.value })
        assertEquals("Gemini", parsed[0].choices.first().group)
        assertEquals("mode", parsed[1].id)
    }

    @Test
    fun parseToolCall_prefersContentOverDuplicateRawOutputAndDropsEmptyInput() {
        val withBoth = Json.parseToJsonElement(
            """
            {
              "toolCallId": "call-1",
              "title": "MCP Tool screenshot",
              "kind": "tool",
              "status": "completed",
              "rawInput": {},
              "content": [
                {"type": "content", "content": {"type": "text", "text": "captured"}}
              ],
              "rawOutput": {"ok": true}
            }
            """.trimIndent(),
        ).jsonObject
        val rawOnly = Json.parseToJsonElement(
            """
            {
              "toolCallId": "call-2",
              "title": "MCP Tool screens",
              "status": "completed",
              "rawOutput": {"ok": true}
            }
            """.trimIndent(),
        ).jsonObject

        val parsedBoth = AcpJsonCodec.parseToolCall(withBoth)
        val parsedRawOnly = AcpJsonCodec.parseToolCall(rawOnly)

        assertEquals("", parsedBoth.rawInput)
        assertEquals("captured", parsedBoth.outputText)
        assertEquals("{\"ok\":true}", parsedRawOnly.outputText)
    }

    @Test
    fun toToolCallStatus_unwrapsAntigravityMcpEnvelopeForNativeToolPresentation() {
        val status = AcpSessionSupport.toToolCallStatus(
            callId = "call-9",
            info = AcpToolCallInfo(
                toolCallId = "call-9",
                title = "MCP Tool screens",
                kind = "other",
                status = "completed",
                rawInput = """{"Arguments":{"operation":"list","ui_intent":"List active displays"},"ServerName":"zafiro","ToolName":"screens"}""",
            ),
        )

        assertEquals("screens", status.name)
        assertEquals("""{"operation":"list","ui_intent":"List active displays"}""", status.argumentsJson)
    }

    @Test
    fun matchThinkingChoice_matchesNormalizedEffortTokens() {
        val choices = listOf(
            AcpConfigChoice(value = "low", name = "Low"),
            AcpConfigChoice(value = "x_high", name = "X-High"),
        )

        assertEquals("x_high", AcpSessionSupport.matchThinkingChoice(choices, "xhigh")?.value)
        assertNull(AcpSessionSupport.matchThinkingChoice(choices, "unknown"))
    }

    @Test
    fun classifyError_mapsAuthAndMissingKernelDistinctly() {
        assertEquals(LlmErrorCode.Auth, AcpSessionSupport.classifyError(AcpRpcException(-32000, "auth")))
        assertEquals(
            LlmErrorCode.ConfigRequired,
            AcpSessionSupport.classifyError(IllegalStateException("Antigravity ACP kernel is not installed")),
        )
        assertEquals(
            LlmErrorCode.Quota,
            AcpSessionSupport.classifyError(AcpRpcException(-1, "quota exhausted")),
        )
    }
}
