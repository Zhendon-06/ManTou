package com.hfad.mantou.adapter

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.hfad.mantou.R
import com.hfad.mantou.data.ChatExecutionDetails
import com.hfad.mantou.data.ExecutionStep.Kind
import com.hfad.mantou.data.ExecutionStep.Status
import com.hfad.mantou.databinding.ItemChatAssistantBinding
import com.hfad.mantou.databinding.ItemChatExecutionRowBinding
import com.hfad.mantou.view.ExecutionCallGroup
import com.hfad.mantou.view.markdown.MarkdownTextView
import java.text.NumberFormat

internal class ChatExecutionRenderer(
    private val binding: ItemChatAssistantBinding,
    private val rowOverrides: MutableMap<Pair<Long, Long>, Boolean>,
    private val collapsedGroups: MutableMap<Long, MutableSet<Long>>
) {
    private val panel = binding.executionPanel
    private val inflater = LayoutInflater.from(panel.context)
    private val seconds = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    private var details: ChatExecutionDetails? = null
    private var primary = 0
    private var muted = 0
    private var sizeSp = 0f

    fun bind(details: ChatExecutionDetails?, primary: Int, muted: Int, sizeSp: Float) {
        if (this.details == details && this.primary == primary && this.muted == muted && this.sizeSp == sizeSp) return
        if (this.details?.turnId != details?.turnId) panel.removeAllViews()
        this.details = details
        this.primary = primary
        this.muted = muted
        this.sizeSp = sizeSp

        var index = 0
        var groupId = -1L
        var group: ExecutionCallGroup? = null
        var rowIndex = 0

        fun finishGroup(turnId: Long) {
            val current = group ?: return
            val rows = current.rows
            if (rows.childCount > rowIndex) rows.removeViews(rowIndex, rows.childCount - rowIndex)
            val id = groupId
            current.bind(muted, sizeSp, collapsedGroups[turnId]?.contains(id) == true) { collapsed ->
                if (collapsed) {
                    collapsedGroups.getOrPut(turnId, ::mutableSetOf).add(id)
                } else {
                    collapsedGroups[turnId]?.let {
                        it.remove(id)
                        if (it.isEmpty()) collapsedGroups.remove(turnId)
                    }
                }
            }
            group = null
            rowIndex = 0
        }

        fun addRow(turnId: Long, id: Long, title: String, body: String, failed: Boolean = false) {
            val current = group ?: (rowAt(panel, index++, groupId) {
                ExecutionCallGroup(panel.context)
            } as ExecutionCallGroup).also { group = it }
            bindRow(current.rows, rowIndex++, turnId, id, title, body, failed)
        }

        details?.steps?.forEach { step ->
            if (step.kind == Kind.NARRATION) {
                finishGroup(details.turnId)
                val view = rowAt(panel, index++, step.id) {
                    MarkdownTextView(panel.context).apply {
                        val density = resources.displayMetrics.density
                        setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
                        setLineSpacing(4 * density, 1.04f)
                    }
                } as MarkdownTextView
                view.textSize = sizeSp
                view.setTextColor(primary)
                view.renderMarkdown(step.detail)
                groupId = -step.id - 1L
            } else {
                val status = when (step.status) {
                    Status.RUNNING -> "进行中"
                    Status.COMPLETED -> "已完成"
                    Status.FAILED -> "失败"
                    Status.RETRYING -> "重试"
                    Status.STOPPED -> "已中止"
                }
                val title = if (step.status == Status.COMPLETED) step.title else "${step.title} · $status"
                val body = buildString {
                    append(status)
                    step.durationMs?.let {
                        append(" · ").append(if (it < 1000) "${it} 毫秒" else "${seconds.format(it / 1000.0)} 秒")
                    }
                    if (step.detail.isNotBlank()) append('\n').append(step.detail)
                }
                addRow(details.turnId, step.id, title, body, failed = step.status == Status.FAILED)
            }
        }
        if (details != null) {
            val hasThinking = details.modelText.isNotBlank()
            if (hasThinking && !details.chatOnly) {
                addRow(details.turnId, THINKING_ROW_ID, "模型思考", details.modelText)
            }
            finishGroup(details.turnId)
            if (hasThinking && details.chatOnly) {
                // Keep streaming text in the chat viewport, outside the height-limited tool list.
                bindRow(
                    panel, index++, details.turnId, THINKING_ROW_ID, "模型思考", details.modelText,
                    failed = false, expandedByDefault = true
                )
            }
        }
        if (panel.childCount > index) panel.removeViews(index, panel.childCount - index)
        panel.isVisible = index > 0
    }

    private fun rowAt(parent: LinearLayout, index: Int, id: Long, create: () -> View): View {
        val current = parent.getChildAt(index)
        if (current?.tag == id) return current
        if (current != null) parent.removeViewAt(index)
        return create().also {
            it.tag = id
            parent.addView(it, index)
        }
    }

    private fun bindRow(
        parent: LinearLayout,
        index: Int,
        turnId: Long,
        id: Long,
        title: String,
        body: String,
        failed: Boolean,
        expandedByDefault: Boolean = false
    ) {
        val row = rowAt(parent, index, id) { ItemChatExecutionRowBinding.inflate(inflater, parent, false).root }
        val ui = ItemChatExecutionRowBinding.bind(row)
        val color = if (failed) panel.context.getColor(R.color.mt_error) else muted
        if (ui.sectionTitle.text != title) ui.sectionTitle.text = title
        ui.sectionTitle.textSize = (sizeSp - 1f).coerceAtLeast(12f)
        ui.sectionTitle.setTextColor(color)
        ui.sectionIcon.imageTintList = ColorStateList.valueOf(color)
        ui.sectionChevron.imageTintList = ColorStateList.valueOf(muted)
        ui.sectionHeader.contentDescription = title
        ui.sectionDetails.textSize = (sizeSp - 2f).coerceAtLeast(12f)
        ui.sectionDetails.setTextColor(primary)

        fun showDetails(expanded: Boolean) {
            ui.sectionTitle.maxLines = if (expanded) Int.MAX_VALUE else 1
            ui.sectionDetails.isVisible = expanded
            ui.sectionChevron.isVisible = expanded
            if (expanded && ui.sectionDetails.text != body) ui.sectionDetails.text = body
            ViewCompat.setStateDescription(ui.sectionHeader, if (expanded) "已展开" else "已收起")
        }
        val key = turnId to id
        showDetails(rowOverrides[key] ?: expandedByDefault)
        ui.sectionHeader.setOnClickListener {
            val expanded = !ui.sectionDetails.isVisible
            if (expanded == expandedByDefault) rowOverrides.remove(key)
            else rowOverrides[key] = expanded
            showDetails(expanded)
        }
    }

    private companion object {
        const val THINKING_ROW_ID = 0L
    }
}
