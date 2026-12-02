package com.cherry.wakeupschedule.service

import com.cherry.wakeupschedule.model.SemesterEntity
import com.gxu.jwxt.model.Term

/**
 * 教务查询用的「学年 + 学期」换算。
 *
 * `SemesterEntity` 里同时存了展示用的 [SemesterEntity.academicYear]（如 "2024-2025"）
 * 和教务接口要的 [SemesterEntity.termCode]（"3" 秋 / "12" 春）。各查询页（空闲教室、
 * 班级课表、选课核对、线上上课）都要把两者转成 `ScheduleModule` / `SelectionModule`
 * 等模块要的参数，这里收成一处，避免每页各写一份字符串截取。
 */
fun SemesterEntity.toJwxtYearTerm(): Pair<String, Term> {
    // 学年取横线前四位："2024-2025" → "2024"；异常数据（没有横线）时退化为原串
    val year = academicYear.substringBefore("-").trim().ifBlank { academicYear.trim() }
    return year to (Term.fromCode(termCode) ?: Term.SPRING)
}
