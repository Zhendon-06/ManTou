package com.hfad.mantou.view

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import androidx.drawerlayout.widget.DrawerLayout
import com.hfad.mantou.R
import kotlin.math.roundToInt

/** 保留 DrawerLayout 的手势和返回行为，让主页面随历史面板一起平移。 */
class HistoryDrawerLayout(context: Context, attrs: AttributeSet) : DrawerLayout(context, attrs) {
    private lateinit var page: View
    private lateinit var history: View
    private val density = resources.displayMetrics.density
    private val veil = ColorDrawable(Color.WHITE).apply { alpha = 0 }
    private var radius = 0f

    override fun onFinishInflate() {
        super.onFinishInflate()
        page = findViewById(R.id.main)
        history = findViewById(R.id.drawerMenu)
        drawerElevation = 0f
        setScrimColor(Color.TRANSPARENT)
        page.foreground = veil
        page.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        addDrawerListener(object : SimpleDrawerListener() {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) {
                updatePage(slideOffset)
            }

            override fun onDrawerOpened(drawerView: View) = updateGestureArea()
            override fun onDrawerClosed(drawerView: View) = updateGestureArea()
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        history.layoutParams.width = minOf(width * 0.75f, 400 * density).roundToInt()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (changed) updateGestureArea()
        // 恢复已打开的抽屉、横竖屏切换时不一定有滑动回调。
        if (history.width == 0) return
        val exposed = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - history.left else history.right
        updatePage((exposed.toFloat() / history.width).coerceIn(0f, 1f))
    }

    // 仅在起始边中段留出拉开抽屉的区域，其余边缘仍可使用系统返回手势。
    private fun updateGestureArea() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val edge = (20 * density).roundToInt()
        val start = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - edge else 0
        val halfHeight = minOf(height / 4, (90 * density).roundToInt())
        systemGestureExclusionRects = if (isDrawerOpen(history)) emptyList() else {
            listOf(Rect(start, height / 2 - halfHeight, start + edge, height / 2 + halfHeight))
        }
    }

    private fun updatePage(progress: Float) {
        val direction = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1 else 1
        page.translationX = direction * history.width * progress
        page.elevation = 8 * density * progress
        radius = 56 * density * progress
        page.clipToOutline = progress > 0f
        page.invalidateOutline()
        veil.alpha = (200 * progress).roundToInt()
    }
}
