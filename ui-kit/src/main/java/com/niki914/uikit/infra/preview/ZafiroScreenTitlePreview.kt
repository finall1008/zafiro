package com.niki914.uikit.infra.preview

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.niki914.uikit.base.BaseTheme
import com.niki914.uikit.infra.nav.TitleBarScrollState
import com.niki914.uikit.screen.ZafiroScreen
import com.niki914.uikit.screen.ZafiroScreenTitleContent
import com.niki914.uikit.screen.ZafiroScreenTitleText
import com.niki914.uikit.screen.rememberZafiroScreenState

@Composable
private fun ZafiroScreenTitlePreviewContent(custom: Boolean) {
    val chip: @Composable () -> Unit = remember { { ActiveConfigChipSample() } }
    val screenState = rememberZafiroScreenState(
        title = if (custom) {
            ZafiroScreenTitleContent(chip)
        } else {
            ZafiroScreenTitleText("Zafiro")
        },
        showLeftButton = false,
    )

    ZafiroScreen(
        state = screenState,
        titleBarScroll = remember { TitleBarScrollState() },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
    }
}

@Composable
private fun ActiveConfigChipSample() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "Claude Sonnet",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp,
        )
        Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Preview(name = "Title Text", showBackground = true, widthDp = 420, heightDp = 240)
@Composable
private fun ZafiroScreenTitleTextPreview() {
    BaseTheme(darkTheme = false, dynamicColor = false) {
        Surface { ZafiroScreenTitlePreviewContent(custom = false) }
    }
}

@Preview(name = "Title Content Light", showBackground = true, widthDp = 420, heightDp = 240)
@Composable
private fun ZafiroScreenTitleContentLightPreview() {
    BaseTheme(darkTheme = false, dynamicColor = false) {
        Surface { ZafiroScreenTitlePreviewContent(custom = true) }
    }
}

@Preview(
    name = "Title Content Dark",
    showBackground = true,
    widthDp = 420,
    heightDp = 240,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun ZafiroScreenTitleContentDarkPreview() {
    BaseTheme(darkTheme = true, dynamicColor = false) {
        Surface { ZafiroScreenTitlePreviewContent(custom = true) }
    }
}
