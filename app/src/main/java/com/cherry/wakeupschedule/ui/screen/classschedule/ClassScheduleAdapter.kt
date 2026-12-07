package com.cherry.wakeupschedule.ui.screen.classschedule

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.motion.Motion

/** 展平后的列表行：星期 header 与课程行共用一个线性列表 */
private sealed class ClassScheduleRow {
    data class Header(val section: ClassScheduleSection) : ClassScheduleRow()
    data class Course(val course: ClassCourseUi) : ClassScheduleRow()
}

/**
 * 班级课表列表适配器：两种 viewType —— 星期 header（[DAY_HEADER]）与课程行（[COURSE_ROW]）。
 *
 * 数据以 [ClassScheduleSection] 为单位提交（[submit]）；切换周次时整表重建，
 * 一屏最多几十条，不做 DiffUtil。
 */
class ClassScheduleAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val rows = mutableListOf<ClassScheduleRow>()

    /** 提交分组后的课表；空列表即清空。 */
    fun submit(sections: List<ClassScheduleSection>) {
        rows.clear()
        sections.forEach { section ->
            rows += ClassScheduleRow.Header(section)
            section.courses.forEach { course -> rows += ClassScheduleRow.Course(course) }
        }
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is ClassScheduleRow.Header -> DAY_HEADER
        is ClassScheduleRow.Course -> COURSE_ROW
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == DAY_HEADER) {
            DayHeaderViewHolder(inflater.inflate(R.layout.item_class_schedule_day, parent, false))
        } else {
            CourseViewHolder(inflater.inflate(R.layout.item_class_schedule_course, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        // 复用兜底：整表刷新后条目可能残留上一次的变换
        Motion.resetScale(holder.itemView)
        holder.itemView.alpha = 1f
        holder.itemView.translationY = 0f
        when (val row = rows[position]) {
            is ClassScheduleRow.Header -> (holder as DayHeaderViewHolder).bind(row.section)
            is ClassScheduleRow.Course -> (holder as CourseViewHolder).bind(row.course)
        }
    }

    /** 星期 header：左侧「星期X」，右侧该天节数 */
    private class DayHeaderViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        private val title: TextView = itemView.findViewById(R.id.tv_day_title)
        private val count: TextView = itemView.findViewById(R.id.tv_day_count)

        fun bind(section: ClassScheduleSection) {
            title.text = section.title
            count.text = "${section.courses.size} 节"
            count.isVisible = section.courses.isNotEmpty()
        }
    }

    /** 课程行：课程名 + 节次徽标、教师 · 教室、周次原文 */
    private class CourseViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        private val courseName: TextView = itemView.findViewById(R.id.tv_course_name)
        private val periods: TextView = itemView.findViewById(R.id.tv_periods)
        private val meta: TextView = itemView.findViewById(R.id.tv_meta)
        private val weeks: TextView = itemView.findViewById(R.id.tv_weeks)

        fun bind(course: ClassCourseUi) {
            courseName.text = course.courseName

            periods.text = course.periodText
            periods.isVisible = course.periodText.isNotBlank()

            // 教师与教室合并成一行（「教师 · 教室」），两者都可能缺失
            val metaText = listOf(course.teacher, course.classroom)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            meta.text = metaText
            meta.isVisible = metaText.isNotEmpty()

            weeks.text = course.weekText
            weeks.isVisible = course.weekText.isNotBlank()
        }
    }

    private companion object {
        const val DAY_HEADER = 0
        const val COURSE_ROW = 1
    }
}
