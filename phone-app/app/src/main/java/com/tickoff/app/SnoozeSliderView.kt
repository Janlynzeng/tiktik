package com.tickoff.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * 0.4.92：常驻横幅里的稍后时长滑块。
 *
 * 档位与手环调节层一致：10 / 20 / 30 / 40 / 50 / 60 分钟，每 10 分钟一档。
 * - 灰色圆角轨道 + 黑色圆角进度 + 轨道内 6 个白色档位点；
 * - 拖动时滑块跟手、当前分钟数按最近档位显示（中点向上取整，和手环一致）；
 * - 松手吸附到最近档位。
 */
class SnoozeSliderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onMinutesChanged: ((Int) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val trackHeight = dp(12f)
    private val dotRadius = dp(2.5f)
    private val thumbRadius = dp(13f)
    private val thumbStroke = dp(1.5f)
    // 让滑块在最左/最右时也不超出 View 自身范围。
    private val edgeInset = dp(14f)
    // 首尾白点缩进轨道圆角内部，避免被轨道两端截断。
    private val dotEndInset = dp(6f)

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D6D6DB")
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#111111")
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val thumbFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val thumbStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#111111")
        style = Paint.Style.STROKE
        strokeWidth = thumbStroke
    }

    private val trackRect = RectF()
    private var continuousT = 0f
    private var minutes = MIN_MINUTES
    private var dragging = false
    private var snapAnimator: ValueAnimator? = null

    init {
        isClickable = true
        isFocusable = true
    }

    fun getMinutes(): Int = minutes

    fun setMinutes(value: Int, notify: Boolean = false) {
        cancelSnapAnimation()
        val index = presetIndexForMinutes(value)
        continuousT = index / PRESET_STEPS.toFloat()
        val changed = minutes != presetMinutes(index)
        minutes = presetMinutes(index)
        invalidate()
        if (notify && changed) onMinutesChanged?.invoke(minutes)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = height.toFloat()
        val w = width.toFloat()
        if (w <= edgeInset * 2 + dotEndInset * 2 || h <= 0f) return
        val cy = h / 2f
        val trackLeft = edgeInset
        val trackRight = w - edgeInset
        val trackTop = cy - trackHeight / 2f
        val trackBottom = cy + trackHeight / 2f
        val trackRadius = trackHeight / 2f

        // 轨道（灰底，两端圆角）
        trackRect.set(trackLeft, trackTop, trackRight, trackBottom)
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackPaint)

        // 黑色进度：从轨道左端到滑块中心
        val dotStart = trackLeft + dotEndInset
        val dotEnd = trackRight - dotEndInset
        val travel = dotEnd - dotStart
        val thumbX = dotStart + travel * continuousT
        fillPaint.let {
            val fillRight = thumbX.coerceIn(trackLeft, trackRight)
            trackRect.set(trackLeft, trackTop, fillRight, trackBottom)
            canvas.drawRoundRect(trackRect, trackRadius, trackRadius, it)
        }

        // 轨道内部 6 个白色档位点
        for (i in 0..PRESET_STEPS) {
            val x = dotStart + travel * (i / PRESET_STEPS.toFloat())
            canvas.drawCircle(x, cy, dotRadius, dotPaint)
        }

        // 白色圆形滑块（黑描边）
        val thumbY = cy
        canvas.drawCircle(thumbX, thumbY, thumbRadius - thumbStroke / 2f, thumbFillPaint)
        canvas.drawCircle(thumbX, thumbY, thumbRadius - thumbStroke / 2f, thumbStrokePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                cancelSnapAnimation()
                dragging = true
                updateFromTouchX(event.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) updateFromTouchX(event.x)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    snapToNearest()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateFromTouchX(x: Float) {
        val dotStart = edgeInset + dotEndInset
        val dotEnd = width - edgeInset - dotEndInset
        val travel = dotEnd - dotStart
        if (travel <= 0f) return
        val t = ((x - dotStart) / travel).coerceIn(0f, 1f)
        continuousT = t
        val index = Math.round(t * PRESET_STEPS)
        val next = presetMinutes(index)
        if (next != minutes) {
            minutes = next
            onMinutesChanged?.invoke(minutes)
        }
        invalidate()
    }

    /** 松手吸附到最近档位（和手环调节层一致）；动画很短，只是收尾吸附。 */
    private fun snapToNearest() {
        val targetIndex = presetIndexForMinutes(minutes)
        val targetT = targetIndex / PRESET_STEPS.toFloat()
        val startT = continuousT
        if (startT == targetT) {
            invalidate()
            return
        }
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofFloat(startT, targetT).apply {
            duration = SNAP_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                if (dragging) return@addUpdateListener
                continuousT = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun cancelSnapAnimation() {
        snapAnimator?.cancel()
        snapAnimator = null
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun presetIndexForMinutes(value: Int): Int {
        val index = Math.round((value - MIN_MINUTES) / STEP_MINUTES.toFloat())
        return index.coerceIn(0, PRESET_STEPS)
    }

    private fun presetMinutes(index: Int): Int = MIN_MINUTES + index * STEP_MINUTES

    private fun dp(value: Float): Float = value * density

    companion object {
        const val MIN_MINUTES = 10
        const val MAX_MINUTES = 60
        const val STEP_MINUTES = 10
        const val PRESET_STEPS = 5
        private const val SNAP_MS = 110L

        /** 把任意稍后分钟数吸附到最近档位（10–60）。 */
        fun nearestPreset(value: Int): Int {
            val index = Math.round((value - MIN_MINUTES) / STEP_MINUTES.toFloat())
                .coerceIn(0, PRESET_STEPS)
            return MIN_MINUTES + index * STEP_MINUTES
        }
    }
}
