package com.cherry.wakeupschedule.widget

import android.content.Context
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.M3ColorPalette

/** Resolve against the widget host configuration, including when the app is closed. */
internal fun widgetAccent(context: Context): Int {
    val index = ThemeManager.getPaletteIndex(context).coerceIn(0, 4)
    val palette = if (ThemeManager.isDarkMode(context)) M3ColorPalette.DARK_PALETTES[index]
        else M3ColorPalette.LIGHT_PALETTES[index]
    return palette.labelInk(palette.primary, context.getColor(R.color.widget_card_bg))
}
