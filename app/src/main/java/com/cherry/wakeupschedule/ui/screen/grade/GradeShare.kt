package com.cherry.wakeupschedule.ui.screen.grade

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import com.cherry.wakeupschedule.model.GradeEntity
import com.cherry.wakeupschedule.ui.screen.export.ScheduleShare
import com.cherry.wakeupschedule.ui.theme.M3ColorPalette
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.gxu.jwxt.model.GradeDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object GradeShare {
    // 限定可分享字段，禁止把原始教务明细行、标识符或页面截图传入绘图层。
    data class Part(val score: String = "—", val weight: String = "")

    data class Row(
        val course: String, val score: String, val caption: String,
        val usual: Part = Part(), val finalExam: Part = Part()
    )

    private fun part(score: String?, ratio: String?): Part {
        val percent = ratio.orEmpty().trim().trimEnd('%', '％').trim()
        val weight = if (percent.toDoubleOrNull()?.let { it in 0.0..100.0 } == true) "$percent%" else ""
        return Part(score.orEmpty().trim().ifBlank { "—" }, weight)
    }

    fun row(grade: GradeEntity, labels: Map<Long, String>, detail: GradeDetail? = null) = Row(
        grade.courseName,
        grade.score.ifBlank { grade.percentageScore }.ifBlank { detail?.totalScore.orEmpty() }.ifBlank { "未出分" },
        listOf(labels[grade.semesterId].orEmpty(), grade.examNature,
            if (GradeStats.isVoided(grade)) "作废" else "")
            .filter(String::isNotBlank).joinToString(" · "),
        part(detail?.usualScore, detail?.usualRatio),
        part(detail?.finalScore, detail?.finalRatio)
    )

    fun rows(
        grades: List<GradeEntity>, labels: Map<Long, String>, details: Map<GradeEntity, GradeDetail> = emptyMap()
    ): List<Row> = grades.groupBy { it.semesterId }.values.flatten().map { row(it, labels, details[it]) }

    suspend fun prepare(context: Context, rows: List<Row>): Intent {
        val palette = ThemeManager.currentPalette(context)
        val app = context.applicationContext
        return withContext(Dispatchers.Default) {
            val pages = rows.chunked(12)
            val stamp = System.currentTimeMillis()
            val files = pages.mapIndexed { index, page ->
                val bitmap = if (rows.size == 1) Artwork(palette, 1080).single(page.single())
                    else Artwork(palette, 218 + page.size * 190).listPage(page, index + 1, pages.size)
                try {
                    checkNotNull(ScheduleShare.prepareShareFile(app, bitmap, "grades_${stamp}_${index + 1}.png"))
                } finally {
                    bitmap.recycle()
                }
            }
            ScheduleShare.buildShareIntent(app, files, "分享脱敏成绩")
        }
    }

    private class Artwork(private val colors: M3ColorPalette, height: Int) {
        private val bitmap = Bitmap.createBitmap(1080, height, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(bitmap).apply { drawColor(colors.surface) }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val branch = ColorUtils.blendARGB(colors.surface, colors.primary, 0.48f)

        private fun text(
            value: String, x: Float, y: Float, width: Float, size: Float, color: Int,
            align: Paint.Align = Paint.Align.CENTER, bold: Boolean = false
        ) {
            val line = value.replace('\n', ' ')
            paint.textAlign = align
            paint.color = color
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textSize = size
            paint.textSize = size * minOf(1f, width / paint.measureText(line).coerceAtLeast(1f))
            canvas.drawText(line, x, y - (paint.ascent() + paint.descent()) / 2, paint)
        }

        /** 长课程名先换行再缩放，尽量保留可读字号。 */
        private fun courseName(name: String, x: Float, y: Float, width: Float, size: Float, align: Paint.Align) {
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = size
            if (paint.measureText(name) <= width * 1.18f) {
                text(name, x, y, width, size, colors.onSurface, align, true)
                return
            }
            val layout = android.text.StaticLayout.Builder.obtain(
                name, 0, name.length, android.text.TextPaint(paint).apply { textAlign = Paint.Align.LEFT },
                maxOf(width.toInt(), kotlin.math.ceil(paint.measureText(name) / 2).toInt())
            ).setMaxLines(2).build()
            val split = layout.getLineStart(1)
            val small = size * 0.9f
            text(name.take(split).trim(), x, y - size * 0.56f, width, small, colors.onSurface, align, true)
            text(name.drop(split).trim(), x, y + size * 0.56f, width, small, colors.onSurface, align, true)
        }

        private fun header(right: String) {
            paint.color = colors.primary
            for (i in 0..2) {
                val x = 54f + i * 16
                canvas.drawRoundRect(x, 75f - i * 10, x + 11, 96f, 5f, 5f, paint)
            }
            text("西大课栈", 114f, 75f, 220f, 36f, colors.primary, Paint.Align.LEFT, true)
            text(right, 1026f, 75f, 660f, 32f, colors.onSurfaceVariant, Paint.Align.RIGHT)
            paint.color = colors.outlineVariant
            canvas.drawLine(54f, 142f, 1026f, 142f, paint)
        }

        // 在局部坐标中绘制向下分叉的圆角连线，批量图旋转后向右展开。
        private fun fork(x: Float, y: Float, span: Float, depth: Float, horizontal: Boolean) {
            canvas.save()
            canvas.translate(x, y)
            if (horizontal) canvas.rotate(-90f)
            paint.color = branch
            paint.strokeWidth = if (horizontal) 3f else 5f
            paint.style = Paint.Style.STROKE
            val path = Path()
            for (side in listOf(-1, 1)) {
                val end = side * span
                path.moveTo(0f, 0f)
                path.cubicTo(0f, depth * 0.85f, end, depth * 0.15f, end, depth)
            }
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(0f, 0f, if (horizontal) 5f else 8f, paint)
            canvas.restore()
        }

        fun single(row: Row): Bitmap {
            header(row.caption.ifBlank { "成绩记录" })
            courseName(row.course, 540f, 240f, 950f, 64f, Paint.Align.CENTER)
            text("总评成绩", 540f, 355f, 540f, 36f, colors.onSurfaceVariant)
            text(row.score, 540f, 495f, 800f, 194f, colors.primary, bold = true)
            fork(540f, 625f, 252f, 103f, false)
            fun panel(x: Float, label: String, part: Part, accent: Int) {
                paint.color = ColorUtils.blendARGB(colors.surface, accent, 0.10f)
                canvas.drawRoundRect(x - 232, 728f, x + 232, 1018f, 38f, 38f, paint)
                paint.color = accent
                canvas.drawCircle(x, 728f, 9f, paint)
                text(label, x, 795f, 375f, 38f, colors.onSurface)
                text(part.score, x, if (part.weight.isEmpty()) 907f else 878f, 386f, 88f, accent, bold = true)
                if (part.weight.isNotEmpty()) {
                    text("占比 ${part.weight}", x, 959f, 380f, 33f, colors.onSurfaceVariant)
                }
            }
            panel(288f, "平时成绩", row.usual, colors.primary)
            panel(792f, "期末成绩", row.finalExam, colors.tertiary)
            return bitmap
        }

        fun listPage(rows: List<Row>, page: Int, count: Int): Bitmap {
            header("成绩记录    ·    $page / $count")
            rows.forEachIndexed { index, row ->
                val y = 250f + index * 190f
                if (index > 0) {
                    paint.color = colors.outlineVariant
                    canvas.drawLine(54f, y - 95, 1026f, y - 95, paint)
                }
                courseName(row.course, 54f, y - 26, 366f, 38f, Paint.Align.LEFT)
                text(row.caption, 54f, y + 42, 366f, 29f, colors.onSurfaceVariant, Paint.Align.LEFT)
                text("总评", 517f, y - 39, 148f, 26f, colors.onSurfaceVariant)
                text(row.score, 517f, y + 17, 148f, 58f, colors.primary, bold = true)
                fork(610f, y, 40f, 64f, true)
                fun line(label: String, part: Part, center: Float, accent: Int) {
                    paint.color = ColorUtils.blendARGB(colors.surface, accent, 0.09f)
                    canvas.drawRoundRect(674f, center - 34, 1026f, center + 34, 18f, 18f, paint)
                    text(label, 699f, center, 78f, 32f, colors.onSurface, Paint.Align.LEFT)
                    text(part.weight, 826f, center, 96f, 27f, colors.onSurfaceVariant)
                    text(part.score, 1002f, center, 116f, 37f, accent, Paint.Align.RIGHT, true)
                }
                line("平时", row.usual, y - 40, colors.primary)
                line("期末", row.finalExam, y + 40, colors.tertiary)
            }
            return bitmap
        }
    }
}
