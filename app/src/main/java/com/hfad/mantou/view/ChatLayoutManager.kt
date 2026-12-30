package com.hfad.mantou.view

import android.content.Context
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Keep a growing last row aligned before the frame is drawn, even if it is taller than the screen. */
internal class ChatLayoutManager(
    context: Context,
    private val canFollow: () -> Boolean
) : LinearLayoutManager(context) {
    private var followPending = false
    var dragVersion = 0L
        private set

    fun onUserDrag() {
        followPending = false
        dragVersion++
    }

    fun isNearBottom(tolerance: Int): Boolean {
        if (itemCount == 0 || followPending) return true
        // Scrollbar range is estimated from visible row heights and varies as rows are recycled.
        val last = findViewByPosition(itemCount - 1) ?: return false
        return getDecoratedBottom(last) <= height - paddingBottom + tolerance
    }

    fun followNextLayout() {
        if (itemCount == 0 || followPending) return
        followPending = true
        requestLayout()
    }

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        val follow = followPending && !state.isPreLayout && state.itemCount > 0 && canFollow()
        if (!state.isPreLayout) followPending = false
        val lastIndex = state.itemCount - 1
        if (follow && findViewByPosition(lastIndex) == null) {
            // Opening a long conversation or appending a new row outside the viewport.
            scrollToPositionWithOffset(lastIndex, 0)
        }
        super.onLayoutChildren(recycler, state)
        if (!follow) return
        val last = findViewByPosition(lastIndex) ?: return
        val overflow = getDecoratedBottom(last) - (height - paddingBottom)
        if (overflow > 0) scrollVerticallyBy(overflow, recycler, state)
    }
}
