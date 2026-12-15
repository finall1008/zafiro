package com.niki914.uikit.textfield

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.niki914.uikit.infra.shape.G2FieldShape
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class ZafiroTextFieldVariant {
    Filled,
    Outlined,
}

@Composable
fun ZafiroTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    moveCursorToEndOnFocus: Boolean = false,
    minHeight: Dp = 44.dp,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onTextLayout: ((TextLayoutResult?) -> Unit)? = null,
    leadingContent: (@Composable RowScope.() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    ZafiroHyperTextField(
        value = value,
        onValueChange = onValueChange,
        variant = ZafiroTextFieldVariant.Filled,
        modifier = modifier,
        placeholder = placeholder,
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        moveCursorToEndOnFocus = moveCursorToEndOnFocus,
        minHeight = minHeight,
        visualTransformation = visualTransformation,
        onTextLayout = onTextLayout,
        leadingContent = leadingContent,
        trailingContent = trailingContent,
    )
}

@Composable
internal fun ZafiroHyperTextField(
    value: String,
    onValueChange: (String) -> Unit,
    variant: ZafiroTextFieldVariant,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    moveCursorToEndOnFocus: Boolean = false,
    minHeight: Dp = 44.dp,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onTextLayout: ((TextLayoutResult?) -> Unit)? = null,
    leadingContent: (@Composable RowScope.() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val cornerRadius = 16.dp
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    var wasFocused by remember { mutableStateOf(false) }

    var textFieldValueState by remember {
        mutableStateOf(
            TextFieldValue(
                text = value,
                selection = TextRange(value.length),
            ),
        )
    }

    val currentValue = if (textFieldValueState.text == value) {
        textFieldValueState
    } else {
        TextFieldValue(
            text = value,
            selection = TextRange(
                start = textFieldValueState.selection.start.coerceIn(0, value.length),
                end = textFieldValueState.selection.end.coerceIn(0, value.length),
            ),
        )
    }

    SideEffect {
        if (textFieldValueState.text != value) {
            textFieldValueState = currentValue
        }
    }

    val resolvedColors = when (variant) {
        ZafiroTextFieldVariant.Filled -> TextFieldDefaults.textFieldColors(
            backgroundColor = MiuixTheme.colorScheme.secondaryContainer,
            labelColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            borderColor = MiuixTheme.colorScheme.primary,
        )

        ZafiroTextFieldVariant.Outlined -> TextFieldDefaults.textFieldColors(
            backgroundColor = MiuixTheme.colorScheme.surfaceContainer,
            labelColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            borderColor = MiuixTheme.colorScheme.primary,
        )
    }

    val outlineModifier = if (variant == ZafiroTextFieldVariant.Outlined && !isFocused) {
        Modifier.border(
            width = 1.dp,
            color = MiuixTheme.colorScheme.outline,
            shape = G2FieldShape(cornerRadius),
        )
    } else {
        Modifier
    }

    val iconTint = if (enabled) {
        MiuixTheme.colorScheme.onSurfaceVariantSummary
    } else {
        MiuixTheme.colorScheme.disabledOnSecondaryVariant
    }

    val resolvedLeadingIcon: (@Composable () -> Unit)? = leadingContent?.let { content ->
        {
            CompositionLocalProvider(LocalContentColor provides iconTint) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 12.dp),
                    content = content,
                )
            }
        }
    }

    val resolvedTrailingIcon: (@Composable () -> Unit)? = trailingContent?.let { content ->
        {
            CompositionLocalProvider(LocalContentColor provides iconTint) {
                Box(
                    modifier = Modifier.padding(end = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    content()
                }
            }
        }
    }

    val insideMargin = if (minHeight < 50.dp) {
        DpSize(14.dp, 10.dp)
    } else {
        DpSize(16.dp, 14.dp)
    }

    val textColor = if (enabled) {
        MiuixTheme.colorScheme.onSurface
    } else {
        MiuixTheme.colorScheme.disabledOnSecondaryVariant
    }

    MiuixTextField(
        value = currentValue,
        onValueChange = { updated ->
            textFieldValueState = updated
            if (updated.text != value) {
                onValueChange(updated.text)
            }
        },
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .then(outlineModifier)
            .onFocusChanged { focusState ->
                if (focusState.isFocused && !wasFocused && moveCursorToEndOnFocus) {
                    textFieldValueState = textFieldValueState.copy(
                        selection = TextRange(textFieldValueState.text.length),
                    )
                }
                wasFocused = focusState.isFocused
            },
        insideMargin = insideMargin,
        colors = resolvedColors,
        cornerRadius = cornerRadius,
        label = placeholder.orEmpty(),
        useLabelAsPlaceholder = true,
        enabled = enabled,
        textStyle = MiuixTheme.textStyles.main.copy(color = textColor),
        leadingIcon = resolvedLeadingIcon,
        trailingIcon = resolvedTrailingIcon,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        visualTransformation = visualTransformation,
        onTextLayout = { result -> onTextLayout?.invoke(result) },
        interactionSource = interactionSource,
        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
    )
}
