package com.cherry.wakeupschedule.ui.screen.levelexam

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.motion.Motion
import com.google.android.material.color.MaterialColors
import com.gxu.jwxt.model.ExamEntry

/**
 * 等级考试列表适配器。
 *
 * 条目展示：考试名称 / 类别 / 成绩 / 通过徽标 / 学年学期 / 准考证号 / 证书编号，
 * 空字段对应的行直接隐藏；通过徽标与成绩颜色按 `sftg` 切换（通过=主色，未通过=错误色）。
 * 列表没有点击行为（本页没有详情层）。
 */
class LevelExamAdapter(private val actions: (ExamEntry) -> Unit) : RecyclerView.Adapter<LevelExamAdapter.LevelExamViewHolder>() {

    private val items = mutableListOf<ExamEntry>()

    fun submit(list: List<ExamEntry>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LevelExamViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_level_exam, parent, false)
        return LevelExamViewHolder(view)
    }

    override fun onBindViewHolder(holder: LevelExamViewHolder, position: Int) {
        // 复用兜底：入场动画被滚动/数据替换打断时，条目可能残留半透明或位移
        Motion.resetScale(holder.itemView)
        holder.itemView.alpha = 1f
        holder.itemView.translationY = 0f
        holder.bind(items[position])
    }

    inner class LevelExamViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        private val examName: TextView = itemView.findViewById(R.id.tv_exam_name)
        private val examCategory: TextView = itemView.findViewById(R.id.tv_exam_category)
        private val examTerm: TextView = itemView.findViewById(R.id.tv_exam_term)
        private val ticketNumber: TextView = itemView.findViewById(R.id.tv_ticket_number)
        private val certNumber: TextView = itemView.findViewById(R.id.tv_cert_number)
        private val score: TextView = itemView.findViewById(R.id.tv_exam_score)
        private val passBadge: TextView = itemView.findViewById(R.id.tv_pass_badge)

        fun bind(entry: ExamEntry) {
            // Java 模型字段可能为 null：统一 orEmpty() 兜底，避免空字符串判断 NPE
            itemView.setOnClickListener { actions(entry) }
            val passed = entry.isPassed
            val primaryColor =
                MaterialColors.getColor(itemView, com.google.android.material.R.attr.colorPrimary)
            val errorColor =
                MaterialColors.getColor(itemView, com.google.android.material.R.attr.colorError)

            // 考试名称兜底：教务偶尔返回空名称，留空会让卡片失去主体
            examName.text = entry.examName.orEmpty().trim().ifBlank { "等级考试" }

            // 类别
            val category = entry.examCategory.orEmpty().trim()
            examCategory.text = "类别：$category"
            examCategory.visibility = if (category.isNotBlank()) View.VISIBLE else View.GONE

            // 学年学期（学年名称 + 学期名称，学期名称可能是 1/2 代码，统一转成中文）
            val yearTerm = formatYearTerm(
                entry.schoolYearName.orEmpty(),
                entry.termName.orEmpty()
            )
            examTerm.text = listOf(yearTerm, LevelHistory.comparison(entry, items)).filter(String::isNotBlank).joinToString("\n")
            examTerm.visibility = if (examTerm.text.isNotBlank()) View.VISIBLE else View.GONE

            // 准考证号
            val ticket = entry.ticketNumber.orEmpty().trim()
            ticketNumber.text = "准考证号：${LevelHistory.mask(ticket)}"
            ticketNumber.visibility = if (ticket.isNotBlank()) View.VISIBLE else View.GONE

            // 证书编号
            val cert = entry.certNumber.orEmpty().trim()
            certNumber.text = "证书编号：${LevelHistory.mask(cert)}"
            certNumber.visibility = if (cert.isNotBlank()) View.VISIBLE else View.GONE

            // 成绩：等宽数字，多行并列时数字宽度一致；无成绩则隐藏
            val scoreText = entry.score.orEmpty().trim()
            score.fontFeatureSettings = "'tnum'"
            score.text = scoreText
            score.visibility = if (scoreText.isNotBlank()) View.VISIBLE else View.GONE
            score.setTextColor(if (passed) primaryColor else errorColor)

            // 通过 / 未通过徽标
            passBadge.text = if (passed) "通过" else "未通过"
            passBadge.setTextColor(if (passed) primaryColor else errorColor)
        }
    }

    /**
     * 拼接「学年 + 学期」展示文案。
     *
     * 教务的 `xnmmc` 形如 "2024-2025"，`xqmmc` 在等级考试接口里是 "1"/"2" 代码，
     * 这里统一转成「第一学期 / 第二学期」；无法识别的值原样展示，空值不参与拼接。
     */
    private fun formatYearTerm(yearName: String, termName: String): String {
        val year = yearName.trim()
        val rawTerm = termName.trim()
        val term = when (rawTerm) {
            "1", "第一学期" -> "第一学期"
            "2", "第二学期" -> "第二学期"
            // 兼容 xqm 学期代码：3=秋季（第一学期），12=春季（第二学期）
            "3" -> "第一学期"
            "12" -> "第二学期"
            else -> rawTerm
        }
        val yearPart = year.takeIf { it.isNotBlank() }?.let {
            if (it.contains("学年")) it else "${it}学年"
        }
        return listOfNotNull(yearPart, term.takeIf { it.isNotBlank() }).joinToString(" ")
    }
}
