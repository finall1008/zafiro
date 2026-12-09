package com.niki914.zafiro.app.ui.home.composer.queued

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.niki914.zafiro.app.R
import com.niki914.zafiro.app.ui.chat.composable.bubble.UserMessageBubble
import com.niki914.zafiro.app.ui.model.home.HomeQueuedInput

/** 排队中插话的气泡上限高度：只给个预览，长文本截断。 */
private val QueuedBubbleMaxHeight = 72.dp

/**
 * 输入框上方的排队插话：半透明的用户气泡 + 一行说明。注入回合后由状态移除，
 * 换成会话里正式的回合。
 */
@Composable
internal fun HomeQueuedInputs(
    inputs: List<HomeQueuedInput>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(0.6f),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(R.string.ui_home_steering_queued),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        inputs.forEach { input ->
            val attachments = input.attachmentCount.takeIf { it > 0 }
                ?.let { stringResource(R.string.ui_home_steering_attachments, it) }
            UserMessageBubble(
                text = listOfNotNull(input.text.ifBlank { null }, attachments).joinToString("\n"),
                maxHeight = QueuedBubbleMaxHeight,
            )
        }
    }
}
