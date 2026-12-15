package com.niki914.zafiro.app.ui.preview.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.niki914.uikit.base.BaseTheme
import com.niki914.uikit.infra.nav.TitleBarScrollState
import com.niki914.uikit.infra.shape.G2CardShape
import com.niki914.uikit.screen.ZafiroScreen
import com.niki914.uikit.screen.ZafiroScreenTitle
import com.niki914.uikit.screen.ZafiroScreenTitleContent
import com.niki914.uikit.screen.ZafiroScreenTitleText
import com.niki914.uikit.screen.rememberZafiroScreenState

@Composable
private fun SampleBackgroundContent() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 72.dp),
    ) {
        repeat(5) { index ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            ) {
                Text(
                    text = "页面衬底内容卡片 #$index",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun PreviewHomeTitleChip(modelName: String = "Gemini 2.5 Flash") {
    Row(
        modifier = Modifier
            .clip(G2CardShape(16.dp))
            .clickable { }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = modelName,
            style = TextStyle(
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
    }
}

@Composable
private fun TopBarThemeContainer(
    title: ZafiroScreenTitle,
    showLeftButton: Boolean = true,
    showRightButton: Boolean = true,
    leftButton: (@Composable () -> Unit)? = null,
    rightButton: (@Composable () -> Unit)? = null,
) {
    val screenState = rememberZafiroScreenState(
        title = title,
        showLeftButton = showLeftButton,
        showRightButton = showRightButton,
        showBlurLayer = true,
    )

    ZafiroScreen(
        state = screenState,
        titleBarScroll = remember { TitleBarScrollState() },
        leftButton = leftButton,
        rightButton = rightButton,
        onLeftClick = {},
        onRightClick = {},
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            SampleBackgroundContent()
        }
    }
}

@Preview(
    name = "1. HyperOS Light - TopBar & Buttons",
    showBackground = true,
    widthDp = 412,
    heightDp = 360,
)
@Composable
fun TopBarHyperLightPreview() {
    BaseTheme(darkTheme = false) {
        TopBarThemeContainer(
            title = ZafiroScreenTitleText("HyperOS 标题栏"),
            leftButton = {
                Icon(
                    imageVector = MiuixIcons.ChevronBackward,
                    contentDescription = "Back",
                )
            },
            rightButton = {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "More",
                )
            },
        )
    }
}

@Preview(
    name = "2. HyperOS Light - Home Chat TopBar (Centered Chip)",
    showBackground = true,
    widthDp = 412,
    heightDp = 360,
)
@Composable
fun TopBarHyperHomeChatPreview() {
    BaseTheme(darkTheme = false) {
        TopBarThemeContainer(
            title = ZafiroScreenTitleContent(content = { PreviewHomeTitleChip() }),
            leftButton = {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = "History",
                )
            },
            rightButton = {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "More",
                )
            },
        )
    }
}

@Preview(
    name = "3. HyperOS Light - Settings (No Right Button)",
    showBackground = true,
    widthDp = 412,
    heightDp = 360,
)
@Composable
fun TopBarHyperSettingsPreview() {
    BaseTheme(darkTheme = false) {
        TopBarThemeContainer(
            title = ZafiroScreenTitleText("Appearance & Language"),
            showRightButton = false,
            leftButton = {
                Icon(
                    imageVector = MiuixIcons.ChevronBackward,
                    contentDescription = "Back",
                )
            },
            rightButton = null,
        )
    }
}

@Preview(
    name = "4. HyperOS Dark - TopBar & Buttons",
    showBackground = true,
    widthDp = 412,
    heightDp = 360,
)
@Composable
fun TopBarHyperDarkPreview() {
    BaseTheme(darkTheme = true) {
        TopBarThemeContainer(
            title = ZafiroScreenTitleText("HyperOS 深色标题栏"),
            leftButton = {
                Icon(
                    imageVector = MiuixIcons.ChevronBackward,
                    contentDescription = "Back",
                )
            },
            rightButton = {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "More",
                )
            },
        )
    }
}
