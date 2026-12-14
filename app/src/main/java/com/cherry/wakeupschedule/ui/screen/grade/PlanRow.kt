package com.cherry.wakeupschedule.ui.screen.grade

import com.cherry.wakeupschedule.model.GradeEntity

internal data class PlanRow(val semester: Long, val course: String, val credit: String, val value: String) {
    fun released(grades: List<GradeEntity>): Boolean = course.isNotBlank() && grades.any {
        it.semesterId == semester && it.courseName.trim() == course.trim() && !GradeStats.isVoided(it) &&
            (it.score.isNotBlank() || it.percentageScore.isNotBlank())
    }

    fun simulation(score: Boolean, grades: List<GradeEntity>): SimulatedCourse? {
        if (released(grades)) return null
        val credits = credit.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return null
        val input = value.toDoubleOrNull() ?: return null
        if (score) {
            if (input !in 0.0..100.0) return null
            return SimulatedCourse(credits, GradeStats.estimateGradePoint(input), input >= GradeStats.PASS_SCORE)
        }
        if (input !in 0.0..5.0) return null
        return SimulatedCourse(credits, input, input >= 1)
    }
}
