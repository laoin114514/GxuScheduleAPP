package com.cherry.wakeupschedule.service

import com.cherry.wakeupschedule.model.GradeEntity

/**
 * 不从缺失记录推断删除。重复教学班按完全相同的成绩优先匹配，不猜测改分。
 *
 * 记录身份不使用 [GradeEntity.studentId]（xh_id）：教务在列表里给的是逐行加密串，
 * 每次请求都会变（同一学生的多门课也各不相同），只用于查详情接口的参数，
 * 不能当作跨次同步的稳定标识。
 */
internal object GradeChanges {
    internal fun identity(g: GradeEntity) = listOf(g.semesterId.toString(),
        g.classId, g.schoolYear, g.term, g.courseName, g.examNature, g.courseMark)

    private fun values(g: GradeEntity) = listOf(g.score, g.percentageScore, g.gradePoint,
        g.creditGradePoint, g.credits, g.scoreVoided)

    fun merge(old: List<GradeEntity>, incoming: List<GradeEntity>, initialized: Boolean): List<GradeEntity> {
        if (!initialized && old.isEmpty()) return incoming
        val before = old.groupBy(::identity)
        val after = incoming.groupBy(::identity)
        check(before.all { (key, group) -> after[key].orEmpty().size >= group.size }) {
            "成绩返回不完整，已保留上次同步结果"
        }
        val remaining = before.mapValues { it.value.toMutableList() }
        return incoming.map { grade ->
            val key = identity(grade)
            val candidates = remaining[key]
            val previous = if (before[key]?.size == 1 && after[key]?.size == 1) {
                candidates?.single()
            } else candidates?.firstOrNull { values(it) == values(grade) }
            if (previous != null) candidates?.remove(previous)
            val change = when {
                before[key] == null -> "新增"
                previous == null -> ""
                previous.scoreVoided != "是" && grade.scoreVoided == "是" -> "已作废"
                previous.scoreVoided == "是" && grade.scoreVoided != "是" -> "已恢复"
                values(previous) != values(grade) -> "已变更"
                else -> previous.change
            }
            grade.copy(change = change)
        }
    }
}
