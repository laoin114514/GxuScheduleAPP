package com.cherry.wakeupschedule.ui.theme

import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.core.graphics.ColorUtils

/** 浅色纸面与深色夜底共用当前调色板，顶部带少量主题色，向下收成中性底色。 */
object PageBackground {

    fun apply(root: View) {
        val palette = ThemeManager.currentPalette(root.context)
        val top = palette.pageTop ?: ColorUtils.blendARGB(
            palette.surface, palette.primary, if (palette.isDark) 0.065f else 0.125f
        )
        val bottom = palette.pageBottom ?: if (palette.isDark) {
            ColorUtils.blendARGB(palette.surface, 0xFF000000.toInt(), 0.12f)
        } else {
            ColorUtils.blendARGB(palette.surface, palette.primary, 0.045f)
        }
        root.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(top, bottom, bottom)
        )
    }

    /** 课表的半透明课程格与斜向渐变叠色。页面、主题预览和导出使用同一组端点。 */
    fun scheduleGradient(palette: M3ColorPalette): GradientDrawable {
        val top = palette.pageTop ?: ColorUtils.blendARGB(
            palette.surface, palette.primary, if (palette.isDark) 0.10f else 0.26f
        )
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(top, scheduleBottom(palette))
        )
    }

    fun scheduleBottom(palette: M3ColorPalette): Int = palette.pageBottom ?: if (palette.isDark) {
        ColorUtils.blendARGB(palette.surface, 0xFF000000.toInt(), 0.20f)
    } else {
        ColorUtils.blendARGB(palette.surface, palette.primary, 0.14f)
    }
}
