package com.cherry.wakeupschedule.ui.screen.grade

import com.cherry.wakeupschedule.model.GradeEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import com.gxu.jwxt.model.GradeDetail

class GradeShareTest {
    @Test fun onlySharesAllowedFieldsAndPreservesRepeatedCourses() {
        val grade = GradeEntity(semesterId = 1, courseName = "数学", percentageScore = "89",
            studentId = "private-id", classId = "private-class", teacherName = "教师姓名", examNature = "期末")
        val rows = GradeShare.rows(listOf(grade, grade.copy(semesterId = 2, score = "良好"),
            grade.copy(scoreVoided = "是")), mapOf(1L to "大一上", 2L to "大一下"))
        assertEquals(listOf(
            GradeShare.Row("数学", "89", "大一上 · 期末"),
            GradeShare.Row("数学", "89", "大一上 · 期末 · 作废"),
            GradeShare.Row("数学", "良好", "大一下 · 期末")
        ), rows)
    }

    @Test fun sharesOnlyStructuredScoresAndNormalizesWeights() {
        val grade = GradeEntity(semesterId = 2, courseName = "数学", score = "86")
        val detail = GradeDetail().apply {
            usualScore = "95"
            usualRatio = "40%"
            finalRatio = "60"
            addRow("学号", "private-id")
        }
        val row = GradeShare.row(grade, emptyMap(), detail)
        assertEquals(GradeShare.Part("95", "40%"), row.usual)
        assertEquals(GradeShare.Part("—", "60%"), row.finalExam)
        assertEquals("86", row.score)
    }
}
