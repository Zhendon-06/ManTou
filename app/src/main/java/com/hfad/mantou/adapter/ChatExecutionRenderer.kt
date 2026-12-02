package com.hfad.mantou.adapter

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.hfad.mantou.R
import com.hfad.mantou.data.ChatExecutionDetails
import com.hfad.mantou.data.ExecutionStep
import com.hfad.mantou.data.ExecutionStep.Kind
import com.hfad.mantou.data.ExecutionStep.Status
import com.hfad.mantou.databinding.ItemChatAssistantBinding
import com.hfad.mantou.databinding.ItemChatExecutionSectionBinding
import java.text.NumberFormat

internal class ChatExecutionRenderer(
    private val binding: ItemChatAssistantBinding,
    private val collapsed: MutableMap<Long, MutableSet<Section>>
) {
    enum class Section { TASKS, THINKING, TOOLS }

    private val seconds = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    private var details: ChatExecutionDetails? = null
    private var streaming = false
    private var primary = 0
    private var secondary = 0
    private var sizeSp = 0f

    fun bind(details: ChatExecutionDetails?, streaming: Boolean, primary: Int, secondary: Int, sizeSp: Float) {
        if (this.details == details && this.streaming == streaming && this.primary == primary &&
            this.secondary == secondary && this.sizeSp == sizeSp
        ) return
        this.details = details
        this.streaming = streaming
        this.primary = primary
        this.secondary = secondary
        this.sizeSp = sizeSp
        render()
    }

    private fun render() {
        val details = details
        binding.executionPanel.isVisible = details != null
        if (details == null) return
        val tasks = details.steps.filter { it.kind != Kind.TOOL }
        val tools = details.steps.filter { it.kind == Kind.TOOL }
        bindSection(binding.executionTasks, details.turnId, Section.TASKS, "任务执行 · ${tasks.size} 步") {
            formatSteps(tasks)
        }
        bindSection(binding.executionThinking, details.turnId, Section.THINKING, "模型思考") {
            details.modelText.ifBlank {
                if (streaming) "等待模型返回可展示的思考内容…" else "本轮模型没有返回可展示的思考内容。"
            }
        }
        bindSection(binding.executionTools, details.turnId, Section.TOOLS, "工具调用 · ${tools.size} 次") {
            if (tools.isEmpty()) {
                if (streaming) "暂未调用工具。" else "本轮未调用工具。"
            } else formatSteps(tools)
        }
    }

    private fun bindSection(
        ui: ItemChatExecutionSectionBinding,
        turnId: Long,
        section: Section,
        title: String,
        body: () -> CharSequence
    ) {
        ui.sectionTitle.text = title
        ui.sectionTitle.textSize = (sizeSp - 2f).coerceAtLeast(13f)
        ui.sectionTitle.setTextColor(primary)
        ui.sectionChevron.imageTintList = ColorStateList.valueOf(secondary)
        ui.sectionHeader.contentDescription = title
        ui.sectionDetails.textSize = (sizeSp - 3f).coerceAtLeast(12f)
        ui.sectionDetails.setTextColor(secondary)
        val expanded = collapsed[turnId]?.contains(section) != true
        ui.sectionDetails.isVisible = expanded
        if (expanded) {
            val text = body()
            if (ui.sectionDetails.text.toString() != text.toString()) ui.sectionDetails.text = text
        }
        ui.sectionChevron.setImageResource(if (expanded) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)
        ViewCompat.setStateDescription(ui.sectionHeader, if (expanded) "已展开" else "已收起")
        ui.sectionHeader.setOnClickListener {
            if (expanded) {
                collapsed.getOrPut(turnId, ::mutableSetOf).add(section)
            } else {
                collapsed[turnId]?.let {
                    it.remove(section)
                    if (it.isEmpty()) collapsed.remove(turnId)
                }
            }
            bindSection(ui, turnId, section, title, body)
        }
    }

    private fun formatSteps(steps: List<ExecutionStep>): CharSequence = SpannableStringBuilder().apply {
        steps.forEachIndexed { index, step ->
            if (index != 0) append("\n\n")
            val start = length
            append(step.title).append(" · ").append(
                when (step.status) {
                    Status.RUNNING -> "进行中"
                    Status.COMPLETED -> "完成"
                    Status.FAILED -> "失败"
                    Status.RETRYING -> "重试"
                    Status.STOPPED -> "中止"
                }
            )
            step.durationMs?.let {
                append(" · ").append(if (it < 1000) "${it} 毫秒" else "${seconds.format(it / 1000.0)} 秒")
            }
            setSpan(StyleSpan(Typeface.BOLD), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (step.status == Status.FAILED) {
                setSpan(
                    ForegroundColorSpan(binding.root.context.getColor(R.color.mt_error)),
                    start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            if (step.detail.isNotBlank()) append("\n").append(step.detail)
        }
    }
}
