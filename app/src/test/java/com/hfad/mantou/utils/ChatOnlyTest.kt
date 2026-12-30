package com.hfad.mantou.utils

import com.hfad.mantou.data.ChatMessage
import com.hfad.mantou.data.ChatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatOnlyTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun defaultPromptKeepsIdentityAndVoiceWithoutAgentInstructions() {
        val files = AgentWorkspace.defaultFiles()
        val prompt = AgentWorkspace.chatOnlyPrompt(files.getValue("agent/SOUL.md"), files.getValue("agent/CHAT.md"))
        assertTrue("我是馒头" in prompt && "人格与语气" in prompt && "怎么对话" in prompt)
        assertFalse("工具使用规范" in prompt || "记忆交互" in prompt || "MEMORY.md" in prompt)
        assertFalse("沉淀到记忆里" in prompt || "先查本地" in prompt || "任务明确时直接执行" in prompt)
    }

    @Test
    fun userEditedStyleSurvivesWithoutNestedToolRules() {
        val prompt = AgentWorkspace.chatOnlyPrompt(
            "你是小馒头。",
            "请用粤语。\n## 工具使用规范\n### 细则\n先查本地\n## 语气\n自然一点。"
        )
        assertTrue("小馒头" in prompt && "粤语" in prompt && "自然一点" in prompt)
        assertFalse("细则" in prompt || "先查本地" in prompt)
    }

    @Test
    fun onlyConversationTextCountsEvenWithAnEarlierProjectAndAttachments() {
        val file = temp.newFile("index.html").apply { writeText("private-source".repeat(100)) }
        val user = ChatMessage(role = "user", content = "你好\n\n工作区附件\n- `/linux/image/a.png`",
            imagePath = "a.png", isStreaming = false)
        val reply = ChatMessage(role = "assistant", content = "你好呀", appHtmlPath = file.path, isStreaming = false)
        assertEquals("你好", ChatContextFormatter.contentForContext(user, ChatMode.CHAT_ONLY))
        assertEquals("你好呀", ChatContextFormatter.contentForContext(reply, ChatMode.CHAT_ONLY))
        assertTrue("private-source" in ChatContextFormatter.contentForContext(reply))
        assertEquals(
            ContextTokenCounter.estimateChatMessages(listOf(user.copy(content = "你好", imagePath = null), reply.copy(appHtmlPath = null))),
            ContextTokenCounter.estimateChatMessages(listOf(user, reply), mode = ChatMode.CHAT_ONLY)
        )
    }
}
