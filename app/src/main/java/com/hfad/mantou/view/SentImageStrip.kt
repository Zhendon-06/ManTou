package com.hfad.mantou.view

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.hfad.mantou.R
import com.hfad.mantou.view.dialog.ImagePreviewDialog
import com.hfad.mantou.view.dialog.dialogDp
import com.hfad.mantou.view.dialog.dialogShape
import kotlin.math.abs

/** A single row of sent photos, sized to fit up to three whole thumbnails in the message bubble. */
class SentImageStrip(context: Context, attrs: AttributeSet?) : RecyclerView(context, attrs) {
    private val gap = context.dialogDp(6)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var paths = emptyList<String>()

    fun showImages(images: List<String>) {
        if (images == paths) return
        stopScroll()
        paths = images
        isVisible = images.isNotEmpty()
        if (adapter == null) {
            layoutManager = LinearLayoutManager(context, HORIZONTAL, false)
            itemAnimator = null
            adapter = Photos()
        } else {
            adapter?.notifyDataSetChanged()
        }
        if (isVisible) scrollToPosition(0)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val columns = paths.size.coerceIn(1, 3)
        val gaps = gap * (columns - 1)
        val maxSide = context.dialogDp(if (columns == 2) 124 else 100)
        val available = resolveSize(maxSide * columns + gaps, widthSpec)
        val side = ((available - gaps) / columns).coerceAtLeast(1)
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(side * columns + gaps, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)
        )
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // The outer ViewPager2 also scrolls horizontally. Give vertical drags back to the chat.
        if (paths.size > 3) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = abs(event.y - downY)
                    if (dy > slop && dy > abs(event.x - downX)) {
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private class Photo(val thumbnail: ImageView) : ViewHolder(thumbnail)

    private inner class Photos : Adapter<Photo>() {
        override fun getItemCount() = paths.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Photo {
            val view = object : AppCompatImageView(parent.context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val side = MeasureSpec.getSize(heightMeasureSpec)
                    setMeasuredDimension(side, side)
                }
            }
            view.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
            view.background = context.dialogShape(R.color.mt_surface_soft, 11)
            view.clipToOutline = true
            view.isFocusable = true
            return Photo(view)
        }

        override fun onBindViewHolder(holder: Photo, position: Int) {
            val path = paths[position]
            val view = holder.thumbnail
            (view.layoutParams as LayoutParams).marginStart = if (position == 0) 0 else gap
            view.contentDescription = "查看图片，当前第 ${position + 1} 张，共 ${paths.size} 张"
            view.setOnClickListener { ImagePreviewDialog(context, path).show() }
            view.setOnLongClickListener { this@SentImageStrip.performLongClick() }
            Glide.with(view).load(path).centerCrop().error(R.drawable.ic_input_image).into(view)
        }

        override fun onViewRecycled(holder: Photo) {
            Glide.with(holder.thumbnail).clear(holder.thumbnail)
        }
    }
}
