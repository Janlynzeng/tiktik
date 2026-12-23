package com.tickoff.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 状态页 tiktik 字标的可拖动 Q 弹浮层。
 *
 * 浮层铺满 pageContainer，平时在原位画出字标（header 里的占位 ImageView 设为 invisible），
 * 手指按住字标即可拖动：
 * - 拖动中放大 1.075 倍；
 * - 按拖动方向挤压拉伸（横向拖动拉宽压扁，纵向拖动拉高压窄），轻微倾斜；
 * - 拖到页面边缘有橡皮筋阻尼，不会完全拖出屏幕；
 * - 松手后由欠阻尼弹簧拉回原位，带过冲、挤压回弹和左右摇晃。
 * 不在字标范围内按下时直接返回 false，让触摸穿透到下层界面。
 */
class BouncyWordmarkView(context: Context) : View(context), Choreographer.FrameCallback {

    /** 按住字标不动满 5 秒时回调（保留长按标题栏 5 秒的字体彩蛋）。 */
    var onStillHold: (() -> Unit)? = null

    /** 0.5.37：轻点字标（未拖动）时回调，用于打开更新弹窗。 */
    var onUpdateTap: (() -> Unit)? = null

    /** 0.5.37：发现新版本时让字标像闹钟响了一样持续左右摇晃弹跳。 */
    private var updateBouncing = false
    private var bounceT = 0f

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val bitmap: Bitmap? = runCatching {
        BitmapFactory.decodeResource(resources, R.drawable.logo_tiktik_wordmark)
    }.getOrNull()

    private val logoH = dp(32f)
    private val logoW = bitmap?.let {
        if (it.height > 0) logoH * it.width / it.height else dp(107f)
    } ?: dp(107f)

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private var homeView: View? = null
    private var homeX = 0f
    private var homeY = 0f
    private var hasHome = false

    // 当前位置相对原位的偏移，以及弹簧速度（px、px/s）
    private var dx = 0f
    private var dy = 0f
    private var vx = 0f
    private var vy = 0f

    // 拖拽放大倍数（1 → 1.075）
    private var pop = 1f
    private var popVel = 0f
    private var targetPop = 1f

    // 挤压拉伸系数（1 为原比例）
    private var defX = 1f
    private var defXv = 0f
    private var targetDefX = 1f
    private var defY = 1f
    private var defYv = 0f
    private var targetDefY = 1f

    // 倾斜角（度）
    private var rot = 0f
    private var rotVel = 0f
    private var targetRot = 0f

    private var dragging = false
    private var activePointer = -1
    private var downX = 0f
    private var downY = 0f
    private var grabDx = 0f
    private var grabDy = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastMoveAt = 0L
    private var fingerVx = 0f
    private var fingerVy = 0f
    private var moved = false
    private var downTime = 0L
    private var holdFired = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val choreographer by lazy { Choreographer.getInstance() }
    private var frameScheduled = false
    private var lastFrameNanos = 0L

    private val holdRunnable = Runnable {
        if (dragging && !moved) {
            holdFired = true
            onStillHold?.invoke()
        }
    }

    init {
        setWillNotDraw(false)
    }

