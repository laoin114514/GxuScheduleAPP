package com.cherry.wakeupschedule.ui.widget

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.ColorUtils
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.theme.setTextSizeRes

class OverlapBadgeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatTextView(context, attrs, defStyleAttr) {

    init {
        val density = resources.displayMetrics.density
        val size = (20 * density).toInt()
        setWidth(size)
        setHeight(size)
        gravity = Gravity.CENTER
        setTextSizeRes(R.dimen.text_label)
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = 9 * density
            setColor(ColorUtils.setAlphaComponent(Color.BLACK, 180))
        }
        isClickable = true
        isFocusable = true
    }

    fun setCount(count: Int) {
        text = "+$count"
    }
}
