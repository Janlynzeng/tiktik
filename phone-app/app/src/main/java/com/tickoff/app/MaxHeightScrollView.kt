package com.tickoff.app

import android.content.Context
import android.util.AttributeSet
import android.widget.ScrollView

/** 底部抽屉内容用的 ScrollView：高度自适应，但不超过 maxHeight（超出时内部滚动）。 */
class MaxHeightScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ScrollView(context, attrs) {

    var maxHeight: Int = Int.MAX_VALUE

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val capped = if (maxHeight != Int.MAX_VALUE) {
            MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
        } else {
            heightMeasureSpec
        }
        super.onMeasure(widthMeasureSpec, capped)
    }
}
