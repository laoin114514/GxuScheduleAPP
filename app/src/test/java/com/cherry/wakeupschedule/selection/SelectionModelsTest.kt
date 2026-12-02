package com.cherry.wakeupschedule.selection

import com.cherry.wakeupschedule.ui.screen.selection.ConfirmState
import com.cherry.wakeupschedule.ui.screen.selection.SelectionCourseUi
import com.cherry.wakeupschedule.ui.screen.selection.SelectionOpenState
import com.cherry.wakeupschedule.ui.screen.selection.buildMissingGradesUi
import com.cherry.wakeupschedule.ui.screen.selection.buildSummary
import com.cherry.wakeupschedule.ui.screen.selection.formatCreditLabel
import com.cherry.wakeupschedule.ui.screen.selection.formatCredits
import com.cherry.wakeupschedule.ui.screen.selection.formatTeacher
import com.cherry.wakeupschedule.ui.screen.selection.missingGradeCourseNames
import com.cherry.wakeupschedule.ui.screen.selection.selectionOpenState
import com.cherry.wakeupschedule.ui.screen.selection.sortForReview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SelectionModels] 纯逻辑单测：选课核对页的汇总状态、教师名归一化、
 * 「未出成绩」对比与排序都不依赖 Android，可以直接在 JVM 上验证。
 */
class SelectionModelsTest {

    // ── 汇总卡 ──────────────────────────────────────────────

    @Test
    fun `汇总卡按 isConfirmed 映射三态`() {
        assertEquals(ConfirmState.CONFIRMED, buildSummary(emptyList(), null, true, null).confirmState)
        assertEquals(ConfirmState.UNCONFIRMED, buildSummary(emptyList(), null, false, null).confirmState)
        // 接口失败（null）不猜测，展示「确认状态未知」
        assertEquals(ConfirmState.UNKNOWN, buildSummary(emptyList(), null, null, null).confirmState)
    }

    @Test
    fun `学分汇总接口不可用时展示占位符且不显示时间窗`() {
        val summary = buildSummary(emptyList(), null, null, null)
        assertEquals("—", summary.unconfirmedCredits)
        assertEquals("—", summary.confirmedCredits)
        assertNull(summary.confirmationWindow)
        assertEquals(0, summary.courseCount)
    }

    @Test
    fun `选课开放状态 UNKNOWN 与请求失败都不展示 chip`() {
        assertNull(selectionOpenState(null))
        assertEquals(SelectionOpenState.OPEN, selectionOpenState(openStatus()))
        assertEquals(SelectionOpenState.CLOSED, selectionOpenState(closedStatus()))
    }

    // ── 文案归一化 ──────────────────────────────────────────

    @Test
    fun `教师字段只取姓名段`() {
        assertEquals("张三", formatTeacher("001234/张三/副教授"))
        assertEquals("张三", formatTeacher("张三"))
        assertEquals("", formatTeacher(null))
        assertEquals("", formatTeacher("   "))
        // 段数异常时取第一段非空内容，不返回空串
        assertEquals("abc", formatTeacher("abc/"))
    }

    @Test
    fun `学分文案保留原格式`() {
        assertEquals("26.0", formatCredits("26.0"))
        assertEquals("0", formatCredits(" 0 "))
        assertEquals("—", formatCredits(null))
        assertEquals("—", formatCredits("  "))
        assertEquals("2.5 学分", formatCreditLabel("2.5"))
        assertEquals("", formatCreditLabel(""))
    }

    // ── 未出成绩对比 ────────────────────────────────────────

    @Test
    fun `未出成绩对比忽略空白并保序去重`() {
        val selected = listOf(" 高等数学 ", "大学物理", "高等数学", "  ", "")
        val graded = listOf("大学 物理")
        val missing = missingGradeCourseNames(selected, graded)
        assertEquals(listOf("高等数学"), missing)
    }

    @Test
    fun `未出成绩按上限截断并汇总溢出数量`() {
        val names = (1..11).map { "课程$it" }
        val ui = buildMissingGradesUi(names, maxVisible = 8)
        assertEquals(8, ui.names.size)
        assertEquals(3, ui.overflowCount)
        assertEquals("等 3 门", ui.overflowLabel)
    }

    @Test
    fun `未出成绩不溢出时不显示汇总文案`() {
        val ui = buildMissingGradesUi(listOf("高等数学"), maxVisible = 8)
        assertNull(ui.overflowLabel)
    }

    // ── 排序 ────────────────────────────────────────────────

    @Test
    fun `列表排序未确认优先、同状态按课程名升序`() {
        // 用拉丁字母课程名验证排序语义（中文按 String 码点排序，不适合作为断言依据）
        val courses = listOf(
            course("Gamma", confirmed = true),
            course("Beta", confirmed = false),
            course("Zeta", confirmed = true),
            course("Alpha", confirmed = false)
        )
        val sorted = sortForReview(courses)
        assertEquals(
            listOf("Alpha", "Beta", "Gamma", "Zeta"),
            sorted.map { it.courseName }
        )
        assertTrue(sorted.take(2).none { it.confirmed })
        assertTrue(sorted.drop(2).all { it.confirmed })
    }

    // ── 测试辅助 ────────────────────────────────────────────

    private fun course(name: String, confirmed: Boolean) = SelectionCourseUi(
        courseName = name,
        teacher = "",
        credits = "",
        schedule = "",
        location = "",
        confirmed = confirmed,
        tags = emptyList()
    )

    private fun openStatus() = statusWith(com.gxu.jwxt.model.CourseSelectionStatus.State.OPEN)

    private fun closedStatus() = statusWith(com.gxu.jwxt.model.CourseSelectionStatus.State.CLOSED)

    private fun statusWith(state: com.gxu.jwxt.model.CourseSelectionStatus.State) =
        com.gxu.jwxt.model.CourseSelectionStatus(
            com.gxu.jwxt.model.CourseSelectionStatus.Stage.REGULAR,
            state,
            null,
            null
        )
}
