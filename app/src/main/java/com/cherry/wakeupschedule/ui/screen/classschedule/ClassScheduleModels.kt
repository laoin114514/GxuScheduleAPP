package com.cherry.wakeupschedule.ui.screen.classschedule

/**
 * 班级课表页的展示模型与纯逻辑。
 *
 * 本文件**不依赖 Android**（可直接 JVM 单测）：周次位图过滤、按星期分组、组内排序、
 * 默认周推算都收在这里；[com.cherry.wakeupschedule.ClassScheduleActivity] 只负责
 * 把教务返回的 `CourseEntry` 映射成 [ClassCourseUi]，然后调用这几个函数渲染。
 */

/** 星期一（与教务 `xqj` 的 1..7 一致） */
const val MONDAY = 1

/** 星期日 */
const val SUNDAY = 7

/**
 * 没有固定星期的课程（实践课、或教务没给 `xqj` 的条目）。
 * 这类课程不能丢，单独归入末尾的「未安排时间」分组。
 */
const val NO_FIXED_DAY = 0

/** 「未安排时间」分组的标题 */
const val NO_FIXED_DAY_TITLE = "未安排时间"

/** 位图最多能表示的周数（与 `JwxtImportService.parseWeekBitmap` 的 1..64 上限一致） */
private const val MAX_BITMAP_WEEKS = 64

/** 一周的毫秒数 */
private const val WEEK_MILLIS = 7L * 24L * 60L * 60L * 1000L

/** 星期一~日的中文标题（下标即星期几） */
private val WEEKDAY_TITLES = arrayOf(
    "", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日"
)

/**
 * 班级课表里的一门课（只保留本页展示所需字段）。
 *
 * @param dayOfWeek 星期几：1..7；[NO_FIXED_DAY] 表示没有固定星期
 * @param courseName 课程名（非空）
 * @param teacher 教师（展示文案；教务没有教师字段时为空串）
 * @param classroom 教室（为空串时 UI 不展示该行）
 * @param periodText 节次展示文本（如「第1-2节」；没有节次时为空串）
 * @param weekText 周次原文（如「1-16周」；没有周次原文时为空串）
 * @param weekBitmap 周次位图：bit0 = 第 1 周；0L 表示没有位图信息（判定见 [weekBit]）
 * @param startPeriod 起始节次（1 起）；0 表示节次未知，仅用于组内排序
 */
data class ClassCourseUi(
    val dayOfWeek: Int,
    val courseName: String,
    val teacher: String,
    val classroom: String,
    val periodText: String,
    val weekText: String,
    val weekBitmap: Long,
    val startPeriod: Int = 0
)

/**
 * 按星期分好的一段课表：一个星期 header + 该天的课程行。
 *
 * @param dayOfWeek 1..7，或 [NO_FIXED_DAY]（「未安排时间」分组）
 */
data class ClassScheduleSection(
    val dayOfWeek: Int,
    val title: String,
    val courses: List<ClassCourseUi>
)

/** 第 [week] 周对应的位图掩码（bit0 = 第 1 周）；越界返回 0L。 */
private fun weekMaskBit(week: Int): Long =
    if (week in 1..MAX_BITMAP_WEEKS) 1L shl (week - 1) else 0L

/**
 * 该课程在第 [week] 周是否有课（可直接单测）。
 *
 * 口径：
 * - 有位图 → 按位判断（bit0 = 第 1 周）；越界周（<=0 或 >64）视为没有；
 * - 没有位图、也没有周次原文 → 视为「每周都有」（缺周次信息的条目至少能显示出来）；
 * - 没有位图但有周次原文（说明原文解析失败）→ 无法判断，按「该周没有」处理，
 *   避免把解析不出的周次误当成整学期每周都有。
 */
fun weekBit(course: ClassCourseUi, week: Int): Boolean {
    if (week < 1) return false
    if (course.weekBitmap == 0L) return course.weekText.isBlank()
    return (course.weekBitmap and weekMaskBit(week)) != 0L
}

/** 只保留第 [week] 周有课的课程；顺序不变。 */
fun filterByWeek(courses: List<ClassCourseUi>, week: Int): List<ClassCourseUi> =
    courses.filter { weekBit(it, week) }

/**
 * 按「星期一…星期日」分组，没有课的星期不输出。
 *
 * - 组内按起始节次升序，其次课程名、再次节次文本（保证顺序稳定）；
 * - 没有固定星期的课程（[NO_FIXED_DAY]）归入末尾的「未安排时间」分组，不静默丢弃。
 */
fun groupByDay(courses: List<ClassCourseUi>): List<ClassScheduleSection> {
    if (courses.isEmpty()) return emptyList()

    val byDay = courses.groupBy { course ->
        if (course.dayOfWeek in MONDAY..SUNDAY) course.dayOfWeek else NO_FIXED_DAY
    }

    val sections = ArrayList<ClassScheduleSection>(byDay.size)
    for (day in MONDAY..SUNDAY) {
        val dayCourses = byDay[day] ?: continue
        sections += ClassScheduleSection(day, WEEKDAY_TITLES[day], sortInDay(dayCourses))
    }
    byDay[NO_FIXED_DAY]?.let { noDayCourses ->
        sections += ClassScheduleSection(
            dayOfWeek = NO_FIXED_DAY,
            title = NO_FIXED_DAY_TITLE,
            courses = sortInDay(noDayCourses)
        )
    }
    return sections
}

/** 组内排序：起始节次 → 课程名 → 节次文本（最后一项只为顺序稳定） */
private fun sortInDay(courses: List<ClassCourseUi>): List<ClassCourseUi> =
    courses.sortedWith(
        compareBy<ClassCourseUi> { it.startPeriod }
            .thenBy { it.courseName }
            .thenBy { it.periodText }
    )

/**
 * 由学期开始日期推算「现在是第几周」，并夹在 `1..weekCount`。
 *
 * @param startDateMs 学期第一周周一的 0 点（[com.cherry.wakeupschedule.model.SemesterEntity.startDate]）
 * @param nowMs 当前时刻
 * @param weekCount 可选周总数（<=0 时按 1 周处理）
 * @return 1 起算的周次；开始日期未知（<=0）时按第 1 周
 */
fun currentWeekOf(startDateMs: Long, nowMs: Long, weekCount: Int): Int {
    val weeks = weekCount.coerceAtLeast(1)
    if (startDateMs <= 0L) return 1
    // 未开始的学期（elapsed < 0）除法向 0 截断后仍 <=0，下面的范围夹取会夹到第 1 周
    val week = (nowMs - startDateMs) / WEEK_MILLIS + 1
    return if (week < 1L) 1 else if (week > weeks.toLong()) weeks else week.toInt()
}
