package com.cherry.wakeupschedule

import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.cherry.wakeupschedule.model.AppDatabase
import com.cherry.wakeupschedule.model.Course
import com.cherry.wakeupschedule.ui.component.StyledDialog
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import kotlinx.coroutines.launch

internal fun BaseActivity.detailText(message: String) = ScrollView(this).apply {
    addView(TextView(context).apply {
        text = message
        setTextColor(ThemeManager.currentPalette(context).onSurface)
        setLineSpacing(0f, 1.35f)
        setTextIsSelectable(true)
    })
    layoutParams = android.view.ViewGroup.LayoutParams(-1, -2)
}

internal fun BaseActivity.courseTimes(semesterId: Long, name: String, code: String = "") {
    lifecycleScope.launch {
        val courses = AppDatabase.getInstance(this@courseTimes).courseDao().getCoursesBySemesterId(semesterId)
        val matches = courses.filter { code.isNotBlank() && it.courseCode == code }
            .ifEmpty { courses.filter { it.name == name } }
        val groups = matches.groupBy { listOf(it.courseCode, it.teachingClass, it.teacher) }.values.toList()
        fun show(group: List<Course>) {
            val text = group.joinToString("\n\n") {
                val weeks = Course.bitmapToWeekList(it.weekBitmap).joinToString("、")
                val time = if (it.hasFixedTime()) "周${"一二三四五六日"[it.dayOfWeek - 1]} 第${it.startTime}–${it.endTime}节" else "上课时间待定"
                listOf(it.teacher, it.teachingClass, it.classroom, time, if (weeks.isBlank()) "" else "第${weeks}周")
                    .filter(String::isNotBlank).joinToString(" · ")
            }
            StyledDialog.Builder(this@courseTimes).title("$name · 课表").view(detailText(text)).positiveButton("关闭") {}.show()
        }
        when (groups.size) {
            0 -> AppToast.warn(this@courseTimes, "该学期课表未找到对应课程")
            1 -> show(groups.single())
            else -> StyledDialog.Builder(this@courseTimes).title("选择教学班").items(groups.map {
                val c = it.first()
                listOf(c.courseCode, c.teachingClass, c.teacher, c.classroom).filter(String::isNotBlank).joinToString(" · ")
            }) { show(groups[it]) }.show()
        }
    }
}
