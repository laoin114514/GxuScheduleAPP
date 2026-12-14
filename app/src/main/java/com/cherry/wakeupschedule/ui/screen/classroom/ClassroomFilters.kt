package com.cherry.wakeupschedule.ui.screen.classroom

import java.util.Calendar

/**
 * 空闲教室页的纯逻辑（不依赖 Android，可直接 JVM 单测）。
 *
 * 接口参数语义来自 2026-12-02 真实账号抓包（见 `gxuJwxtJavaClient/docs/api.md` §7.1）：
 * - 按节次模式：`zcd`（周次位掩码）、`xqj`（星期）、`jcd`（节次位掩码）；
 * - 按时间段模式：`qssj/jssj`（日期）+ `qssd/jssd`（起止时间）；
 * - `cdmc` 可按教室名过滤，用来查「某间教室这段时间是否空闲」。
 */

/** 查询方式：按节次（教务 jyfs=0）/ 按时间段（教务 jyfs=1）。 */
enum class ClassroomQueryMode {
    /** 周次 + 星期 + 节次（两节一档） */
    BY_PERIOD,

    /** 周次 + 星期（换算出日期）+ 起止时间（任意时间段） */
    BY_TIME
}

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
 * 时间表没配置（9-10 节等）时的兜底时间，避免「按时间段」默认值空着。
 * 与 `TimeTableManager.defaultTimeSlots` 的广西大学作息保持一致。
 */
private val FALLBACK_BLOCK_TIMES = listOf(
    8 * 60 to 9 * 60 + 40,
    10 * 60 to 11 * 60 + 40,
    14 * 60 + 30 to 16 * 60 + 5,
    16 * 60 + 25 to 18 * 60,
    18 * 60 + 30 to 20 * 60 + 5,
    19 * 60 + 40 to 21 * 60 + 15,
    21 * 60 + 20 to 22 * 60 + 5
)

/**
 * 周次位掩码：第 n 周 = `2^(n-1)`（第 1 周 = 1、第 13 周 = 4096）。
 * 越界返回 0（教务会当成「未选周次」而不是报错）。
 */
fun weekMaskOf(week: Int): Long = if (week in 1..63) 1L shl (week - 1) else 0L

/** 整个学期所有周的位掩码（`2^weeks - 1`），用于一次拉全学期日期换算。 */
fun allWeeksMaskOf(weeks: Int): Long = if (weeks in 1..63) (1L shl weeks) - 1 else 0L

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
 * 默认选中的节次档位：取第一个「还没结束」的档位（含正在上的那节），
 * 全部结束则取最后一档；[blockRanges] 为每个档位的分钟数区间（如 480..580）。
 */
fun defaultPeriodBlockIndex(nowMinutes: Int, blockRanges: List<IntRange>): Int {
    if (blockRanges.isEmpty()) return 0
    blockRanges.forEachIndexed { index, range ->
        if (range.last >= 0 && nowMinutes <= range.last) return index
    }
    return blockRanges.lastIndex
}

/** 档位对应的默认起止时间（分钟）；没有教务时间/本地时间表时用 [FALLBACK_BLOCK_TIMES] 兜底。 */
fun blockTimeRange(index: Int, blockRanges: List<IntRange>): Pair<Int, Int> {
    val range = blockRanges.getOrNull(index)
    if (range != null && range.last >= 0) return range.first to range.last
    return FALLBACK_BLOCK_TIMES.getOrElse(index) { FALLBACK_BLOCK_TIMES.last() }
}

// ── 时间格式化 ────────────────────────────────────────────────

/** 分钟数 → "HH:mm"（如 870 → "14:30"）。 */
fun formatMinutes(minutes: Int): String {
    val clamped = minutes.coerceIn(0, 24 * 60 - 1)
    return "%02d:%02d".format(clamped / 60, clamped % 60)
}

