package com.cherry.wakeupschedule.classroom

import com.cherry.wakeupschedule.ui.screen.classroom.DEFAULT_PERIOD_BLOCKS
import com.cherry.wakeupschedule.ui.screen.classroom.allWeeksMaskOf
import com.cherry.wakeupschedule.ui.screen.classroom.blockTimeRange
import com.cherry.wakeupschedule.ui.screen.classroom.classroomEmptyMessage
import com.cherry.wakeupschedule.ui.screen.classroom.dateForWeekDay
import com.cherry.wakeupschedule.ui.screen.classroom.dateForWeekLocal
import com.cherry.wakeupschedule.ui.screen.classroom.defaultPeriodBlockIndex
import com.cherry.wakeupschedule.ui.screen.classroom.formatDate
import com.cherry.wakeupschedule.ui.screen.classroom.formatWeekDateRange
import com.cherry.wakeupschedule.ui.screen.classroom.parseMinutes
import com.cherry.wakeupschedule.ui.screen.classroom.formatMinutes
import com.cherry.wakeupschedule.ui.screen.classroom.isValidTimeRange
import com.cherry.wakeupschedule.ui.screen.classroom.isoWeekday
import com.cherry.wakeupschedule.ui.screen.classroom.noFreeRoomMessage
import com.cherry.wakeupschedule.ui.screen.classroom.periodMaskOf
import com.cherry.wakeupschedule.ui.screen.classroom.resultHeaderText
import com.cherry.wakeupschedule.ui.screen.classroom.allLoadedText
import com.cherry.wakeupschedule.ui.screen.classroom.timePresets
import com.cherry.wakeupschedule.ui.screen.classroom.timeRangeLabel
import com.cherry.wakeupschedule.ui.screen.classroom.weekMaskOf
import com.cherry.wakeupschedule.ui.screen.classroom.weekOptionLabel
import com.cherry.wakeupschedule.ui.screen.classroom.weekdayShortLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 空闲教室页纯逻辑单测。
 *
 * 位掩码规则来自教务页面脚本实测（见 api.md §7.1）：周次 `zcd` / 节次 `jcd` 都是
 * 「第 n 位为 1 表示第 n 项」，写错一位就会查到别的周/别的节，因此必须测。
 * 日期换算决定「按时间段」查询查的是哪天，同样必须测。
 */
class ClassroomFiltersTest {

    @Test
    fun `周次位掩码按第 n 周第 n-1 位`() {
        assertEquals(1L, weekMaskOf(1))
        assertEquals(2L, weekMaskOf(2))
        assertEquals(4096L, weekMaskOf(13))
        assertEquals(0L, weekMaskOf(0))
        assertEquals(0L, weekMaskOf(64))
    }

    @Test
    fun `整学期周次掩码`() {
        // 19 周 = 2^19 - 1 = 524287（真实账号实测用这个值一次拉全学期日期）
        assertEquals(524287L, allWeeksMaskOf(19))
        assertEquals(1L, allWeeksMaskOf(1))
        assertEquals(0L, allWeeksMaskOf(0))
        assertEquals(0L, allWeeksMaskOf(64))
    }

    @Test
    fun `节次位掩码与实测请求一致`() {
        assertEquals(3, periodMaskOf(1, 2))
        assertEquals(12, periodMaskOf(3, 4))
        assertEquals(15, periodMaskOf(1, 4))
        assertEquals(4096, periodMaskOf(13, 13))
        assertEquals(12, periodMaskOf(4, 3))
        assertEquals(0, periodMaskOf(0, 2))
        assertEquals(0, periodMaskOf(1, 32))
    }

    @Test
    fun `默认节次档位取正在上或下一档`() {
        val ranges = listOf(
            480..580, 600..700, 870..965, 985..1080,
            1090..1190, 1190..1325, 1160..1325
        )
        assertEquals(0, defaultPeriodBlockIndex(470, ranges))
        assertEquals(0, defaultPeriodBlockIndex(540, ranges))
        assertEquals(1, defaultPeriodBlockIndex(585, ranges))
        assertEquals(1, defaultPeriodBlockIndex(650, ranges))
        assertEquals(ranges.lastIndex, defaultPeriodBlockIndex(1400, ranges))
        assertEquals(0, defaultPeriodBlockIndex(500, emptyList()))
        // 即使有档位时间缺失（IntRange.EMPTY），也应跳过它而不是选中
        assertEquals(1, defaultPeriodBlockIndex(500, listOf(IntRange.EMPTY, 480..580)))
    }

