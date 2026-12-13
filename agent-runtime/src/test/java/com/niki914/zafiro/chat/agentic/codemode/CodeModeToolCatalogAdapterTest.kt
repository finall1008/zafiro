// 保护：直调专属工具（codemode/write/edit）和图片返回工具（view_image/screenshot）不进入 CodeMode 沙箱目录，避免模型在沙箱内误调后触发图片拒收。
package com.niki914.zafiro.chat.agentic.codemode

import com.niki914.okia.tooling.DefaultToolRegistry
import com.niki914.okia.tooling.ToolCallContext
import com.niki914.okia.message.ToolCallOutcome
import com.niki914.okia.tooling.ToolDescriptor
import com.niki914.okia.tooling.ToolExecutor
import com.niki914.okia.tooling.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Test

class CodeModeToolCatalogAdapterTest {

    @Test
    fun build_excludesDirectOnlyAndImageLocalTools() {
        val executor = object : ToolExecutor {
            override suspend fun execute(call: ToolCallContext): ToolCallOutcome =
                ToolCallOutcome.Success("ok")

            override fun onInterrupt(call: ToolCallContext): ToolCallOutcome =
                ToolCallOutcome.Interrupted()
        }
        val registry = DefaultToolRegistry()
        listOf("shell", "write", "edit", "codemode", "view_image", "screenshot").forEach { name ->
            registry.register(ToolDescriptor(name, "desc", null, ToolKind.Local), executor)
        }

        val bundle = CodeModeToolCatalogAdapter.build(registry, { false }, null)

        assertEquals(listOf("shell"), bundle.tools.map { it.name })
    }
}
