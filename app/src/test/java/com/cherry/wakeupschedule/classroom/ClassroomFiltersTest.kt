package com.cherry.wakeupschedule.classroom

import com.cherry.wakeupschedule.ui.screen.classroom.DEFAULT_PERIOD_BLOCKS
import com.cherry.wakeupschedule.ui.screen.classroom.defaultPeriodBlockIndex
import com.cherry.wakeupschedule.ui.screen.classroom.formatWeekDateRange
import com.cherry.wakeupschedule.ui.screen.classroom.isoWeekday
import com.cherry.wakeupschedule.ui.screen.classroom.periodMaskOf
import com.cherry.wakeupschedule.ui.screen.classroom.resultHeaderText
import com.cherry.wakeupschedule.ui.screen.classroom.weekMaskOf
import com.cherry.wakeupschedule.ui.screen.classroom.weekOptionLabel
import com.cherry.wakeupschedule.ui.screen.classroom.weekdayShortLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 空闲教室页纯逻辑单测。
 *
 * 位掩码规则来自教务页面脚本实测（见 api.md §7.1）：周次 `zcd` / 节次 `jcd` 都是
 * 「第 n 位为 1 表示第 n 项」，写错一位就会查到别的周/别的节，因此必须测。
 */
class ClassroomFiltersTest {

    @Test
    fun `周次位掩码按第 n 周第 n-1 位`() {
        assertEquals(1L, weekMaskOf(1))
        assertEquals(2L, weekMaskOf(2))
        assertEquals(4096L, weekMaskOf(13))
        // 越界不抛异常、退化为 0（服务端视为未选周次）
        assertEquals(0L, weekMaskOf(0))
        assertEquals(0L, weekMaskOf(64))
    }

    @Test
    fun `节次位掩码与实测请求一致`() {
        // 实测：第13周周三 3-4 节 -> jcd=12；1-2 节 -> 3；上午 1-4 节 -> 15
        assertEquals(3, periodMaskOf(1, 2))
        assertEquals(12, periodMaskOf(3, 4))
        assertEquals(15, periodMaskOf(1, 4))
        assertEquals(4096, periodMaskOf(13, 13))
        // 起止反了也按闭区间处理
        assertEquals(12, periodMaskOf(4, 3))
        assertEquals(0, periodMaskOf(0, 2))
        assertEquals(0, periodMaskOf(1, 32))
    }

    @Test
    fun `默认节次档位取正在上或下一档`() {
        // 每档 2 节：1-2=08:00-09:40、3-4=10:00-11:40、5-6=14:30-16:05 …
        val ranges = listOf(
            480..580, 600..700, 870..965, 985..1080,
            1090..1190, 1190..1325, 1160..1325
        )
        assertEquals(0, defaultPeriodBlockIndex(470, ranges))   // 早于第一档
        assertEquals(0, defaultPeriodBlockIndex(540, ranges))   // 正在 1-2 节
        assertEquals(1, defaultPeriodBlockIndex(585, ranges))   // 1-2 节后、3-4 节前
        assertEquals(1, defaultPeriodBlockIndex(650, ranges))   // 正在 3-4 节
        assertEquals(ranges.lastIndex, defaultPeriodBlockIndex(1400, ranges)) // 全部结束
        assertEquals(0, defaultPeriodBlockIndex(500, emptyList()))
    }

    @Test
    fun `ISO 星期换算`() {
        // 2026-12-02 是周三
        val wednesday = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 2, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals(3, isoWeekday(wednesday))

        val sunday = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 6, 12, 0, 0)
        }
        assertEquals(7, isoWeekday(sunday))
        assertEquals("三", weekdayShortLabel(3))
        assertEquals("日", weekdayShortLabel(7))
    }

    @Test
    fun `周次文案与日期区间`() {
        assertEquals("09/06–09/13", formatWeekDateRange("09/06-09/13"))
        assertEquals("", formatWeekDateRange(null))
        assertEquals("第13周  11/30–12/06", weekOptionLabel(13, "11/30-12/06"))
        assertEquals("第13周", weekOptionLabel(13, ""))
    }

    @Test
    fun `结果头部文案`() {
        assertEquals(
            "第13周 周三 第3-4节 · 共 22 间空闲教室",
            resultHeaderText(13, 3, "第3-4节", "全部教学楼", 22)
        )
        assertTrue(
            resultHeaderText(13, 3, "第3-4节", "语言中心(西一教)", 22)
                .contains("语言中心(西一教)")
        )
    }

    @Test
    fun `默认档位标签与节次范围一致`() {
        assertEquals(7, DEFAULT_PERIOD_BLOCKS.size)
        assertEquals(1, DEFAULT_PERIOD_BLOCKS.first().start)
        assertEquals(13, DEFAULT_PERIOD_BLOCKS.last().end)
        // 相邻档位不重叠、不空档
        DEFAULT_PERIOD_BLOCKS.zipWithNext().forEach { (a, b) ->
            assertEquals(b.start, a.end + 1)
        }
    }
}
