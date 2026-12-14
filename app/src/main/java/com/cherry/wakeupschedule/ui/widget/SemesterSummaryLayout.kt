package com.cherry.wakeupschedule.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.TextView
import com.cherry.wakeupschedule.R

/** 在日期和周数无法完整并排时分行，避免把年份和月份拆开。 */
class SemesterSummaryLayout(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val range = findViewById<TextView>(R.id.tv_semester_date_range)
        val weeks = findViewById<TextView>(R.id.tv_total_weeks)
        val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val stacked = range.paint.measureText(range.text.toString()) +
            weeks.paint.measureText(weeks.text.toString()) + 8 * resources.displayMetrics.density > available
        orientation = if (stacked) VERTICAL else HORIZONTAL
        (range.layoutParams as LayoutParams).apply {
            width = if (stacked) LayoutParams.MATCH_PARENT else 0
            weight = if (stacked) 0f else 1f
        }
        val gap = (4 * resources.displayMetrics.density).toInt()
        (weeks.layoutParams as LayoutParams).apply {
            marginStart = if (stacked) 0 else gap
            topMargin = if (stacked) gap else 0
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
