package com.cherry.wakeupschedule

import androidx.lifecycle.lifecycleScope
import com.cherry.wakeupschedule.model.AppDatabase
import com.cherry.wakeupschedule.model.Course
import com.cherry.wakeupschedule.ui.component.DialogDetails
import com.cherry.wakeupschedule.ui.component.StyledDialog
import com.cherry.wakeupschedule.ui.feedback.AppToast
import kotlinx.coroutines.launch

internal fun BaseActivity.detailText(message: String) = DialogDetails(this).apply {
    message.lines().filter(String::isNotBlank).forEach { paragraph(it) }
}

internal fun BaseActivity.courseTimes(semesterId: Long, name: String, code: String = "") {
    lifecycleScope.launch {
        val courses = AppDatabase.getInstance(this@courseTimes).courseDao().getCoursesBySemesterId(semesterId)
        val matches = courses.filter { code.isNotBlank() && it.courseCode == code }
            .ifEmpty { courses.filter { it.name == name } }
        val groups = matches.groupBy { listOf(it.courseCode, it.teachingClass, it.teacher) }.values.toList()
        fun show(group: List<Course>) {
            val details = DialogDetails(this@courseTimes)
            val first = group.first()
            details.section("授课信息", "教师" to first.teacher, "教学班" to first.teachingClass)
            group.forEach {
                val weeks = Course.bitmapToWeekList(it.weekBitmap).joinToString("、")
                val time = if (it.hasFixedTime()) "周${"一二三四五六日"[it.dayOfWeek - 1]} 第${it.startTime}–${it.endTime}节" else "上课时间待定"
                details.heading(time)
                if (it.classroom.isNotBlank()) details.row("教室", it.classroom)
                if (weeks.isNotBlank()) details.row("周次", "第${weeks}周")
            }
            StyledDialog.Builder(this@courseTimes).title("$name · 课表").view(details).positiveButton("关闭").show()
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
