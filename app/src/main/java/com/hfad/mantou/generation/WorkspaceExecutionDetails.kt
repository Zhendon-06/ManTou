package com.hfad.mantou.generation

import com.google.gson.JsonParser
import com.hfad.mantou.utils.harness.HarnessToolCall
import com.hfad.mantou.utils.linux.LinuxWorkspaceJob
import com.hfad.mantou.utils.linux.RUN_LINUX_TOOL
import com.hfad.mantou.utils.project.WebProjectFileTool
import com.hfad.mantou.utils.project.WorkspaceFileActionProtocol

internal object WorkspaceExecutionDetails {
    fun title(name: String): String = when (name) {
        RUN_LINUX_TOOL -> "运行 Linux 脚本"
        WebProjectFileTool.TOOL_READ_FILE -> "读取文件"
        WebProjectFileTool.TOOL_LIST_FILES -> "列出目录"
        WebProjectFileTool.TOOL_WRITE_FILE -> "写入文件"
        WorkspaceFileActionProtocol.PATCH_FILE -> "应用文件补丁"
        WorkspaceFileActionProtocol.EXPORT_CHAT_PDF -> "在 Linux 中生成对话 PDF"
        else -> name
    }

    fun arguments(tool: HarnessToolCall, scope: String): String = buildString {
        append("工作目录：").append(scope)
        if (tool.name == RUN_LINUX_TOOL) {
            val job = LinuxWorkspaceJob.parse(tool.arguments.getValue(WebProjectFileTool.ARG_CONTENT))
            append("\n语言：").append(if (job.language == "python") "Python" else "Shell")
            append("\n脚本长度：").append(job.script.lineSequence().count()).append(" 行")
            job.output?.let { append("\n产物：").append(it) }
        } else {
            tool.arguments[WebProjectFileTool.ARG_PATH]?.let { append("\n路径：").append(it) }
            tool.arguments[WorkspaceFileActionProtocol.START_LINE]?.let {
                append("\n读取范围：第 ").append(it).append(" 行起 · ")
                    .append(tool.arguments[WorkspaceFileActionProtocol.LINE_COUNT]).append(" 行")
            }
        }
    }

    fun result(tool: HarnessToolCall, summary: String, artifact: String?): String {
        if (tool.name == WorkspaceFileActionProtocol.EXPORT_CHAT_PDF) return summary
        val json = runCatching { JsonParser.parseString(summary).asJsonObject }.getOrNull()
            ?: return artifact?.let { "产物：$it" } ?: "已返回结果"
        return when (tool.name) {
            RUN_LINUX_TOOL -> buildString {
                append("退出码：").append(json.get("exitCode")?.asInt ?: 0)
                artifact?.let { append("\n已验证文件：").append(it) }
                json.get("log")?.asString?.takeIf(String::isNotBlank)?.let { append("\n输出：\n").append(it) }
            }
            WebProjectFileTool.TOOL_LIST_FILES -> {
                val entries = json.getAsJsonArray("entries")
                val total = json.get("total")?.asInt ?: entries?.size() ?: 0
                "找到 $total 项" + entries?.take(12).orEmpty().joinToString("\n", prefix = "\n") { item ->
                    if (item.isJsonPrimitive) item.asString else item.toString()
                }.trimEnd()
            }
            WebProjectFileTool.TOOL_READ_FILE -> buildString {
                val text = json.get("content")?.asString.orEmpty()
                append("已读取 ").append(if (text.isEmpty()) 0 else text.lineSequence().count()).append(" 行")
                json.get("sha256")?.asString?.let { append("\nSHA-256：").append(it) }
                json.get("nextStartLine")?.takeUnless { it.isJsonNull }?.let {
                    append("\n可从第 ").append(it.asInt).append(" 行继续读取")
                }
            }
            WorkspaceFileActionProtocol.PATCH_FILE -> "补丁已应用"
            WebProjectFileTool.TOOL_WRITE_FILE -> artifact?.let { "已写入：$it" } ?: "文件已写入"
            else -> "已返回结果"
        }
    }
}
