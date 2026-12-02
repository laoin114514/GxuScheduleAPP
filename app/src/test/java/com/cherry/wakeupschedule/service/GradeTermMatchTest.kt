package com.cherry.wakeupschedule.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [matchesSemester] 的单元测试：GPA 一键计算把「一次拉回的全量成绩」分组落库，
 * 归错学期会直接把成绩写进别的学期，所以匹配规则要有明确测试。
 */
class GradeTermMatchTest {

    @Test
    fun `同年同学期应该匹配`() {
        assertTrue(matchesSemester("2024-2025", "3", "2024", "3"))
        assertTrue(matchesSemester("2024-2025", "12", "2024", "12"))
    }

    @Test
    fun `年份不同不应匹配`() {
        assertFalse(matchesSemester("2024-2025", "3", "2023", "3"))
        assertFalse(matchesSemester("2025-2026", "12", "2024", "12"))
    }

    @Test
    fun `学期不同不应匹配`() {
        assertFalse(matchesSemester("2024-2025", "3", "2024", "12"))
        assertFalse(matchesSemester("2024-2025", "12", "2024", "3"))
    }

    @Test
    fun `教务字段缺失时不匹配`() {
        assertFalse(matchesSemester("2024-2025", "3", null, "3"))
        assertFalse(matchesSemester("2024-2025", "3", "2024", null))
        assertFalse(matchesSemester("2024-2025", "3", "", ""))
        assertFalse(matchesSemester("2024-2025", "3", " ", " "))
    }

    @Test
    fun `字段带空白时应先裁剪再比较`() {
        assertTrue(matchesSemester("2024-2025", "3", " 2024 ", " 3 "))
    }

    @Test
    fun `本地学年格式异常时不匹配`() {
        assertFalse(matchesSemester("", "3", "2024", "3"))
        // 没有横线时 substringBefore("-") 得到整串，和教务的 "2024" 对不上 → 不落库
        assertFalse(matchesSemester("2024", "3", "2024", "3"))
    }
}
