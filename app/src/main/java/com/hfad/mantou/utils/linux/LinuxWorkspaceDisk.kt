package com.hfad.mantou.utils.linux

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hfad.mantou.utils.AgentWorkspace
import com.hfad.mantou.utils.WorkspaceNode
import com.hfad.mantou.utils.LocalDiffFileTool
import com.hfad.mantou.utils.project.WebProjectPaths
import com.hfad.mantou.utils.project.WebProjectFileTool
import com.hfad.mantou.utils.project.WorkspaceFileActionProtocol
import com.hfad.mantou.utils.project.WorkspaceResourceEntry
import com.hfad.mantou.utils.project.ImportedResourceFolder
import com.hfad.mantou.utils.harness.HarnessToolCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object LinuxWorkspaceDisk {
    const val ROOT = "/linux"
    const val PAGE_SIZE = 4096
    const val PAGE_COUNT = 65536
    const val MAX_PROJECT_BYTES = 32 * 1024 * 1024
    const val AGENT_DOCUMENT_MAX_BYTES = 256 * 1024
    internal const val DEFAULTS_VERSION = 2
    private val gson = Gson()
    private val agentDocumentPaths = AgentWorkspace.Document.entries.map { it.path }.toSet()

    @Volatile private var store: DiskStore? = null

    fun isPath(path: String?) = path == ROOT || path?.startsWith("$ROOT/") == true

    fun relative(path: String): String {
        require(isPath(path)) { "请选择 Linux 工作区" }
        if (path == ROOT) return "."
        return path.removePrefix("$ROOT/").also { value ->
            require(value.length <= 512 && value.none { it.isISOControl() || it == '\\' } &&
                value.split('/').none { it in setOf("", ".", "..", "lost+found") }) { "无效的 Linux 文件路径" }
        }
    }

    fun resolve(scope: String, relativePath: String): String =
        if (relativePath == ".") scope else "$scope/$relativePath".also { relative(it) }

    fun childPath(directory: String, name: String): String {
        require(name.isNotBlank() && '/' !in name && name != ".") { "请输入有效的名称" }
        return resolve(directory, name)
    }

    private fun store(context: Context): DiskStore = store ?: synchronized(this) {
        store ?: DiskStore(File(context.noBackupFilesDir, "linux_workspace.db")).also { store = it }
    }

    private suspend fun initializedStore(context: Context): DiskStore = withContext(Dispatchers.IO) {
        store(context).also { backend ->
            if (backend.defaultsVersion() < DEFAULTS_VERSION) {
                AndroidLinuxWorkspace.initializeDefaults(context, backend, DEFAULTS_VERSION)
            }
        }
    }

    suspend fun start(context: Context) {
        if (AndroidLinuxWorkspace.isAvailable(context)) {
            AndroidLinuxWorkspace.start(context, initializedStore(context))
        }
    }

    suspend fun entries(context: Context): List<DiskEntry> = withContext(Dispatchers.IO) {
        initializedStore(context).catalog()?.map { element ->
            val entry = element.asJsonObject
            DiskEntry("$ROOT/${entry["path"].asString}", entry["directory"].asBoolean)
        }.orEmpty()
    }

    suspend fun agentDocuments(
        context: Context,
        paths: List<String>,
        initializeWorkspace: Boolean
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val database = if (initializeWorkspace) initializedStore(context) else store(context)
        database.agentDocuments(paths)
    }

    suspend fun tree(context: Context): List<WorkspaceNode> {
        val entries = entries(context).groupBy { it.path.substringBeforeLast('/') }
        fun node(path: String, depth: Int, directory: Boolean): WorkspaceNode = WorkspaceNode(
            name = if (depth == 0) "Linux 工作区" else path.substringAfterLast('/'),
            displayPath = path,
            isDirectory = directory,
            level = depth,
            defaultExpanded = depth == 0 ||
                (depth == 1 && path.substringAfterLast('/') in AgentWorkspace.initiallyExpandedDirectories),
            children = entries[path].orEmpty().map { node(it.path, depth + 1, it.directory) }
        )
        return listOf(node(ROOT, 0, true))
    }

    suspend fun request(
        context: Context,
        action: String,
        path: String,
        arguments: Map<String, Any> = emptyMap()
    ): LinuxWorkspaceResult {
        val backend = initializedStore(context)
        return AndroidLinuxWorkspace.runDisk(
            context, backend, arguments + mapOf("action" to action, "path" to relative(path))
        )
    }

    suspend fun put(
        context: Context, path: String, bytes: ByteArray,
        replace: Boolean = false, expectedSha256: String? = null
    ) {
        require(bytes.size <= LINUX_OUTPUT_BYTES) { "文件超过 8 MiB" }
        if (relative(path) in agentDocumentPaths) {
            require(bytes.size <= AGENT_DOCUMENT_MAX_BYTES) { "Agent 配置文件超过 256 KiB" }
        }
        val arguments = mapOf(
            "data" to Base64.encodeToString(bytes, Base64.NO_WRAP),
            "replace" to replace
        ) + expectedSha256?.let { mapOf("expected" to it) }.orEmpty()
        request(context, "write", path, arguments).requireSuccess()
    }

    suspend fun read(context: Context, path: String): ByteArray =
        checkNotNull(request(context, "read", path).requireSuccess().output)

    suspend fun transfer(context: Context, source: String, target: String, move: Boolean) {
        request(context, if (move) "move" else "copy", source, mapOf(
            "destination" to relative(target)
        )).requireSuccess()
    }

    suspend fun runShell(context: Context, directory: String, script: String): LinuxWorkspaceResult {
        require(script.isNotBlank() && script.toByteArray().size <= 32 * 1024 && '\u0000' !in script) {
            "命令不能为空或超过 32 KiB"
        }
        return request(context, "shell", directory, mapOf("script" to script))
    }

    suspend fun runProject(context: Context, path: String, job: LinuxWorkspaceJob): LinuxWorkspaceResult =
        request(context, "run_project", path, mapOf(
            "language" to job.language,
            "script" to job.script,
            "inputs" to job.inputs
        ) + job.output?.let { mapOf("output" to it) }.orEmpty())

    fun readBounded(input: InputStream): ByteArray {
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= LINUX_OUTPUT_BYTES) { "文件超过 8 MiB" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    suspend fun replaceTree(context: Context, path: String, archive: ByteArray, replace: Boolean = true) {
        require(archive.size <= MAX_PROJECT_BYTES) { "项目压缩包超过 32 MiB" }
        request(context, "replace_tree", path, mapOf(
            "data" to Base64.encodeToString(archive, Base64.NO_WRAP),
            "replace" to replace
        )).requireSuccess()
    }

    suspend fun importFolder(
        context: Context, workspace: String, folder: WorkspaceResourceEntry.Folder
    ): ImportedResourceFolder {
        val path = resolve(workspace, "assets/workspace/${folder.name}")
        val output = ByteArrayOutputStream()
        var count = 0
        var total = 0
        ZipOutputStream(output).use { zip ->
            fun add(prefix: String, node: WorkspaceResourceEntry, depth: Int) {
                require(depth <= 24 && ++count <= 2500) { "文件夹条目过多" }
                val name = "$prefix${node.name}"
                resolve(path, name)
                when (node) {
                    is WorkspaceResourceEntry.Folder -> {
                        zip.putNextEntry(ZipEntry("$name/"))
                        zip.closeEntry()
                        node.children().forEach { add("$name/", it, depth + 1) }
                    }
                    is WorkspaceResourceEntry.Resource -> {
                        val bytes = node.open().use(::readBounded)
                        total += bytes.size
                        require(total <= MAX_PROJECT_BYTES) { "导入的文件夹超过 32 MiB" }
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(bytes)
                        zip.closeEntry()
                    }
                }
            }
            folder.children().forEach { add("", it, 1) }
        }
        replaceTree(context, path, output.toByteArray(), replace = false)
        return ImportedResourceFolder(path = path, importedCount = count, skippedCount = 0)
    }

    suspend fun execute(context: Context, scope: String, call: HarnessToolCall): String {
        val relative = call.arguments["path"] ?: "."
        val path = resolve(scope, relative)
        return when (call.name) {
            RUN_LINUX_TOOL -> {
                val job = LinuxWorkspaceJob.parse(call.arguments.getValue("content"))
                val result = request(context, "run", scope, mapOf(
                    "language" to job.language, "script" to job.script
                ) + job.output?.let { mapOf("output" to it) }.orEmpty())
                check(result.exitCode == 0) {
                    "Linux 脚本退出码 ${result.exitCode} ${result.log.trim()}"
                }
                gson.toJson(mapOf("exitCode" to result.exitCode, "log" to result.log, "output" to job.output))
            }
            WebProjectFileTool.TOOL_LIST_FILES -> {
                val children = entries(context).filter { it.path.substringBeforeLast('/') == path }
                gson.toJson(mapOf(
                    "entries" to children.take(150).map {
                        it.path.substringAfterLast('/') + if (it.directory) "/" else ""
                    },
                    "total" to children.size
                ))
            }
            WebProjectFileTool.TOOL_READ_FILE -> {
                val bytes = read(context, path)
                val source = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
                require('\u0000' !in source) { "仅支持读取 UTF-8 文本" }
                val start = call.arguments[WorkspaceFileActionProtocol.START_LINE]?.toIntOrNull() ?: 1
                val count = call.arguments[WorkspaceFileActionProtocol.LINE_COUNT]?.toIntOrNull()
                    ?.coerceAtMost(120) ?: 120
                val lines = source.lineSequence().drop(start - 1).take(count + 1).toList()
                val selected = lines.take(count).mapIndexed { index, line -> "${start + index}\t$line" }.joinToString("\n")
                gson.toJson(mapOf(
                    "path" to relative, "sha256" to WebProjectPaths.sha256(bytes),
                    "content" to selected.take(16_000), "partialLastLine" to (selected.length > 16_000),
                    "nextStartLine" to (start + count).takeIf { lines.size > count && selected.length <= 16_000 }
                ))
            }
            WebProjectFileTool.TOOL_WRITE_FILE -> {
                put(context, path, call.arguments.getValue("content").toByteArray(Charsets.UTF_8))
                gson.toJson(mapOf("path" to relative, "written" to true))
            }
            WorkspaceFileActionProtocol.PATCH_FILE -> {
                val expected = call.arguments.getValue("expected_sha256")
                val original = read(context, path)
                val patched = withContext(Dispatchers.IO) {
                    val scratch = Files.createTempDirectory(context.cacheDir.toPath(), "linux-patch-").toFile()
                    try {
                        val target = WebProjectPaths.resolve(scratch, relative)
                        target.parentFile?.mkdirs()
                        target.writeBytes(original)
                        LocalDiffFileTool(scratch).apply(relative, expected, call.arguments.getValue("content"))
                        target.readBytes()
                    } finally {
                        scratch.deleteRecursively()
                    }
                }
                put(context, path, patched, replace = true, expectedSha256 = expected.lowercase())
                gson.toJson(mapOf("path" to relative, "sha256" to WebProjectPaths.sha256(patched), "applied" to true))
            }
            else -> error("不支持该工作区操作")
        }
    }

    internal data class DiskEntry(val path: String, val directory: Boolean)

    internal class DiskStore(file: File) {
        private val database = SQLiteDatabase.openOrCreateDatabase(file, null).apply {
            execSQL("CREATE TABLE IF NOT EXISTS pages (id INTEGER PRIMARY KEY, data BLOB NOT NULL)")
            execSQL("CREATE TABLE IF NOT EXISTS catalog (id INTEGER PRIMARY KEY, entries TEXT NOT NULL)")
            execSQL("CREATE TABLE IF NOT EXISTS agent_documents (path TEXT PRIMARY KEY, content TEXT NOT NULL)")
        }

        fun page(number: Int): ByteArray {
            require(number in 0 until PAGE_COUNT)
            return database.query("pages", arrayOf("data"), "id=?", arrayOf(number.toString()), null, null, null)
                .use { if (it.moveToFirst()) it.getBlob(0) else ByteArray(PAGE_SIZE) }
        }

        fun catalog(): JsonArray? = database.rawQuery("SELECT entries FROM catalog WHERE id=1", null).use {
            if (it.moveToFirst()) JsonParser.parseString(it.getString(0)).asJsonArray else null
        }

        fun defaultsVersion(): Int = database.version

        fun agentDocuments(paths: List<String> = AgentWorkspace.Document.entries.map { it.path }): Map<String, String> = database.rawQuery(
            "SELECT path, content FROM agent_documents WHERE path IN (${paths.joinToString { "?" }})",
            paths.toTypedArray()
        ).use { cursor ->
            buildMap { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1)) }
        }

        fun commit(pages: Map<Int, ByteArray>, entries: JsonArray, documents: JsonObject, defaultsVersion: Int?) {
            database.beginTransaction()
            try {
                database.compileStatement("INSERT OR REPLACE INTO pages(id,data) VALUES(?,?)").use { statement ->
                    pages.forEach { (page, data) ->
                        require(page in 0 until PAGE_COUNT && data.size == PAGE_SIZE)
                        statement.bindLong(1, page.toLong())
                        statement.bindBlob(2, data)
                        statement.executeInsert()
                    }
                }
                val catalog = ContentValues().apply {
                    put("id", 1)
                    put("entries", entries.toString())
                }
                check(database.replaceOrThrow("catalog", null, catalog) == 1L)
                // The documents are a read index of the ext4 files, updated with the same disk transaction.
                database.delete("agent_documents", null, null)
                database.compileStatement("INSERT INTO agent_documents(path, content) VALUES(?,?)").use { statement ->
                    documents.entrySet().forEach { (path, content) ->
                        statement.bindString(1, path)
                        statement.bindString(2, content.asString)
                        statement.executeInsert()
                    }
                }
                if (defaultsVersion != null) database.version = defaultsVersion
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
        }

        fun close() = database.close()
    }
}

internal fun LinuxWorkspaceResult.requireSuccess(): LinuxWorkspaceResult {
    check(exitCode == 0) { log.ifBlank { "Linux 工作区操作失败" } }
    return this
}
