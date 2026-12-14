package com.cherry.wakeupschedule.ui.screen.exam

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.ui.motion.Motion
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

/**
 * 考试安排列表适配器。
 *
 * 状态徽标文案与颜色都来自 [ExamScheduleStats]：进行中额外点亮左侧竖条与主色描边，
 * 已结束整体压暗。点击进入本地详情。
 *
 * [submit] 需要调用方传入统一的 [now]：状态与排序必须用同一个「现在」，
 * 否则列表顺序与徽标可能自相矛盾。
 */
class ExamScheduleAdapter(private val detail: (ExamScheduleEntity) -> Unit) : RecyclerView.Adapter<ExamScheduleAdapter.ExamViewHolder>() {

    var changes = emptySet<String>()
    private val items = mutableListOf<ExamScheduleEntity>()
    private var now: Long = 0L

    fun submit(list: List<ExamScheduleEntity>, now: Long) {
        items.clear()
        items.addAll(list)
        this.now = now
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ExamViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_exam_schedule, parent, false)
        return ExamViewHolder(view)
    }

    override fun onBindViewHolder(holder: ExamViewHolder, position: Int) {
        // 复用兜底：入场动画被滚动/数据替换打断时，条目可能残留半透明或位移
        Motion.resetScale(holder.itemView)
        holder.itemView.alpha = 1f
        holder.itemView.translationY = 0f
        val day = ExamScheduleStats.dateOf(items[position].examTime)
        holder.itemView.findViewById<TextView>(R.id.exam_day).apply {
            visibility = if (day != null && (position == 0 || ExamScheduleStats.dateOf(items[position - 1].examTime) != day)) View.VISIBLE else View.GONE
            if (day != null) text = "${day.year}年${ExamScheduleStats.dayLabel(day)} · 当日显示 ${items.count { ExamScheduleStats.dateOf(it.examTime) == day }} 场"
        }
        holder.bind(items[position])
    }

    inner class ExamViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        private val card: MaterialCardView = itemView.findViewById(R.id.card_exam)

        /** 内容层：根视图 alpha 留给列表入场动画，这里的压暗不会被入场动画覆盖 */
        private val content: View = itemView.findViewById(R.id.v_exam_content)
        private val statusBar: View = itemView.findViewById(R.id.v_status_bar)
        private val courseName: TextView = itemView.findViewById(R.id.tv_course_name)
        private val examName: TextView = itemView.findViewById(R.id.tv_exam_name)
        private val examTime: TextView = itemView.findViewById(R.id.tv_exam_time)
        private val classroom: TextView = itemView.findViewById(R.id.tv_classroom)
        private val statusBadge: TextView = itemView.findViewById(R.id.tv_status_badge)

        fun bind(exam: ExamScheduleEntity) {
            val status = ExamScheduleStats.status(exam, now)
            val primaryColor = MaterialColors.getColor(itemView, com.google.android.material.R.attr.colorPrimary)
            val tertiaryColor = MaterialColors.getColor(itemView, com.google.android.material.R.attr.colorTertiary)
            val onSurfaceVariant = MaterialColors.getColor(itemView, com.google.android.material.R.attr.colorOnSurfaceVariant)
            val outlineColor = MaterialColors.getColor(itemView, com.google.android.material.R.attr.colorOutline)
            val outlineVariant = MaterialColors.getColor(itemView, com.google.android.material.R.attr.colorOutlineVariant)

            itemView.setOnClickListener { detail(exam) }
            val warning = items.any { it.id != exam.id && ExamEvents.conflict(exam, it) == "时间冲突" }
            courseName.text = listOfNotNull(if (warning) "冲突" else null,
                if (ExamEvents.key(exam) in changes) "安排变更" else null, exam.courseName).joinToString(" · ")
            examName.text = exam.examName
            examName.visibility = if (exam.examName.isBlank()) View.GONE else View.VISIBLE
            val date = ExamScheduleStats.dateOf(exam.examTime)
            examTime.text = when {
                date == null -> exam.examTime.ifBlank { "时间待定" }
                status == ExamStatus.UNKNOWN -> "${ExamScheduleStats.dayLabel(date)} · 具体时间待定"
                else -> "${ExamScheduleStats.dayLabel(date)} · " + exam.examTime.substringAfter(date.toString(), exam.examTime).trim('(', ')', '（', '）', ' ')
            }
            // 场地只用教务的 cdmc，为空显示「地点待定」（不回退 jxdd）
            classroom.text = ExamScheduleStats.locationLabel(exam)

            statusBadge.text = status.label
            statusBadge.setTextColor(
                when (status) {
                    ExamStatus.NOT_STARTED -> primaryColor
                    ExamStatus.ONGOING -> tertiaryColor
                    ExamStatus.FINISHED -> onSurfaceVariant
                    ExamStatus.UNKNOWN -> outlineColor
                }
            )

            // 进行中：左侧主色竖条 + 主色描边；已结束：整体压暗，视觉上让位给未开始/进行中
            val ongoing = status == ExamStatus.ONGOING
            statusBar.visibility = if (ongoing) View.VISIBLE else View.GONE
            card.strokeColor = if (ongoing) {
                ColorUtils.setAlphaComponent(primaryColor, 0x4D)
            } else {
                outlineVariant
            }
            // 已结束整体压暗放在内容层：根视图 alpha 由列表入场动画使用，动画结束不会抹掉压暗
            content.alpha = if (status == ExamStatus.FINISHED) 0.72f else 1f
        }
    }
}
