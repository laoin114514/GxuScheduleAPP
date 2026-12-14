package com.cherry.wakeupschedule.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import android.widget.TextView
import android.view.ViewGroup
import androidx.core.view.descendants
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import kotlin.math.roundToInt

internal data class WidgetAppearance(val themed: Boolean, val opacity: Int) {
    val alpha get() = (opacity * 255f / 100).roundToInt()

    fun surface(context: Context): Int {
        if (!themed) return R.drawable.bg_widget_card
        return when (ThemeManager.getPaletteIndex(context)) {
            0 -> R.drawable.widget_surface_purple
            2 -> R.drawable.widget_surface_mint
            3 -> R.drawable.widget_surface_gold
            4 -> R.drawable.widget_surface_pink
            else -> R.drawable.widget_surface_blue
        }
    }

    fun preview(view: View) {
        val res = surface(view.context)
        if (view.getTag(R.id.widget_backplate) == res) {
            view.background.alpha = alpha
            return
        }
        view.setTag(R.id.widget_backplate, res)
        if (view is ViewGroup) {
            val original = view.context.getColor(R.color.widget_accent)
            val accent = widgetAccent(view.context)
            view.descendants.filterIsInstance<TextView>().filter { it.currentTextColor == original }
                .forEach { it.setTextColor(accent) }
        }
        view.background = view.context.getDrawable(res)?.mutate()?.apply {
            alpha = this@WidgetAppearance.alpha
        }
    }

    fun save(context: Context) {
        prefs(context).edit().putBoolean("themed", themed).putInt("opacity", opacity).apply()
        ScheduleWidgetUpdateService.triggerUpdate(context.applicationContext)
    }

    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("widget_style", Context.MODE_PRIVATE)
        fun read(context: Context) = prefs(context).let {
            WidgetAppearance(it.getBoolean("themed", false), it.getInt("opacity", 100).coerceIn(0, 100))
        }
    }
}

abstract class AdaptiveWidgetProvider : AppWidgetProvider() {
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        // onUpdate 会同步组件实例缓存，不能只传刚刚调整的那一个。
        val ids = manager.getAppWidgetIds(ComponentName(context, javaClass))
        if (ids.isNotEmpty()) onUpdate(context, manager, ids)
    }
}

internal fun RemoteViews.applyAppearance(
    context: Context, style: WidgetAppearance, width: Int, height: Int
) {
    setImageViewResource(R.id.widget_backplate, style.surface(context))
    setInt(R.id.widget_backplate, "setImageAlpha", style.alpha)
    val density = context.resources.displayMetrics.density
    fun px(dp: Int) = (dp * density).roundToInt()
    // 空间不足时优先保留第一门课完整的教室和时间，拉高后恢复提供方的双行布局。
    val minDoubleHeight = (138 * context.resources.configuration.fontScale.coerceAtLeast(1f)).roundToInt()
    if (height in 1 until minDoubleHeight) {
        when (layoutId) {
            R.layout.widget_exam -> setViewVisibility(R.id.exam_widget_next, View.GONE)
            R.layout.widget_next_course -> setViewVisibility(R.id.row_next, View.GONE)
            R.layout.widget_next_course_compact -> setViewVisibility(R.id.row_secondary, View.GONE)
        }
    }
    // 仅收起辅助内容，保留时间、地点和课程名。常规布局显式恢复静态页脚。
    val usableHeight = height / context.resources.configuration.fontScale.coerceAtLeast(1f)
    when (layoutId) {
        R.layout.widget_minimal -> {
            if (height > 0 && usableHeight < 145) setViewVisibility(R.id.tv_course_teacher, View.GONE)
            if (height > 0 && usableHeight < 118) setViewVisibility(R.id.tv_class_status, View.GONE)
        }
        R.layout.widget_week_view -> setViewVisibility(
            R.id.tv_week_total, if (height > 0 && usableHeight < 240) View.GONE else View.VISIBLE
        )
    }
    val inset = when {
        height in 1..125 || width in 1..135 -> 6
        width >= 300 && height >= 200 -> 14
        else -> 10
    }
    val vertical = if (height in 1..125) 4 else inset.coerceAtMost(10)
    setViewPadding(R.id.widget_container, px(inset), px(vertical), px(inset), px(vertical))
}

internal data class WidgetBounds(val width: Int, val height: Int)

internal data class WidgetSizes(val portrait: WidgetBounds, val landscape: WidgetBounds) {
    companion object {
        fun from(options: Bundle): WidgetSizes {
            val portrait = WidgetBounds(
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            )
            val landscape = WidgetBounds(
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH),
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
            )
            fun WidgetBounds.valid() = width > 0 && height > 0
            return WidgetSizes(if (portrait.valid()) portrait else landscape,
                if (landscape.valid()) landscape else portrait)
        }
    }

    fun render(context: Context, style: WidgetAppearance, views: RemoteViews): RemoteViews {
        @Suppress("DEPRECATION")
        fun build(bounds: WidgetBounds) = views.clone().apply {
            applyAppearance(context, style, bounds.width, bounds.height)
        }
        val normal = build(portrait)
        return if (portrait == landscape) normal else RemoteViews(build(landscape), normal)
    }
}

internal fun AppWidgetManager.submitStyled(context: Context, ids: IntArray, views: RemoteViews) {
    val style = WidgetAppearance.read(context)
    ids.groupBy { WidgetSizes.from(getAppWidgetOptions(it)) }.forEach { (sizes, group) ->
        updateAppWidget(group.toIntArray(), sizes.render(context, style, views))
    }
}
