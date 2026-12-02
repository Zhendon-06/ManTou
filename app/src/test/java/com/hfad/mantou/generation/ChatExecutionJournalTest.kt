package com.hfad.mantou.generation

import com.hfad.mantou.data.ChatExecutionDetails
import com.hfad.mantou.data.ExecutionStep.Kind
import com.hfad.mantou.data.ExecutionStep.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExecutionJournalTest {
    @Test
    fun narrationStaysBetweenToolStepsAfterReload() {
        val journal = ChatExecutionJournal()
        journal.record("已读取文件", kind = Kind.TOOL)
        journal.recordNarration("  我会更新 **index.html**。\n")
        journal.recordNarration("   ")
        val edit = journal.start("写入文件", kind = Kind.TOOL)
        journal.finish(edit, Status.COMPLETED)

        val saved = ChatExecutionDetails.decode(ChatExecutionDetails.encode(journal.snapshot(turnId = 9)))!!

        assertEquals(listOf(Kind.TOOL, Kind.NARRATION, Kind.TOOL), saved.steps.map { it.kind })
        assertEquals("我会更新 **index.html**。", saved.steps[1].detail)
        assertEquals(Status.COMPLETED, saved.steps.last().status)
    }

    @Test
    fun requestOutcomesAreSavedSeparatelyFromTheThinkingPreviewLimit() {
        val journal = ChatExecutionJournal()
        val plan = journal.startModelRequest("harness.plan.structure", null, "规划项目", "test", 8192)
        journal.finish(plan, Status.FAILED, "结束原因：length")
        val file = journal.startModelRequest("harness.initial", "index.html", "生成项目文件", "test", 8192)
        journal.nextModelSegment("生成项目文件 · index.html")
        journal.appendModelText("x".repeat(20_000))
        journal.finish(file, Status.COMPLETED, "结束原因：stop")
        repeat(140) { journal.record("验证细节 $it") }

        val saved = ChatExecutionDetails.decode(ChatExecutionDetails.encode(journal.snapshot(turnId = 5)))!!
        val requests = saved.steps.filter { it.kind == Kind.MODEL_REQUEST }

        assertEquals(listOf(Status.FAILED, Status.COMPLETED), requests.map { it.status })
        assertTrue(requests.first().detail.contains("length"))
        assertTrue(requests.last().detail.contains("index.html"))
        assertTrue(saved.modelText.contains("思考预览已折叠"))
        assertFalse(saved.modelText.contains("响应已截断"))
    }
}
