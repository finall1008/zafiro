package com.niki914.zafiro.app.ui.home.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import com.aritxonly.teak.common.material.GlassGeometrySpec
import com.aritxonly.teak.common.material.GlassMaterialInteraction
import com.aritxonly.teak.common.material.GlassSurfaceRole
import com.aritxonly.teak.common.material.LocalTeakBackdrop
import com.aritxonly.teak.common.material.LocalTeakMaterialSpec
import com.aritxonly.teak.common.material.TeakGlassRecipes
import com.aritxonly.teak.common.material.TeakGlassSurface
import com.aritxonly.teak.common.navigation.teakFloatingNavigationShadow
import com.niki914.uikit.ambient.TopFadeAuroraOverlay
import com.niki914.uikit.base.LocalAppDarkTheme
import com.niki914.uikit.infra.shape.G2CardShape
import com.niki914.zafiro.app.R
import com.niki914.zafiro.app.ui.home.composer.attach.ComposerAttachButton
import com.niki914.zafiro.app.ui.home.composer.send.ComposerSendButton
import com.niki914.zafiro.app.ui.home.composer.suggestion.SlashSuggestion
import com.niki914.zafiro.app.ui.home.composer.suggestion.SlashTrigger
import com.niki914.zafiro.app.ui.home.composer.suggestion.findSlashTrigger

internal val COMPACT_COMPOSER_MIN_HEIGHT = 72.dp

private const val EXPANDED_MAX_LINES = 4

