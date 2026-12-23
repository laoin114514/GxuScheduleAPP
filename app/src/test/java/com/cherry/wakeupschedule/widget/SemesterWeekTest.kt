package com.cherry.wakeupschedule.widget

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class SemesterWeekTest {
    @Test fun boundariesAndSemesterSwitch() {
        val zone = ZoneId.of("Asia/Shanghai")
        val start = LocalDate.of(2026, 9, 7)
        fun time(day: Long) = start.plusDays(day).atStartOfDay(zone).toInstant().toEpochMilli()
        fun week(day: Long, weeks: Int = 19) = SemesterWeek.at(time(0), weeks, time(day), zone)
        assertEquals(SemesterWeek.BEFORE, week(-1))
        assertEquals(1, week(0))
        assertEquals(1, week(6))
        assertEquals(2, week(7))
        assertEquals(19, week(132))
        assertEquals(SemesterWeek.AFTER, week(133))
        assertEquals(20, week(133, 20))
        assertEquals(SemesterWeek.AFTER, week(140, 20))
        assertEquals("本学期最后一周", SemesterWeek.remaining(19, 19))
        assertEquals("学期已结束", SemesterWeek.remaining(week(133), 19))
    }

    @Test fun daylightSavingDoesNotShiftMonday() {
        val zone = ZoneId.of("America/New_York")
        val monday = LocalDate.of(2026, 3, 2)
        fun time(day: Long) = monday.plusDays(day).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(2, SemesterWeek.at(time(0), 20, time(7), zone))
    }
}
