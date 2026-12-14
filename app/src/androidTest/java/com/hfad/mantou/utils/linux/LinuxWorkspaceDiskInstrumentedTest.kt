package com.hfad.mantou.utils.linux

import android.util.Base64
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hfad.mantou.utils.AgentWorkspace
import com.hfad.mantou.utils.project.WebAppProjectManifest
import com.hfad.mantou.utils.project.WebAppProjectResolver
import com.hfad.mantou.utils.project.WebAppProjectWorkspace
import com.hfad.mantou.utils.project.WebAppProjectSnapshotKind
import com.hfad.mantou.view.VirtualAppActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LinuxWorkspaceDiskInstrumentedTest {
    @Test
    fun manualShellAndFileActionsShareThePersistentDisk() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scratch = Files.createTempDirectory(context.cacheDir.toPath(), "linux-shell-").toFile()
        val disk = LinuxWorkspaceDisk.DiskStore(File(scratch, "test.db"))
        suspend fun call(action: String, path: String, args: Map<String, Any> = emptyMap()) =
            AndroidLinuxWorkspace.runDisk(context, disk, args + mapOf("action" to action, "path" to path))
        suspend fun shell(path: String, script: String) = call("shell", path, mapOf("script" to script)).requireSuccess()

        try {
            call("create", "source", mapOf("directory" to true)).requireSuccess()
            call("create", "source/空 文件.txt", mapOf("directory" to false)).requireSuccess()
            assertNotEquals(0, call("create", "source/空 文件.txt", mapOf("directory" to false)).exitCode)

            val first = shell(".", "cd source; echo created > '空 文件.txt'; pwd; false")
            assertEquals(1, first.commandExitCode)
            assertEquals("source", first.directory)
            assertEquals("/workspace/source", first.log.trim())
            val next = shell(checkNotNull(first.directory), "cat '空 文件.txt'; exit 124")
            assertEquals(124, next.commandExitCode)
            assertEquals("created", next.log.trim())

            assertNotEquals(0, call("copy", "source", mapOf("destination" to "source/inside")).exitCode)
            call("copy", "source", mapOf("destination" to "copy")).requireSuccess()
            assertNotEquals(0, call("move", "source", mapOf("destination" to "copy")).exitCode)
            call("move", "copy/空 文件.txt", mapOf("destination" to "source/moved.txt")).requireSuccess()
            call("copy", "source/moved.txt", mapOf("destination" to "copy/renamed.txt")).requireSuccess()
            call("remove", "source", mapOf("recursive" to true)).requireSuccess()
            val catalog = withContext(Dispatchers.IO) { checkNotNull(disk.catalog()) }
            assertEquals(setOf("copy", "copy/renamed.txt"), catalog.map { it.asJsonObject["path"].asString }.toSet())
            assertEquals("created\n", String(checkNotNull(call("read", "copy/renamed.txt").requireSuccess().output)))
        } finally {
            disk.close()
            scratch.deleteRecursively()
        }
    }

    @Test
    fun freshAndExistingDisksGetTheBundledWorkspace() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scratch = Files.createTempDirectory(context.cacheDir.toPath(), "linux-defaults-").toFile()
        val fresh = LinuxWorkspaceDisk.DiskStore(File(scratch, "fresh.db"))
        val existing = LinuxWorkspaceDisk.DiskStore(File(scratch, "existing.db"))
        suspend fun script(disk: LinuxWorkspaceDisk.DiskStore, script: String) =
            AndroidLinuxWorkspace.runDisk(context, disk, mapOf(
                "action" to "run", "path" to ".", "language" to "shell", "script" to script
            )).requireSuccess()
        suspend fun catalog(disk: LinuxWorkspaceDisk.DiskStore) = withContext(Dispatchers.IO) {
            checkNotNull(disk.catalog()).map { it.asJsonObject["path"].asString }.toSet()
        }
        try {
            val standard = AgentWorkspace.defaultFiles()
            check(standard.keys.any { it.startsWith("ManTou_Tool/") && it != "ManTou_Tool/README.md" })
            val defaultPaths = AgentWorkspace.defaultDirectories + standard.keys
            AndroidLinuxWorkspace.initializeDefaults(context, fresh, LinuxWorkspaceDisk.DEFAULTS_VERSION)
            assertEquals(defaultPaths.toSet(), catalog(fresh))
            assertEquals(standard.getValue("memory/MEMORY.md"), fresh.agentDocuments()["memory/MEMORY.md"])
            script(fresh, "test -s agent/RECONNECT_RESUME.md && test -s ManTou_Tool/README.md")

            AndroidLinuxWorkspace.initializeDefaults(context, existing, 1)
            script(existing, "mkdir -p workspaces/demo; printf 'Original soul' > agent/SOUL.md; " +
                "printf 'User file' > workspaces/demo/notes.txt; rmdir image; " +
                "printf 'Previous attachment' > file/keep.txt; rm agent/CHAT.md")
            AndroidLinuxWorkspace.initializeDefaults(context, existing, LinuxWorkspaceDisk.DEFAULTS_VERSION)
            assertTrue(catalog(existing).containsAll(
                defaultPaths - "agent/CHAT.md" + listOf("workspaces/demo/notes.txt", "file/keep.txt")
            ))
            assertEquals("Original soul", existing.agentDocuments()["agent/SOUL.md"])
            assertEquals(null, existing.agentDocuments()["agent/CHAT.md"])
            script(existing, "test \"\$(cat workspaces/demo/notes.txt)\" = 'User file' && " +
                "test \"\$(cat file/keep.txt)\" = 'Previous attachment' && " +
                "printf 'Updated chat prompt' > agent/CHAT.md")
            AndroidLinuxWorkspace.initializeDefaults(context, existing, LinuxWorkspaceDisk.DEFAULTS_VERSION)
            assertEquals("Updated chat prompt", existing.agentDocuments()["agent/CHAT.md"])
        } finally {
            fresh.close()
            existing.close()
            scratch.deleteRecursively()
        }
    }

    @Test
    fun ext4FilesSurviveGuestRestartsAndFailedWritesAreDiscarded() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(AndroidLinuxWorkspace.isAvailable(context))
        val scratch = Files.createTempDirectory(context.cacheDir.toPath(), "linux-disk-").toFile()
        val disk = LinuxWorkspaceDisk.DiskStore(File(scratch, "test.db"))
        suspend fun call(action: String, path: String, args: Map<String, Any> = emptyMap()) =
            AndroidLinuxWorkspace.runDisk(context, disk, args + mapOf("action" to action, "path" to path))

        try {
            val path = "reports/hello.txt"
            val bytes = "Linux workspace".toByteArray()
            call("write", path, mapOf("data" to Base64.encodeToString(bytes, Base64.NO_WRAP))).requireSuccess()
            val entries = withContext(Dispatchers.IO) { disk.catalog() }!!.map { it.asJsonObject.get("path").asString }
            assertEquals(listOf("reports", path), entries)
            val failed = call("run", "reports", mapOf(
                "language" to "shell",
                "script" to "printf 'should roll back' > hello.txt; exit 7"
            ))
            assertEquals(failed.log, 7, failed.exitCode)
            val exported = call("read", path).requireSuccess().output
            assertEquals("Linux workspace", String(checkNotNull(exported)))
            val project = call("run_project", "reports", mapOf(
                "language" to "shell",
                "script" to "test ! -e /workspace/reports && tr 'a-z' 'A-Z' < hello.txt > output.txt",
                "inputs" to listOf("hello.txt"),
                "output" to "output.txt"
            )).requireSuccess()
            assertEquals("LINUX WORKSPACE", String(checkNotNull(project.output)))
            call("run", "reports", mapOf(
                "language" to "shell",
                "script" to "test -f /workspace/hello.txt && test ! -e /workspace/reports && printf 'inside' > new.txt"
            )).requireSuccess()
            val created = call("read", "reports/new.txt").requireSuccess().output
            assertEquals("inside", String(checkNotNull(created)))
        } finally {
            disk.close()
            scratch.deleteRecursively()
        }
    }

    @Test
    fun releasedWebAppCanBeOpenedAfterItsAndroidCacheIsRemoved() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "disk-test-${UUID.randomUUID()}"
        val path = LinuxWorkspaceDisk.resolve(LinuxWorkspaceDisk.ROOT, id)
        val project = LinuxProjectProjection.file(context, path)
        val workspace = WebAppProjectWorkspace()
        val preview = LinuxProjectProjection.createPreview(context)
        try {
            val html = "<!doctype html><html><title>Linux disk test</title><body>Persistent release</body></html>"
            val draft = workspace.create(project, WebAppProjectManifest(projectId = id, displayName = "Linux disk test"))
            draft.entryFile.writeText(html)
            workspace.publishDraft(project, checkNotNull(draft.version))
            LinuxProjectProjection.save(context, project)
            assertTrue(project.deleteRecursively())

            val restored = LinuxProjectProjection.openPreview(context, path, preview)
            val snapshot = WebAppProjectResolver.resolve(restored)
            assertEquals(WebAppProjectSnapshotKind.RELEASE, snapshot.kind)
            assertEquals(html, snapshot.entryFile.readText())
            assertTrue(!project.exists())

            val intent = android.content.Intent(context, VirtualAppActivity::class.java)
                .putExtra(VirtualAppActivity.EXTRA_HTML_PATH, path)
            ActivityScenario.launch<VirtualAppActivity>(intent).use { scenario ->
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                val deadline = android.os.SystemClock.elapsedRealtime() + 30_000
                var title: String? = null
                while (title != "Linux disk test" && android.os.SystemClock.elapsedRealtime() < deadline) {
                    instrumentation.waitForIdleSync()
                    scenario.onActivity { activity ->
                        val host = activity.findViewById<android.view.ViewGroup>(com.hfad.mantou.R.id.webViewHost)
                        title = (host.getChildAt(0) as android.webkit.WebView).title
                    }
                    if (title != "Linux disk test") kotlinx.coroutines.delay(250)
                }
                assertEquals("Linux disk test", title)
            }
        } finally {
            preview.deleteRecursively()
            if (project.exists()) project.deleteRecursively()
            if (LinuxWorkspaceDisk.entries(context).any { it.path == path }) {
                LinuxWorkspaceDisk.request(context, "run", LinuxWorkspaceDisk.ROOT, mapOf(
                    "language" to "shell",
                    "script" to "rm -rf -- $id"
                )).requireSuccess()
            }
        }
    }
}
