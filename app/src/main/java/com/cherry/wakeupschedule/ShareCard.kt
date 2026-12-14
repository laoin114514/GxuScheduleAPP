package com.cherry.wakeupschedule

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.lifecycle.lifecycleScope
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.screen.export.ScheduleShare
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import kotlinx.coroutines.launch

/** 只绘制显式选取的课程、成绩与场次，避免从页面截图带入个人编号。 */
internal fun BaseActivity.shareCard(lines: List<String>) {
    val theme = ThemeManager.currentPalette(this)
    val bitmap = Bitmap.createBitmap(1080, 700, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(theme.surface)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun draw(value: String, y: Float, size: Float, tint: Int) {
        val text = value.replace("\n", " ")
        paint.color = tint
        paint.textSize = size
        paint.textSize = size * minOf(1f, 904f / paint.measureText(text).coerceAtLeast(1f))
        canvas.drawText(text, 88f, y, paint)
    }
    draw("西大课栈    /    成绩记录", 110f, 38f, theme.primary)
    draw(lines[0], 244f, 60f, theme.onSurface)
    draw(lines[1], 450f, 148f, theme.primary)
    draw(lines[2], 594f, 40f, theme.onSurfaceVariant)
    lifecycleScope.launch {
        val file = ScheduleShare.prepareShareFile(applicationContext, bitmap, "score_${System.currentTimeMillis()}.png")
        bitmap.recycle()
        if (file == null) AppToast.warn(this@shareCard, "无法生成分享图")
        else runCatching { startActivity(ScheduleShare.buildShareIntent(this@shareCard, file, "分享脱敏成绩")) }
            .onFailure { AppToast.warn(this@shareCard, "无法打开分享面板") }
    }
}
