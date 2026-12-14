package com.cherry.wakeupschedule.ui.screen.levelexam

import com.gxu.jwxt.model.ExamEntry

internal object LevelHistory {
    fun mask(value: String) = if (value.length < 6) "••••" else "••••" + value.takeLast(4)
    fun group(e: ExamEntry) = e.examCategory.orEmpty() to e.examName.orEmpty()
    fun sorted(entries: List<ExamEntry>) = entries.groupBy(::group).values.flatMap {
        it.sortedWith(compareByDescending<ExamEntry> { e -> e.schoolYear.orEmpty() }
            .thenByDescending { e -> e.term?.toIntOrNull() })
    }

    fun comparison(entry: ExamEntry, entries: List<ExamEntry>): String {
        val group = entries.filter { group(it) == group(entry) }
        val best = group.mapNotNull { it.score?.toDoubleOrNull() }.maxOrNull() ?: return ""
        val position = group.indexOf(entry)
        val before = group.getOrNull(position + 1)?.score?.toDoubleOrNull()
        val score = entry.score?.toDoubleOrNull()
        val diff = if (before != null && score != null) java.lang.String.format(java.util.Locale.ROOT, " · 较上次 %+.1f", score - before) else ""
        return "共 ${group.size} 次 · 最高 $best$diff"
    }

    fun shareLines(entry: ExamEntry) = listOf(entry.examName.orEmpty(), entry.score.orEmpty(),
        listOfNotNull(entry.schoolYearName, entry.termName).joinToString(" · "))
}
