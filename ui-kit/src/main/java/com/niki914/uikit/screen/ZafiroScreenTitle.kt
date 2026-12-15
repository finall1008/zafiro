package com.niki914.uikit.screen

import androidx.compose.runtime.Composable

enum class TitleDirection { Forward, Back, None }

typealias ZafiroTitleDirection = TitleDirection

// WHY: Content lambdas are compared by instance to drive title transitions, so callers must remember() them to avoid replaying animations on every recomposition.
sealed interface ZafiroScreenTitle {
    val key: Any?

    data class Text(
        val value: String,
        override val key: Any? = null,
    ) : ZafiroScreenTitle

    class Content(
        val content: @Composable () -> Unit,
        override val key: Any? = null,
    ) : ZafiroScreenTitle {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Content) return false
            return key == other.key && content == other.content
        }

        override fun hashCode(): Int {
            return 31 * (key?.hashCode() ?: 0) + content.hashCode()
        }
    }
}

fun ZafiroScreenTitleText(value: String, key: Any? = null): ZafiroScreenTitle =
    ZafiroScreenTitle.Text(value, key)

fun ZafiroScreenTitleContent(content: @Composable () -> Unit, key: Any? = null): ZafiroScreenTitle =
    ZafiroScreenTitle.Content(content, key)
