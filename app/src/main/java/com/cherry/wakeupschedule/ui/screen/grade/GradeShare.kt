package com.cherry.wakeupschedule.ui.screen.grade

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.cherry.wakeupschedule.model.GradeEntity
import com.cherry.wakeupschedule.ui.screen.export.ScheduleShare
import com.cherry.wakeupschedule.ui.theme.M3ColorPalette
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object GradeShare {
    // 绘图层只接收允许公开的字段，不传递原始成绩、教务响应或页面截图。
    data class Row(val course: String, val score: String, val caption: String) {
        fun lines() = listOf(course, score, caption)
    }

    fun row(grade: GradeEntity, labels: Map<Long, String>) = Row(
        grade.courseName,
        grade.score.ifBlank { grade.percentageScore }.ifBlank { "未出分" },
        listOf(labels[grade.semesterId].orEmpty(), grade.examNature,
            if (GradeStats.isVoided(grade)) "作废" else "")
            .filter(String::isNotBlank).joinToString(" · ")
    )

    fun rows(grades: List<GradeEntity>, labels: Map<Long, String>): List<Row> =
        grades.groupBy { it.semesterId }.values.flatten().map { row(it, labels) }

    suspend fun prepare(context: Context, rows: List<Row>): Intent {
        val palette = ThemeManager.currentPalette(context)
        val app = context.applicationContext
        return withContext(Dispatchers.Default) {
            val pages = rows.chunked(18)
            val stamp = System.currentTimeMillis()
            val files = pages.mapIndexed { index, page ->
                val bitmap = render(page, index + 1, pages.size, palette)
                try {
                    checkNotNull(ScheduleShare.prepareShareFile(app, bitmap, "grades_${stamp}_${index + 1}.png"))
                } finally {
                    bitmap.recycle()
                }
            }
            ScheduleShare.buildShareIntent(app, files, "分享脱敏成绩")
        }
    }

    private fun render(rows: List<Row>, page: Int, count: Int, colors: M3ColorPalette): Bitmap {
        val bitmap = Bitmap.createBitmap(1080, 230 + rows.size * 136, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(colors.surface)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun text(value: String, x: Float, y: Float, width: Float, size: Float, color: Int, right: Boolean = false) {
            val line = value.replace('\n', ' ')
            paint.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
            paint.color = color
            paint.textSize = size
            paint.textSize = size * minOf(1f, width / paint.measureText(line).coerceAtLeast(1f))
            canvas.drawText(line, x, y, paint)
        }
        text("西大课栈    /    成绩记录", 64f, 94f, 740f, 44f, colors.primary)
        text("$page / $count", 1016f, 94f, 180f, 32f, colors.onSurfaceVariant, true)
        rows.forEachIndexed { index, row ->
            val y = 156f + index * 136f
            paint.color = colors.outlineVariant
            canvas.drawLine(64f, y, 1016f, y, paint)
            text(row.course, 64f, y + 56, 720f, 40f, colors.onSurface)
            text(row.caption, 64f, y + 104, 720f, 30f, colors.onSurfaceVariant)
            text(row.score, 1016f, y + 86, 200f, 54f, colors.primary, true)
        }
        return bitmap
    }
}
