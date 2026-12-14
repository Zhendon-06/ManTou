package com.hfad.mantou.utils

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.hfad.mantou.utils.linux.LinuxWorkspaceDisk
import com.hfad.mantou.utils.project.ConversationWorkspace
import com.hfad.mantou.utils.project.WebProjectPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.util.Locale

data class ChatInputAttachment(val uri: Uri, val displayName: String, val isImage: Boolean)

internal object ChatWorkspaceAttachments {
    const val IMAGE_DIRECTORY = "image"
    const val FILE_DIRECTORY = "file"
    val directories = listOf(IMAGE_DIRECTORY, FILE_DIRECTORY)

    private val archiveLock = Mutex()
    private val imageExtensions = setOf("avif", "heic", "heif", "ico", "svg", "tif", "tiff", "dng", "jxl")
    private val unsafeFilenameChars = Regex("[\\p{Cc}\\\\/:*?\"<>|`]+")

    fun describe(context: Context, uri: Uri, knownImage: Boolean = false): ChatInputAttachment {
        val resolver = context.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()?.takeIf(String::isNotBlank)
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank)
            ?: "attachment"
        val mimeType = runCatching { resolver.getType(uri) }.getOrNull()
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val extensionMime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
        val isImage = knownImage || mimeType?.startsWith("image/", ignoreCase = true) == true ||
            extensionMime?.startsWith("image/") == true || extension in imageExtensions
        return ChatInputAttachment(uri, name, isImage)
    }

    suspend fun save(context: Context, attachment: ChatInputAttachment, persistentLinux: Boolean): String =
        withContext(Dispatchers.IO) {
            val directory = if (attachment.isImage) IMAGE_DIRECTORY else FILE_DIRECTORY
            val name = attachment.displayName.replace(unsafeFilenameChars, "_").trim(' ', '.')
            val stem = name.substringBeforeLast('.', name).take(55).trimEnd { it.isHighSurrogate() }
                .ifBlank { "attachment" }
            val extension = name.substringAfterLast('.', "").takeIf { it.length in 1..20 }
            archiveLock.withLock {
                val root = if (persistentLinux) LinuxWorkspaceDisk.ROOT else ConversationWorkspace.ROOT_PATH
                val parent = "$root/$directory"
                val localDir = if (persistentLinux) null else WebProjectPaths.resolve(context.filesDir, directory)
                val existing = if (localDir != null) {
                    localDir.list().orEmpty().toSet()
                } else {
                    LinuxWorkspaceDisk.entries(context).mapNotNull { entry ->
                        entry.path.takeIf { it.substringBeforeLast('/') == parent }?.substringAfterLast('/')
                    }.toSet()
                }
                val filename = generateSequence(1) { it + 1 }.map { version ->
                    val suffix = if (version == 1) "" else "_$version"
                    if (extension == null) "$stem$suffix" else "$stem$suffix.$extension"
                }.first { it !in existing && it != "lost+found" }
                val path = "$parent/$filename"
                checkNotNull(context.contentResolver.openInputStream(attachment.uri)) {
                    "无法读取文件"
                }.use { input ->
                    if (localDir == null) {
                        LinuxWorkspaceDisk.put(context, path, LinuxWorkspaceDisk.readBounded(input))
                    } else {
                        val target = WebProjectPaths.resolve(localDir, filename)
                        Files.createDirectories(localDir.toPath())
                        val temporary = Files.createTempFile(localDir.toPath(), ".attachment-", ".tmp")
                        try {
                            Files.copy(input, temporary, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                            Files.move(temporary, target.toPath())
                        } finally {
                            Files.deleteIfExists(temporary)
                        }
                    }
                }
                path
            }
        }
}
