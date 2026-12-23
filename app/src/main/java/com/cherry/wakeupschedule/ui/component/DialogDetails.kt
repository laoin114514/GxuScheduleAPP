package com.cherry.wakeupschedule.ui.component

import android.content.Context
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.ui.screen.exam.ExamScheduleStats
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setTextSizeRes

/** 详情弹窗共用的分区与键值行。滚动由宿主负责。 */
internal class DialogDetails(context: Context, attrs: android.util.AttributeSet? = null) : LinearLayout(context, attrs) {
    private val colors = ThemeManager.currentPalette(context)
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    init {
        orientation = VERTICAL
        if (attrs == null) setPadding(dp(6), 0, dp(6), 0)
    }

    fun examSummary(exam: ExamScheduleEntity, accent: Int) {
        val inset = (14 * resources.displayMetrics.density).toInt()
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(inset, inset, inset, inset)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = inset.toFloat()
                setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 36))
            }
            for ((label, value) in listOf("考试时间" to ExamScheduleStats.timeLabel(exam.examTime, includeYear = true),
                "考试地点" to ExamScheduleStats.locationLabel(exam))) {
                addView(TextView(context).apply {
                    text = label
                    if (childCount > 0) setPadding(0, inset, 0, 0)
                })
                addView(TextView(context).apply {
                    text = value
                    textSize = 20f
                    setTextColor(context.themeColor(com.google.android.material.R.attr.colorOnSurface))
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
            }
        })
        heading(ExamScheduleStats.countdown(exam, System.currentTimeMillis()))
    }

    fun section(title: String, vararg fields: Pair<String, String?>) {
        val visible = fields.filterNot { it.second.isNullOrBlank() }
        if (visible.isEmpty()) return
        heading(title)
        visible.forEach { (key, value) -> row(key, value.orEmpty()) }
    }

    fun heading(title: String) {
        addView(TextView(context).apply {
            text = title
            setTextColor(colors.primary)
            setTextSizeRes(R.dimen.text_body_small)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, if (this@DialogDetails.childCount == 0) 0 else dp(18), 0, dp(4))
            ViewCompat.setAccessibilityHeading(this, true)
        })
    }

    fun row(key: String, value: String, featured: Boolean = false) {
        val label = TextView(context).apply {
            text = key
            setTextColor(if (featured) colors.onPrimaryContainer else colors.onSurfaceVariant)
            setTextSizeRes(R.dimen.text_body_small)
        }
        val data = TextView(context).apply {
            text = value
            setTextColor(if (featured) colors.onPrimaryContainer else colors.onSurface)
            setTextSizeRes(if (featured) R.dimen.text_display else R.dimen.text_body)
            if (featured) setTypeface(null, Typeface.BOLD)
            setLineSpacing(0f, 1.12f)
        }
        val line = object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
                val needed = label.paint.measureText(key) + data.paint.measureText(value) + dp(16)
                val stack = '\n' in value || needed > available
                orientation = if (stack) VERTICAL else HORIZONTAL
                (data.layoutParams as LayoutParams).apply {
                    width = if (stack) LayoutParams.MATCH_PARENT else 0
                    weight = if (stack) 0f else 1f
                    topMargin = if (stack) dp(3) else 0
                }
                data.gravity = if (stack) Gravity.START else Gravity.END
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            gravity = Gravity.CENTER_VERTICAL
            if (featured) {
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(this@DialogDetails.colors.primaryContainer)
                }
                setPadding(dp(16), dp(12), dp(16), dp(12))
            } else setPadding(0, dp(6), 0, dp(6))
            addView(label, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            addView(data, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        addView(line, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    }

    fun paragraph(value: String) {
        addView(TextView(context).apply {
            text = value
            setTextSizeRes(R.dimen.text_body_small)
            setTextColor(colors.onSurface)
            setLineSpacing(0f, 1.28f)
            setPadding(0, dp(4), 0, dp(6))
            setTextIsSelectable(true)
        })
    }
}
