package com.cherry.wakeupschedule.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import kotlin.math.roundToInt

/** 按实际标签宽度排布小型选项组。末行少一项时居中，避免 4+1 的孤立尾行。 */
class BalancedGrid @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {
    private val gap = (8 * resources.displayMetrics.density).roundToInt()
    private var columns = 1
    private var cellHeight = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        var desired = (48 * resources.displayMetrics.density).roundToInt()
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            child.measure(free, free)
            desired = maxOf(desired, child.measuredWidth + gap)
        }
        val horizontal = paddingLeft + paddingRight
        val width = resolveSize(desired * childCount + horizontal, widthMeasureSpec)
        val available = (width - horizontal).coerceAtLeast(0)
        val capacity = (available / desired).coerceAtLeast(1)
        val rows = ((childCount + capacity - 1) / capacity).coerceAtLeast(1)
        columns = ((childCount + rows - 1) / rows).coerceAtLeast(1)
        val cellWidth = MeasureSpec.makeMeasureSpec(available / columns, MeasureSpec.EXACTLY)
        cellHeight = 0
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            child.measure(cellWidth, free)
            cellHeight = maxOf(cellHeight, child.measuredHeight)
        }
        val height = paddingTop + paddingBottom + rows * cellHeight + (rows - 1) * gap
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val available = width - paddingLeft - paddingRight
        val cellWidth = available / columns
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val row = index / columns
            val count = minOf(columns, childCount - row * columns)
            val col = if (layoutDirection == LAYOUT_DIRECTION_RTL) count - 1 - index % columns else index % columns
            val x = paddingLeft + (available - count * cellWidth) / 2 + col * cellWidth
            val y = paddingTop + row * (cellHeight + gap) + (cellHeight - child.measuredHeight) / 2
            child.layout(x, y, x + cellWidth, y + child.measuredHeight)
        }
    }
}
