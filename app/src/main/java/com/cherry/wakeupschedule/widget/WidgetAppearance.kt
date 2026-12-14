package com.cherry.wakeupschedule.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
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
        view.background = view.context.getDrawable(surface(view.context))?.mutate()?.apply {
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
            R.layout.widget_next_course -> setViewVisibility(R.id.row_next, View.GONE)
            R.layout.widget_next_course_compact -> setViewVisibility(R.id.row_secondary, View.GONE)
        }
    }
    val inset = when {
        height in 1..125 || width in 1..135 -> 6
        width >= 300 && height >= 200 -> 14
        else -> 10
    }
    val vertical = if (height in 1..125) 4 else inset.coerceAtMost(10)
    setViewPadding(R.id.widget_container, px(inset), px(vertical), px(inset), px(vertical))
}

internal fun AppWidgetManager.submitStyled(context: Context, ids: IntArray, views: RemoteViews) {
    val style = WidgetAppearance.read(context)
    // 同一种组件的不同实例可能有不同尺寸。按尺寸分组，避免重复创建大课表。
    ids.groupBy { id ->
        val options = getAppWidgetOptions(id)
        options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) to
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
    }.forEach { (size, group) ->
        @Suppress("DEPRECATION")
        val copy = views.clone()
        copy.applyAppearance(context, style, size.first, size.second)
        updateAppWidget(group.toIntArray(), copy)
    }
}
