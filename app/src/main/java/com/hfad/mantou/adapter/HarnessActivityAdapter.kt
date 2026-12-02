package com.hfad.mantou.adapter

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.hfad.mantou.R
import com.hfad.mantou.data.GenerateTaskState
import com.hfad.mantou.databinding.ItemChatHarnessActivityBinding
import com.hfad.mantou.databinding.ItemChatHarnessEventBinding

internal data class HarnessTextSizes(
    val bodySp: Float,
    val eventSp: Float,
    val diagnosticsSp: Float
)

internal object HarnessTextSizePolicy {
    fun resolve(configuredSp: Float): HarnessTextSizes {
        val bodySp = configuredSp.coerceIn(12f, 22f)
        return HarnessTextSizes(
            bodySp = bodySp,
            eventSp = (bodySp - 1f).coerceAtLeast(12f),
            diagnosticsSp = (bodySp - 2f).coerceAtLeast(10f)
        )
    }
}

internal class HarnessActivityRenderer(
    private val onEventExpandedChanged: ((GenerateTaskState.HarnessEvent, Boolean) -> Unit)? = null
) {

    private var expansionSessionId: Long? = null
    private val expandedEventKeys = mutableSetOf<String>()
    private var eventGroupCollapsed = false

    fun createViewHolder(parent: ViewGroup): HarnessActivityViewHolder {
        val binding = ItemChatHarnessActivityBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return HarnessActivityViewHolder(binding)
    }

    inner class HarnessActivityViewHolder(
        private val binding: ItemChatHarnessActivityBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var renderedSessionId: Long? = null
        private var renderedEventCount = 0

        fun bind(
            state: GenerateTaskState,
            primaryColor: Int,
            secondaryColor: Int,
            mutedColor: Int,
            textSizeSp: Float
        ) {
            val textSizes = HarnessTextSizePolicy.resolve(textSizeSp)
            binding.tvHarnessLead.textSize = textSizes.bodySp
            binding.tvHarnessResult.textSize = textSizes.bodySp
            binding.tvHarnessLead.setTextColor(primaryColor)
            binding.tvHarnessResult.setTextColor(primaryColor)
            val group = binding.harnessEventContainer
            val rows = group.rows
            if (expansionSessionId != state.sessionId) {
                expansionSessionId = state.sessionId
                expandedEventKeys.clear()
                eventGroupCollapsed = false
            }
            if (renderedSessionId != state.sessionId) {
                group.resetScroll()
            }
            val events = state.visibleHarnessEvents()
            val activeEvent = state.activeHarnessEvent()
            if (renderedSessionId == state.sessionId && events.size < renderedEventCount) {
                expandedEventKeys.clear()
            }
            val isNewEvent = renderedSessionId == state.sessionId && events.size > renderedEventCount
            group.isVisible = events.isNotEmpty()
            if (events.isEmpty()) {
                binding.tvHarnessLead.text = leadText(null)
                binding.tvHarnessResult.text = resultText(state)
                binding.tvHarnessResult.visibility = if (binding.tvHarnessResult.text.isNullOrBlank()) {
                    View.GONE
                } else {
                    View.VISIBLE
                }
                rows.removeAllViews()
                binding.root.contentDescription = "代码生成流程，正在准备"
                renderedSessionId = state.sessionId
                renderedEventCount = 0
                return
            }
            binding.tvHarnessLead.text = leadText(events.firstOrNull())
            binding.tvHarnessResult.text = resultText(state)
            binding.tvHarnessResult.visibility = if (binding.tvHarnessResult.text.isNullOrBlank()) {
                View.GONE
            } else {
                View.VISIBLE
            }
            rows.removeAllViews()

            events.forEachIndexed { index, event ->
                val eventBinding = ItemChatHarnessEventBinding.inflate(
                    LayoutInflater.from(binding.root.context),
                    rows,
                    false
                )
                bindEvent(
                    eventBinding,
                    event,
                    secondaryColor,
                    mutedColor,
                    textSizes,
                    isActive = event === activeEvent
                )
                rows.addView(eventBinding.root)
                if (isNewEvent && index == events.lastIndex) {
                    eventBinding.root.alpha = 0f
                    eventBinding.root.translationY = dp(6f)
                    eventBinding.root.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(180L)
                        .start()
                }
            }
            group.bind(mutedColor, textSizes.bodySp, eventGroupCollapsed) { eventGroupCollapsed = it }

            val latestEvent = events.last()
            val latestIteration = maxOf(state.harnessIteration, latestEvent.iteration, 1)
            binding.root.contentDescription =
                "代码生成流程，第${latestIteration}轮，当前${stageLabel(latestEvent.stage)}，${latestEvent.message}"
            renderedSessionId = state.sessionId
            renderedEventCount = events.size
        }

        private fun bindEvent(
            eventBinding: ItemChatHarnessEventBinding,
            event: GenerateTaskState.HarnessEvent,
            secondaryColor: Int,
            mutedColor: Int,
            textSizes: HarnessTextSizes,
            isActive: Boolean
        ) {
            val context = eventBinding.root.context
            val key = eventKey(event)
            val stateColor = when (event.outcome) {
                GenerateTaskState.Outcome.FAILED -> ContextCompat.getColor(context, R.color.mt_error)
                GenerateTaskState.Outcome.RETRYING, GenerateTaskState.Outcome.WARNING -> ContextCompat.getColor(context, R.color.mt_primary_dark)
                else -> mutedColor
            }

            eventBinding.tvHarnessEventText.text = event.message
            eventBinding.tvHarnessEventText.textSize = textSizes.eventSp
            eventBinding.tvHarnessEventText.setTextColor(stateColor)
            eventBinding.progressHarnessEvent.visibility = if (isActive) View.VISIBLE else View.GONE
            eventBinding.ivHarnessEventState.visibility = if (isActive) View.GONE else View.VISIBLE
            eventBinding.ivHarnessEventState.setImageResource(
                when (event.outcome) {
                    GenerateTaskState.Outcome.FAILED, GenerateTaskState.Outcome.WARNING -> R.drawable.ic_harness_error
                    GenerateTaskState.Outcome.RETRYING -> R.drawable.ic_harness_retry
                    else -> R.drawable.ic_execution_command
                }
            )
            eventBinding.ivHarnessEventState.imageTintList = ColorStateList.valueOf(stateColor)
            eventBinding.progressHarnessEvent.indeterminateTintList = ColorStateList.valueOf(mutedColor)
            eventBinding.ivHarnessEventExpand.imageTintList = ColorStateList.valueOf(mutedColor)

            eventBinding.tvHarnessEventDiagnostics.text = buildString {
                append(stageLabel(event.stage))
                operationLabel(event.operation)?.let { append(" · ").append(it) }
                if (event.iteration > 0) append(" · 第 ${event.iteration} 轮")
                event.diagnostics.map(String::trim).filter(String::isNotEmpty).distinct().forEach {
                    append('\n').append(it)
                }
            }
            eventBinding.tvHarnessEventDiagnostics.textSize = textSizes.diagnosticsSp
            eventBinding.tvHarnessEventDiagnostics.setTextColor(secondaryColor)
            eventBinding.harnessEventHeader.contentDescription = event.message

            fun showDetails(expanded: Boolean) {
                val visibility = if (expanded) View.VISIBLE else View.GONE
                eventBinding.tvHarnessEventText.maxLines = if (expanded) Int.MAX_VALUE else 1
                eventBinding.tvHarnessEventDiagnostics.visibility = visibility
                eventBinding.ivHarnessEventExpand.visibility = visibility
                ViewCompat.setStateDescription(eventBinding.harnessEventHeader, if (expanded) "已展开" else "已收起")
            }

            showDetails(key in expandedEventKeys)
            eventBinding.harnessEventHeader.setOnClickListener {
                val expanded = eventBinding.tvHarnessEventDiagnostics.visibility != View.VISIBLE
                if (expanded) {
                    expandedEventKeys += key
                } else {
                    expandedEventKeys -= key
                }
                showDetails(expanded)
                onEventExpandedChanged?.invoke(event, expanded)
            }
        }

        private fun dp(value: Float): Float {
            return value * binding.root.resources.displayMetrics.density
        }
    }

    private fun eventKey(event: GenerateTaskState.HarnessEvent): String {
        return "${event.timestamp}:${event.iteration}:${event.stage}:${event.operation}:" +
            "${event.outcome}:${event.message}"
    }

    private fun leadText(firstEvent: GenerateTaskState.HarnessEvent?): String {
        return if (firstEvent?.iteration.orZero() > 1) {
            "我会根据上一轮的诊断继续修改代码，并重新执行构建、运行检查和测试。"
        } else {
            "我会先整理需求，再生成代码并按当前验收策略检查。"
        }
    }

    private fun resultText(state: GenerateTaskState): String {
        val latest = state.harnessEvents.lastOrNull() ?: return ""
        if (state.harnessEvents.any { it.operation == "SHALLOW_ACCEPTANCE" }) {
            if (state.phase == GenerateTaskState.Phase.COMPLETED) return state.status
            if (latest.stage == GenerateTaskState.Stage.DELIVER &&
                latest.outcome != GenerateTaskState.Outcome.FAILED
            ) return latest.message
        }
        val selfTestBypassed = state.harnessEvents.any {
            it.operation == "SELF_TEST_BYPASS"
        }
        return when {
            state.phase == GenerateTaskState.Phase.COMPLETED ||
                (latest.stage == GenerateTaskState.Stage.DELIVER &&
                    latest.outcome == GenerateTaskState.Outcome.PASSED) -> {
                if (selfTestBypassed) {
                    "代码已经通过构建、WebView 运行检查和测试集；自测未通过但已按非阻塞策略放行。"
                } else {
                    "代码已经通过构建、WebView 检查、自测和测试集，可以交付。"
                }
            }
            state.phase == GenerateTaskState.Phase.ERROR -> {
                "流程已停止：${state.status}"
            }
            latest.outcome == GenerateTaskState.Outcome.FAILED -> {
                "检查发现问题，诊断会返回给模型继续修复。"
            }
            latest.outcome == GenerateTaskState.Outcome.RETRYING -> {
                "正在根据诊断继续修改；完成后会重新构建并运行测试。"
            }
            else -> ""
        }
    }

    private fun stageLabel(stage: GenerateTaskState.Stage): String {
        return when (stage) {
            GenerateTaskState.Stage.INPUT -> "输入过滤"
            GenerateTaskState.Stage.PROMPT -> "系统提示词"
            GenerateTaskState.Stage.MODEL -> "模型编排"
            GenerateTaskState.Stage.TOOL -> "编辑文件"
            GenerateTaskState.Stage.BUILD -> "构建"
            GenerateTaskState.Stage.INSPECT -> "WebView 检查"
            GenerateTaskState.Stage.SELF_TEST -> "自测"
            GenerateTaskState.Stage.TEST -> "测试集"
            GenerateTaskState.Stage.DELIVER -> "交付"
        }
    }

    private fun operationLabel(operation: String?): String? {
        return when (operation) {
            "DEVELOPMENT_BUILD" -> "开发构建"
            "FINAL_BUILD" -> "交付前构建"
            "RUNTIME" -> "运行检查"
            "SELF_TEST" -> "应用自测"
            "TEST_SUITE" -> "多样例测试集"
            "SHALLOW_ACCEPTANCE" -> "浅验收"
            "SELF_TEST_BYPASS" -> "自测放行"
            "INITIAL" -> "首次生成"
            "TOOL_FOLLOW_UP" -> "工具结果回传"
            "REPAIR" -> "诊断修复"
            "read_file" -> "读取文件"
            "write_file" -> "写入文件"
            "list_files" -> "列出文件"
            "delete_file" -> "删除文件"
            else -> null
        }
    }

    private fun Int?.orZero(): Int = this ?: 0

}
