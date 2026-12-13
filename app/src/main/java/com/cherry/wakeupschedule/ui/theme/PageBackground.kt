package com.cherry.wakeupschedule.ui.theme

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.core.graphics.ColorUtils

/** 浅色纸面与深色夜底共用当前调色板，顶部带少量主题色，向下收成中性底色。 */
object PageBackground {

    fun topColor(context: Context): Int {
        val palette = ThemeManager.currentPalette(context)
        palette.pageTop?.let { return it }
        return if (palette.isDark) {
            ColorUtils.blendARGB(palette.surface, palette.primary, 0.065f)
        } else {
            ColorUtils.blendARGB(palette.surface, palette.primary, 0.125f)
        }
    }

    /** 渐变底端色 */
    fun bottomColor(context: Context): Int {
        val palette = ThemeManager.currentPalette(context)
        palette.pageBottom?.let { return it }
        return if (palette.isDark) {
            ColorUtils.blendARGB(palette.surface, 0xFF000000.toInt(), 0.12f)
        } else {
            ColorUtils.blendARGB(palette.surface, palette.primary, 0.045f)
        }
    }

    /** 给页面根布局铺上渐变底（替换布局里的 @drawable/bg_page_gradient） */
    fun apply(root: View) {
        root.background = gradient(root.context)
    }

    fun gradient(context: Context) = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(topColor(context), bottomColor(context), bottomColor(context))
    )
}
