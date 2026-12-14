package com.cherry.wakeupschedule.ui.screen.grade

import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import com.cherry.wakeupschedule.model.GradeEntity
import java.io.OutputStream

internal object GradeExport {
    fun rows(grades: List<GradeEntity>, labels: Map<Long, String>): List<List<String>> =
        listOf(listOf("学期","课程","考试性质","总评","学分","绩点","学分绩点","状态")) + grades.map {
            listOf(labels[it.semesterId].orEmpty(), it.courseName, it.examNature, it.score.ifBlank { it.percentageScore },
                it.credits, it.gradePoint, it.creditGradePoint, when {
                    GradeStats.isVoided(it) -> "作废"
                    GradeStats.isFailed(it) -> "未通过"
                    GradeStats.isPassed(it) -> "通过"
                    else -> "未出分"
                })
        }

    fun csv(data: List<List<String>>): String = "\uFEFF" + data.joinToString("\r\n") { row ->
        row.joinToString(",") { raw ->
            val safe = if (raw.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'$raw" else raw
            "\"" + safe.replace("\"", "\"\"") + "\""
        }
    }

    fun pdf(data: List<List<String>>, output: OutputStream) {
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f }
        val doc = PdfDocument()
        try {
            var number = 0
            fun page(): PdfDocument.Page {
                val sheet = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, ++number).create())
                sheet.canvas.drawText("西大课栈    /    成绩记录                                      第 $number 页", 32f, 36f, paint)
                sheet.canvas.drawText(data.first().joinToString("  ·  "), 32f, 62f, paint)
                return sheet
            }
            var current = page()
            var top = 80
            for (row in data.drop(1)) {
                val text = row.joinToString("  ·  ") { it.ifBlank { "—" } }
                val block = StaticLayout.Builder.obtain(text, 0, text.length, paint, 530).build()
                if (top + block.height > 804) {
                    doc.finishPage(current)
                    current = page()
                    top = 80
                }
                current.canvas.save()
                current.canvas.translate(32f, top.toFloat())
                block.draw(current.canvas)
                current.canvas.restore()
                top += block.height + 10
            }
            doc.finishPage(current)
            doc.writeTo(output)
        } finally {
            doc.close()
        }
    }
}
