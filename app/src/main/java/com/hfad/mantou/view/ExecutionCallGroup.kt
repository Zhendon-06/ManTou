package com.hfad.mantou.view

import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import com.hfad.mantou.R
import com.hfad.mantou.databinding.ItemChatExecutionGroupBinding
import kotlin.math.abs

internal class ExecutionCallGroup @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {
    private val binding = ItemChatExecutionGroupBinding.inflate(LayoutInflater.from(context), this, true)
    val rows: LinearLayout get() = binding.executionRows

    fun bind(color: Int, sizeSp: Float, collapsed: Boolean, onCollapsedChanged: (Boolean) -> Unit) {
        val canCollapse = rows.childCount > VISIBLE_EXECUTION_ROWS
        binding.groupHeader.isVisible = canCollapse
        binding.groupGuide.isVisible = canCollapse
        binding.groupTitle.text = context.getString(R.string.execution_call_count, rows.childCount)
        binding.groupTitle.textSize = (sizeSp - 1f).coerceAtLeast(12f)
        binding.groupTitle.setTextColor(color)
        val tint = ColorStateList.valueOf(color)
        binding.groupIcon.imageTintList = tint
        binding.groupChevron.imageTintList = tint

        fun showRows(expanded: Boolean) {
            binding.groupContent.isVisible = expanded
            binding.groupChevron.setImageResource(if (expanded) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)
            ViewCompat.setStateDescription(
                binding.groupHeader,
                context.getString(if (expanded) R.string.execution_calls_expanded else R.string.execution_calls_collapsed)
            )
        }

        showRows(!canCollapse || !collapsed)
        binding.groupHeader.setOnClickListener {
            val collapse = binding.groupContent.isVisible
            showRows(!collapse)
            onCollapsedChanged(collapse)
        }
    }

    fun resetScroll() = binding.executionScroll.scrollTo(0, 0)
}

internal class ExecutionRowsScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : NestedScrollView(context, attrs) {
    private val maxHeight = VISIBLE_EXECUTION_ROWS * resources.getDimensionPixelSize(R.dimen.execution_call_row_height)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var initialY = 0f
    private var lastY = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            maxHeight
        } else {
            minOf(maxHeight, MeasureSpec.getSize(heightMeasureSpec))
        }
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                initialY = event.y
                lastY = event.y
                if (canScrollVertically(-1) || canScrollVertically(1)) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val direction = (lastY - event.y).compareTo(0f)
                if (direction != 0 && abs(event.y - initialY) > touchSlop && !canScrollVertically(direction)) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                lastY = event.y
            }
        }
        return super.dispatchTouchEvent(event)
    }
}

private const val VISIBLE_EXECUTION_ROWS = 6
