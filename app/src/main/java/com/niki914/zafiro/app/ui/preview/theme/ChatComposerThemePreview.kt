package com.niki914.zafiro.app.ui.preview.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.niki914.uikit.base.BaseTheme
import com.niki914.uikit.screen.ZafiroLocalBackdropContainer
import com.niki914.zafiro.app.ui.home.composer.ZafiroChatComposer
import com.niki914.zafiro.app.ui.home.composer.send.ComposerSendButtonMode

@Composable
private fun ChatComposerSample(
    title: String,
    isGenerating: Boolean = false,
    contextProgress: Float? = 0.42f,
) {
    var text by remember { mutableStateOf("你好，帮我用 Kotlin 写一个协程并发任务") }

    ZafiroLocalBackdropContainer(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) { contentBackdropModifier ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(contentBackdropModifier)
                .background(MaterialTheme.colorScheme.background),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )

                ZafiroChatComposer(
                    value = text,
                    onValueChange = { text = it },
                    onSendClick = {},
                    onStopClick = {},
                    sendButtonMode = if (isGenerating) ComposerSendButtonMode.Stop else ComposerSendButtonMode.Send,
                    contextProgress = contextProgress,
                    onAttachImageClick = {},
                )
            }
        }
    }
}

@Preview(
    name = "1. HyperOS Light - Composer",
    showBackground = true,
    widthDp = 412,
    heightDp = 240,
)
@Composable
fun ChatComposerHyperLightPreview() {
    BaseTheme(darkTheme = false) {
        ChatComposerSample(title = "HyperOS 浅色模式：TeakGlassSurface 悬浮胶囊输入栏 + 柔光阴影")
    }
}

@Preview(
    name = "2. HyperOS Dark - Composer",
    showBackground = true,
    widthDp = 412,
    heightDp = 240,
)
@Composable
fun ChatComposerHyperDarkPreview() {
    BaseTheme(darkTheme = true) {
        ChatComposerSample(title = "HyperOS 深色模式：TeakGlassSurface 悬浮胶囊输入栏 + 柔光阴影")
    }
}

@Preview(
    name = "3. HyperOS Light - Generating",
    showBackground = true,
    widthDp = 412,
    heightDp = 240,
)
@Composable
fun ChatComposerHyperGeneratingPreview() {
    BaseTheme(darkTheme = false) {
        ChatComposerSample(
            title = "HyperOS 生成态：Miuix 加载指示器与上下文进度环",
            isGenerating = true,
        )
    }
}
