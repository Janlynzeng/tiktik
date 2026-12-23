package com.tickoff.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import java.util.Calendar
import java.util.Date
import kotlin.math.abs

/**
 * 0.4.76 统计页的月历控件。整块用 Canvas 绘制，不依赖 RecyclerView 或第三方库。
 * 星期头在 XML 里用 7 个等宽 TextView 画，和这里的列宽天然对齐。
 */
class MonthCalendarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val rowHeight = dp(48f)
    // 0.4.79：状态圈包住日期本身，半径按 13dp 设计（直径 26dp，行高 48dp 内居中）。
    private val statusRadius = dp(13f)

    private val colorText = ContextCompat.getColor(context, R.color.text)
    private val colorDim = ContextCompat.getColor(context, R.color.strokeStrong)
    private val colorRing = ContextCompat.getColor(context, R.color.strokeStrong)
    private val colorMissed = Color.parseColor("#DCDCDC")
    private val colorSelected = ContextCompat.getColor(context, R.color.surfaceAlt)
    private val colorWhite = ContextCompat.getColor(context, R.color.white)

    // 0.4.78：今天不再在日历里单独标记，所有正常日期同色，未来日期更淡。
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(13f)
        color = colorText
    }
    private val dimNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(13f)
        color = colorDim
    }
    // 0.4.79：全完成那天是黑圆白字，用加粗字重。
    private val fullNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(13f)
        color = colorWhite
        typeface = Typeface.DEFAULT_BOLD
    }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = colorSelected
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = colorText
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        color = colorRing
    }
    private val missedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        color = colorMissed
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
        color = colorText
    }
    private val rect = RectF()

    private var year = 0
    private var month0 = 0
    private var todayKey = ""
    private var selectedKey: String? = null
    private var cells: Map<String, Stats.DayCell> = emptyMap()

    var onDayClick: ((Date) -> Unit)? = null
    var onMonthSwipe: ((Int) -> Unit)? = null

    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            performClick()
            handleTap(e.x, e.y)
            return true
        }

        override fun onFling(
            e1: MotionEvent?,
            e2: MotionEvent,
            velocityX: Float,
            velocityY: Float
        ): Boolean {
            if (e1 == null) return false
            val dx = e2.x - e1.x
            val dy = e2.y - e1.y
            if (abs(dx) > abs(dy) && abs(dx) > dp(40f)) {
                onMonthSwipe?.invoke(if (dx < 0f) 1 else -1)
                return true
            }
            return false
        }
    })

    fun setMonth(
        year: Int,
        month0: Int,
        todayKey: String,
        selectedKey: String?,
        cells: Map<String, Stats.DayCell>
    ) {
        this.year = year
        this.month0 = month0
        this.todayKey = todayKey
        this.selectedKey = selectedKey
        this.cells = cells
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gesture.onTouchEvent(event)
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val height = (rowHeight * 6).toInt() + paddingTop + paddingBottom
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cellWidth = (width - paddingLeft - paddingRight) / 7f
        val first = Calendar.getInstance().apply {
            clear()
            set(year, month0, 1)
        }
        val offset = HabitStore.dayIndex(first.time)
        val daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        val dayCal = Calendar.getInstance()

        for (day in 1..daysInMonth) {
            val index = offset + day - 1
            if (index / 7 > 5) continue
            dayCal.clear()
            dayCal.set(year, month0, day)
            val key = HabitStore.dateKey(dayCal.time)
            drawCell(
                canvas,
                paddingLeft + (index % 7) * cellWidth,
                paddingTop + (index / 7) * rowHeight,
                cellWidth,
                rowHeight,
                day,
                key
            )
        }
    }

    private fun drawCell(
        canvas: Canvas,
        x: Float,
        y: Float,
        cellWidth: Float,
        cellHeight: Float,
        day: Int,
        key: String
    ) {
        val centerX = x + cellWidth / 2f
        val centerY = y + cellHeight / 2f
        val cell = cells[key]
        val state = cell?.state ?: Stats.STATE_REST

        if (key == selectedKey) {
            rect.set(x + dp(2f), y + dp(2f), x + cellWidth - dp(2f), y + cellHeight - dp(2f))
            canvas.drawRoundRect(rect, dp(8f), dp(8f), selectedPaint)
        }

        // 0.4.79：状态直接画在日期外面——满 = 黑圆白字，部分 = 黑弧，未完成 = 浅灰圈。
        when (state) {
            Stats.STATE_FULL -> {
                canvas.drawCircle(centerX, centerY, statusRadius, fillPaint)
                drawNumber(canvas, day.toString(), centerX, centerY, fullNumberPaint)
            }
            Stats.STATE_PARTIAL -> {
                canvas.drawCircle(centerX, centerY, statusRadius, ringPaint)
                val ratio = cell?.ratio ?: 0f
                if (ratio > 0f) {
                    rect.set(
                        centerX - statusRadius,
                        centerY - statusRadius,
                        centerX + statusRadius,
                        centerY + statusRadius
                    )
                    canvas.drawArc(rect, -90f, 360f * ratio.coerceAtMost(0.999f), false, arcPaint)
                }
                drawNumber(canvas, day.toString(), centerX, centerY, numberPaint)
            }
            Stats.STATE_MISSED -> {
                canvas.drawCircle(centerX, centerY, statusRadius, missedPaint)
                drawNumber(canvas, day.toString(), centerX, centerY, numberPaint)
            }
            Stats.STATE_FUTURE -> {
                drawNumber(canvas, day.toString(), centerX, centerY, dimNumberPaint)
            }
            else -> {
                // REST：这天没有安排，只显示日期。
                drawNumber(canvas, day.toString(), centerX, centerY, numberPaint)
            }
        }
    }

    /** 让数字的视觉中心落在 (cx, cy)，而不是用基线。 */
    private fun drawNumber(canvas: Canvas, text: String, cx: Float, cy: Float, paint: Paint) {
        val fm = paint.fontMetrics
        canvas.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, paint)
    }

    private fun handleTap(x: Float, y: Float) {
        val cellWidth = (width - paddingLeft - paddingRight) / 7f
        if (cellWidth <= 0f) return
        val col = ((x - paddingLeft) / cellWidth).toInt()
        val row = ((y - paddingTop) / rowHeight).toInt()
        if (col !in 0..6 || row !in 0..5) return
        val first = Calendar.getInstance().apply {
            clear()
            set(year, month0, 1)
        }
        val offset = HabitStore.dayIndex(first.time)
        val day = row * 7 + col - offset + 1
        val daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        if (day in 1..daysInMonth) {
            val cal = Calendar.getInstance().apply {
                clear()
                set(year, month0, day)
            }
            onDayClick?.invoke(cal.time)
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
}
