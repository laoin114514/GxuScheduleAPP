package com.cherry.wakeupschedule.classschedule

import com.cherry.wakeupschedule.ui.screen.classschedule.ClassCourseUi
import com.cherry.wakeupschedule.ui.screen.classschedule.currentWeekOf
import com.cherry.wakeupschedule.ui.screen.classschedule.filterByWeek
import com.cherry.wakeupschedule.ui.screen.classschedule.groupByDay
import com.cherry.wakeupschedule.ui.screen.classschedule.weekBit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ClassScheduleModels] 的纯逻辑测试（JUnit4 / 纯 JVM，不依赖 Android）。
 *
 * 覆盖：周次位图过滤、按星期分组（空日不输出）、组内按节次排序、默认周推算。
 */
class ClassScheduleModelsTest {

    /** 构造位图：bit0 = 第 1 周 */
    private fun bitmap(vararg weeks: Int): Long =
        weeks.fold(0L) { acc, week -> acc or (1L shl (week - 1)) }

    private fun bitmapOf(range: IntRange): Long =
        bitmap(*range.toList().toIntArray())

    private fun course(
        name: String = "课程",
        day: Int = 1,
        start: Int = 1,
        weekBitmap: Long = 0L,
        weekText: String = "",
        teacher: String = "教师",
        classroom: String = "教室",
        periods: String = "第1-2节"
    ): ClassCourseUi = ClassCourseUi(
        dayOfWeek = day,
        courseName = name,
        teacher = teacher,
        classroom = classroom,
        periodText = periods,
        weekText = weekText,
        weekBitmap = weekBitmap,
        startPeriod = start
    )

    // ── 周次位过滤 ────────────────────────────────────────

    @Test
    fun `第N周位过滤只保留该周有位图的课程`() {
        val oddWeeks = course(name = "单周课", weekBitmap = bitmap(1, 3, 5), weekText = "1-5周(单)")
        val firstThree = course(name = "1-3周课", weekBitmap = bitmapOf(1..3), weekText = "1-3周")
        val courses = listOf(oddWeeks, firstThree)

        assertEquals(
            listOf("单周课", "1-3周课"),
            filterByWeek(courses, 1).map { it.courseName }
        )
        assertEquals(
            listOf("1-3周课"),
            filterByWeek(courses, 2).map { it.courseName }
        )
        assertEquals(
            listOf("单周课", "1-3周课"),
            filterByWeek(courses, 3).map { it.courseName }
        )
        assertTrue("第4周两门课都没有排课", filterByWeek(courses, 4).isEmpty())
        assertTrue("周次 0 是非法值", filterByWeek(courses, 0).isEmpty())
    }

    @Test
    fun `weekBit 支持第64周边界且越界周为 false`() {
        val lastWeekOnly = course(weekBitmap = bitmap(64))

        assertTrue(weekBit(lastWeekOnly, 64))
        assertFalse(weekBit(lastWeekOnly, 63))
        assertFalse(weekBit(lastWeekOnly, 0))
        assertFalse(weekBit(lastWeekOnly, 65))
    }

    @Test
    fun `没有周次信息时按每周都有处理_但原文解析不出时不冒充每周`() {
        val noWeekInfo = course(weekBitmap = 0L, weekText = "")
        assertTrue(weekBit(noWeekInfo, 1))
        assertTrue(weekBit(noWeekInfo, 20))

        val unparsableText = course(weekBitmap = 0L, weekText = "待定")
        assertFalse("有位图缺失但原文存在时不应显示为每周都有", weekBit(unparsableText, 1))
    }

    // ── 按星期分组 ────────────────────────────────────────

    @Test
    fun `按星期分组且没有课的星期不输出`() {
        val courses = listOf(
            course(name = "周一课", day = 1, start = 1),
            course(name = "周三课", day = 3, start = 3),
            course(name = "周日课", day = 7, start = 5)
        )

        val sections = groupByDay(courses)

        assertEquals(listOf("星期一", "星期三", "星期日"), sections.map { it.title })
        assertEquals(listOf(1, 3, 7), sections.map { it.dayOfWeek })
        assertEquals(listOf("周一课"), sections[0].courses.map { it.courseName })
    }

    @Test
    fun `组内按起始节次升序_节次相同再按课程名排序`() {
        val courses = listOf(
            course(name = "英语", day = 2, start = 5),
            course(name = "数据结构", day = 2, start = 3),
            course(name = "高等数学", day = 2, start = 3),
            course(name = "大学物理", day = 2, start = 1)
        )

        val section = groupByDay(courses).single()

        assertEquals("星期二", section.title)
        assertEquals(
            listOf("大学物理", "数据结构", "高等数学", "英语"),
            section.courses.map { it.courseName }
        )
        assertEquals(listOf(1, 3, 3, 5), section.courses.map { it.startPeriod })
    }

    @Test
    fun `没有星期的课程归入未安排时间组并排在最后`() {
        val courses = listOf(
            course(name = "实践环节", day = 0, start = 0),
            course(name = "周一课", day = 1, start = 1)
        )

        val sections = groupByDay(courses)

        assertEquals(listOf("星期一", "未安排时间"), sections.map { it.title })
        assertEquals(listOf("实践环节"), sections[1].courses.map { it.courseName })
    }

    @Test
    fun `空列表分组不会产生空分组`() {
        assertTrue(groupByDay(emptyList()).isEmpty())
    }

    // ── 默认周推算 ────────────────────────────────────────

    @Test
    fun `默认周按学期开始日期推算并夹在1到N周`() {
        val startDate = 1_000_000L
        val week = 7L * 24L * 60L * 60L * 1000L

        assertEquals("学期第一天是第1周", 1, currentWeekOf(startDate, startDate, 20))
        assertEquals("第7天仍是第1周", 1, currentWeekOf(startDate, startDate + week - 1, 20))
        assertEquals("第8天进入第2周", 2, currentWeekOf(startDate, startDate + week, 20))
        assertEquals("超出总周数时夹到第N周", 20, currentWeekOf(startDate, startDate + 100 * week, 20))
        assertEquals("学期还没开始时按第1周", 1, currentWeekOf(startDate, startDate - 5 * week, 20))
        assertEquals("开始日期未知时按第1周", 1, currentWeekOf(0L, startDate, 20))
        assertEquals("总周数非法时按1周处理", 1, currentWeekOf(startDate, startDate, 0))
    }
}
