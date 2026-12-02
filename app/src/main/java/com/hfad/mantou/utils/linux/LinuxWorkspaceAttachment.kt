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
}
