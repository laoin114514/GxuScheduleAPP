package com.cherry.wakeupschedule.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import com.google.android.material.color.MaterialColors

/** 每格代表一周。无周次的实践课沿用原有文字说明。 */
class CourseWeeksView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gap = resources.displayMetrics.density * 2
    private val empty = ColorUtils.setAlphaComponent(
        MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface), 28
    )
    private var weeks = 0L
    private var count = 0
    private var accent = 0

    fun bind(bitmap: Long, totalWeeks: Int, color: Int) {
        weeks = bitmap
        count = totalWeeks.coerceIn(0, Long.SIZE_BITS)
        accent = color
        isVisible = weeks != 0L && count > 0
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (count == 0) return
        val step = width.toFloat() / count
        val inset = minOf(gap, step * 0.35f) / 2
        val radius = height / 2f
        for (index in 0 until count) {
            paint.color = if (weeks and (1L shl index) != 0L) accent else empty
            canvas.drawRoundRect(index * step + inset, 0f, (index + 1) * step - inset,
                height.toFloat(), radius, radius, paint)
        }
    }
}
