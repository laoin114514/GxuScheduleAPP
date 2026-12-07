package com.cherry.wakeupschedule.service

/**
 * 「教务成绩条目里的学年/学期」与本地学期的匹配规则（纯函数，便于 JVM 单测）。
 *
 * - 教务成绩条目的 `xnm` 是学年起始年份（如 `"2024"`），`xqm` 是学期编码（`"3"` 秋 / `"12"` 春）；
 * - 本地 [com.cherry.wakeupschedule.model.SemesterEntity] 存的是 `academicYear` = `"2024-2025"` 与 `termCode` = `"3"/"12"`。
 *
 * `GpaActivity` 的「一键计算」一次拉全量成绩后，靠这个函数把每条成绩归到对应学期；
 * 归不上的（小学期、历史学期、教务新增学期等）只计数、不落库，避免数据被写进错误的学期。
 */
internal fun matchesSemester(
    academicYear: String,
    semesterTermCode: String,
    gradeSchoolYear: String?,
    gradeTerm: String?
): Boolean {
    val year = gradeSchoolYear?.trim().orEmpty()
    val term = gradeTerm?.trim().orEmpty()
    if (year.isEmpty() || term.isEmpty()) return false
    // 本地学年必须是 "YYYY-YYYY" 形式；格式异常时不猜，避免把成绩写进错误的学期
    if (!academicYear.contains("-")) return false
    if (academicYear.substringBefore("-").trim() != year) return false
    return semesterTermCode.trim() == term
}
