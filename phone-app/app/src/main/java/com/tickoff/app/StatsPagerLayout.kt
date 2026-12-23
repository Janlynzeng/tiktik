package com.tickoff.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 0.4.86 统计页的两页容器：跟手拖动换页、松手吸附；吸附过程中再按住可以从当前位置接着拖（可打断）。
 *
 * 两页始终处于「已布局、一直绘制」状态（只是靠 translationX 移出可视窗口），
 * 所以翻到第二页时不会出现「慢一帧、画面像被切一块」的闪烁。
 */
class StatsPagerLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** 停稳后落在的新页（0 = 打卡日历，1 = 习惯统计）。 */
    var onPageSelected: ((Int) -> Unit)? = null

    /** 吸附结束（无论停在哪一页）。 */
    var onSettled: ((Int) -> Unit)? = null

    /** 开始横向拖动，用来先收起悬浮按钮。 */
    var onDragStarted: (() -> Unit)? = null

    /** 这段区域里的横滑交给它自己处理（chips 横向滚动）。 */
    var excludedView: View? = null

    private var pageA: View? = null
    private var pageB: View? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = 800f * resources.displayMetrics.density
    private val excludedRect = Rect()

    /** 连续位置：0 = 第一页，1 = 第二页，拖动/吸附中可为小数。 */
    private var position = 0f
    private var selectedPage = 0
    private var targetPage = 0
    private var settling: ValueAnimator? = null

    private var downX = 0f
    private var downY = 0f
    private var startPosition = 0f
    private var dragging = false
    private var skipGesture = false
    private var velocityTracker: VelocityTracker? = null

    /** 把两页交给 pager 管理（先调用再 attach 到窗口也可以）。 */
    fun bindPages(first: View, second: View) {
        pageA = first
        pageB = second
        applyOffsets()
    }

    fun currentPage(): Int = selectedPage

    /** 切到指定页；[animate] 为 true 时从当前位置滑过去（可被下一次拖动打断）。 */
    fun setCurrentPage(page: Int, animate: Boolean) {
        val clamped = page.coerceIn(0, 1)
        if (clamped == targetPage && settling == null) {
            // 已经是目标页：直接回报一次，调用方可以据此刷新按钮。
            onSettled?.invoke(clamped)
            return
        }
        if (!animate) {
            cancelSettle()
            position = clamped.toFloat()
            targetPage = clamped
            applyOffsets()
            notifySettled()
            return
        }
        settleTo(clamped.toFloat())
    }

    private fun settleTo(target: Float) {
        cancelSettle()
        if (abs(position - target) < 0.0001f) {
            position = target
            applyOffsets()
            notifySettled()
            return
        }
        val start = position
        val duration = (abs(target - start) * 220L).toLong().coerceIn(80L, 240L)
        val animator = ValueAnimator.ofFloat(start, target)
        animator.duration = duration
        animator.interpolator = DecelerateInterpolator()
        animator.addUpdateListener { va ->
            position = va.animatedValue as Float
            applyOffsets()
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (settling === animation) settling = null
                position = target
                applyOffsets()
                notifySettled()
            }
        })
        settling = animator
        animator.start()
    }

    /** 停掉吸附动画，保留当前位置（拖动打断时用）。 */
    private fun cancelSettle() {
        settling?.let {
            it.removeAllListeners()
            it.cancel()
        }
        settling = null
    }

    private fun notifySettled() {
        val page = position.roundToInt().coerceIn(0, 1)
        val changed = page != selectedPage
        selectedPage = page
        targetPage = page
        if (changed) onPageSelected?.invoke(page)
        onSettled?.invoke(page)
    }

    private fun applyOffsets() {
        val width = width.toFloat()
        if (width <= 0f) return
        pageA?.translationX = -position * width
        pageB?.translationX = (1f - position) * width
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        applyOffsets()
    }

    override fun onDetachedFromWindow() {
        cancelSettle()
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                dragging = false
                skipGesture = false
                val excluded = excludedView
                if (excluded != null &&
                    excluded.getGlobalVisibleRect(excludedRect) &&
                    excludedRect.contains(ev.rawX.toInt(), ev.rawY.toInt())
                ) {
                    // 这一整段手势留给 chips 自己横滑，松手前不再尝试拦截。
                    skipGesture = true
                    return false
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && !skipGesture) {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.5f) {
                        // 如果正处在吸附动画里，从当前位置接着拖。
                        cancelSettle()
                        dragging = true
                        startPosition = position
                        startVelocityTracking(ev)
                        onDragStarted?.invoke()
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                skipGesture = false
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(ev)
                if (dragging) {
                    val width = width.toFloat()
                    if (width > 0f) {
                        val dx = ev.x - downX
                        position = (startPosition - dx / width).coerceIn(0f, 1f)
                        applyOffsets()
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) finishDrag(ev)
                endGesture()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) settleTo(position.roundToInt().toFloat())
                endGesture()
            }
        }
        return true
    }

    private fun finishDrag(ev: MotionEvent) {
        velocityTracker?.addMovement(ev)
        velocityTracker?.computeCurrentVelocity(1000)
        val vx = velocityTracker?.xVelocity ?: 0f
        val target = when {
            vx <= -minFlingVelocity -> 1f
            vx >= minFlingVelocity -> 0f
            else -> position.roundToInt().toFloat()
        }
        settleTo(target)
    }

    private fun endGesture() {
        dragging = false
        skipGesture = false
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun startVelocityTracking(ev: MotionEvent) {
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(ev)
    }
}
