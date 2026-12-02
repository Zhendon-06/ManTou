package com.hfad.mantou.utils.project

/**
 * Separates a streamed chat reply from its first workspace action. Anything after the action
 * belongs to a model round that has not received a tool result yet.
 */
internal class WorkspaceChatReply {
    private val response = StringBuilder()
    private var offset = 0
    private var actionStart = -1
    private var actionTag = ""
    private var codeDelimiter = ""
    private var fenced = false
    private var lineStart = 0
    private var quotedLine = false

    private val hasAction: Boolean get() = actionStart >= 0

    fun append(chunk: String, done: Boolean = false): String {
        response.append(chunk)
        if (hasAction) return ""
        val visibleStart = offset
        while (offset < response.length) {
            val char = response[offset]
            val atLineStart = offset - lineStart <= 3 &&
                (lineStart until offset).all { response[it] == ' ' }
            when {
                char == '\n' -> {
                    lineStart = ++offset
                    quotedLine = false
                }
                atLineStart && (char == '>' || char == '\t' || offset - lineStart == 3 && char == ' ') -> {
                    quotedLine = true
                    offset++
                }
                !quotedLine && (char == '`' || atLineStart && char == '~') -> {
                    var end = offset + 1
                    while (end < response.length && response[end] == char) end++
                    if (end == response.length && !done) break
                    val delimiter = response.substring(offset, end)
                    when {
                        fenced && atLineStart && delimiter.startsWith(codeDelimiter) -> {
                            val newline = response.indexOf("\n", end)
                            if (newline == -1 && !done) break
                            val lineEnd = if (newline == -1) response.length else newline
                            if ((end until lineEnd).all { response[it].isWhitespace() }) {
                                codeDelimiter = ""
                                fenced = false
                                quotedLine = true
                            }
                        }
                        codeDelimiter.isEmpty() && atLineStart && delimiter.length >= 3 -> {
                            codeDelimiter = delimiter
                            fenced = true
                        }
                        !fenced && char == '`' -> {
                            if (codeDelimiter.isEmpty()) codeDelimiter = delimiter
                            else if (delimiter == codeDelimiter) codeDelimiter = ""
                        }
                    }
                    offset = end
                }
                !quotedLine && codeDelimiter.isEmpty() && char == '\\' -> {
                    if (offset + 1 == response.length && !done) break
                    offset += if (response.getOrNull(offset + 1) in listOf('<', '`', '\\')) 2 else 1
                }
                !quotedLine && codeDelimiter.isEmpty() && char == '<' -> {
                    val tag = tags.firstOrNull { response.startsWith(it, offset) }
                    if (tag != null) {
                        actionStart = offset
                        actionTag = tag
                        break
                    }
                    if (!done && tags.any { it.startsWith(response.substring(offset)) }) break
                    offset++
                }
                else -> offset++
            }
        }
        return response.substring(visibleStart, offset)
    }

    fun action(): String? {
        if (!hasAction) return null
        val end = if (actionTag in selfClosing) {
            // Stop at the first closing bracket, even if the tag is malformed.
            response.indexOf(">", actionStart).let { if (it < 0) -1 else it + 1 }
        } else {
            val closingTag = "</${actionTag.substring(1, actionTag.length - 1)}>"
            response.indexOf(closingTag, actionStart + actionTag.length)
                .let { if (it < 0) -1 else it + closingTag.length }
        }
        return response.substring(actionStart, if (end == -1) response.length else end)
    }

    companion object {
        private val selfClosing = setOf("<mantou-list ", "<mantou-read ", "<mantou-export-chat-pdf/")
        private val tags = selfClosing + setOf("<mantou-write ", "<mantou-patch ", "<mantou-run-linux>")
    }
}
