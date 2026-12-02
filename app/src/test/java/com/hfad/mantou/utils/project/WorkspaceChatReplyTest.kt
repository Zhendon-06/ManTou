package com.hfad.mantou.utils.project

import com.hfad.mantou.generation.ChatPdfExport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceChatReplyTest {
    @Test
    fun streamedProseRunsOnlyTheFirstActionBeforeReceivingItsResult() {
        val progress = "好，我先读取当前配置。"
        val read = """<mantou-read path="agent/SOUL.md"/>"""
        val write = """<mantou-write path="unsolicited.txt">文本</mantou-write>"""
        val response = "$progress$read 已读取，我已经修改成功。$write"
        for (chunkSize in 1..response.length) {
            val reply = WorkspaceChatReply()
            val visible = response.chunked(chunkSize).joinToString("") { reply.append(it) } + reply.append("", done = true)
            assertEquals(progress, visible)
            assertEquals(read, reply.action())
            assertEquals("read_file", WorkspaceFileActionProtocol.parse(read, "1").name)
        }
    }

    @Test
    fun codeExamplesAndQuotedActionsStayVisible() {
        val tag = """<mantou-write path="example.txt">示例</mantou-write>"""
        val source = "示例 `$tag`\n\n~~~xml\n$tag\n~~~\n\n> $tag\n\n    $tag\n\n\\$tag"
        val reply = WorkspaceChatReply()
        val visible = source.chunked(3).joinToString("") { reply.append(it) } + reply.append("", done = true)
        assertEquals(source, visible)
        assertNull(reply.action())
    }

    @Test
    fun conversationPdfIntentRequiresAnExportRequestAboutThisChat() {
        assertTrue(ChatPdfExport.requestedBy("帮我做个pdf吧，把咱们的对话保存进去"))
        assertTrue(ChatPdfExport.requestedBy("Export this conversation to PDF"))
        assertFalse(ChatPdfExport.requestedBy("怎么把这段对话保存为 PDF？"))
        assertFalse(ChatPdfExport.requestedBy("做一个把聊天记录保存成 PDF 的网页"))
        assertFalse(ChatPdfExport.requestedBy("帮我做一个 Kotlin 协程的 PDF"))
    }
}
