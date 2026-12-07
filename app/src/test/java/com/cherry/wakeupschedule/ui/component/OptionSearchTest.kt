package com.cherry.wakeupschedule.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [filterOptionIndexes] 单测：可搜索弹窗（周次/教学楼）依赖它做过滤，
 * 返回的必须是原始下标（选中回调按原始下标取值，过滤后位置会导致选错教学楼）。
 */
class OptionSearchTest {

    private val options = listOf(
        SelectOption("全部教学楼"),
        SelectOption("东九教"),
        SelectOption("语言中心(西一教)"),
        SelectOption("第十五教学楼", subtitle = "西校园"),
        SelectOption("西二教", subtitle = "语言中心")
    )

    @Test
    fun `空查询返回全部且保持原顺序`() {
        assertEquals(listOf(0, 1, 2, 3, 4), filterOptionIndexes(options, ""))
        assertEquals(listOf(0, 1, 2, 3, 4), filterOptionIndexes(options, "   "))
    }

    @Test
    fun `按名称包含匹配`() {
        assertEquals(listOf(1), filterOptionIndexes(options, "东九"))
        assertEquals(listOf(2), filterOptionIndexes(options, "西一"))
        assertEquals(listOf(0, 3), filterOptionIndexes(options, "教学"))
    }

    @Test
    fun `subtitle 也参与匹配`() {
        assertEquals(listOf(3), filterOptionIndexes(options, "西校园"))
        assertEquals(listOf(2, 4), filterOptionIndexes(options, "语言中心"))
    }

    @Test
    fun `忽略大小写且无匹配返回空`() {
        val withEnglish = listOf(SelectOption("Lab A"), SelectOption("机房 B"))
        assertEquals(listOf(0), filterOptionIndexes(withEnglish, "lab"))
        assertTrue(filterOptionIndexes(options, "不存在的楼").isEmpty())
    }

    @Test
    fun `返回原始下标而不是过滤后位置`() {
        // 「西二教」在原列表是第 4 项；若返回过滤后位置会变成 0/1 导致选中错误
        assertEquals(listOf(4), filterOptionIndexes(options, "西二"))
    }
}
