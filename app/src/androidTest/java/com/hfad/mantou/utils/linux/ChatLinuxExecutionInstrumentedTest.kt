package com.hfad.mantou.utils.linux

import android.app.Application
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.View
import android.widget.ImageView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.Gson
import com.hfad.mantou.R
import com.hfad.mantou.data.ChatMessage
import com.hfad.mantou.data.api.ChatRequest
import com.hfad.mantou.data.api.StreamingApiService.StreamEvent
import com.hfad.mantou.data.database.AppDatabase
import com.hfad.mantou.data.database.ProviderEntity
import com.hfad.mantou.data.preferences.ActiveModelStore
import com.hfad.mantou.data.preferences.OnlineSearchSettingsStore
import com.hfad.mantou.data.repository.ChatRepository
import com.hfad.mantou.generation.ChatSessionRuntime
import com.hfad.mantou.utils.project.WebProjectPaths
import com.hfad.mantou.view.LinuxWorkspaceFileActivity
import com.hfad.mantou.view.MainActivity
import com.hfad.mantou.view.markdown.MarkdownTextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

@RunWith(AndroidJUnit4::class)
class ChatLinuxExecutionInstrumentedTest {
    @Test
    fun chatRunsActionsAndExportsStoredConversation() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val database = AppDatabase.getDatabase(app)
        val repository = ChatRepository(database.chatDao())
        val session = repository.createSession("Linux chat regression")
        val provider = database.providerDao().insertProvider(ProviderEntity(name = "Fixture", baseUrl = "https://localhost"))
        val previousProvider = ActiveModelStore.getActiveProviderId(app)
        val previousModel = ActiveModelStore.getActiveModelName(app)
        val previousSearchSettings = OnlineSearchSettingsStore.load(app)
        val previousLinuxSetting = LinuxWorkspaceSettings.enabled(app)
        val scriptedReplies = ConcurrentLinkedQueue<(ChatRequest) -> String>()
        val runtime = ChatSessionRuntime(app) { _, request ->
            flow {
                val script = checkNotNull(scriptedReplies.poll()) { "Unexpected model request" }
                script(request).chunked(13).forEach { emit(StreamEvent.Content(it)) }
                emit(StreamEvent.Done)
            }
        }
        val testFile = "chat-test-${UUID.randomUUID()}.txt"
        val soulPath = "/linux/agent/SOUL.md"
        val original = LinuxWorkspaceDisk.read(app, soulPath)
        val hash = WebProjectPaths.sha256(original)
        val lines = original.toString(Charsets.UTF_8).lines()
        val line = lines.indexOfFirst { it.startsWith("- 默认使用") } + 1
        check(line > 0)
        val persona = "- 默认使用俏皮、简洁的中文。"
        var exportedPdf: String? = null
        try {
            ActiveModelStore.setActive(app, provider, "fixture")
            OnlineSearchSettingsStore.save(app, previousSearchSettings.copy(enabled = false))
            LinuxWorkspaceSettings.setEnabled(app, true)
            withContext(Dispatchers.Main) { runtime.switchToSession(session) }

            scriptedReplies.add { """我先看看当前配置。<mantou-read path="agent/SOUL.md"/> 已完成。<mantou-write path="$testFile">wrong</mantou-write>""" }
            scriptedReplies.add { request ->
                check(hash in request.messages.last().content.toString())
                """现在修改这一行。<mantou-patch path="agent/SOUL.md" sha256="$hash">--- a/agent/SOUL.md
+++ b/agent/SOUL.md
@@ -$line,1 +$line,1 @@
-${lines[line - 1]}
+$persona
</mantou-patch>"""
            }
            scriptedReplies.add { request ->
                check("\"applied\":true" in request.messages.last().content.toString())
                "人格已保存。"
            }
            assertEquals("人格已保存。", send(runtime, repository, session, "把你设置成俏皮人格"))
            val updated = LinuxWorkspaceDisk.read(app, soulPath).toString(Charsets.UTF_8)
            assertEquals(original.toString(Charsets.UTF_8).replace(lines[line - 1], persona), updated)
            assertFalse(LinuxWorkspaceDisk.entries(app).any { it.path == "/linux/$testFile" })

            val command = Gson().toJson(mapOf(
                "language" to "python",
                "script" to "from pathlib import Path\nPath('$testFile').write_text('Linux 执行成功', encoding='utf-8')",
                "inputs" to emptyList<String>(),
                "output" to testFile
            ))
            scriptedReplies.add { "这是可以手动运行的 Python 脚本。" }
            scriptedReplies.add { request ->
                check("尚未执行 Linux 脚本" in request.messages.last().content.toString())
                "我在 Linux 中运行。<mantou-run-linux>$command</mantou-run-linux>已经成功。"
            }
            scriptedReplies.add { request ->
                check("\"exitCode\":0" in request.messages.last().content.toString())
                check(testFile in request.messages.last().content.toString())
                "执行完成。"
            }
            val reply = send(runtime, repository, session, "用 Linux 运行 Python，生成一个文本文件")
            assertTrue(reply.contains("mantou-linux://file/linux/$testFile"))
            assertEquals("Linux 执行成功", LinuxWorkspaceDisk.read(app, "/linux/$testFile").toString(Charsets.UTF_8))

            val failedCommand = command.replace("write_text", "missing_method")
            scriptedReplies.add { "我再试一次。<mantou-run-linux>$failedCommand</mantou-run-linux>" }
            scriptedReplies.add { request ->
                check("操作失败" in request.messages.last().content.toString())
                "已经成功。"
            }
            assertTrue(send(runtime, repository, session, "再运行一次 Linux 脚本").startsWith("工作区操作失败"))

            ActiveModelStore.clear(app)
            val pdf = send(runtime, repository, session, "帮我做个pdf吧，把咱们的对话保存进去")
            val link = checkNotNull(Regex("""\((mantou-linux:[^)]*)\)""").find(pdf)).groupValues[1]
            val path = checkNotNull(LinuxWorkspaceAttachment.pathFromLink(link))
            exportedPdf = path
            assertTrue(LinuxWorkspaceDisk.read(app, path).decodeToString().startsWith("%PDF-"))
            verifyPdfLinkOpensPreview(pdf)
            assertTrue(scriptedReplies.isEmpty())
        } finally {
            withContext(Dispatchers.Main) { runtime.clearCurrentSession() }
            LinuxWorkspaceDisk.put(app, soulPath, original, replace = true)
            val paths = LinuxWorkspaceDisk.entries(app).map { it.path }
            listOfNotNull("/linux/$testFile", exportedPdf).filter { it in paths }.forEach {
                LinuxWorkspaceDisk.request(app, "remove", it).requireSuccess()
            }
            repository.deleteSession(session)
            database.providerDao().deleteProvider(provider)
            if (previousProvider != null && previousModel != null) {
                ActiveModelStore.setActive(app, previousProvider, previousModel)
            } else {
                ActiveModelStore.clear(app)
            }
            OnlineSearchSettingsStore.save(app, previousSearchSettings)
            LinuxWorkspaceSettings.setEnabled(app, previousLinuxSetting)
        }
        Unit
    }

    private suspend fun verifyPdfLinkOpensPreview(reply: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(LinuxWorkspaceFileActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val text = MarkdownTextView(activity).apply { renderMarkdown(reply) }
                    val spans = text.text as Spanned
                    spans.getSpans(0, spans.length, ClickableSpan::class.java).single().onClick(text)
                }
                val preview = checkNotNull(instrumentation.waitForMonitorWithTimeout(monitor, 15_000))
                try {
                    withTimeout(45_000) {
                        while (true) {
                            var rendered = false
                            instrumentation.runOnMainSync {
                                rendered = preview.findViewById<ImageView>(R.id.fileImage).drawable != null &&
                                    !preview.findViewById<View>(R.id.fileProgress).isShown
                            }
                            if (rendered) break
                            delay(150)
                        }
                    }
                } finally {
                    instrumentation.runOnMainSync { preview.finish() }
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private suspend fun send(
        runtime: ChatSessionRuntime,
        repository: ChatRepository,
        session: Long,
        message: String
    ): String {
        val lastId = repository.getMessagesBySessionIdOnce(session).lastOrNull()?.messageId ?: 0
        withContext(Dispatchers.Main) { runtime.sendMessage(message, null, null) }
        return withTimeout(120_000) {
            var result = repository.getMessagesBySessionIdOnce(session).lastOrNull()
            while (result == null || result.messageId <= lastId || result.role != ChatMessage.ROLE_ASSISTANT) {
                delay(100)
                result = repository.getMessagesBySessionIdOnce(session).lastOrNull()
            }
            result.content
        }
    }
}
