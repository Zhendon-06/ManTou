package com.hfad.mantou.utils.linux

import android.content.Context
import com.hfad.mantou.utils.project.ConversationWorkspace
import com.hfad.mantou.utils.project.WebAppProjectWorkspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The older Android project inspector and WebView take File paths. Their
 * projections live in the cache; Linux holds the saved copy.
 */
internal object LinuxProjectProjection {
    private const val MANIFEST_SUFFIX = "/.mantou/project.json"
    private const val PROJECT_VIEWS = "linux_project_views"
    private const val APP_PREVIEWS = "linux_app_previews"

    fun root(context: Context): File = File(context.cacheDir, PROJECT_VIEWS).apply {
        check(isDirectory || mkdirs()) { "无法创建项目预览缓存" }
    }

    fun toDiskPath(context: Context, file: File): String? {
        val rootPath = File(context.cacheDir, PROJECT_VIEWS).canonicalFile.toPath()
        val candidate = file.canonicalFile.toPath()
        if (!candidate.startsWith(rootPath)) return null
        val relative = rootPath.relativize(candidate).joinToString("/") { it.toString() }
        return if (relative.isEmpty()) LinuxWorkspaceDisk.ROOT else LinuxWorkspaceDisk.resolve(LinuxWorkspaceDisk.ROOT, relative)
    }

    fun file(context: Context, path: String): File = safeTarget(root(context), LinuxWorkspaceDisk.relative(path))

    suspend fun projectPaths(context: Context): List<String> =
        LinuxWorkspaceDisk.entries(context).filter { !it.directory && it.path.endsWith(MANIFEST_SUFFIX) }
            .map { it.path.removeSuffix(MANIFEST_SUFFIX) }

    suspend fun open(context: Context, path: String, refresh: Boolean = false): File {
        val projectPath = findProjectPath(context, path)
        val project = file(context, projectPath)
        if (refresh || !WebAppProjectWorkspace.manifestFile(project).isFile || !file(context, path).exists()) {
            copyDirectoryFromDisk(context, projectPath)
        }
        return file(context, path)
    }

    fun createPreview(context: Context): File {
        val parent = File(context.cacheDir, APP_PREVIEWS)
        check(parent.isDirectory || parent.mkdirs())
        return Files.createTempDirectory(parent.toPath(), "app-").toFile()
    }

    fun isProjectView(context: Context, file: File): Boolean {
        val path = file.canonicalFile.toPath()
        return listOf(PROJECT_VIEWS, APP_PREVIEWS).any { folder ->
            val base = File(context.cacheDir, folder).canonicalFile.toPath()
            path != base && path.startsWith(base)
        }
    }

    suspend fun openPreview(context: Context, path: String, preview: File): File {
        val projectPath = findProjectPath(context, path)
        val target = safeTarget(preview, LinuxWorkspaceDisk.relative(projectPath))
        copyDirectoryFromDisk(context, projectPath, target)
        return safeTarget(preview, LinuxWorkspaceDisk.relative(path))
    }

    private suspend fun findProjectPath(context: Context, path: String): String =
        projectPaths(context)
            .filter { path == it || path.startsWith("$it/") }
            .maxByOrNull(String::length) ?: error("Linux 中找不到该网页应用")

    suspend fun restoreIfMissing(context: Context, projected: File): File? {
        if (projected.exists()) return projected
        val path = toDiskPath(context, projected) ?: return null
        return runCatching { open(context, path) }.getOrNull()?.takeIf(File::exists)
    }

    suspend fun prepareScope(context: Context, selected: String?) {
        val scope = selected?.takeIf(LinuxWorkspaceDisk::isPath) ?: LinuxWorkspaceDisk.ROOT
        withContext(Dispatchers.IO) {
            val directory = file(context, scope)
            check(directory.isDirectory || directory.mkdirs()) { "无法准备 Linux 目录视图" }
        }
        val available = LinuxWorkspaceDisk.entries(context)
        val tree = LinuxWorkspaceDisk.resolve(scope, ConversationWorkspace.IMPORTED_ASSET_PATH)
        if (available.any { it.path == tree && it.directory }) copyDirectoryFromDisk(context, tree)
        if (available.any { it.path == "$scope$MANIFEST_SUFFIX" } &&
            !WebAppProjectWorkspace.manifestFile(file(context, scope)).isFile
        ) copyDirectoryFromDisk(context, scope)
    }

    suspend fun save(context: Context, project: File) {
        val target = requireNotNull(toDiskPath(context, project)) { "项目不属于 Linux 工作区" }
        require(target != LinuxWorkspaceDisk.ROOT)
        val archive = withContext(Dispatchers.IO) { zip(project) }
        LinuxWorkspaceDisk.replaceTree(context, target, archive)
    }

    suspend fun install(context: Context, target: String, project: File) {
        val archive = withContext(Dispatchers.IO) { zip(project) }
        LinuxWorkspaceDisk.replaceTree(context, target, archive, replace = false)
    }

    private suspend fun copyDirectoryFromDisk(context: Context, path: String, target: File = file(context, path)) {
        val zip = checkNotNull(LinuxWorkspaceDisk.request(context, "zip", path).requireSuccess().output)
        withContext(Dispatchers.IO) {
            val parent = checkNotNull(target.parentFile)
            check(parent.isDirectory || parent.mkdirs())
            val scratch = Files.createTempDirectory(parent.toPath(), ".linux-view-").toFile()
            try {
                ZipInputStream(zip.inputStream()).use { stream ->
                    var total = 0L
                    var count = 0
                    val buffer = ByteArray(8192)
                    while (true) {
                        val entry = stream.nextEntry ?: break
                        require(++count <= 4096) { "项目条目过多" }
                        val destination = safeTarget(scratch, entry.name.trimEnd('/'))
                        if (entry.isDirectory) {
                            check(destination.isDirectory || destination.mkdirs())
                        } else {
                            destination.parentFile?.mkdirs()
                            destination.outputStream().use { output ->
                                while (true) {
                                    val read = stream.read(buffer)
                                    if (read < 0) break
                                    total += read
                                    require(total <= LinuxWorkspaceDisk.MAX_PROJECT_BYTES) { "项目超过 32 MiB" }
                                    output.write(buffer, 0, read)
                                }
                            }
                        }
                    }
                }
                // This directory is a regenerable Android view of the disk.
                if (target.exists()) check(target.deleteRecursively())
                check(scratch.renameTo(target))
            } finally {
                if (scratch.exists()) scratch.deleteRecursively()
            }
        }
    }

    private fun zip(directory: File): ByteArray {
        val output = ByteArrayOutputStream()
        var bytes = 0L
        ZipOutputStream(output).use { zip ->
            var count = 0
            directory.walkTopDown().drop(1).forEach { file ->
                require(++count <= 4096 && !Files.isSymbolicLink(file.toPath()))
                val path = file.relativeTo(directory).invariantSeparatorsPath
                if (file.isDirectory) {
                    zip.putNextEntry(ZipEntry("$path/"))
                } else {
                    bytes += file.length()
                    require(bytes <= LinuxWorkspaceDisk.MAX_PROJECT_BYTES) { "项目超过 32 MiB" }
                    zip.putNextEntry(ZipEntry(path))
                    file.inputStream().use { it.copyTo(zip) }
                }
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun safeTarget(root: File, path: String): File {
        if (path == ".") return root.canonicalFile
        LinuxWorkspaceDisk.resolve(LinuxWorkspaceDisk.ROOT, path)
        return File(root, path).canonicalFile.also {
            require(it.toPath().startsWith(root.canonicalFile.toPath())) { "无效的 Linux 项目路径" }
        }
    }
}
