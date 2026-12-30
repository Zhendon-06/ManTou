package com.hfad.mantou.generation

import com.google.gson.JsonParser
import com.hfad.mantou.data.api.ChatCallConfig
import com.hfad.mantou.data.api.ContentPart
import com.hfad.mantou.data.api.StreamingApiService.StreamEvent
import com.hfad.mantou.data.database.ChatMessageEntity
import com.hfad.mantou.utils.project.WebAppProjectExporter
import com.hfad.mantou.utils.project.WebAppProjectManifest
import com.hfad.mantou.utils.project.WebAppProjectWorkspace
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import java.util.zip.ZipFile

class ImageTaskPlannerTest {
    @get:Rule val temporary = TemporaryFolder()
    private val config = ChatCallConfig("https://model.example/v1", "", "vision", "openai")

    @Test
    fun imageOnlyRequestIncludesOrderedPicturesAndContextWithoutInventingAnAnalysisRequest() = runBlocking {
        val pictures = listOf("data:image/jpeg;base64,AA", "data:image/jpeg;base64,BB")
        val history = listOf(ChatMessageEntity(sessionId = 1, role = "user", content = "再改一下首页", timestamp = 1))
        val result = ImageTaskPlanner.analyze(config, "test", IMAGE_ONLY_MESSAGE, pictures, history, true) { request ->
            assertEquals("image.plan", request.diagnosticContext?.operation)
            val parts = (request.messages.last().content as List<*>).filterIsInstance<ContentPart>()
            val json = JsonParser.parseString(parts.first().text).asJsonObject
            assertEquals("", json["currentRequest"].asString)
            assertTrue(json["hasExistingApp"].asBoolean)
            assertTrue(json["recentConversation"].toString().contains("再改一下首页"))
            assertEquals(pictures, parts.mapNotNull { it.imageUrl?.url })
            flowOf(
                StreamEvent.Content("""{"intent":"generate_app","plan":"图1为参考，"""),
                StreamEvent.Content("""图2为封面","assets":[2]}"""),
                StreamEvent.Done
            )
        }
        assertEquals(ImageTask.Generate("图1为参考，图2为封面", listOf(2)), result)
    }

    @Test
    fun distinguishesConversationAndClarificationFromGeneration() {
        assertEquals(ImageTask.Chat, ImageTaskPlanner.parse("""{"intent":"chat"}""", 1))
        assertEquals(ImageTask.Clarify("做相册还是用作背景？"),
            ImageTaskPlanner.parse("""{"intent":"clarify","question":"做相册还是用作背景？"}""", 1))
        assertEquals(ImageTask.Generate("实现计时器", emptyList()),
            ImageTaskPlanner.parse("""{"intent":"generate_app","plan":"实现计时器","assets":[]}""", 1))
    }

    @Test
    fun malformedIncompleteAndOutOfRangePlansCannotSelectFiles() = runBlocking {
        for (assets in listOf("null", "[0]", "[2]", "[1.9]", """["/linux/image/x"]""")) {
            assertNull(ImageTaskPlanner.parse("""{"intent":"generate_app","plan":"测试","assets":$assets}""", 1))
        }
        assertNull(ImageTaskPlanner.parse("""{"intent":"generate_app","plan":"","assets":[]}""", 1))
        val result = ImageTaskPlanner.analyze(config, "test", "照图做", listOf("pic"), emptyList(), false) {
            flowOf(StreamEvent.Content("""{"intent":"generate_app","plan":"计时器","assets":[]}"""))
        }
        assertNull(result)
    }

    @Test
    fun onlySelectedOriginalIsInstalledAndExportedAndCanResumeWithoutCache() {
        val png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a4p8AAAAASUVORK5CYII=")
        val cache = temporary.newFolder("cache")
        val plan = ProjectImagePlan.prepare(ImageTask.Generate("图2为封面", listOf(2)), cache, listOf("a", "b")) {
            assertEquals(1, it)
            png.inputStream()
        }
        val path = plan.assets.getValue(2)
        assertTrue(path.startsWith("assets/input/") && path.endsWith(".png"))
        assertFalse(plan.context().contains("base64"))
        assertTrue(plan.context().contains(path))
        val checkpoints = GenerationCheckpointStore(temporary.newFolder("state"))
        checkpoints.begin(GenerationCheckpoint(5, "run", IMAGE_ONLY_MESSAGE, imagePlan = plan))
        val restored = checkNotNull(checkpoints.read(5)?.imagePlan)
        assertEquals(plan, restored)
        val workspace = WebAppProjectWorkspace()
        val project = File(temporary.root, "project")
        val draft = workspace.create(project, WebAppProjectManifest(projectId = "cover", displayName = "Cover"))
        restored.install(cache, draft.contentRoot)
        restored.install(temporary.newFolder("empty"), draft.contentRoot)
        draft.entryFile.writeText("<!doctype html><html><body><img src=\"$path\"></body></html>")
        val release = workspace.publishDraft(project, requireNotNull(draft.version))
        ZipFile(WebAppProjectExporter.exportZip(release, File(temporary.root, "app.zip"))).use { zip ->
            assertArrayEquals(png, zip.getInputStream(zip.getEntry(path)).use { it.readBytes() })
        }
    }

    @Test
    fun unsupportedOriginalFallsBackToTheMatchingPreview() {
        val cache = temporary.newFolder()
        val preview = byteArrayOf(-1, -40, -1, 10)
        val plan = ProjectImagePlan.prepare(ImageTask.Generate("作背景", listOf(1)), cache,
            listOf("data:image/jpeg;base64," + Base64.getEncoder().encodeToString(preview))) { "unsupported".byteInputStream() }
        assertArrayEquals(preview, File(cache, plan.assets.getValue(1)).readBytes())
    }
}
