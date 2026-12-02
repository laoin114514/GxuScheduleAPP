package com.cherry.wakeupschedule.ui.screen.online

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.motion.Motion
import com.gxu.jwxt.model.OnlineLearningAddress

/**
 * 线上上课列表适配器。
 *
 * 条目只做展示：课程名 / 教师 / 节次 / 学分 / 线上地址 / QQ 群号，空字段对应的行直接隐藏。
 * 地址行与 QQ 群号行各自处理点击与长按，具体行为（打开网页 / 复制）交给页面：
 * 地址可能是 http(s) 网址，也可能只是教室或平台名称，只有页面知道该打开还是复制。
 */
class OnlineLearningAdapter(
    /** 点击线上地址（页面按 http(s) 与否决定打开内置浏览器或复制） */
    private val onAddressClick: (String) -> Unit,
    /** 复制文本（地址长按、QQ 群号点击/长按） */
    private val onCopyText: (String) -> Unit
) : RecyclerView.Adapter<OnlineLearningAdapter.OnlineLearningViewHolder>() {

    private val items = mutableListOf<OnlineLearningAddress>()

    fun submit(list: List<OnlineLearningAddress>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OnlineLearningViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_online_learning, parent, false)
        return OnlineLearningViewHolder(view)
    }

    override fun onBindViewHolder(holder: OnlineLearningViewHolder, position: Int) {
        // 复用兜底：入场动画被滚动/数据替换打断时，条目可能残留半透明或位移
        Motion.resetScale(holder.itemView)
        holder.itemView.alpha = 1f
        holder.itemView.translationY = 0f
        holder.bind(items[position])
    }

    inner class OnlineLearningViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        private val courseName: TextView = itemView.findViewById(R.id.tv_course_name)
        private val creditBadge: TextView = itemView.findViewById(R.id.tv_credit_badge)
        private val teacherRow: View = itemView.findViewById(R.id.row_teacher)
        private val teacherName: TextView = itemView.findViewById(R.id.tv_teacher_name)
        private val scheduleRow: View = itemView.findViewById(R.id.row_schedule)
        private val schedule: TextView = itemView.findViewById(R.id.tv_schedule)
        private val addressRow: View = itemView.findViewById(R.id.row_address)
        private val addressText: TextView = itemView.findViewById(R.id.tv_address)
        private val qqRow: View = itemView.findViewById(R.id.row_qq_group)
        private val qqText: TextView = itemView.findViewById(R.id.tv_qq_group)

        fun bind(item: OnlineLearningAddress) {
            // Java 模型字段可能为 null：统一 orEmpty() 兜底，避免空字符串判断 NPE
            val course = item.courseName.orEmpty().trim()
            val credits = item.credits.orEmpty().trim()
            val teacher = item.teacherName.orEmpty().trim()
            val scheduleText = item.schedule.orEmpty().trim()
            val address = item.address.orEmpty().trim()
            val qqGroup = item.qqGroup.orEmpty().trim()

            // 课程名兜底：教务偶尔返回空课程名，留空会让卡片失去主体
            courseName.text = course.ifBlank { "未命名课程" }

            // 学分徽标：只有教务返回了学分才显示
            creditBadge.text = if (credits.isNotBlank()) "$credits 学分" else ""
            creditBadge.visibility = if (credits.isNotBlank()) View.VISIBLE else View.GONE

            teacherName.text = "教师：$teacher"
            teacherRow.visibility = if (teacher.isNotBlank()) View.VISIBLE else View.GONE

            schedule.text = scheduleText
            scheduleRow.visibility = if (scheduleText.isNotBlank()) View.VISIBLE else View.GONE

            addressText.text = address
            addressRow.visibility = if (address.isNotBlank()) View.VISIBLE else View.GONE
            addressRow.setOnClickListener {
                if (address.isNotBlank()) onAddressClick(address)
            }
            addressRow.setOnLongClickListener {
                if (address.isNotBlank()) onCopyText(address)
                true
            }

            qqText.text = "QQ群：$qqGroup"
            qqRow.visibility = if (qqGroup.isNotBlank()) View.VISIBLE else View.GONE
            qqRow.setOnClickListener {
                if (qqGroup.isNotBlank()) onCopyText(qqGroup)
            }
            qqRow.setOnLongClickListener {
                if (qqGroup.isNotBlank()) onCopyText(qqGroup)
                true
            }
        }
    }
}
