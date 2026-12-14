package com.cherry.wakeupschedule.ui.screen.grade

import java.math.BigDecimal
import java.math.RoundingMode

object GradeTargets {
    private val hundred = BigDecimal(100)

    fun average(summary: GradeSummary, remaining: Double?, target: Double?): String {
        if (remaining == null || target == null) return "请填写计划学分和目标绩点"
        if (!remaining.isFinite() || remaining <= 0) return "计划学分必须大于 0"
        if (target !in 0.0..5.0) return "目标绩点应在 0 至 5 之间"
        val required = (target * (summary.gpaCredits + remaining) - summary.points) / remaining
        val prefix = if ((summary.averageGpa ?: -1.0) >= target) "当前已达标。继续保持目标，" else ""
        return prefix + when {
            required > 5.000000001 -> "按 5.0 上限估算，目标不可达"
            required <= 0 -> "后续平均绩点为 0 仍可达标"
            else -> "后续平均绩点至少 ${BigDecimal.valueOf(required).setScale(9, RoundingMode.HALF_UP).setScale(2, RoundingMode.CEILING)}（向上取两位）"
        }
    }

    fun finalScore(components: List<Pair<String, String>>, finalWeight: String, goal: String, floor: String): String {
        fun number(raw: String) = raw.trim().takeIf { it.matches(Regex("""[0-9]{1,3}(?:\.[0-9]{1,8})?""")) }
            ?.toBigDecimalOrNull()?.takeIf { it <= hundred }
        val weight = number(finalWeight) ?: return "请填写有效的期末占比"
        if (weight.signum() == 0) return "期末占比为零，无法反推"
        val target = number(goal) ?: return "请填写 0 至 100 的目标总评"
        val line = if (floor.isBlank()) BigDecimal.ZERO else number(floor) ?: return "请检查期末达标线"
        var total = weight
        var earned = BigDecimal.ZERO
        for ((score, ratio) in components) {
            if (score.isBlank() && ratio.isBlank()) continue
            val portion = number(ratio) ?: return "请检查分项占比"
            val mark = number(score) ?: return "请检查分项成绩"
            total += portion
            earned += mark * portion
        }
        if (total.compareTo(hundred) != 0) return "当前比例合计 ${total.stripTrailingZeros().toPlainString()}%，应为 100%"
        val minimum = (target * hundred - earned).divide(weight, 0, RoundingMode.CEILING)
            .max(line.setScale(0, RoundingMode.CEILING))
        return when {
            minimum > hundred -> "即使期末满分也无法达标"
            minimum.signum() == 0 -> "已达标，期末最低 0 分"
            else -> "期末至少需要 $minimum 分"
        }
    }
}
