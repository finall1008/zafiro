package com.niki914.uikit.button

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.niki914.uikit.base.LocalAppDarkTheme
import com.niki914.uikit.control.ZafiroLoadingIndicator
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ZafiroButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    buttonHeight: Dp = 56.dp,
    isLoading: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val clickable = enabled && !isLoading
    val disabledContainerColor = if (isLoading) {
        containerColor.copy(alpha = 0.85f)
    } else {
        containerColor.copy(alpha = 0.38f)
    }
    val disabledContentColor = if (isLoading) {
        contentColor
    } else {
        contentColor.copy(alpha = 0.38f)
    }
    val resolvedContentColor = if (enabled || isLoading) contentColor else disabledContentColor

    MiuixButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = buttonHeight),
        enabled = clickable,
        cornerRadius = buttonHeight / 2,
        minHeight = buttonHeight,
        insideMargin = PaddingValues(horizontal = 24.dp, vertical = 0.dp),
        colors = ButtonDefaults.buttonColors(
            color = containerColor,
            disabledColor = disabledContainerColor,
            contentColor = contentColor,
            disabledContentColor = disabledContentColor,
        ),
    ) {
        CompositionLocalProvider(LocalContentColor provides resolvedContentColor) {
            if (isLoading) {
                ZafiroLoadingIndicator(
                    color = resolvedContentColor,
                    size = 20.dp,
                    strokeWidth = 2.dp,
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    if (leadingIcon != null) {
                        leadingIcon()
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    MiuixText(
                        text = text,
                        style = MiuixTheme.textStyles.button,
                        fontWeight = FontWeight.SemiBold,
                        color = resolvedContentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (trailingIcon != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        trailingIcon()
                    }
                }
            }
        }
    }
}

@Composable
fun ZafiroTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    lightContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    darkContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    buttonHeight: Dp = 56.dp,
    isLoading: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val containerColor = if (LocalAppDarkTheme.current) {
        darkContainerColor
    } else {
        lightContainerColor
    }
    ZafiroButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        containerColor = containerColor,
        contentColor = contentColor,
        buttonHeight = buttonHeight,
        isLoading = isLoading,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
    )
}
