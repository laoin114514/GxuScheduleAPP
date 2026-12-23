package com.cherry.wakeupschedule.ui.screen.schedule

import com.cherry.wakeupschedule.model.Course
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.service.TimeTableManager.TimeSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class WeekExamTest {
    private val monday = LocalDate.of(2026, 7, 13)
    private val slots = listOf(TimeSlot(1, "08:00", "08:45"), TimeSlot(2, "08:55", "09:40"),
        TimeSlot(3, "10:00", "10:45"), TimeSlot(4, "", ""))
    private val course = Course(name = "数学", teacher = "", classroom = "", dayOfWeek = 1,
        startTime = 3, endTime = 3, color = 7, semesterId = 2, courseCode = "M1")
    private val exam = ExamScheduleEntity(courseName = "数学", semesterId = 2,
        courseCode = "M1", examTime = "2026-07-16(08:00-10:00)")
    private fun place(entry: ExamScheduleEntity) = placeExam(entry, monday, 12,
        listOf(course.copy(semesterId = 1, color = 1), course), slots)

    @Test fun matchesSemesterAndUsesExclusiveEnd() {
        val cell = place(exam)!!.cell
        assertEquals(7, cell.color)
        assertEquals(4, cell.dayOfWeek)
        assertEquals(1, cell.startTime)
        assertEquals(2, cell.endTime)
        assertEquals(7, place(exam.copy(courseName = "高等数学"))!!.cell.color)
    }

    @Test fun skipsUnknownAndOtherWeek() {
        assertNull(place(exam.copy(examTime = "2026-07-16")))
        assertNull(place(exam.copy(examTime = "2026-07-20(08:00-09:00)")))
    }

    @Test fun betweenSlotsKeepsExactStart() {
        val block = place(exam.copy(examTime = "2026-07-16(09:51-09:59)"))!!
        assertEquals(3, block.cell.startTime)
        assertEquals("09:51", block.start)
    }
}