@Composable
fun ZafiroChatComposer(
    value: String,
    onValueChange: (String) -> Unit,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit,
    isGenerating: Boolean,
    modifier: Modifier = Modifier,
    /** 输入框外的待发送附件；生成中有附件同样算有内容，按钮切成发送（插话）。 */
    hasAttachments: Boolean = false,
    contextProgress: Float? = null,
    onAttachImageClick: () -> Unit = {},
    onSlashTriggerChange: (SlashTrigger?) -> Unit = {},
    pendingSuggestion: SlashSuggestion? = null,
    onSuggestionApplied: () -> Unit = {},
    onExpandedChange: (Boolean) -> Unit = {},
    topAmbientColors: List<Color> = emptyList(),
    topAmbientAnimating: Boolean = true,
    topContent: (@Composable () -> Unit)? = null,
) {
    val showStop = isGenerating && value.isBlank() && !hasAttachments
    var expandedLatch by remember { mutableStateOf(false) }
    var compactWidth by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val hysteresisPx = with(density) { 4.dp.toPx() }
    val expanded = value.contains('\n') || expandedLatch

    LaunchedEffect(expanded) {
        onExpandedChange(expanded)
    }

    val onLayout: (TextLayoutResult?) -> Unit = { layout ->
        if (layout != null) {
            if (!expandedLatch && layout.lineCount > 1) {
                expandedLatch = true
            } else if (expandedLatch && !value.contains('\n') && layout.lineCount == 1 && compactWidth > 0) {
                val lineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
                if (lineWidth <= compactWidth - hysteresisPx) {
                    expandedLatch = false
                }
            }
        }
    }

    var isFocused by remember { mutableStateOf(false) }
    var textFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = value,
                selection = TextRange(value.length),
            ),
        )
    }

    LaunchedEffect(value) {
        if (value.isEmpty()) {
            expandedLatch = false
        }
        if (value != textFieldValue.text) {
            textFieldValue = textFieldValue.copy(
                text = value,
                selection = TextRange(value.length),
            )
        }
    }

    val currentTrigger = remember(textFieldValue.text, textFieldValue.selection.end, isFocused) {
        if (isFocused) {
            findSlashTrigger(textFieldValue.text, textFieldValue.selection.end)
        } else {
            null
        }
    }

    LaunchedEffect(currentTrigger) {
        onSlashTriggerChange(currentTrigger)
    }

    LaunchedEffect(pendingSuggestion) {
        val suggestion = pendingSuggestion ?: return@LaunchedEffect
        val text = textFieldValue.text
        val cursor = textFieldValue.selection.end
        val trigger = findSlashTrigger(text, cursor)
        if (trigger != null) {
            val before = text.substring(0, trigger.slashIndex)
            val after = text.substring(trigger.endIndex)
            val newText = before + suggestion.replaceToken + after
            val newCursor = before.length + suggestion.replaceToken.length
            textFieldValue = TextFieldValue(
                text = newText,
                selection = TextRange(newCursor),
            )
            if (newText != value) {
                onValueChange(newText)
            }
        }
        onSuggestionApplied()
    }

    val colorScheme = MaterialTheme.colorScheme
    val isDarkTheme = LocalAppDarkTheme.current
    val backdrop = LocalTeakBackdrop.current
    val fineTuning = LocalTeakMaterialSpec.current.fineTuning

    @Composable
    fun ComposerInputContent(contentModifier: Modifier = Modifier) {
        val textColor = colorScheme.onSurface
        val placeholderColor = colorScheme.onSurfaceVariant.copy(alpha = 0.72f)

        BasicTextField(
            value = textFieldValue,
            onValueChange = { nextValue ->
                textFieldValue = nextValue
                if (nextValue.text != value) {
                    onValueChange(nextValue.text)
                }
            },
            modifier = contentModifier
                .fillMaxWidth()
                .heightIn(min = COMPACT_COMPOSER_MIN_HEIGHT)
                .padding(horizontal = 18.dp, vertical = 12.dp)
                .onFocusChanged { focusState ->
                    isFocused = focusState.isFocused
                },
            singleLine = false,
            maxLines = if (expanded) EXPANDED_MAX_LINES else 1,
            textStyle = MaterialTheme.typography.bodyLarge.merge(
                TextStyle(color = textColor),
            ),
            cursorBrush = SolidColor(colorScheme.primary),
            onTextLayout = { layout -> onLayout(layout) },
            decorationBox = { innerTextField ->
                if (expanded) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 8.dp),
                            contentAlignment = Alignment.TopStart,
                        ) {
                            innerTextField()
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ComposerAttachButton(onClick = onAttachImageClick)
                            ComposerSendButton(
                                showStop = showStop,
                                contextProgress = contextProgress,
                                onSendClick = onSendClick,
                                onStopClick = onStopClick,
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ComposerAttachButton(
                            onClick = onAttachImageClick,
                            modifier = Modifier.layout { measurable, constraints ->
                                val placeable = measurable.measure(constraints)
                                layout(placeable.width - 6.dp.roundToPx(), placeable.height) {
                                    placeable.placeRelative(0, 0)
                                }
                            },
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .widthIn(min = 0.dp)
                                .onSizeChanged { size ->
                                    if (size.width > 0) {
                                        compactWidth = size.width
                                    }
                                },
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (textFieldValue.text.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.ui_home_input_placeholder),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = placeholderColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                        ComposerSendButton(
                            showStop = showStop,
                            contextProgress = contextProgress,
                            onSendClick = onSendClick,
                            onStopClick = onStopClick,
                            modifier = Modifier.layout { measurable, constraints ->
                                val placeable = measurable.measure(constraints)
                                val shrinkPx = 6.dp.roundToPx()
                                layout(placeable.width - shrinkPx, placeable.height) {
                                    placeable.placeRelative(-shrinkPx, 0)
                                }
                            },
                        )
                    }
                }
            },
        )
    }

    val hasTopContent = topContent != null
    val cornerRadius by animateDpAsState(
        targetValue = if (hasTopContent || expanded) 26.dp else 36.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "composer_corner_radius",
    )
    val containerShape = G2CardShape(cornerRadius)
    val inputSizeAnimModifier = Modifier.animateContentSize(
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        alignment = Alignment.BottomCenter,
    )

    @Composable
    fun ComposerBodyWithTopSlot(auroraMaxAlpha: Float) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (topAmbientColors.isNotEmpty()) {
                TopFadeAuroraOverlay(
                    colors = topAmbientColors,
                    maxAlpha = auroraMaxAlpha,
                    animate = topAmbientAnimating,
                    modifier = Modifier.matchParentSize(),
                )
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                topContent?.invoke()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(inputSizeAnimModifier),
                ) {
                    ComposerInputContent()
                }
            }
        }
    }

    val composerRecipe = remember(fineTuning, cornerRadius, expanded, hasTopContent) {
        val base = TeakGlassRecipes.floatingNavigation(fineTuning)
        if (expanded || hasTopContent) {
            base.copy(
                surfaceRole = GlassSurfaceRole.FloatingBar,
                geometry = GlassGeometrySpec(cornerRadius = cornerRadius),
                refraction = base.refraction.copy(
                    height = 12.dp,
                    amount = 10.dp,
                    depthEffect = 0.38f,
                ),
            )
        } else {
            base.copy(
                surfaceRole = GlassSurfaceRole.FloatingBar,
                geometry = GlassGeometrySpec(cornerRadius = cornerRadius),
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .teakFloatingNavigationShadow(shape = containerShape, isDark = isDarkTheme),
    ) {
        TeakGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = containerShape,
            recipe = composerRecipe,
            interaction = GlassMaterialInteraction(
                highlightScale = if (isFocused) 1.15f else 1f,
            ),
            backdrop = backdrop,
            contentAlignment = Alignment.CenterStart,
        ) {
            ComposerBodyWithTopSlot(auroraMaxAlpha = 0.80f)
        }
    }
}
