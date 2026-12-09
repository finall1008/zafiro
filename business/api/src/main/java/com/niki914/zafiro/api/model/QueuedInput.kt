package com.niki914.zafiro.api.model

/**
 * 回合进行中排队的插话（steering）：由 `Agent.steer()` 从草稿取出，
 * 等引擎在下一个安全边界注入同一回合。注入后成为会话里一个新的回合。
 *
 * 字段与草稿同形（只取已落盘的图片），注入时按普通用户消息编码（文件走 `<zfr-files>` 前缀）。
 */
data class QueuedInput(
    val text: String,
    val images: List<Attachment> = emptyList(),
    val files: List<FileRef> = emptyList(),
)
