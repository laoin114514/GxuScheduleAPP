package com.cherry.wakeupschedule.ui.screen.schedule

import com.cherry.wakeupschedule.model.Course
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.service.TimeTableManager.TimeSlot
import com.cherry.wakeupschedule.ui.screen.exam.ExamScheduleStats
import java.time.LocalDate
import java.time.ZoneId

/** 只用于周视图。借用课程的格子坐标和颜色，不写入课程库或课程提醒。 */
internal data class WeekExam(val cell: Course, val exam: ExamScheduleEntity, val start: String)

internal fun placeExam(
    exam: ExamScheduleEntity, monday: LocalDate, week: Int, courses: List<Course>, slots: List<TimeSlot>
): WeekExam? {
    val date = ExamScheduleStats.dateOf(exam.examTime) ?: return null
    if (date < monday || date >= monday.plusDays(7)) return null
    val start = ExamScheduleStats.startAt(exam.examTime) ?: return null
    val end = ExamScheduleStats.endAt(exam.examTime) ?: return null
    val zone = ZoneId.systemDefault()
    fun millis(raw: String): Long? {
        val hour = raw.substringBefore(':').toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val minute = raw.substringAfter(':', "").toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        return date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    }
    val nodes = slots.mapNotNull { slot ->
        val from = millis(slot.startTime) ?: return@mapNotNull null
        val until = millis(slot.endTime) ?: return@mapNotNull null
        if (until > from && from < end && until > start) slot.node else null
    }
    // 课间或晚于末节的考试放在最近节次，格子和详情均显示真实考试时间。
    val first = nodes.minOrNull() ?: slots.mapNotNull { slot ->
        val from = millis(slot.startTime) ?: return@mapNotNull null
        val until = millis(slot.endTime) ?: return@mapNotNull null
        slot.node to maxOf(from - end, start - until)
    }.minByOrNull { it.second }?.first ?: return null
    val matches = courses.filter { it.semesterId == exam.semesterId }
    val course = matches.firstOrNull { exam.courseCode.isNotBlank() && it.courseCode == exam.courseCode &&
        it.name == exam.courseName } ?: matches.firstOrNull { it.name == exam.courseName }
        ?: matches.firstOrNull { exam.courseCode.isNotBlank() && it.courseCode == exam.courseCode }
    val color = course?.color ?: (exam.courseName.hashCode() and Int.MAX_VALUE) %
        com.cherry.wakeupschedule.ui.theme.ThemeManager.getCourseColors().size + 1
    val cell = Course(name = exam.courseName, teacher = exam.teacher,
        classroom = ExamScheduleStats.locationLabel(exam), dayOfWeek = date.dayOfWeek.value,
        startTime = first, endTime = nodes.maxOrNull() ?: first, color = color,
        weekBitmap = Course.bitmapFromRange(week, week), courseCategory = "考试", semesterId = exam.semesterId)
    return WeekExam(cell, exam, java.time.Instant.ofEpochMilli(start).atZone(zone).toLocalTime().toString())
}
