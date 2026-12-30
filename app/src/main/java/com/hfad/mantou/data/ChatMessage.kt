package com.hfad.mantou.data

/**
 * 聊天消息 UI 数据类
 */
data class ChatMessage(
    val messageId: Long = 0,
    val role: String,
    val content: String,
    val imagePath: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = true,
    val appHtmlPath: String? = null,
    val thinking: String? = null,
    val statusText: String? = null,
    val showStatusLoader: Boolean = false,
    val generateTaskState: GenerateTaskState? = null,
    val executionDetails: ChatExecutionDetails? = null,
    val additionalImagePaths: List<String> = emptyList()
) {
    val imagePaths: List<String> get() = listOfNotNull(imagePath) + additionalImagePaths

    companion object {
        const val ROLE_USER = "user"
        const val ROLE_ASSISTANT = "assistant"
        const val ROLE_HARNESS = "harness"
    }
}

