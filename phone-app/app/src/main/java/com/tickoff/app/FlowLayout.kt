package com.tickoff.app

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup

/** 简单自动换行布局：用于底部抽屉里的时间药丸（无第三方依赖）。 */
class FlowLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {

    var horizontalSpacing: Int = 0
    var verticalSpacing: Int = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val available = if (widthMode == MeasureSpec.UNSPECIFIED) {
            Int.MAX_VALUE
        } else {
            (widthSize - paddingLeft - paddingRight).coerceAtLeast(0)
        }
        val childWidthSpec = MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST)
        var lineWidth = 0
        var lineHeight = 0
        var totalHeight = 0
        var maxLineWidth = 0
        var count = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            measureChild(child, childWidthSpec, heightMeasureSpec)
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            if (count > 0 && lineWidth + horizontalSpacing + cw > available) {
                maxLineWidth = maxOf(maxLineWidth, lineWidth)
                totalHeight += lineHeight + verticalSpacing
                lineWidth = cw
                lineHeight = ch
            } else {
                lineWidth = if (count == 0) cw else lineWidth + horizontalSpacing + cw
                lineHeight = maxOf(lineHeight, ch)
            }
            count++
        }
        if (count > 0) {
            maxLineWidth = maxOf(maxLineWidth, lineWidth)
            totalHeight += lineHeight
        }
        val measuredWidth = when (widthMode) {
            MeasureSpec.EXACTLY -> widthSize
            MeasureSpec.AT_MOST -> minOf(widthSize, maxLineWidth + paddingLeft + paddingRight)
            else -> maxLineWidth + paddingLeft + paddingRight
        }
        setMeasuredDimension(
            measuredWidth,
            resolveSize(totalHeight + paddingTop + paddingBottom, heightMeasureSpec)
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val available = (r - l - paddingLeft - paddingRight).coerceAtLeast(0)
        var used = 0
        var y = paddingTop
        var lineHeight = 0
        var count = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            if (count > 0 && used + horizontalSpacing + cw > available) {
                used = 0
                y += lineHeight + verticalSpacing
                lineHeight = 0
            }
            val x = paddingLeft + used
            child.layout(x, y, x + cw, y + ch)
            used += cw + horizontalSpacing
            lineHeight = maxOf(lineHeight, ch)
            count++
        }
    }
}
