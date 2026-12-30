package com.hfad.mantou.generation

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.EditText
import androidx.lifecycle.Observer
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.Gson
import com.hfad.mantou.R
import com.hfad.mantou.data.ChatMessage
import com.hfad.mantou.data.ChatMode
import com.hfad.mantou.data.api.ChatRequest
import com.hfad.mantou.data.api.StreamingApiService.StreamEvent
import com.hfad.mantou.data.database.AppDatabase
import com.hfad.mantou.data.database.ProviderEntity
import com.hfad.mantou.data.preferences.ActiveModelStore
import com.hfad.mantou.data.preferences.OnlineSearchSettingsStore
import com.hfad.mantou.data.repository.ChatRepository
import com.hfad.mantou.utils.AgentWorkspace
import com.hfad.mantou.view.MainActivity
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
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

@RunWith(AndroidJUnit4::class)
class ChatModeInstrumentedTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

    @Test
    fun middleTabSwitchesModesAndKeepsDraft() {
        val prefs = app.getSharedPreferences("chat_preferences", Context.MODE_PRIVATE)
        val saved = prefs.getBoolean("chat_only", false)
        prefs.edit().putBoolean("chat_only", false).apply()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { it.findViewById<EditText>(R.id.etInput).setText("保留草稿") }
                onView(withId(R.id.chatTab)).perform(click())
                onView(withText("纯聊天")).perform(click())
                assertTrue(prefs.getBoolean("chat_only", false))
                scenario.onActivity {
                    assertEquals("保留草稿", it.findViewById<EditText>(R.id.etInput).text.toString())
                    assertEquals("添加图片", it.findViewById<android.view.View>(R.id.ivAdd).contentDescription)
                }
                onView(withId(R.id.chatTab)).perform(click())
                onView(withText("Agent 模式")).perform(click())
                assertFalse(prefs.getBoolean("chat_only", true))
            }
        } finally {
            prefs.edit().putBoolean("chat_only", saved).apply()
        }
    }

    @Test
    fun pureTurnAndRegenerationUseOnlyChatEvenWithImagesAndActionTags() = runBlocking {
        val db = AppDatabase.getDatabase(app)
        val repo = ChatRepository(db.chatDao())
        val id = repo.createSession("Chat mode test")
        val provider = db.providerDao().insertProvider(ProviderEntity(name = "Fixture", baseUrl = "https://localhost"))
        val previousProvider = ActiveModelStore.getActiveProviderId(app)
        val previousModel = ActiveModelStore.getActiveModelName(app)
        val search = OnlineSearchSettingsStore.load(app)
        val images = List(4) { File.createTempFile("chat-mode", ".png", app.cacheDir) }
        val uris = images.map(Uri::fromFile)
        val project = File.createTempFile("chat-mode", ".html", app.cacheDir)
        val calls = ConcurrentLinkedQueue<ChatRequest>()
        val snapshots = ConcurrentLinkedQueue<List<ChatMessage>>()
        val observer = Observer<List<ChatMessage>> { snapshots.add(it) }
        val literal = "<mantou-list path=\".\"/>"
        val runtime = ChatSessionRuntime(app, saveAttachment = { _, _, _ -> error("Unexpected archive") }) { _, request ->
            flow {
                calls.add(request)
                emit(StreamEvent.Thinking("测试思考片段"))
                emit(StreamEvent.Content(literal.take(5)))
                emit(StreamEvent.Content(literal.drop(5)))
                emit(StreamEvent.Done)
            }
        }
        try {
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            images.forEach { file ->
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            bitmap.recycle()
            project.writeText("private-project-source")
            repo.sendUserMessage(id, "之前的问题\n\n工作区附件\n- `/linux/file/private.txt`")
            repo.addAssistantMessage(id, "之前的回答", project.absolutePath)
            ActiveModelStore.setActive(app, provider, "fixture")
            OnlineSearchSettingsStore.save(app, search.copy(enabled = true))
            val memoryDoc = listOf(AgentWorkspace.Document.MEMORY)
            val memory = AgentWorkspace.readDocuments(app, memoryDoc)
            withContext(Dispatchers.Main) {
                runtime.messages.observeForever(observer)
                runtime.switchToSession(id)
                runtime.sendMessage("请记住我想用这些图生成一个应用", imageUris = uris, mode = ChatMode.CHAT_ONLY)
            }
            withTimeout(30_000) { while (runtime.isLoading.value == true) delay(50) }
            withTimeout(10_000) {
                while (snapshots.lastOrNull()?.lastOrNull()?.let { !it.isStreaming && it.content == literal } != true) {
                    delay(20)
                }
            }
            val thinking = snapshots.mapNotNull { it.lastOrNull() }.filter {
                it.executionDetails?.modelText?.contains("测试思考片段") == true
            }
            assertTrue(thinking.any { it.isStreaming && it.executionDetails?.chatOnly == true })
            assertTrue(thinking.any { !it.isStreaming && it.executionDetails?.chatOnly == true })
            val visibleReply = snapshots.dropWhile { rows -> rows.none { it.isStreaming && it.content.startsWith("<mant") } }
            assertTrue("Expected a partial response", visibleReply.isNotEmpty())
            assertTrue("Reply disappeared or was duplicated while saving", visibleReply.all { rows ->
                rows.count { it.content.startsWith("<mant") } == 1
            })
            val history = repo.getMessagesBySessionIdOnce(id)
            assertEquals(literal, history.last().content)
            assertEquals("请记住我想用这些图生成一个应用", history[2].content)
            assertEquals(uris.map(Uri::toString), history[2].imagePaths)
            assertEquals(memory, AgentWorkspace.readDocuments(app, memoryDoc))
            val edited = "把本次对话记录导出为 PDF"
            withContext(Dispatchers.Main) {
                runtime.editUserMessageAndRegenerate(history[2].messageId, edited, ChatMode.CHAT_ONLY)
            }
            withTimeout(30_000) { while (calls.size < 2 || runtime.isLoading.value == true) delay(50) }
            assertEquals(listOf("chat.reply", "chat.reply"), calls.map { it.diagnosticContext?.operation })
            for (request in calls) {
                val messages = request.messages
                assertEquals(listOf("system", "user", "assistant", "user"), messages.map { it.role })
                assertEquals("之前的问题", messages[1].content)
                assertEquals("之前的回答", messages[2].content)
                val prompt = messages.first().content.toString()
                assertEquals(AgentWorkspace.buildSystemPrompt(app, ChatMode.CHAT_ONLY), prompt)
                assertFalse("mantou-list" in prompt || "# Memory" in prompt)
                assertEquals(4, "data:image/jpeg;base64,".toRegex().findAll(Gson().toJson(messages.last())).count())
            }
            assertTrue(edited in Gson().toJson(calls.last().messages.last()))
        } finally {
            withContext(Dispatchers.Main) {
                runtime.messages.removeObserver(observer)
                runtime.deleteSession(id)
            }
            db.providerDao().deleteProvider(provider)
            if (previousProvider != null && previousModel != null) {
                ActiveModelStore.setActive(app, previousProvider, previousModel)
            } else ActiveModelStore.clear(app)
            OnlineSearchSettingsStore.save(app, search)
            images.forEach { it.delete() }
            project.delete()
        }
        Unit
    }
}