    fun bindHomeView(view: View) {
        homeView = view
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!dragging) updateHome()
        }
    }

    fun updateHome() {
        val home = homeView ?: return
        if (width <= 0 || height <= 0) return
        val homeLoc = IntArray(2)
        home.getLocationInWindow(homeLoc)
        val myLoc = IntArray(2)
        getLocationInWindow(myLoc)
        val nx = (homeLoc[0] - myLoc[0]).toFloat()
        val ny = (homeLoc[1] - myLoc[1]).toFloat()
        if (!hasHome || nx != homeX || ny != homeY) {
            homeX = nx
            homeY = ny
            hasHome = true
            invalidate()
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateHome()
    }

    override fun onDetachedFromWindow() {
        settleImmediately()
        super.onDetachedFromWindow()
    }

    fun settleImmediately() {
        removeCallbacks(holdRunnable)
        if (frameScheduled) {
            choreographer.removeFrameCallback(this)
            frameScheduled = false
        }
        dragging = false
        activePointer = -1
        moved = false
        holdFired = false
        updateBouncing = false
        bounceT = 0f
        dx = 0f
        dy = 0f
        vx = 0f
        vy = 0f
        pop = 1f
        popVel = 0f
        targetPop = 1f
        defX = 1f
        defXv = 0f
        targetDefX = 1f
        defY = 1f
        defYv = 0f
        targetDefY = 1f
        rot = 0f
        rotVel = 0f
        targetRot = 0f
        fingerVx = 0f
        fingerVy = 0f
        lastFrameNanos = 0L
        invalidate()
    }

    fun setUpdateBouncing(enabled: Boolean) {
        if (updateBouncing == enabled) {
            if (enabled && !frameScheduled) startFrames()
            return
        }
        updateBouncing = enabled
        if (enabled) {
            bounceT = 0f
            startFrames()
        } else if (!dragging) {
            snapRest()
        }
    }

    private fun isHit(tx: Float, ty: Float): Boolean {
        if (!hasHome) return false
        val cx = homeX + logoW / 2f + dx
        val cy = homeY + logoH / 2f + dy
        val sx = pop * defX
        val sy = pop * defY
        val halfW = logoW / 2f * abs(sx) + dp(8f)
        val halfH = max(logoH / 2f * abs(sy), dp(18f)) + dp(8f)
        val relX = tx - cx
        val relY = ty - cy
        val rad = Math.toRadians(-rot.toDouble())
        val lx = relX * cos(rad).toFloat() - relY * sin(rad).toFloat()
        val ly = relX * sin(rad).toFloat() + relY * cos(rad).toFloat()
        return abs(lx) <= halfW && abs(ly) <= halfH
    }

    private fun normalDxRange(): Pair<Float, Float> {
        val lo = -homeX
        val hi = max(lo, width - homeX - logoW)
        return lo to hi
    }

    private fun normalDyRange(): Pair<Float, Float> {
        val lo = -homeY
        val hi = max(lo, height - homeY - logoH)
        return lo to hi
    }

    /** 超出正常范围后的橡皮筋阻尼，最多还能再拉出 maxOver。 */
    private fun rubber(over: Float): Float {
        val maxOver = dp(28f)
        return maxOver * over / (over + maxOver)
    }

    private fun rubberize(value: Float, lo: Float, hi: Float): Float = when {
        value < lo -> lo - rubber(lo - value)
        value > hi -> hi + rubber(value - hi)
        else -> value
    }

    private fun updateDragTargets() {
        val ax = min(1f, abs(dx) / dp(160f))
        val ay = min(1f, abs(dy) / dp(170f))
        targetDefX = (1f + 0.065f * ax - 0.045f * ay).coerceIn(0.86f, 1.20f)
        targetDefY = (1f - 0.055f * ax + 0.12f * ay).coerceIn(0.86f, 1.24f)
        targetRot = (dx / dp(160f)).coerceIn(-1.2f, 1.2f) * 6.5f
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!isHit(event.x, event.y)) return false
                activePointer = event.getPointerId(0)
                dragging = true
                moved = false
                holdFired = false
                downTime = event.eventTime
                grabDx = dx
                grabDy = dy
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                lastMoveAt = event.eventTime
                fingerVx = 0f
                fingerVy = 0f
                targetPop = POP_DRAG
                updateDragTargets()
                removeCallbacks(holdRunnable)
                postDelayed(holdRunnable, FONT_HOLD_MS)
                startFrames()
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val idx = event.findPointerIndex(activePointer)
                if (idx < 0) return true
                val x = event.getX(idx)
                val y = event.getY(idx)
                if (!moved && hypot(x - downX, y - downY) > touchSlop) {
                    moved = true
                    removeCallbacks(holdRunnable)
                }
                val now = event.eventTime
                val dtMs = (now - lastMoveAt).coerceAtLeast(1L)
                val instVx = (x - lastX) / (dtMs / 1000f)
                val instVy = (y - lastY) / (dtMs / 1000f)
                fingerVx = fingerVx * 0.55f + instVx * 0.45f
                fingerVy = fingerVy * 0.55f + instVy * 0.45f
                lastX = x
                lastY = y
                lastMoveAt = now
                val rawDx = grabDx + (x - downX)
                val rawDy = grabDy + (y - downY)
                val (loX, hiX) = normalDxRange()
                val (loY, hiY) = normalDyRange()
                dx = rubberize(rawDx, loX, hiX)
                dy = rubberize(rawDy, loY, hiY)
                updateDragTargets()
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                removeCallbacks(holdRunnable)
                parent?.requestDisallowInterceptTouchEvent(false)
                val wasTap = event.actionMasked == MotionEvent.ACTION_UP &&
                    !moved && !holdFired &&
                    (event.eventTime - downTime) <= 450L
                dragging = false
                activePointer = -1
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    val age = (event.eventTime - lastMoveAt).coerceAtLeast(0L)
                    val decay = if (age > 140L) 0f else exp(-age / 90f)
                    vx = fingerVx * decay
                    vy = fingerVy * decay
                } else {
                    vx = 0f
                    vy = 0f
                }
                targetPop = 1f
                targetDefX = 1f
                targetDefY = 1f
                targetRot = 0f
                if (wasTap) onUpdateTap?.invoke()
                startFrames()
                return true
            }
        }
        return false
    }

    private fun startFrames() {
        if (!frameScheduled) {
            frameScheduled = true
            choreographer.postFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        frameScheduled = false
        val dt = if (lastFrameNanos == 0L) 0.016f
        else ((frameTimeNanos - lastFrameNanos) / 1e9f).coerceIn(0f, 0.05f)
        lastFrameNanos = frameTimeNanos
        step(dt)
        invalidate()
        if (!dragging && !updateBouncing && isSettled()) {
            snapRest()
            return
        }
        startFrames()
    }

    private fun step(dt: Float) {
        if (dt <= 0f) return
        val steps = ceil(dt / 0.004f).toInt().coerceIn(1, 16)
        val h = dt / steps
        for (i in 0 until steps) {
            if (dragging) {
                popVel += (-K_POP_DRAG * (pop - targetPop) - C_POP_DRAG * popVel) * h
                pop += popVel * h
                defXv += (-K_DEF_DRAG * (defX - targetDefX) - C_DEF_DRAG * defXv) * h
                defX += defXv * h
                defYv += (-K_DEF_DRAG * (defY - targetDefY) - C_DEF_DRAG * defYv) * h
                defY += defYv * h
                rotVel += (-K_ROT_DRAG * (rot - targetRot) - C_ROT_DRAG * rotVel) * h
                rot += rotVel * h
            } else if (updateBouncing) {
                // 新版本提醒：像闹钟响了一样快速左右摇晃 + 小幅上下弹跳。
                bounceT += h
                val phase = bounceT * (2f * Math.PI.toFloat() * 3.4f)
                rot = sin(phase) * 11f
                dx = sin(phase) * dp(2.5f)
                dy = -abs(sin(phase)) * dp(2.2f)
                pop = 1f + 0.025f * (0.5f + 0.5f * sin(phase * 2f))
                defX = 1f - 0.03f * sin(phase)
                defY = 1f + 0.03f * sin(phase)
            } else {
                vx += (-K_POS * dx - C_POS * vx) * h
                dx += vx * h
                vy += (-K_POS * dy - C_POS * vy) * h
                dy += vy * h
                popVel += (-K_POP_REL * (pop - 1f) - C_POP_REL * popVel) * h
                pop += popVel * h
                defXv += (-K_DEF_REL * (defX - 1f) - C_DEF_REL * defXv) * h
                defX += defXv * h
                defYv += (-K_DEF_REL * (defY - 1f) - C_DEF_REL * defYv) * h
                defY += defYv * h
                rotVel += (-K_ROT_REL * rot - C_ROT_REL * rotVel) * h
                rot += rotVel * h
            }
        }
    }

    private fun isSettled(): Boolean =
        abs(dx) < 0.35f && abs(dy) < 0.35f &&
            abs(vx) < 6f && abs(vy) < 6f &&
            abs(pop - 1f) < 0.002f && abs(popVel) < 0.08f &&
            abs(defX - 1f) < 0.002f && abs(defXv) < 0.08f &&
            abs(defY - 1f) < 0.002f && abs(defYv) < 0.08f &&
            abs(rot) < 0.05f && abs(rotVel) < 0.6f

    private fun snapRest() {
        dx = 0f
        dy = 0f
        vx = 0f
        vy = 0f
        pop = 1f
        popVel = 0f
        defX = 1f
        defXv = 0f
        defY = 1f
        defYv = 0f
        rot = 0f
        rotVel = 0f
        lastFrameNanos = 0L
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap ?: return
        if (!hasHome) return
        canvas.save()
        canvas.translate(homeX + logoW / 2f + dx, homeY + logoH / 2f + dy)
        canvas.rotate(rot)
        canvas.scale(pop * defX, pop * defY)
        canvas.drawBitmap(
            bmp, null,
            RectF(-logoW / 2f, -logoH / 2f, logoW / 2f, logoH / 2f),
            bitmapPaint
        )
        canvas.restore()
    }

    private companion object {
        const val POP_DRAG = 1.075f
        const val FONT_HOLD_MS = 5000L

        // 位置回弹：欠阻尼（ζ≈0.36），带回弹过冲
        const val K_POS = 260f
        const val C_POS = 11.5f

        // 拖拽时放大：较快且克制
        const val K_POP_DRAG = 700f
        const val C_POP_DRAG = 34f
        // 松手缩放：欠阻尼（ζ≈0.31），回弹时轻微压扁再弹起
        const val K_POP_REL = 320f
        const val C_POP_REL = 11f

        // 挤压拉伸
        const val K_DEF_DRAG = 600f
        const val C_DEF_DRAG = 40f
        const val K_DEF_REL = 380f
        const val C_DEF_REL = 12f

        // 倾斜摇晃（ζ≈0.26），松手后左右晃几下
        const val K_ROT_DRAG = 600f
        const val C_ROT_DRAG = 36f
        const val K_ROT_REL = 260f
        const val C_ROT_REL = 8.5f
    }
}
