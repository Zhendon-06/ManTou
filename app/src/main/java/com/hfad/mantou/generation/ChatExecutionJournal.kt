package com.hfad.mantou.generation

import com.hfad.mantou.data.ChatExecutionDetails
import com.hfad.mantou.data.ChatMode
import com.hfad.mantou.data.ExecutionStep
import com.hfad.mantou.data.ExecutionStep.Kind
import com.hfad.mantou.data.ExecutionStep.Status
import com.hfad.mantou.data.logging.ApiLogRedactor
import com.hfad.mantou.data.logging.HarnessTraceEvent
import com.hfad.mantou.data.logging.HarnessTraceStatus
import com.hfad.mantou.data.logging.elapsedMillisSince

internal class ChatExecutionJournal(private val mode: ChatMode = ChatMode.AGENT) {
    private val steps = linkedMapOf<Long, ExecutionStep>()
    private val startedAt = mutableMapOf<Long, Long>()
    private val activeTraceTools = mutableMapOf<String, Long>()
    private val modelText = StringBuilder()
    private var nextId = 0L
    private var nextModelLabel: String? = null
    private var modelPreviewLimited = false
    private val modelAttempts = mutableMapOf<Pair<String, String?>, Int>()

    @Synchronized
    fun startModelRequest(
        operation: String,
        target: String?,
        title: String,
        model: String,
        outputLimit: Int
    ): Long {
        val key = operation to target
        val attempt = (modelAttempts[key] ?: 0) + 1
        modelAttempts[key] = attempt
        return start(title, buildString {
            appendLine("模型：$model")
            appendLine("阶段：$operation · 第 $attempt 次")
            target?.let { appendLine("目标：$it") }
            append("请求输出上限：$outputLimit token")
        }, Kind.MODEL_REQUEST)
    }

    @Synchronized
    fun record(title: String, detail: String = "", status: Status = Status.COMPLETED, kind: Kind = Kind.TASK) {
        insert(kind, title, status, detail)
    }

    @Synchronized
    fun recordNarration(content: String) {
        if (content.isBlank()) return
        val id = ++nextId
        steps[id] = ExecutionStep(
            id,
            Kind.NARRATION,
            "",
            Status.COMPLETED,
            ApiLogRedactor.redactBody(content.trim()).take(MAX_MODEL_TEXT)
        )
    }

    @Synchronized
    fun start(title: String, detail: String = "", kind: Kind = Kind.TASK): Long =
        insert(kind, title, Status.RUNNING, detail).also { startedAt[it] = System.nanoTime() }

    @Synchronized
    fun finish(id: Long, status: Status, detail: String = "") {
        val step = steps[id] ?: return
        if (step.status != Status.RUNNING) return
        steps[id] = step.copy(
            status = status,
            detail = safeDetail(listOf(step.detail, detail).filter(String::isNotBlank).joinToString("\n")),
            durationMs = startedAt.remove(id)?.let(::elapsedMillisSince)
        )
    }

    @Synchronized
    fun trace(event: HarnessTraceEvent) {
        val kind = if (event.component == "TOOL") Kind.TOOL else Kind.TASK
        val status = when (event.status) {
            HarnessTraceStatus.STARTED -> Status.RUNNING
            HarnessTraceStatus.PROGRESS, HarnessTraceStatus.SUCCEEDED -> Status.COMPLETED
            HarnessTraceStatus.FAILED -> Status.FAILED
            HarnessTraceStatus.CANCELLED -> Status.STOPPED
        }
        val detail = buildString {
            event.iteration?.takeIf { it > 0 }?.let { append("第 ").append(it).append(" 轮") }
            if (kind == Kind.TOOL) {
                if (isNotEmpty()) appendLine()
                append("工具：").append(WorkspaceExecutionDetails.title(event.operation))
            }
            for ((key, value) in event.details) {
                val label = traceLabels[key] ?: continue
                if (value.isBlank()) continue
                if (isNotEmpty()) appendLine()
                append(label).append("：").append(value)
            }
        }
        // Keep begin/end for the same actual tool invocation together.
        if (kind == Kind.TOOL) {
            val key = event.runId + "/" + (event.details["call_id"] ?: "${event.operation}/${event.iteration}/${event.details["path"]}")
            if (status == Status.RUNNING) {
                activeTraceTools[key] = start(WorkspaceExecutionDetails.title(event.operation), detail, kind)
                return
            }
            val active = activeTraceTools.remove(key)
            if (active != null) {
                finish(active, status, listOf(event.message, detail).filter(String::isNotBlank).joinToString("\n"))
                return
            }
        }
        // Trace records are instantaneous observations. Only explicitly matched tool calls stay active.
        insert(kind, event.message, if (status == Status.RUNNING) Status.COMPLETED else status, detail, event.durationMs)
    }

