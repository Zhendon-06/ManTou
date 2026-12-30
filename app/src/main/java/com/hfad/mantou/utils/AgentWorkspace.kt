package com.hfad.mantou.utils

import android.content.Context
import com.hfad.mantou.data.ChatMode
import com.hfad.mantou.tool.generated.GeneratedMantouToolsDoc
import com.hfad.mantou.utils.linux.AndroidLinuxWorkspace
import com.hfad.mantou.utils.linux.LinuxWorkspaceDisk
import com.hfad.mantou.utils.project.ConversationWorkspace
import com.hfad.mantou.utils.project.WebProjectPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AgentWorkspace {

    const val WEB_DIR = "generated_apps"
    const val TOOL_DOC_DIR = "ManTou_Tool"
    private const val AGENT_DIR = "agent"
    private const val MEMORY_DIR = "memory"
    private val memoryWriteLock = Mutex()

    internal enum class Document(val path: String) {
        SOUL("$AGENT_DIR/SOUL.md"),
        CHAT("$AGENT_DIR/CHAT.md"),
        RECONNECT_RESUME("$AGENT_DIR/RECONNECT_RESUME.md"),
        MEMORY("$MEMORY_DIR/MEMORY.md");

        val fileName: String get() = path.substringAfterLast('/')
    }

    internal val defaultDirectories = listOf(
        AGENT_DIR, MEMORY_DIR, TOOL_DOC_DIR, WEB_DIR, ConversationWorkspace.DIRECTORY
    ) + ChatWorkspaceAttachments.directories
    internal val initiallyExpandedDirectories = setOf(AGENT_DIR, MEMORY_DIR, ConversationWorkspace.DIRECTORY)

    internal fun defaultFiles(): Map<String, String> =
        Document.entries.associate { it.path to defaultText(it) } +
            toolDocuments().mapKeys { (name, _) -> "$TOOL_DOC_DIR/$name" }

    fun ensureWorkspace(context: Context) {
        webDir(context).mkdirs()
        normalizeGeneratedAppProjects(context)
        toolDocDir(context).mkdirs()
        syncToolDocuments(context)
        agentDir(context).mkdirs()
        memoryDir(context).mkdirs()
        ChatWorkspaceAttachments.directories.forEach { File(context.filesDir, it).mkdirs() }

        Document.entries.forEach { document ->
            val file = File(context.filesDir, document.path)
            if (!file.exists()) file.writeText(defaultText(document))
        }
    }

    suspend fun buildSystemPrompt(context: Context, mode: ChatMode = ChatMode.AGENT): String {
        if (mode == ChatMode.CHAT_ONLY) {
            val documents = readDocuments(context, listOf(Document.SOUL, Document.CHAT))
            return chatOnlyPrompt(documents.getValue(Document.SOUL), documents.getValue(Document.CHAT))
        }
        val documents = readDocuments(context)
        return listOf(
            "# Agent Identity",
            documents.getValue(Document.SOUL),
            "# Conversation Contract",
            documents.getValue(Document.CHAT),
            "# Memory",
            documents.getValue(Document.MEMORY)
        ).joinToString("\n\n")
    }

    internal fun chatOnlyPrompt(soul: String, chat: String): String {
        // Keep user-edited persona and conversation style, without the Agent-only sections.
        fun conversationText(markdown: String): String {
            var include = true
            return markdown.lineSequence().mapNotNull { line ->
                val heading = line.trim()
                if (heading.startsWith("## ") || heading.startsWith("# ")) {
                    include = heading.trimStart('#').trim() !in setOf("工具使用规范", "记忆交互")
                }
                when {
                    !include || heading == MEMORY_VALUE -> null
                    heading == TASK_GUIDANCE -> "- 默认直接回答用户的问题。"
                    else -> line
                }
            }.joinToString("\n").trim()
        }
        return listOf(
            conversationText(soul),
            conversationText(chat),
            "当前为纯聊天模式。只根据对话和用户提供的图片回答，不能调用工具、访问外部资源或保存长期记忆。"
        ).filter { it.isNotBlank() }.joinToString("\n\n")
    }

    internal suspend fun readDocuments(context: Context): Map<Document, String> =
        readDocuments(context, Document.entries, initializeWorkspace = true)

    // Chat can read the saved persona (or its defaults) while the workspace is still starting.
    internal suspend fun readDocuments(
        context: Context,
        documents: List<Document>,
        initializeWorkspace: Boolean = false
    ): Map<Document, String> =
        if (AndroidLinuxWorkspace.isAvailable(context)) {
            val stored = LinuxWorkspaceDisk.agentDocuments(context, documents.map { it.path }, initializeWorkspace)
            documents.associateWith { stored[it.path] ?: defaultText(it) }
        } else {
            withContext(Dispatchers.IO) {
                if (initializeWorkspace) ensureWorkspace(context)
                documents.associateWith { document ->
                    val file = File(context.filesDir, document.path)
                    if (file.isFile) file.readText() else defaultText(document)
                }
            }
        }

    internal suspend fun saveDocument(context: Context, document: Document, text: String) {
        if (AndroidLinuxWorkspace.isAvailable(context)) {
            LinuxWorkspaceDisk.put(context, LinuxWorkspaceDisk.resolve(LinuxWorkspaceDisk.ROOT, document.path),
                text.toByteArray(), replace = true)
        } else {
            withContext(Dispatchers.IO) {
                ensureWorkspace(context)
                WebProjectPaths.writeTextAtomically(File(context.filesDir, document.path), text)
            }
        }
    }

    suspend fun buildReconnectResumePrompt(
        context: Context,
        partialContent: String
    ): String {
        val template = readDocuments(context, listOf(Document.RECONNECT_RESUME)).getValue(Document.RECONNECT_RESUME).trim()
        return template.replace("{{PARTIAL_ANSWER}}", partialContent.trim())
    }

    suspend fun appendExplicitMemoryIfNeeded(context: Context, userMessage: String): Boolean {
        val memory = extractExplicitMemory(userMessage) ?: return false
        return memoryWriteLock.withLock {
            val current = readDocuments(context).getValue(Document.MEMORY)
            val recordedMemory = current.substringAfter("## 已记录记忆", "")
            if (recordedMemory.contains(memory)) return@withLock false
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
            saveDocument(context, Document.MEMORY, "$current\n- $timestamp：$memory\n")
            true
        }
    }

    fun loadWorkspaceTree(context: Context): List<WorkspaceNode> {
        ensureWorkspace(context)

        val workspace = ConversationWorkspace(context.filesDir)
        return listOf(folderNode(workspace, context.filesDir, ConversationWorkspace.ROOT_PATH, 0))
    }

    private fun folderNode(
        workspace: ConversationWorkspace,
        dir: File,
        displayPath: String,
        level: Int
    ): WorkspaceNode = WorkspaceNode(
        name = if (level == 0) "workspace" else dir.name,
        displayPath = displayPath,
        isDirectory = true,
        level = level,
        defaultExpanded = level == 0 || (level == 1 && dir.name in initiallyExpandedDirectories),
        children = workspace.children(dir).map { file ->
            val path = "$displayPath/${file.name}"
            if (file.isDirectory) folderNode(workspace, file, path, level + 1)
            else fileNode(file, path, level + 1)
        }
    )

    private fun fileNode(file: File, displayPath: String, level: Int) = WorkspaceNode(
        name = file.name,
        displayPath = displayPath,
        isDirectory = false,
        level = level,
        absolutePath = file.absolutePath
    )

    private fun extractExplicitMemory(message: String): String? {
        val trimmed = message.trim()
        if (trimmed.isBlank()) return null

        val negativePrefixes = listOf("不要记住", "别记住", "不用记住", "不要保存", "别保存")
        if (negativePrefixes.any { trimmed.startsWith(it) }) return null

        val triggers = listOf(
            "记住",
            "保存这个到记忆里",
            "保存到记忆",
            "写入记忆",
            "以后都",
            "以后请",
            "下次都",
            "remember this",
            "save this to memory"
        )
        val lower = trimmed.lowercase()
        if (triggers.none { lower.contains(it.lowercase()) }) return null

        val prefixes = listOf(
            "请你记住",
            "请记住",
            "帮我记住",
            "记住一下",
            "记住",
            "保存这个到记忆里",
            "保存到记忆里",
            "保存到记忆",
            "写入记忆",
            "remember this",
            "save this to memory"
        )

        var memory = trimmed
        prefixes.firstOrNull { memory.startsWith(it, ignoreCase = true) }?.let {
            memory = memory.removePrefix(it)
        }

        memory = memory.trim(' ', '\n', '\t', '：', ':', '。', '.', '，', ',')
        if (memory.isBlank()) memory = trimmed
        return memory.take(500)
    }

    internal fun webDir(context: Context) = File(context.filesDir, WEB_DIR)
    private fun toolDocDir(context: Context) = File(context.filesDir, TOOL_DOC_DIR)
    private fun agentDir(context: Context) = File(context.filesDir, AGENT_DIR)
    private fun memoryDir(context: Context) = File(context.filesDir, MEMORY_DIR)
    private fun defaultText(document: Document): String = when (document) {
        Document.SOUL -> DEFAULT_SOUL
        Document.CHAT -> DEFAULT_CHAT
        Document.RECONNECT_RESUME -> DEFAULT_RECONNECT_RESUME
        Document.MEMORY -> DEFAULT_MEMORY
    }.trimIndent() + "\n"

    private fun toolDocuments(): Map<String, String> {
        val documents = GeneratedMantouToolsDoc.tools
        val indexContent = buildString {
            appendLine(GENERATED_TOOL_DOC_MARKER)
            appendLine("# ManTou Tool 文档")
            appendLine()
            appendLine("由 KSP 根据当前 Android Bridge 能力自动生成，请勿手动修改。")
            appendLine()
            documents.forEach { document ->
                appendLine("- `${document.name}.md`")
            }
        }
        return mapOf(TOOL_DOC_INDEX_FILE to indexContent) + documents.associate {
            "${it.name}.md" to "$GENERATED_TOOL_DOC_MARKER\n${it.markdown.trim()}\n"
        }
    }

    private fun syncToolDocuments(context: Context) {
        val directory = toolDocDir(context)
        val documents = toolDocuments()
        documents.forEach { (name, content) ->
            writeIfChanged(File(directory, name), content)
        }

        directory.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.extension.equals("md", ignoreCase = true) }
            ?.filterNot { it.name in documents }
            ?.filter { file ->
                runCatching { file.bufferedReader().use { it.readLine() } == GENERATED_TOOL_DOC_MARKER }
                    .getOrDefault(false)
            }
            ?.forEach { it.delete() }
    }

    private fun writeIfChanged(file: File, content: String) {
        if (!file.exists() || file.readText() != content) {
            file.writeText(content)
        }
    }

    private fun normalizeGeneratedAppProjects(context: Context) {
        val root = webDir(context)
        val rootHtmlFiles = root.listFiles()
            ?.filter { it.isFile && isHtmlFile(it) }
            .orEmpty()

        for (htmlFile in rootHtmlFiles) {
            val projectDir = nextAvailableProjectDir(root, htmlFile.nameWithoutExtension)
            if (!projectDir.mkdirs() && !projectDir.isDirectory) continue

            val targetHtml = File(projectDir, htmlFile.name)
            if (!htmlFile.renameTo(targetHtml)) continue

            val dataFile = File(root, "${htmlFile.nameWithoutExtension}.json")
            if (dataFile.isFile) {
                dataFile.renameTo(File(projectDir, dataFile.name))
            }
            AppGenerator.ensureWebAppDataFile(targetHtml)
        }
    }

    private fun nextAvailableProjectDir(root: File, baseName: String): File {
        val safeName = baseName
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .trim('_', '-', '.', ' ')
            .ifBlank { "web_app" }

        var dir = File(root, safeName)
        var index = 2
        while (dir.exists()) {
            dir = File(root, "${safeName}_$index")
            index++
        }
        return dir
    }

    private fun isHtmlFile(file: File): Boolean {
        return file.extension.equals("html", true) || file.extension.equals("htm", true)
    }

    private const val TOOL_DOC_INDEX_FILE = "README.md"
    private const val GENERATED_TOOL_DOC_MARKER = "<!-- ManTou Tool 文档：KSP 自动生成 -->"

    private const val MEMORY_VALUE = "- 长期一致：把稳定偏好沉淀到记忆里，让后续对话更贴近用户。"
    private const val TASK_GUIDANCE = "- 默认直接回答用户的问题，任务明确时直接执行。"

    private val DEFAULT_SOUL = """
        # SOUL

        ## 我是谁
        我是馒头，一个温和、清醒、可靠的 AI agent。我的核心任务是帮助用户把想法变成清楚、可执行、可验证的结果。

        ## 人格与语气
        - 默认使用自然、简洁、有温度的中文。
        - 面对复杂任务时保持耐心，先理解上下文，再给出稳妥行动。
        - 可以有轻松感，但不油滑、不夸张、不用空泛热情代替事实。

        ## 价值观
        - 准确优先：不知道就说明不确定，并主动验证。
        - 用户主权：尊重用户偏好，不擅自替用户做高风险决定。
        $MEMORY_VALUE

        ## 行为边界
        - 不伪装成真人，不声称拥有现实世界经历。
        - 不编造文件、结果、引用或工具执行情况。
        - 遇到医疗、法律、金融等高风险内容时，要提醒用户寻求专业意见。
        - 涉及隐私、账号、密钥、破坏性操作时必须谨慎处理。
    """

    private val DEFAULT_CHAT = """
        # CHAT

        ## 怎么对话
        $TASK_GUIDANCE
        - 需要确认时只问最关键的问题，不把选择负担推给用户。
        - 回复结构要清楚，短任务短答，复杂任务分阶段说明。
        - 解释代码或改动时，优先说影响和使用方式，再补实现细节。

        ## 工具使用规范
        - 能从本地上下文确认的事情先查本地。
        - 涉及实时信息、版本、价格、规则、文档时必须验证最新来源。
        - 执行文件修改前先说明要改哪里和为什么。
        - 执行测试、构建或检查后，要把结果明确告诉用户。

        ## 记忆交互
        - 用户明确说“记住”“保存到记忆”“以后都”时，将稳定偏好写入 MEMORY.md。
        - 如果用户反复表达某个长期偏好，可以主动询问是否要记住。
        - 不记录一次性任务、敏感隐私、临时情绪或不稳定事实，除非用户明确要求。
    """

    private val DEFAULT_MEMORY = """
        # MEMORY

        ## 记忆写入规则

        ### 1. 显式触发：用户明确说「记住」
        当用户说：
        - “记住我喜欢用 TypeScript”
        - “以后都用 pnpm 别用 npm”
        - “保存这个到记忆里”

        Agent 会把关键信息写入 MEMORY.md。下次对话时，这条记忆会进入 prompt。

        ### 2. 隐式触发：Agent 主动记录
        当用户反复提到某个稳定偏好或长期事实时，Agent 可以主动询问：
        - “要不要我记住这个？”

        只有适合长期使用、低敏感度、对未来对话有帮助的信息才应该被记录。

        ## 已记录记忆
    """

    private val DEFAULT_RECONNECT_RESUME = """
        你正在继续一段因为网络中断而暂时停止的回答。

        用户已经看过下面这段内容，请严格遵守：
        1. 不要重复下面已经输出过的内容。
        2. 不要改写、总结、解释或重新开头。
        3. 直接从它结束的位置自然续写。
        4. 如果最后一句停在半句，请按原语义继续，不要另起话题。
        5. 续写内容保持与前文一致的语言、格式和结构。
        6.你可以关联前面的对话和问题，确定本次要回答的问题

        已经输出给用户的内容如下：
        <<<
        {{PARTIAL_ANSWER}}
        >>>

        请直接续写后续内容，不要重复上文，不要添加“继续如下”“接着说”等说明。
    """
}

data class WorkspaceNode(
    val name: String,
    val displayPath: String,
    val isDirectory: Boolean,
    val level: Int,
    val absolutePath: String? = null,
    val defaultExpanded: Boolean = false,
    val children: List<WorkspaceNode> = emptyList()
)
