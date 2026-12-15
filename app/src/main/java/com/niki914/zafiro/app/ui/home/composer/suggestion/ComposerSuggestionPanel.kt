package com.niki914.zafiro.app.ui.home.composer.suggestion

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aritxonly.teak.common.material.LocalTeakBackdrop
import com.aritxonly.teak.common.material.TeakGlassPanel
import com.aritxonly.teak.common.navigation.teakFloatingNavigationShadow
import com.niki914.uikit.base.LocalAppDarkTheme
import com.niki914.uikit.infra.shape.G2CardShape
import com.niki914.uikit.menu.ZafiroMenuItem

@Composable
fun BoxScope.HomeComposerSuggestionOverlay(
    visible: Boolean,
    suggestions: List<SlashSuggestion>,
    onSelectSuggestion: (SlashSuggestion) -> Unit,
    composerBottomPadding: Dp,
    composerHeight: Dp,
    hasAttachments: Boolean,
    isComposerExpanded: Boolean,
    modifier: Modifier = Modifier,
) {
    val attachmentClearance = if (hasAttachments) 68.dp else 0.dp
    val suggestionBottomPadding = composerBottomPadding + composerHeight + attachmentClearance + 8.dp
    val panelAlignment = if (isComposerExpanded) Alignment.BottomStart else Alignment.BottomCenter
    val panelStartPadding = if (isComposerExpanded) 28.dp else 0.dp

    ComposerSuggestionPanel(
        visible = visible,
        suggestions = suggestions,
        onSelectSuggestion = onSelectSuggestion,
        modifier = modifier
            .align(panelAlignment)
            .padding(
                start = panelStartPadding,
                bottom = suggestionBottomPadding,
            ),
    )
}

@Composable
fun ComposerSuggestionPanel(
    visible: Boolean,
    suggestions: List<SlashSuggestion>,
    onSelectSuggestion: (SlashSuggestion) -> Unit,
    modifier: Modifier = Modifier,
) {
    var lastNonEmptySuggestions by remember { mutableStateOf(suggestions) }
    SideEffect {
        if (suggestions.isNotEmpty()) {
            lastNonEmptySuggestions = suggestions
        }
    }
    val displaySuggestions = if (visible && suggestions.isNotEmpty()) {
        suggestions
    } else {
        lastNonEmptySuggestions
    }

    AnimatedVisibility(
        visible = visible && suggestions.isNotEmpty(),
        enter = fadeIn(animationSpec = tween(150)) + slideInVertically(animationSpec = tween(180)) { it / 3 },
        exit = fadeOut(animationSpec = tween(120)) + slideOutVertically(animationSpec = tween(150)) { it / 3 },
        modifier = modifier,
    ) {
        val isDarkTheme = LocalAppDarkTheme.current
        val panelShape = remember { G2CardShape(20.dp) }
        val panelSolidColor = MaterialTheme.colorScheme.surfaceContainerHigh

        TeakGlassPanel(
            modifier = Modifier
                .width(240.dp)
                .teakFloatingNavigationShadow(shape = panelShape, isDark = isDarkTheme)
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                ),
            shape = panelShape,
            solid = LocalTeakBackdrop.current == null,
            solidColor = panelSolidColor,
        ) {
            SuggestionList(
                suggestions = displaySuggestions,
                onSelectSuggestion = onSelectSuggestion,
            )
        }
    }
}

@Composable
private fun SuggestionList(
    suggestions: List<SlashSuggestion>,
    onSelectSuggestion: (SlashSuggestion) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .width(240.dp)
            .heightIn(max = 240.dp)
            .padding(vertical = 4.dp),
    ) {
        items(
            items = suggestions,
            key = { "${it.category.prefix}:${it.id}" },
        ) { suggestion ->
            ZafiroMenuItem(
                title = suggestion.displayText,
                onClick = { onSelectSuggestion(suggestion) },
                modifier = Modifier.animateItem(),
            )
        }
    }
}