    @Synchronized
    fun nextModelSegment(label: String) {
        nextModelLabel = label
    }

    @Synchronized
    fun appendModelText(delta: String) {
        if (delta.isEmpty()) return
        val segmentHeading = nextModelLabel?.let {
            (if (modelText.isEmpty()) "" else "\n\n") + "【$it】\n"
        }.orEmpty()
        nextModelLabel = null
        val capacity = MAX_MODEL_TEXT - modelText.length
        modelPreviewLimited = modelPreviewLimited || segmentHeading.length + delta.length > capacity
        modelText.append(segmentHeading.take(capacity))
        val start = modelText.length
        modelText.append(delta.take(MAX_MODEL_TEXT - start))
    }

    @Synchronized
    fun snapshot(turnId: Long?, final: Boolean = false): ChatExecutionDetails? {
        if (turnId == null || steps.isEmpty() && modelText.isEmpty()) return null
        return ChatExecutionDetails(
            turnId,
            steps.values.map { step ->
                if (final && step.status == Status.RUNNING) step.copy(status = Status.STOPPED) else step
            },
            ApiLogRedactor.redactBody(modelText.toString()).let {
                if (modelPreviewLimited) "$it\n\n[思考预览已折叠，生成结果见执行步骤]" else it
            },
            chatOnly = mode == ChatMode.CHAT_ONLY
        )
    }

    private fun insert(kind: Kind, title: String, status: Status, detail: String, durationMs: Long? = null): Long {
        val id = ++nextId
        steps[id] = ExecutionStep(id, kind, safeDetail(title), status, safeDetail(detail), durationMs)
        val isRequest = kind == Kind.MODEL_REQUEST
        val limit = if (isRequest) MAX_REQUEST_STEPS else MAX_STEPS
        val matching = steps.values.filter { it.kind != Kind.NARRATION && (it.kind == Kind.MODEL_REQUEST) == isRequest }
        if (matching.size > limit) {
            val oldest = matching.first().id
            steps.remove(oldest)
            startedAt.remove(oldest)
            activeTraceTools.values.removeAll { it == oldest }
        }
        return id
    }

    private fun safeDetail(text: String): String = ApiLogRedactor.redactBody(text.trim()).let {
        if (it.length > 1400) it.take(1400) + "\n[较长的内容已截断]" else it
    }

    private companion object {
        const val MAX_STEPS = 120
        const val MAX_REQUEST_STEPS = 256
        const val MAX_MODEL_TEXT = 16_000
        val traceLabels = mapOf(
            "tool" to "工具", "tool_name" to "工具", "path" to "文件", "relative_path" to "相对路径",
            "target_path" to "目标文件", "stage" to "阶段", "file_count" to "涉及文件数",
            "diagnostic_count" to "诊断条数", "exit_code" to "退出码", "test_count" to "测试数",
            "changed_files" to "变更文件", "artifact" to "产物", "write_chars" to "写入字符数",
            "output_chars" to "返回字符数"
        )
    }
}
