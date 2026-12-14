package com.hfad.mantou.view

import android.animation.Keyframe
import android.animation.PropertyValuesHolder
import android.animation.TypeEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.widget.Button
import com.hfad.mantou.R
import kotlin.math.abs

internal class WelcomeMascotView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val mascot = BitmapFactory.decodeResource(
        resources,
        R.drawable.mantou,
        BitmapFactory.Options().apply { inScaled = false }
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val smilePath = Path()
    private val artworkBounds = RectF(0f, 0f, ARTWORK_SIZE, ARTWORK_SIZE)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var pose = REST
    private var motion: ValueAnimator? = null
    private var touchPointer = MotionEvent.INVALID_POINTER_ID
    private var touchReaction: Reaction? = null
    private var peekNext = false
    private val idle = Runnable {
        if (canAnimate() && !isPressed) {
            if (motion?.isRunning != true) {
                play(540, Pose(lift = 4f, squash = -0.02f), Pose(lift = 3f, blink = 1f), REST)
            }
            scheduleIdle()
        }
    }

    var isOnChatPage = false
        set(value) {
            if (field == value) return
            field = value
            if (canAnimate()) scheduleIdle() else resetMotion()
        }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && isOnChatPage) scheduleIdle() else resetMotion()
    }

    override fun onDetachedFromWindow() {
        resetMotion()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.scale(width / ARTWORK_SIZE, height / ARTWORK_SIZE)
        canvas.translate(0f, -pose.lift)
        canvas.rotate(pose.tilt, 128f, 186f)
        canvas.scale(1f + 0.65f * pose.squash, 1f - pose.squash, 128f, 210f)
        paint.color = FACE_COLOR
        canvas.drawBitmap(mascot, null, artworkBounds, paint)
        drawExpression(canvas)
        drawPaw(canvas, side = -1f, raise = pose.leftPaw)
        drawPaw(canvas, side = 1f, raise = pose.rightPaw)
        canvas.restore()
    }

    // Expression coordinates and colors match the original 256 px mascot artwork.
    private fun drawExpression(canvas: Canvas) {
        if (pose.blink > 0.01f) {
            paint.color = FACE_COLOR
            canvas.drawRect(111f, 153f, 146f, 165f, paint)
            paint.color = INK_COLOR
            val eyeHeight = 4f - 2.9f * pose.blink
            canvas.drawOval(113f, 159f - eyeHeight, 121f, 159f + eyeHeight, paint)
            canvas.drawOval(136f, 159f - eyeHeight, 144f, 159f + eyeHeight, paint)
        }
        if (pose.smile > 0.01f) {
            paint.color = FACE_COLOR
            canvas.drawRect(118f, 165f, 139f, 176f, paint)
            paint.color = INK_COLOR
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.8f
            smilePath.rewind()
            smilePath.moveTo(121f - pose.smile, 169f)
            smilePath.quadTo(128.5f, 170f + 10f * pose.smile, 136f + pose.smile, 169f)
            canvas.drawPath(smilePath, paint)
            paint.style = Paint.Style.FILL
        }
    }

    private fun drawPaw(canvas: Canvas, side: Float, raise: Float) {
        val amount = abs(raise)
        if (amount < 0.01f) return
        val waving = raise > 0f
        val x = 128f + side * (44f + amount * if (waving) 23f else -28f)
        val y = 191f - amount * if (waving) 53f else 34f
        val alpha = (255 * (amount * 2).coerceAtMost(1f)).toInt()
        canvas.save()
        canvas.rotate(side * (if (waving) 26f else -22f) * amount, x, y)
        paint.color = PAW_EDGE
        paint.alpha = alpha
        canvas.drawOval(x - 13f, y - 17f, x + 13f, y + 17f, paint)
        paint.color = PAW_COLOR
        paint.alpha = alpha
        canvas.drawOval(x - 10f, y - 14f, x + 10f, y + 14f, paint)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchPointer = event.getPointerId(0)
                isPressed = true
                removeCallbacks(idle)
                play(95, Pose(squash = 0.11f, blink = 0.35f))
            }
            MotionEvent.ACTION_MOVE -> {
                val pointer = event.findPointerIndex(touchPointer)
                if (isPressed && (pointer < 0 || !insideTouchBounds(event.getX(pointer), event.getY(pointer)))) {
                    releasePress()
                }
            }
            MotionEvent.ACTION_UP -> {
                val clicked = isPressed && event.getPointerId(0) == touchPointer &&
                    insideTouchBounds(event.x, event.y)
                releasePress()
                if (clicked) {
                    touchReaction = when {
                        event.y < height * 0.39f -> Reaction.PAT
                        event.x < width * 0.36f -> Reaction.WAVE_LEFT
                        event.x > width * 0.64f -> Reaction.WAVE_RIGHT
                        else -> null
                    }
                    performClick()
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == touchPointer) releasePress()
            }
            MotionEvent.ACTION_CANCEL -> releasePress()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        val reaction = touchReaction ?: if (peekNext) Reaction.PEEK else Reaction.HOP
        touchReaction = null
        when (reaction) {
            Reaction.PAT -> play(
                560, Pose(squash = 0.14f, blink = 1f, smile = 1f),
                Pose(lift = 9f, squash = -0.04f, smile = 1f), REST
            )
            Reaction.HOP -> {
                peekNext = true
                play(
                    690, Pose(squash = 0.16f, blink = 0.6f),
                    Pose(lift = 28f, squash = -0.05f, smile = 1f, leftPaw = 0.55f, rightPaw = 0.55f),
                    Pose(squash = 0.09f, smile = 0.6f), REST
                )
            }
            Reaction.PEEK -> {
                peekNext = false
                val hiding = Pose(squash = 0.04f, blink = 1f, smile = 1f, leftPaw = -1f, rightPaw = -1f)
                play(850, hiding, hiding.copy(tilt = -5f), hiding.copy(tilt = 5f), REST)
            }
            Reaction.WAVE_LEFT, Reaction.WAVE_RIGHT -> {
                val left = reaction == Reaction.WAVE_LEFT
                val waving = Pose(
                    tilt = if (left) -12f else 12f,
                    smile = 1f,
                    leftPaw = if (left) 1f else 0f,
                    rightPaw = if (left) 0f else 1f
                )
                play(
                    740, waving, waving.copy(tilt = waving.tilt * 0.65f, blink = 0.8f),
                    waving, REST
                )
            }
        }
        scheduleIdle()
        return true
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    private fun insideTouchBounds(x: Float, y: Float): Boolean =
        x >= -touchSlop && x < width + touchSlop && y >= -touchSlop && y < height + touchSlop

    private fun releasePress() {
        touchPointer = MotionEvent.INVALID_POINTER_ID
        if (!isPressed) return
        isPressed = false
        play(150, REST)
        scheduleIdle()
    }

    private fun canAnimate(): Boolean =
        isOnChatPage && isAttachedToWindow && isShown && windowVisibility == VISIBLE &&
            ValueAnimator.areAnimatorsEnabled()

    private fun scheduleIdle() {
        removeCallbacks(idle)
        if (canAnimate()) postDelayed(idle, 3_500)
    }

    private fun resetMotion() {
        removeCallbacks(idle)
        touchPointer = MotionEvent.INVALID_POINTER_ID
        isPressed = false
        motion?.cancel()
        motion = null
        if (pose != REST) {
            pose = REST
            invalidate()
        }
    }

    private fun play(durationMs: Long, vararg targets: Pose) {
        motion?.cancel()
        if (!canAnimate()) {
            pose = targets.last()
            invalidate()
            return
        }
        val frames = Array(targets.size + 1) { i ->
            Keyframe.ofObject(i.toFloat() / targets.size, if (i == 0) pose else targets[i - 1])
        }
        val poses = PropertyValuesHolder.ofKeyframe("pose", *frames).apply { setEvaluator(POSE_EVALUATOR) }
        motion = ValueAnimator.ofPropertyValuesHolder(poses).apply {
            duration = durationMs
            interpolator = LinearInterpolator()
            addUpdateListener {
                pose = it.animatedValue as Pose
                invalidate()
            }
            start()
        }
    }

    private enum class Reaction { PAT, HOP, PEEK, WAVE_LEFT, WAVE_RIGHT }

    private data class Pose(
        val lift: Float = 0f,
        val squash: Float = 0f,
        val tilt: Float = 0f,
        val blink: Float = 0f,
        val smile: Float = 0f,
        val leftPaw: Float = 0f,
        val rightPaw: Float = 0f
    )

    private companion object {
        const val ARTWORK_SIZE = 256f
        const val FACE_COLOR = 0xffffd885.toInt()
        const val INK_COLOR = 0xff151616.toInt()
        const val PAW_EDGE = 0xffb6763c.toInt()
        const val PAW_COLOR = 0xffffe4a3.toInt()
        val REST = Pose()
        val POSE_EVALUATOR = TypeEvaluator<Pose> { fraction, start, end ->
            val eased = fraction * fraction * (3f - 2f * fraction)
            fun blend(from: Float, to: Float) = from + (to - from) * eased
            Pose(
                lift = blend(start.lift, end.lift),
                squash = blend(start.squash, end.squash),
                tilt = blend(start.tilt, end.tilt),
                blink = blend(start.blink, end.blink),
                smile = blend(start.smile, end.smile),
                leftPaw = blend(start.leftPaw, end.leftPaw),
                rightPaw = blend(start.rightPaw, end.rightPaw)
            )
        }
    }
}
