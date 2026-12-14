package com.cherry.wakeupschedule.ui.screen.exam

import com.cherry.wakeupschedule.model.ExamScheduleEntity
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

internal object ExamEvents {
    fun key(e: ExamScheduleEntity): String {
        val id = listOf(e.semesterId, e.paperId, e.courseCode, e.courseName, e.examName, e.teachingClassName)
        return UUID.nameUUIDFromBytes(id.joinToString("\u0000").toByteArray()).toString()
    }

    fun conflict(a: ExamScheduleEntity, b: ExamScheduleEntity): String? {
        val x = ExamScheduleStats.startAt(a.examTime) ?: return null
        val y = ExamScheduleStats.startAt(b.examTime) ?: return null
        val endX = ExamScheduleStats.endAt(a.examTime) ?: return null
        val endY = ExamScheduleStats.endAt(b.examTime) ?: return null
        return when {
            x < endY && y < endX -> "时间冲突"
            maxOf(x,y) - minOf(endX,endY) < 30 * 60000 -> "间隔不足 30 分钟"
            ExamScheduleStats.dateOf(a.examTime) == ExamScheduleStats.dateOf(b.examTime) -> "同日考试"
            else -> null
        }
    }

    private fun escape(raw: String) = raw.replace("\\","\\\\").replace("\r","").replace("\n","\\n")
        .replace(",", "\\,").replace(";", "\\;")

    private fun fold(line: String): String = buildString {
        var bytes = 0
        line.codePoints().forEachOrdered {
            val ch = String(Character.toChars(it))
            val count = ch.toByteArray().size
            if (bytes + count > 75) {
                append("\r\n ")
                bytes = 1
            }
            append(ch)
            bytes += count
        }
    }

    fun ics(exams: List<ExamScheduleEntity>, now: Long = System.currentTimeMillis()): String {
        val formatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", java.util.Locale.ROOT).withZone(ZoneOffset.UTC)
        fun stamp(time: Long) = formatter.format(Instant.ofEpochMilli(time))
        val lines = mutableListOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//GXU Schedule//Exams//ZH")
        for (exam in exams) {
            val start = ExamScheduleStats.startAt(exam.examTime) ?: continue
            val end = ExamScheduleStats.endAt(exam.examTime) ?: continue
            lines += listOf("BEGIN:VEVENT", "UID:${key(exam)}@gxu-schedule", "DTSTAMP:${stamp(now)}",
                "SEQUENCE:${exam.updatedAt / 1000}", "DTSTART:${stamp(start)}", "DTEND:${stamp(end)}",
                "SUMMARY:${escape(exam.courseName)}", "DESCRIPTION:${escape(exam.examName)}",
                "LOCATION:${escape(ExamScheduleStats.locationLabel(exam))}", "END:VEVENT")
        }
        lines += "END:VCALENDAR"
        return lines.joinToString("\r\n", postfix = "\r\n", transform = ::fold)
    }
}