    @Test
    fun `ISO 星期换算`() {
        val wednesday = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 2, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals(3, isoWeekday(wednesday))
        val sunday = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 6, 12, 0, 0) }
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
    fun `分钟与时间段格式化`() {
        assertEquals("14:30", formatMinutes(870))
        assertEquals("08:00", formatMinutes(480))
        assertEquals("00:00", formatMinutes(0))
        assertEquals(480, parseMinutes("08:00"))
        assertEquals(885, parseMinutes("14:45:30"))
        assertNull(parseMinutes(""))
        assertNull(parseMinutes("bad"))
        assertEquals("14:00–15:30", timeRangeLabel(840, 930))
        assertTrue(isValidTimeRange(840, 930))
        assertTrue(!isValidTimeRange(930, 840))
        assertTrue(!isValidTimeRange(840, 840))
    }

    @Test
    fun `档位默认时间兜底`() {
        // 教务时间/本地时间表缺失时用广西大学默认作息兜底，避免「按时间段」默认值为空
        val (start, end) = blockTimeRange(0, emptyList())
        assertEquals(480, start)
        assertEquals(580, end)
        val r = blockTimeRange(2, listOf(480..580, 600..700, 870..965))
        assertEquals(870 to 965, r)
    }

    @Test
    fun `按学期日期列表换算周次星期`() {
        // 教务 cdjy_cxDateInforma.html 实测：第1周周一 = 2026-09-07，第13周周三 = 2026-12-02
        val start = Calendar.getInstance().apply {
            set(2026, Calendar.SEPTEMBER, 7, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dates = (0 until 19 * 7).map { offset ->
            val c = start.clone() as Calendar
            c.add(Calendar.DAY_OF_YEAR, offset)
            formatDate(c)
        }
        assertEquals("2026-09-07", dateForWeekDay(1, 1, dates))
        assertEquals("2026-12-02", dateForWeekDay(13, 3, dates))
        assertEquals("2026-12-06", dateForWeekDay(13, 7, dates))
        assertNull(dateForWeekDay(0, 1, dates))
        assertNull(dateForWeekDay(20, 1, dates))
    }

    @Test
    fun `本地兜底日期换算`() {
        val start = Calendar.getInstance().apply {
            set(2026, Calendar.SEPTEMBER, 7, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals("2026-09-07", dateForWeekLocal(1, 1, start.timeInMillis))
        assertEquals("2026-12-02", dateForWeekLocal(13, 3, start.timeInMillis))
        assertNull(dateForWeekLocal(13, 3, 0L))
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
        // 按时间段
        assertEquals(
            "第13周 周三 14:00–15:30 · 共 1445 间空闲教室",
            resultHeaderText(13, 3, "14:00–15:30", "全部教学楼", 1445)
        )
        // 查具体教室
        assertEquals(
            "「东10A-101」· 第13周 周三 第13节 · 空闲 1 间",
            resultHeaderText(13, 3, "第13节", "全部教学楼", 1, keyword = "东10A-101")
        )
    }

    @Test
    fun `查教室空结果文案区分占用与不存在`() {
        val slot = "第13周 周三 第3-4节"
        val occupied = classroomEmptyMessage("东10A-101", slot, matchedRooms = 3)
        assertTrue(occupied.contains("均未查到空闲安排"))
        assertTrue(occupied.contains("东10A-101"))
        val notFound = classroomEmptyMessage("不存在的教室", slot, matchedRooms = 0)
        assertTrue(notFound.contains("未找到"))
        assertTrue(noFreeRoomMessage(slot).contains("没有空闲教室"))
    }

    @Test
    fun `默认档位标签与节次范围一致`() {
        assertEquals(7, DEFAULT_PERIOD_BLOCKS.size)
        assertEquals(1, DEFAULT_PERIOD_BLOCKS.first().start)
        assertEquals(13, DEFAULT_PERIOD_BLOCKS.last().end)
        DEFAULT_PERIOD_BLOCKS.zipWithNext().forEach { (a, b) ->
            assertEquals(b.start, a.end + 1)
        }
    }

    @Test
    fun `时间段快捷预设按节次时间表生成`() {
        // 每档两节：1-2=08:00-09:40、3-4=10:00-11:40、5-6=14:30-16:05、7-8=16:25-18:00、9-10=18:30-20:05、11-12=19:40-21:15、13=21:20-22:05
        val ranges = listOf(
            480..580, 600..700, 870..965, 985..1080,
            1090..1205, 1180..1275, 1280..1325
        )
        val presets = timePresets(ranges)
        assertEquals(listOf("上午", "下午", "晚上", "全天"), presets.map { it.label })
        assertEquals(480 to 700, presets[0].startMinutes to presets[0].endMinutes)   // 1 节 ~ 4 节
        assertEquals(870 to 1080, presets[1].startMinutes to presets[1].endMinutes) // 5 节 ~ 8 节
        assertEquals(1090 to 1325, presets[2].startMinutes to presets[2].endMinutes) // 9 节 ~ 13 节
        assertEquals(480 to 1325, presets[3].startMinutes to presets[3].endMinutes) // 全天
    }

    @Test
    fun `时间段预设缺时间表时用默认作息兜底`() {
        val presets = timePresets(emptyList())
        assertEquals(4, presets.size)
        assertEquals("上午", presets.first().label)
        assertTrue(presets.first().startMinutes < presets.first().endMinutes)
        assertTrue(presets.last().label == "全天")
    }

    @Test
    fun `全部加载完成页脚文案`() {
        assertEquals("已显示全部 9 间", allLoadedText(9))
    }

    @Test fun relativeTimeBounds() {
        val preset = com.cherry.wakeupschedule.ui.screen.classroom.RoomShortcut.TWO_HOURS
        assertEquals(600..720, preset.range(600))
        assertEquals(null, preset.range(1320))
    }
}
