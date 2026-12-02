package com.cherry.wakeupschedule.ui.screen.selection

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.motion.Motion
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

/**
 * 选课核对列表适配器。
 *
 * 数据是 [SelectionModels] 归一化后的 [SelectionCourseUi]，这里只做展示：
 * 未确认课程用错误色描边 + 红色徽标提醒（开学季的待办就是「去教务确认」）；
 * 必修/重修/辅修标签的显示由模型里的 tags 决定，文案写死在 item 布局里。
 */
class SelectionAdapter : RecyclerView.Adapter<SelectionAdapter.SelectionViewHolder>() {

    private val items = mutableListOf<SelectionCourseUi>()

    fun submit(list: List<SelectionCourseUi>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SelectionViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_selection_course, parent, false)
        return SelectionViewHolder(view)
    }

    override fun onBindViewHolder(holder: SelectionViewHolder, position: Int) {
        // 复用兜底：入场动画被滚动/数据替换打断时，条目可能残留半透明或位移
        Motion.resetScale(holder.itemView)
        holder.itemView.alpha = 1f
        holder.itemView.translationY = 0f
        holder.bind(items[position])
    }

    inner class SelectionViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        private val card: MaterialCardView = itemView.findViewById(R.id.card_selection)
        private val courseName: TextView = itemView.findViewById(R.id.tv_course_name)
        private val confirmBadge: TextView = itemView.findViewById(R.id.tv_confirm_badge)
        private val metaRow: View = itemView.findViewById(R.id.ll_meta)
        private val credits: TextView = itemView.findViewById(R.id.tv_credits)
        private val teacher: TextView = itemView.findViewById(R.id.tv_teacher)
        private val tagsRow: View = itemView.findViewById(R.id.ll_tags)
        private val tagCompulsory: TextView = itemView.findViewById(R.id.tv_tag_compulsory)
        private val tagRetake: TextView = itemView.findViewById(R.id.tv_tag_retake)
        private val tagMinor: TextView = itemView.findViewById(R.id.tv_tag_minor)
        private val scheduleRow: View = itemView.findViewById(R.id.ll_schedule)
        private val schedule: TextView = itemView.findViewById(R.id.tv_schedule)
        private val locationRow: View = itemView.findViewById(R.id.ll_location)
        private val location: TextView = itemView.findViewById(R.id.tv_location)

        fun bind(course: SelectionCourseUi) {
            val primaryColor = MaterialColors.getColor(
                itemView, com.google.android.material.R.attr.colorPrimary
            )
            val errorColor = MaterialColors.getColor(
                itemView, com.google.android.material.R.attr.colorError
            )
            val outlineVariant = MaterialColors.getColor(
                itemView, com.google.android.material.R.attr.colorOutlineVariant
            )

            courseName.text = course.courseName

            // 确认状态徽标：未确认用错误色，和左侧描边一起形成"待处理"的视觉提示
            confirmBadge.text = if (course.confirmed) "已确认" else "未确认"
            confirmBadge.setTextColor(if (course.confirmed) primaryColor else errorColor)
            card.strokeColor = if (course.confirmed) {
                outlineVariant
            } else {
                ColorUtils.setAlphaComponent(errorColor, 0x4D)
            }

            credits.isVisible = course.credits.isNotBlank()
            credits.text = course.credits
            teacher.isVisible = course.teacher.isNotBlank()
            teacher.text = course.teacher
            metaRow.isVisible = course.credits.isNotBlank() || course.teacher.isNotBlank()

            tagCompulsory.isVisible = course.tags.any { it.kind == SelectionTagKind.COMPULSORY }
            tagRetake.isVisible = course.tags.any { it.kind == SelectionTagKind.RETAKE }
            tagMinor.isVisible = course.tags.any { it.kind == SelectionTagKind.MINOR }
            tagsRow.isVisible = course.tags.isNotEmpty()

            scheduleRow.isVisible = course.schedule.isNotBlank()
            schedule.text = course.schedule
            locationRow.isVisible = course.location.isNotBlank()
            location.text = course.location
        }
    }
}
