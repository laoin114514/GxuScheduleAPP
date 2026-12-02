package com.cherry.wakeupschedule.ui.screen.classroom

import java.util.Calendar

/**
 * 空闲教室页的纯逻辑（不依赖 Android，可直接 JVM 单测）。
 *
 * 接口参数语义来自 2026-12-02 真实账号抓包（见 `gxuJwxtJavaClient/docs/api.md` §7.1）：
 * 教务页面用 `zcd`（周次位掩码）、`xqj`（星期）、`jcd`（节次位掩码）表示「哪一周、星期几、哪几节」。
 */

/** 一个「大节」档位：UI 的节次 chips 与 `jcd` 位掩码一一对应。 */
data class PeriodBlock(val label: String, val start: Int, val end: Int)

/**
 * 默认节次档位：两节一档 + 第 13 节（与广西大学 13 节课表、课表网格行一致）。
 *
 * 教务 `cdjy_cxXqjc.html` 的 jcList 实测 13 条，只是把节拆成了「上午 1-4 / 下午 5-8 / 晚上 9-13」；
 * 这里按课表习惯给两节一档，查询时换算成位掩码（1-2 节 = 3、3-4 节 = 12 …）。
 */
val DEFAULT_PERIOD_BLOCKS = listOf(
    PeriodBlock("第1-2节", 1, 2),
    PeriodBlock("第3-4节", 3, 4),
    PeriodBlock("第5-6节", 5, 6),
    PeriodBlock("第7-8节", 7, 8),
    PeriodBlock("第9-10节", 9, 10),
    PeriodBlock("第11-12节", 11, 12),
    PeriodBlock("第13节", 13, 13)
)

/**
 * 周次位掩码：第 n 周 = `2^(n-1)`（第 1 周 = 1、第 13 周 = 4096）。
 * 越界返回 0（教务会当成「未选周次」而不是报错）。
 */
fun weekMaskOf(week: Int): Long = if (week in 1..63) 1L shl (week - 1) else 0L

/**
 * 节次位掩码：闭区间 [start, end] 的每一位都置 1。
 * 例：1-2 节 = 0b11 = 3；3-4 节 = 0b1100 = 12；1-4 节 = 0b1111 = 15。
 * 越界或空区间返回 0。
 */
fun periodMaskOf(start: Int, end: Int): Int {
    val s = minOf(start, end)
    val e = maxOf(start, end)
    if (s < 1 || e > 31) return 0
    var mask = 0
    for (period in s..e) mask = mask or (1 shl (period - 1))
    return mask
}

/** ISO 星期：周一 = 1 … 周日 = 7（`Calendar.DAY_OF_WEEK` 里周日是 1，需要换算）。 */
fun isoWeekday(calendar: Calendar): Int {
    val day = calendar.get(Calendar.DAY_OF_WEEK)
    return if (day == Calendar.SUNDAY) 7 else day - 1
}

/** UI 星期文案：1 → 「周一」… 7 → 「周日」。 */
fun weekdayLabel(day: Int): String = when (day) {
    1 -> "周一"
    2 -> "周二"
    3 -> "周三"
    4 -> "周四"
    5 -> "周五"
    6 -> "周六"
    else -> "周日"
}

/** UI 星期短文案（chips 用）：1 → 「一」… 7 → 「日」。 */
fun weekdayShortLabel(day: Int): String = weekdayLabel(day).removePrefix("周")

/**
 * 默认选中的节次档位：取第一个「还没结束」的档位（包含正在上的那节），
 * 全部结束则取最后一档；[blockRanges] 为每个档位的分钟数区间（如 480..585）。
 */
fun defaultPeriodBlockIndex(nowMinutes: Int, blockRanges: List<IntRange>): Int {
    if (blockRanges.isEmpty()) return 0
    blockRanges.forEachIndexed { index, range ->
        if (nowMinutes <= range.last) return index
    }
    return blockRanges.lastIndex
}

/**
 * 教务周次区间文案（`rqfw` 形如 `09/06-09/13`）→「09/06–09/13」；空则返回空串。
 */
fun formatWeekDateRange(raw: String?): String {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return ""
    return text.replace("-", "–")
}

/** 周次选择项文案：「第13周  11/30–12/06」。 */
fun weekOptionLabel(week: Int, dateRange: String?): String {
    val range = formatWeekDateRange(dateRange)
    return if (range.isEmpty()) "第${week}周" else "第${week}周  $range"
}

/** 结果头部文案：第13周 周三 第3-4节 · 西一教 · 共 22 间。 */
fun resultHeaderText(
    week: Int,
    weekday: Int,
    blockLabel: String,
    buildingLabel: String?,
    total: Int
): String {
    val building = buildingLabel?.takeIf { it.isNotBlank() && it != "全部教学楼" }
    return buildString {
        append("第${week}周 ${weekdayLabel(weekday)} $blockLabel")
        if (building != null) append(" · $building")
        append(" · 共 $total 间空闲教室")
    }
}