/** "HH:mm" / "HH:mm:ss" → 分钟数；格式不对返回 null。 */
fun parseMinutes(text: String?): Int? {
    val value = text?.trim().orEmpty()
    if (value.length < 4 || !value.contains(":")) return null
    val hour = value.substringBefore(":").toIntOrNull() ?: return null
    val minute = value.substringAfter(":").take(2).toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

/** 时间段文案："14:00–15:30"。 */
fun timeRangeLabel(startMinutes: Int, endMinutes: Int): String =
    "${formatMinutes(startMinutes)}–${formatMinutes(endMinutes)}"

/** 起止时间是否合法（结束必须晚于开始）。 */
fun isValidTimeRange(startMinutes: Int, endMinutes: Int): Boolean =
    startMinutes in 0 until 24 * 60 && endMinutes in 0 until 24 * 60 && endMinutes > startMinutes

/** 时间段快捷预设（按时间段模式用，减少手动拨时间）。 */
data class TimePreset(val label: String, val startMinutes: Int, val endMinutes: Int)

/**
 * 常用时间段预设：上午 / 下午 / 晚上 / 全天。
 *
 * 起止时间来自节次时间表（教务 jcList 或本地时间表，缺失时用默认作息兜底）：
 * 上午 = 1-2 节开始 ~ 3-4 节结束；下午 = 5-6 节开始 ~ 7-8 节结束；
 * 晚上 = 9-10 节开始 ~ 13 节结束；全天 = 1 节开始 ~ 13 节结束。
 */
fun timePresets(blockRanges: List<IntRange>): List<TimePreset> {
    fun rangeOf(startIndex: Int, endIndex: Int): IntRange? {
        val start = blockRanges.getOrNull(startIndex)?.takeIf { it.last >= 0 }?.first
            ?: FALLBACK_BLOCK_TIMES.getOrNull(startIndex)?.first
        val end = blockRanges.getOrNull(endIndex)?.takeIf { it.last >= 0 }?.last
            ?: FALLBACK_BLOCK_TIMES.getOrNull(endIndex)?.second
        return if (start != null && end != null && end > start) start..end else null
    }
    return listOfNotNull(
        rangeOf(0, 1)?.let { TimePreset("上午", it.first, it.last) },
        rangeOf(2, 3)?.let { TimePreset("下午", it.first, it.last) },
        rangeOf(4, 6)?.let { TimePreset("晚上", it.first, it.last) },
        rangeOf(0, 6)?.let { TimePreset("全天", it.first, it.last) }
    )
}

/** 全部加载完成时的页脚文案。 */
fun allLoadedText(total: Int): String = "已显示全部 $total 间"

// ── 周次/星期 → 实际日期 ──────────────────────────────────────

/**
 * 教务 `cdjy_cxDateInforma.html` 返回的全学期日期列表下标换算：
 * 列表按「第 1 周周一…周日、第 2 周周一…周日」排列，第 week 周星期 weekday
 * 对应下标 `(week-1)*7 + (weekday-1)`。越界返回 null。
 */
fun dateForWeekDay(week: Int, weekday: Int, semesterDates: List<String>): String? {
    if (week < 1 || weekday !in 1..7) return null
    val index = (week - 1) * 7 + (weekday - 1)
    return semesterDates.getOrNull(index)?.trim()?.takeIf { it.isNotEmpty() }
}

/** 本地兜底：学期起始日 + (week-1)*7 + (weekday-1) 天，格式 "yyyy-MM-dd"。 */
fun dateForWeekLocal(week: Int, weekday: Int, semesterStartMillis: Long): String? {
    if (semesterStartMillis <= 0L || week < 1 || weekday !in 1..7) return null
    val calendar = Calendar.getInstance().apply {
        timeInMillis = semesterStartMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    calendar.add(Calendar.DAY_OF_YEAR, (week - 1) * 7 + (weekday - 1))
    return formatDate(calendar)
}

/** 日历 → "yyyy-MM-dd"。 */
fun formatDate(calendar: Calendar): String {
    val month = calendar.get(Calendar.MONTH) + 1
    val day = calendar.get(Calendar.DAY_OF_MONTH)
    return "%04d-%02d-%02d".format(calendar.get(Calendar.YEAR), month, day)
}

// ── 结果文案 ─────────────────────────────────────────────────

/** 周次选择项文案：「第13周  11/30–12/06」。 */
fun weekOptionLabel(week: Int, dateRange: String?): String {
    val range = formatWeekDateRange(dateRange)
    return if (range.isEmpty()) "第${week}周" else "第${week}周  $range"
}

/** 教务周次区间文案（`rqfw` 形如 `09/06-09/13`）→「09/06–09/13」；空则返回空串。 */
fun formatWeekDateRange(raw: String?): String {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return ""
    return text.replace("-", "–")
}

/**
 * 结果头部文案。
 * - 普通：`第13周 周三 第3-4节 · 西一教 · 共 22 间空闲教室`
 * - 查教室：`「东10A」· 第13周 周三 14:00–15:30 · 空闲 1 间`
 */
fun resultHeaderText(
    week: Int,
    weekday: Int,
    slotLabel: String,
    buildingLabel: String?,
    totalCount: Int,
    keyword: String? = null
): String {
    val building = buildingLabel?.takeIf { it.isNotBlank() && it != "全部教学楼" }
    return buildString {
        val kw = keyword?.trim().orEmpty()
        if (kw.isNotEmpty()) append("「$kw」· ")
        append("第${week}周 ${weekdayLabel(weekday)} $slotLabel")
        if (building != null) append(" · $building")
        if (kw.isEmpty()) append(" · 共 $totalCount 间空闲教室") else append(" · 空闲 $totalCount 间")
    }
}

/**
 * 查教室但空闲结果为空时的提示：
 * - 教室名命中过（[matchedRooms] > 0）→ 说明教室存在、只是该时段被占用；
 * - 没命中 → 提醒检查教室名。
 */
fun classroomEmptyMessage(keyword: String, slotLabel: String, matchedRooms: Int): String {
    val kw = keyword.trim()
    return if (matchedRooms > 0) {
        "「$kw」匹配的 $matchedRooms 间教室在 $slotLabel 均未查到空闲安排\n可以换个节次/时间段，或点教学楼列表确认完整教室名"
    } else {
        "未找到名称包含「$kw」的教室\n请检查教室名（可以先选教学楼，从结果列表里确认完整名称）"
    }
}

/** 普通空闲查询空结果的提示。 */
fun noFreeRoomMessage(slotLabel: String): String =
    "$slotLabel 没有空闲教室\n换个节次/时间段或教学楼试试"

/** 相对时间只保存类型，每次使用时根据当天重新定位。 */
enum class RoomShortcut(val label: String) {
    NOW("现在起 30 分钟"), TWO_HOURS("未来两小时"), EVENING("今晚自习"), MORNING("明天上午");

    fun range(minute: Int): IntRange? {
        val (start, end) = when (this) {
            NOW -> minute to minute + 30
            TWO_HOURS -> minute to minute + 120
            EVENING -> maxOf(18 * 60, minute) to 22 * 60
            MORNING -> 8 * 60 to 12 * 60
        }
        return if (start < end && end < 1440) start..end else null
    }
}
