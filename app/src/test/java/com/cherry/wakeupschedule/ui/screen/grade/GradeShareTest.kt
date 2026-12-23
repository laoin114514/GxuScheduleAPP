package com.cherry.wakeupschedule.ui.screen.grade

import com.cherry.wakeupschedule.model.GradeEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class GradeShareTest {
    @Test fun onlySharesAllowedFieldsAndPreservesRepeatedCourses() {
        val grade = GradeEntity(semesterId = 1, courseName = "数学", percentageScore = "89",
            studentId = "private-id", classId = "private-class", teacherName = "教师姓名", examNature = "期末")
        val rows = GradeShare.rows(listOf(grade, grade.copy(semesterId = 2, score = "良好"),
            grade.copy(scoreVoided = "是")), mapOf(1L to "大一上", 2L to "大一下"))
        assertEquals(listOf(
            listOf("数学", "89", "大一上 · 期末"),
            listOf("数学", "89", "大一上 · 期末 · 作废"),
            listOf("数学", "良好", "大一下 · 期末")
        ), rows.map { it.lines() })
    }
}
