package com.hfad.mantou.view

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatLayoutManagerInstrumentedTest {
    @Test
    fun growingReplyStaysAtBottomInTheSameLayoutUnlessReadingOrSelecting() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            var selecting = false
            val manager = ChatLayoutManager(context) { !selecting }
            val heights = mutableListOf(65, 100)
            val rows = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = heights.size
                override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
                    object : RecyclerView.ViewHolder(View(context)) {}
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    holder.itemView.layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, heights[position]
                    )
                }
            }
            val list = RecyclerView(context).apply {
                layoutManager = manager
                adapter = rows
                itemAnimator = null
                clipToPadding = false
                setPadding(0, 20, 0, 80)
            }

            fun layout() {
                list.measure(
                    View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY)
                )
                list.layout(0, 0, 400, 600)
            }
            fun last() = requireNotNull(manager.findViewByPosition(heights.lastIndex))
            fun update(height: Int) {
                heights[heights.lastIndex] = height
                rows.notifyItemChanged(heights.lastIndex, "content")
                manager.followNextLayout()
                layout()
            }

            manager.followNextLayout()
            layout()
            assertEquals(185, last().bottom) // A short conversation remains top aligned.
            for (height in listOf(440, 480, 480, 560, 1300, 1310, 1270, 1870)) {
                update(height)
                assertEquals("height=$height", 520, last().bottom)
                assertTrue(manager.isNearBottom(0))
            }
            list.scrollBy(0, -150)
            assertFalse(manager.isNearBottom(8))
            val top = last().top
            manager.followNextLayout()
            manager.onUserDrag()
            layout()
            assertEquals(top, last().top)
            selecting = true
            update(1980)
            assertEquals(top, last().top)
            selecting = false
            val start = heights.size
            repeat(22) { heights.add(70 + it * 6) }
            rows.notifyItemRangeInserted(start, heights.size - start)
            manager.followNextLayout()
            layout()
            assertEquals(520, last().bottom)
        }
    }
}
