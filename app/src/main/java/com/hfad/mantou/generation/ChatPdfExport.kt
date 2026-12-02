package com.hfad.mantou.generation

import android.content.Context
import com.hfad.mantou.data.ChatMessage
import com.hfad.mantou.data.database.ChatMessageEntity
import com.hfad.mantou.utils.linux.LinuxWorkspaceDisk
import com.hfad.mantou.utils.linux.requireSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

internal object ChatPdfExport {
    private val pdf = Regex("""(?<![a-z])pdf(?![a-z])""", RegexOption.IGNORE_CASE)
    private val transcript = Regex(
        """(?:对话|聊天|会话)记录|(?:这|本|当前|咱们|我们|刚才).{0,6}(?:对话|聊天|会话)|\b(?:the|this|our|current) (?:chat|conversation|transcript)\b""",
        RegexOption.IGNORE_CASE
    )
    private val export = Regex("导出|保存|存为|转成|做|制作|生成|export|save|make|create", RegexOption.IGNORE_CASE)
    private val otherIntent = Regex(
        """如何|怎么|为什么|教程|讲解|示例|脚本|代码|不要|别导出|不用|无需|生成器|导出功能|网页|小程序|\b(?:how|explain|example|code|script|app|don.t|not)\b""",
        RegexOption.IGNORE_CASE
    )

    fun requestedBy(message: String): Boolean = pdf.containsMatchIn(message) &&
        transcript.containsMatchIn(message) && export.containsMatchIn(message) && !otherIntent.containsMatchIn(message)

    suspend fun run(
        context: Context,
        scope: String,
        throughMessageId: Long,
        messages: List<ChatMessageEntity>
    ): String = withContext(Dispatchers.IO) {
        val records = messages.filter {
            it.messageId <= throughMessageId && it.role in setOf(ChatMessage.ROLE_USER, ChatMessage.ROLE_ASSISTANT)
        }
        require(records.isNotEmpty()) { "当前会话没有可导出的消息" }
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
        val text = buildString {
            records.forEach { message ->
                val role = if (message.role == ChatMessage.ROLE_USER) "用户" else "馒头"
                appendLine("$role  ${time.format(Instant.ofEpochMilli(message.timestamp))}")
                appendLine(message.content)
                if (message.imagePath != null) appendLine("[图片附件]")
                appendLine()
            }
        }
        require(text.toByteArray().size <= 1024 * 1024) { "当前对话文字超过 1 MiB" }
        val file = "exports/conversation-${UUID.randomUUID()}.pdf"
        val path = LinuxWorkspaceDisk.resolve(scope, file)
        LinuxWorkspaceDisk.request(context, "export_chat_pdf", path, mapOf("transcript" to text)).requireSuccess()
        path
    }
}
