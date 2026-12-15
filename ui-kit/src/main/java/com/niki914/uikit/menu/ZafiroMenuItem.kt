package com.niki914.uikit.menu

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import top.yukonga.miuix.kmp.glass.GlassPopupItem

@Composable
fun ZafiroMenuItem(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checked: Boolean? = null,
    leadingIcon: ImageVector? = null,
    trailingText: String? = null,
) {
    GlassPopupItem(
        text = title,
        onClick = onClick,
        modifier = modifier,
        icon = leadingIcon,
        summary = trailingText,
        enabled = enabled,
        selected = checked == true,
    )
}
