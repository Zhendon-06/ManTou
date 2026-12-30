package com.hfad.mantou.utils.linux

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.View
import android.widget.EditText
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
import com.hfad.mantou.utils.ChatWorkspaceAttachments
import com.hfad.mantou.utils.project.WebProjectPaths
import com.hfad.mantou.view.LinuxWorkspaceFileActivity
import com.hfad.mantou.view.MainActivity
import com.hfad.mantou.view.markdown.MarkdownTextView
import kotlinx.coroutines.CompletableDeferred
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
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue

@RunWith(AndroidJUnit4::class)
class ChatLinuxExecutionInstrumentedTest {
    @Test
    fun imageOnlyClarificationReusesPhotoBeforeResearchAndProjectPlanning() = checkImagePlanning(clarify = true)

    @Test
    fun imageOnlyReferenceStartsPlanningDirectlyWithSearchDisabled() = checkImagePlanning(clarify = false)

    private fun checkImagePlanning(clarify: Boolean) = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val database = AppDatabase.getDatabase(app)
        val repository = ChatRepository(database.chatDao())
        val session = repository.createSession("Image planning test")
        val provider = database.providerDao().insertProvider(ProviderEntity(name = "Fixture", baseUrl = "https://localhost"))
        val previousProvider = ActiveModelStore.getActiveProviderId(app)
        val previousModel = ActiveModelStore.getActiveModelName(app)
        val previousSearch = OnlineSearchSettingsStore.load(app)
        val image = Files.createTempFile(app.cacheDir.toPath(), "photo-", ".png").toFile()
        val planning = CompletableDeferred<ChatRequest>()
        val calls = ConcurrentLinkedQueue<ChatRequest>()
        val runtime = ChatSessionRuntime(app, saveAttachment = { _, _, _ -> "/linux/image/fixture.png" }) { _, request ->
            flow {
                calls.add(request)
                val reply = when (request.diagnosticContext?.operation) {
                    "image.plan" -> if (!clarify) {
                        """{"intent":"generate_app","plan":"照图实现计时器","assets":[]}"""
                    } else if (calls.size == 1) {
                        """{"intent":"clarify","question":"做相册还是用作计时器背景？"}"""
                    } else {
                        """{"intent":"generate_app","plan":"图1作为计时器背景","assets":[1]}"""
                    }
                    "search.plan" -> """{"web":[],"images":[]}"""
                    else -> {
                        planning.complete(request)
                        kotlinx.coroutines.awaitCancellation()
                    }
                }
                emit(StreamEvent.Content(reply))
                emit(StreamEvent.Done)
            }
        }
        try {
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            ActiveModelStore.setActive(app, provider, "vision-fixture")
            OnlineSearchSettingsStore.save(app, previousSearch.copy(enabled = false))
            withContext(Dispatchers.Main) {
                runtime.switchToSession(session)
                runtime.sendMessage("", imageUris = listOf(Uri.fromFile(image)))
            }
            if (clarify) {
                withTimeout(30_000) {
                    withContext(Dispatchers.Main) { while (runtime.isLoading.value == true) delay(50) }
                }
                val history = repository.getMessagesBySessionIdOnce(session)
                assertTrue(history.first().content.startsWith("[图片]"))
                assertEquals("做相册还是用作计时器背景？", history.last().content)
                assertEquals(1, calls.size)
                OnlineSearchSettingsStore.save(app, previousSearch.copy(enabled = true))
                withContext(Dispatchers.Main) { runtime.sendMessage("第二个") }
            }
            val structure = withTimeout(60_000) { planning.await() }
            val requirement = structure.messages.last().content.toString()
            val operations = calls.map { it.diagnosticContext?.operation }
            if (clarify) {
                assertEquals(listOf("image.plan", "image.plan", "search.plan", "harness.plan.structure"), operations)
                assertTrue(calls.drop(2).all { "图1作为计时器背景" in it.messages.last().content.toString() })
                assertTrue("assets/input/" in requirement)
            } else {
                assertEquals(listOf("image.plan", "harness.plan.structure"), operations)
                assertTrue("照图实现计时器" in requirement)
                assertFalse("assets/input/" in requirement)
            }
            assertTrue(calls.take(if (clarify) 2 else 1).all { Gson().toJson(it).contains("data:image/jpeg;base64,") })
            assertFalse("data:image" in requirement)
        } finally {
            withContext(Dispatchers.Main) { runtime.deleteSession(session) }
            database.providerDao().deleteProvider(provider)
            if (previousProvider != null && previousModel != null) {
                ActiveModelStore.setActive(app, previousProvider, previousModel)
            } else ActiveModelStore.clear(app)
            OnlineSearchSettingsStore.save(app, previousSearch)
            image.delete()
        }
        Unit
    }

    @Test
    fun firstSendHidesGreetingAndEntersChatImmediately() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val runtime = ChatSessionRuntime.get(app)
        val repository = ChatRepository(AppDatabase.getDatabase(app).chatDao())
        val userText = "帮我做个pdf吧，把咱们的对话保存进去"
        var exportedPdf: String? = null
        withContext(Dispatchers.Main) { runtime.clearCurrentSession() }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val greeting = activity.findViewById<View>(R.id.flGreeting)
                    val sendButton = activity.findViewById<View>(R.id.ivSend)
                    assertEquals(View.VISIBLE, greeting.visibility)
                    activity.findViewById<EditText>(R.id.etInput).setText(userText)
                    assertTrue(sendButton.performClick())
                    assertEquals(View.GONE, greeting.visibility)
                    assertEquals("停止请求", sendButton.contentDescription.toString())
                }
                val reply = withTimeout(120_000) {
                    withContext(Dispatchers.Main) {
                        var messages = runtime.messages.value.orEmpty()
                        while (runtime.isLoading.value == true ||
                            messages.none { it.role == ChatMessage.ROLE_ASSISTANT && !it.isStreaming }
                        ) {
                            delay(25)
                            messages = runtime.messages.value.orEmpty()
                        }
                        assertEquals(userText, messages.first().content)
                        messages.last { it.role == ChatMessage.ROLE_ASSISTANT && !it.isStreaming }.content
                    }
                }
                exportedPdf = LinuxWorkspaceAttachment.splitMessage(reply).paths.single()
                scenario.onActivity { activity ->
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.flGreeting).visibility)
                    assertEquals("发送", activity.findViewById<View>(R.id.ivSend).contentDescription.toString())
                }
            }
        } finally {
            val session = withContext(Dispatchers.Main) {
                runtime.currentSessionId.value.also { runtime.clearCurrentSession() }
            }
            exportedPdf?.let { LinuxWorkspaceDisk.request(app, "remove", it).requireSuccess() }
            session?.let { repository.deleteSession(it) }
        }
        Unit
    }

    @Test
    fun sendingMixedAttachmentsArchivesOriginalBytesAndKeepsImageInput() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val database = AppDatabase.getDatabase(app)
        val repository = ChatRepository(database.chatDao())
        val provider = database.providerDao().insertProvider(ProviderEntity(name = "Fixture", baseUrl = "https://localhost"))
        val previousProvider = ActiveModelStore.getActiveProviderId(app)
        val previousModel = ActiveModelStore.getActiveModelName(app)
        val previousSearchSettings = OnlineSearchSettingsStore.load(app)
        val scratch = Files.createTempDirectory(app.cacheDir.toPath(), "chat-attachments-").toFile()
        val name = "attachment-${UUID.randomUUID()}"
        val image = scratch.resolve("$name.PNG")
        val document = scratch.resolve("$name.txt")
        val secondDocument = scratch.resolve("second").apply { mkdir() }.resolve(document.name)
        val imagePath = "/linux/image/${image.name}"
        val filePath = "/linux/file/${document.name}"
        val duplicatePath = "/linux/file/${name}_2.txt"
        val requests = ConcurrentLinkedQueue<ChatRequest>()
        val archiveStarted = CompletableDeferred<Unit>()
        val releaseArchive = CompletableDeferred<Unit>()
        val runtime = ChatSessionRuntime(app, saveAttachment = { context, attachment, persistentLinux ->
            archiveStarted.complete(Unit)
            releaseArchive.await()
            ChatWorkspaceAttachments.save(context, attachment, persistentLinux)
        }) { _, request ->
            flow {
                requests.add(request)
                emit(StreamEvent.Content("附件已收到"))
                emit(StreamEvent.Done)
            }
        }
        try {
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            document.writeText("原文")
            secondDocument.writeText("同名文件的原文")
            val attachments = listOf(image, document, secondDocument).map {
                ChatWorkspaceAttachments.describe(app, Uri.fromFile(it))
            }
            assertEquals(listOf(true, false, false), attachments.map { it.isImage })
            ActiveModelStore.setActive(app, provider, "fixture")
            OnlineSearchSettingsStore.save(app, previousSearchSettings.copy(enabled = false))
            val userText = "请读取 ${document.name}"
            withContext(Dispatchers.Main) {
                runtime.sendMessage(userText, attachments = attachments)
                assertTrue(runtime.isLoading.value == true)
            }
            withTimeout(15_000) { archiveStarted.await() }
            val session = withContext(Dispatchers.Main) { checkNotNull(runtime.currentSessionId.value) }
            val pendingUser = repository.getMessagesBySessionIdOnce(session).single()
            assertEquals(userText, pendingUser.content)
            assertEquals(Uri.fromFile(image).toString(), pendingUser.imagePath)
            withTimeout(15_000) {
                withContext(Dispatchers.Main) {
                    while (runtime.messages.value.orEmpty().none { it.messageId == pendingUser.messageId }) delay(20)
                    val status = runtime.messages.value.orEmpty().last()
                    assertTrue(status.showStatusLoader)
                    assertEquals("正在保存附件到 Linux 工作区（1/3）", status.statusText)
                }
            }
            assertTrue(requests.isEmpty())
            releaseArchive.complete(Unit)
            val messages = withTimeout(120_000) {
                var current = repository.getMessagesBySessionIdOnce(session)
                while (current.lastOrNull()?.role != ChatMessage.ROLE_ASSISTANT) {
                    delay(100)
                    current = repository.getMessagesBySessionIdOnce(session)
                }
                current
            }
            assertEquals(2, messages.size)
            assertEquals(pendingUser.messageId, messages.first().messageId)
            assertEquals(Uri.fromFile(image).toString(), messages.first().imagePath)
            listOf(imagePath, filePath, duplicatePath).forEach { assertTrue(it in messages.first().content) }
            assertTrue(image.readBytes().contentEquals(LinuxWorkspaceDisk.read(app, imagePath)))
            assertEquals(document.readText(), LinuxWorkspaceDisk.read(app, filePath).decodeToString())
            assertEquals(secondDocument.readText(), LinuxWorkspaceDisk.read(app, duplicatePath).decodeToString())
            assertTrue(Gson().toJson(requests.single()).contains("data:image/jpeg;base64,"))
        } finally {
            val session = withContext(Dispatchers.Main) {
                runtime.currentSessionId.value.also { runtime.clearCurrentSession() }
            }
            val entries = LinuxWorkspaceDisk.entries(app).map { it.path }.toSet()
            listOf(imagePath, filePath, duplicatePath).filter { it in entries }.forEach {
                LinuxWorkspaceDisk.request(app, "remove", it).requireSuccess()
            }
            if (previousProvider != null && previousModel != null) {
                ActiveModelStore.setActive(app, previousProvider, previousModel)
            } else {
                ActiveModelStore.clear(app)
            }
            OnlineSearchSettingsStore.save(app, previousSearchSettings)
            database.providerDao().deleteProvider(provider)
            session?.let { repository.deleteSession(it) }
            scratch.deleteRecursively()
        }
        Unit
    }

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
