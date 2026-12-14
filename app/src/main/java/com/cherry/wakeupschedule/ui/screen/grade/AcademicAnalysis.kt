package com.cherry.wakeupschedule.ui.screen.grade

import com.cherry.wakeupschedule.model.GradeEntity
import java.util.Locale

internal object AcademicAnalysis {
    fun band(g: GradeEntity): String {
        if (GradeStats.isVoided(g)) return "作废"
        if (g.score.isBlank() && g.percentageScore.isBlank()) return "未出分"
        if (g.score.isNotBlank() && g.score.trim().toDoubleOrNull() == null) return "等级及其他非数字成绩"
        val score = GradeStats.numericScore(g) ?: return "等级及其他非数字成绩"
        return when {
            score >= 90 -> "90 分及以上"
            score >= 80 -> "80 至不足 90 分"
            score >= 70 -> "70 至不足 80 分"
            score >= 60 -> "60 至不足 70 分"
            else -> "不足 60 分"
        }
    }

    fun summary(grades: List<GradeEntity>): String {
        if (grades.isEmpty()) return "暂无数据"
        val stats = GradeStats.summarize(grades)
        val pass = if (stats.courseCount == 0) "—" else "${grades.count(GradeStats::isPassed) * 100 / stats.courseCount}%"
        return "绩点 ${GradeStats.formatGpa(stats.averageGpa)} · 加权 ${GradeStats.formatGpa(stats.weightedAverageScore)}" +
            "\n已获 ${GradeStats.formatCredits(stats.totalCredits)} 学分 · 通过率 $pass"
    }

    fun contribution(g: GradeEntity, base: GradeSummary): String {
        GradeStats.exclusion(g)?.let { return "未计入绩点 · $it" }
        val credits = GradeStats.parseNumber(g.credits) ?: return "学分未知"
        val points = GradeStats.parseNumber(g.creditGradePoint) ?: return "学分绩点未知"
        if (base.averageGpa == null || base.gpaCredits < credits) return "暂无可计算数据"
        val without = if (base.gpaCredits > credits) (base.points - points) / (base.gpaCredits - credits) else null
        fun delta(value: Double) = String.format(Locale.ROOT, "%+.3f", value)
        return buildString {
            appendLine("累计绩点 ${GradeStats.formatGpa(base.averageGpa)} · 学分权重 ${GradeStats.formatGpa(100 * credits / base.gpaCredits)}%")
            append("移除后 ${GradeStats.formatGpa(without)}")
            if (without != null) append("（${delta(without - base.averageGpa)}）")
            val score = GradeStats.numericScore(g) ?: return@buildString
            for (amount in listOf(5, 10)) {
                val estimate = GradeStats.estimateGradePoint((score + amount).coerceAtMost(100.0))
                append("\n提高 $amount 分 · 累计绩点变化 ${delta((estimate * credits - points) / base.gpaCredits)}")
            }
            append("\n按 (分数−50)/10 估算，60 分以下计 0，满分 100。对比教务实际学分绩点，仅供参考。")
        }
    }
}
