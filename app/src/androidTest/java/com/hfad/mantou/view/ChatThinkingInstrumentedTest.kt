package com.hfad.mantou.view

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hfad.mantou.R
import com.hfad.mantou.adapter.ChatExecutionRenderer
import com.hfad.mantou.data.ChatExecutionDetails
import com.hfad.mantou.data.ExecutionStep
import com.hfad.mantou.databinding.ItemChatAssistantBinding
import com.hfad.mantou.databinding.ItemChatExecutionRowBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatThinkingInstrumentedTest {
    @Test
    fun onlyChatThinkingExpandsAndUserChoiceSurvivesRebinding() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_ManTou)
            val overrides = mutableMapOf<Pair<Long, Long>, Boolean>()
            val step = ExecutionStep(1, ExecutionStep.Kind.TASK, "接收消息", ExecutionStep.Status.COMPLETED)
            val chat = ChatExecutionDetails(17, listOf(step), "", chatOnly = true)

            fun holder(): Pair<ItemChatAssistantBinding, ChatExecutionRenderer> {
                val binding = ItemChatAssistantBinding.inflate(LayoutInflater.from(context))
                return binding to ChatExecutionRenderer(binding, overrides, mutableMapOf())
            }
            fun ChatExecutionRenderer.render(details: ChatExecutionDetails) = bind(details, 1, 2, 16f)
            fun ItemChatAssistantBinding.thinking() =
                ItemChatExecutionRowBinding.bind(executionPanel.getChildAt(1))

            val (first, renderer) = holder()
            renderer.render(chat)
            assertEquals(1, first.executionPanel.childCount)
            renderer.render(chat.copy(modelText = "片段一"))
            assertTrue(first.thinking().sectionDetails.isVisible)
            assertEquals("片段一", first.thinking().sectionDetails.text.toString())
            assertFalse(first.executionPanel.getChildAt(0).findViewById<View>(R.id.sectionDetails).isVisible)
            first.thinking().sectionHeader.performClick()
            val updated = chat.copy(modelText = "片段一、片段二")
            renderer.render(updated)
            assertFalse(first.thinking().sectionDetails.isVisible)

            val (next, rebound) = holder()
            rebound.render(updated)
            assertFalse(next.thinking().sectionDetails.isVisible)
            next.thinking().sectionHeader.performClick()
            assertEquals(updated.modelText, next.thinking().sectionDetails.text.toString())
            next.thinking().sectionHeader.performClick()
            rebound.render(updated.copy(turnId = 18))
            assertTrue(next.thinking().sectionDetails.isVisible)

            val agent = updated.copy(turnId = 19, chatOnly = false, steps = emptyList())
            rebound.render(agent)
            val panel = next.executionPanel
            assertEquals("模型思考", panel.findViewById<TextView>(R.id.sectionTitle).text.toString())
            assertFalse(panel.findViewById<View>(R.id.sectionDetails).isVisible)
            panel.findViewById<View>(R.id.sectionHeader).performClick()
            rebound.render(agent.copy(modelText = "更新"))
            assertTrue(panel.findViewById<View>(R.id.sectionDetails).isVisible)
        }
    }
}
