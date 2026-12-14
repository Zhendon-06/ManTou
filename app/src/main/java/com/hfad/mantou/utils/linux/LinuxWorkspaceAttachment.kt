package com.hfad.mantou.utils.linux

import android.net.Uri

internal object LinuxWorkspaceAttachment {
    private const val SCHEME = "mantou-linux"
    private const val AUTHORITY = "file"

    fun markdown(path: String): String {
        val label = path.substringAfterLast('/').replace("[", "\\[").replace("]", "\\]")
        val uri = Uri.Builder().scheme(SCHEME).authority(AUTHORITY).path(path).build()
        return "[$label]($uri)"
    }

    fun pathFromLink(link: String): String? {
        val uri = Uri.parse(link)
        if (uri.scheme != SCHEME || uri.authority != AUTHORITY) return null
        val path = uri.path?.takeIf { it.startsWith("${LinuxWorkspaceDisk.ROOT}/") } ?: return null
        return runCatching { LinuxWorkspaceDisk.relative(path) }.getOrNull()?.let { path }
    }

    data class MessageParts(val text: String, val paths: List<String>)

    fun splitMessage(content: String): MessageParts {
        val linkPrefix = "](mantou-linux://file/"
        if (linkPrefix !in content) return MessageParts(content, emptyList())

        // Final assistant messages append one canonical attachment link per paragraph.
        val paths = mutableListOf<String>()
        var end = content.length
        while (end > 0) {
            val separator = content.lastIndexOf("\n\n", end - 1)
            val paragraph = content.substring(if (separator < 0) 0 else separator + 2, end)
            val destination = paragraph.lastIndexOf(linkPrefix)
            if (!paragraph.startsWith('[') || destination < 0 || !paragraph.endsWith(')')) break
            val path = pathFromLink(paragraph.substring(destination + 2, paragraph.lastIndex)) ?: break
            if ('\n' in paragraph || paragraph != markdown(path)) break
            paths.add(path)
            end = separator.coerceAtLeast(0)
        }
        if (paths.isEmpty()) return MessageParts(content, emptyList())
        return MessageParts(content.substring(0, end), paths.asReversed().distinct())
    }
}
