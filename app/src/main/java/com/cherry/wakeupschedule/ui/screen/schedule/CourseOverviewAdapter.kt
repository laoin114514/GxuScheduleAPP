package com.cherry.wakeupschedule.ui.screen.schedule

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.widget.CourseWeeksView
import com.google.android.material.color.MaterialColors

/**
 * 总课表列表适配器：一条 = 一门课程（同名课程已由 [CourseOverviewGroup.build] 归并）。
 *
 * 卡片只承载「课程名 / 理论课·实践课标签 / 教师 / 有课周次」——具体节次、教室、时间等
 * 上课信息统一收进详情弹层，列表保持可扫读。
 * 取色与周课表卡片、详情弹层保持一致（`color` 按课程名分配），点击整卡弹出详情。
 */
class CourseOverviewAdapter : RecyclerView.Adapter<CourseOverviewAdapter.GroupViewHolder>() {

    private val items = mutableListOf<CourseOverviewGroup>()
    private var colors: IntArray = IntArray(0)

    private var totalWeeks = 0

    fun submit(groups: List<CourseOverviewGroup>, courseColors: IntArray, semesterWeeks: Int) {
        totalWeeks = semesterWeeks
        items.clear()
        items.addAll(groups)
        colors = courseColors
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GroupViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_course_overview, parent, false)
        return GroupViewHolder(view)
    }

    override fun onBindViewHolder(holder: GroupViewHolder, position: Int) {
        holder.bind(items[position], colors)
    }

    inner class GroupViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        private val avatar: TextView = itemView.findViewById(R.id.iv_course_avatar)
        private val name: TextView = itemView.findViewById(R.id.tv_course_name)
        private val typeBadge: TextView = itemView.findViewById(R.id.tv_type_badge)
        private val adjustBadge: TextView = itemView.findViewById(R.id.tv_adjust_badge)
        private val teacher: TextView = itemView.findViewById(R.id.tv_course_teacher)
        private val strip: CourseWeeksView = itemView.findViewById(R.id.course_weeks_strip)
        private val weeks: TextView = itemView.findViewById(R.id.tv_course_weeks)

        /** 头像/标签背景 holder 级复用：只改颜色，不每次 bind 都新建 drawable（外观逐像素一致） */
        private val avatarBg = GradientDrawable().apply {
            cornerRadius = Motion.dp(itemView, 14f)
        }
        private val typeBadgeBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
        }

        /** 「调课」pill 背景：琥珀色固定不随主题变，holder 级复用、在 init 里设一次 */
        private val adjustBadgeBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(ContextCompat.getColor(itemView.context, R.color.adjust_tag_bg))
        }

        init {
            avatar.background = avatarBg
            typeBadge.background = typeBadgeBg
            // 「调课」标签自带琥珀底 + 深棕字（浅深色主题通用），颜色在 init 里设一次，
            // bind 只切换显隐，避免每次重绑都新建 ColorStateList
            adjustBadge.setTextColor(
                ContextCompat.getColor(itemView.context, R.color.adjust_tag_text)
            )
            adjustBadge.background = adjustBadgeBg
        }

        fun bind(group: CourseOverviewGroup, courseColors: IntArray) {
            // 列表复用兜底：入场动画若被 RecyclerView 回收流程 cancel，itemView 可能停在 alpha=0/位移上
            Motion.resetEntranceState(itemView)
            val ctx = itemView.context

            avatar.text = group.name.trim().take(1).ifEmpty { "课" }
            val color = courseColor(group, courseColors)
            avatarBg.setColor(color)
            strip.bind(group.weekBitmap, totalWeeks, color)

            name.text = group.name
            teacher.text = group.teachers.ifBlank { "未知" }
            weeks.text = formatWeekRanges(group.weekBitmap)
            bindTypeBadge(group.isPractice)
            // 调课标志是教学班级别：组内任一行有调课记录就显示。
            // 详情弹层的「调课周次」行会精确说明具体哪几周被调课，避免误读成整学期。
            adjustBadge.visibility = if (group.hasAdjustment) View.VISIBLE else View.GONE

            itemView.setOnClickListener {
                // 入场还没播完就被点击：先落到终态，避免 pulse 取消入场动画后卡片停在半透明
                itemView.alpha = 1f
                itemView.translationY = 0f
                // 点击确认：卡片轻微脉冲，再接自底部滑入的详情弹层
                Motion.pulse(itemView, scale = 1.02f, duration = Motion.FAST)
                SchedulePageDetailDialog.show(
                    ctx, group.courses, courseColors, SchedulePageDetailDialog.Source.OVERVIEW
                )
            }
        }

        /** 理论课 / 实践课标签：实践课走 tertiary，理论课走 primary */
        private fun bindTypeBadge(isPractice: Boolean) {
            val color = MaterialColors.getColor(
                itemView,
                if (isPractice) com.google.android.material.R.attr.colorTertiary
                else com.google.android.material.R.attr.colorPrimary
            )
            typeBadge.text = if (isPractice) "实践课" else "理论课"
            typeBadge.setTextColor(color)
            typeBadgeBg.setColor(ColorUtils.setAlphaComponent(color, 0x26))
        }

        private fun courseColor(group: CourseOverviewGroup, courseColors: IntArray): Int {
            if (courseColors.isEmpty()) return 0
            val index = if (group.colorIndex > 0) (group.colorIndex - 1) % courseColors.size else 0
            return courseColors[index]
        }
    }
}
