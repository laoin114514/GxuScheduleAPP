package com.cherry.wakeupschedule.widget

import java.time.Instant
import java.time.ZoneId

/** 非教学日使用课程位图范围以外的标记，避免把假期映射到首周或末周。 */
internal object SemesterWeek {
    const val BEFORE = 0
    const val AFTER = -1

    fun at(start: Long, weeks: Int, time: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        fun day(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()
        val days = day(time) - day(start)
        return when {
            days < 0 -> BEFORE
            days >= weeks * 7L -> AFTER
            else -> (days / 7).toInt() + 1
        }
    }

    fun label(week: Int) = when (week) {
        BEFORE -> "尚未开学"
        AFTER -> "学期已结束"
        else -> "第${week}周"
    }

    fun remaining(week: Int, total: Int) = when (week) {
        BEFORE, AFTER -> label(week)
        total -> "本学期最后一周"
        else -> "本学期还剩 ${total - week} 周"
    }
}
