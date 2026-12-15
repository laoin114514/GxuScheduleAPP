package com.cherry.wakeupschedule.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.TextView
import com.cherry.wakeupschedule.R
import kotlin.math.ceil

/** 按钮文字占满一行时纵向排列，保留原来的操作顺序和可见性。 */
class DialogActionRow(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var needed = paddingLeft + paddingRight
        for (i in 0 until childCount) {
            val button = getChildAt(i) as? TextView ?: continue
            if (button.visibility == GONE) continue
            val label = ceil(button.paint.measureText(button.text.toString())).toInt()
            needed += maxOf(button.minWidth, label + button.paddingLeft + button.paddingRight)
            needed += (button.layoutParams as LayoutParams).marginStart
        }
        val stacked = needed > MeasureSpec.getSize(widthMeasureSpec)
        orientation = if (stacked) VERTICAL else HORIZONTAL
        for (i in 0 until childCount) {
            val button = getChildAt(i)
            if (button !is TextView) continue
            val flexible = !stacked && button.id == R.id.btn_skip_version
            (button.layoutParams as LayoutParams).apply {
                width = when {
                    stacked -> LayoutParams.MATCH_PARENT
                    flexible -> 0
                    else -> LayoutParams.WRAP_CONTENT
                }
                weight = if (flexible) 1f else 0f
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
