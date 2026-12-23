package com.cherry.wakeupschedule.ui.screen.grade

import android.app.Dialog
import com.cherry.wakeupschedule.targets
import com.cherry.wakeupschedule.ui.component.DialogDetails
import com.cherry.wakeupschedule.ui.component.StyledDialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.model.GradeEntity
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.gxu.jwxt.model.GradeDetail

/**
 * 成绩详情弹窗：平时/期末拆分、总评与期末强制达标线。
 *
 * 详情接口返回 HTML 且字段随教务版本变化，解析结果可能不完整，
 * 因此这里既能展示结构化字段，也能在拿不到拆分时退回原始明细行。
 *
 * 学分/绩点/教师/发布时间不在详情接口里（该接口只回分项成绩），
 * 取成绩列表条目 [GradeEntity] 上已有的字段补在分项下方。
 */
class GradeDetailDialog private constructor(
    context: Context,
    private val grade: GradeEntity
) : Dialog(context, R.style.RoundedDialog) {

    private val primaryColor: Int by lazy { ThemeManager.currentPalette(context).primary }
    private var latest: GradeDetail? = null
    private var expanded = false

    private lateinit var content: DialogDetails
    private lateinit var loading: CircularProgressIndicator
    private lateinit var message: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 补调色板 overlay：避免弹窗底色/文字回落到 M3 基线色板（偏粉/偏紫）
        ThemeManager.applyPaletteOverlay(this)
        // 登记为提示宿主：本弹窗显示期间的 AppToast 渲染在弹窗窗口之上，不被遮罩压暗
        AppToast.registerDialogHost(this)
        setContentView(R.layout.dialog_grade_detail)

        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val width = context.resources.displayMetrics.widthPixels - dp(32)
            setLayout(minOf(width, dp(400)), ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        findViewById<TextView>(R.id.tv_title).text = grade.courseName
        findViewById<View>(R.id.v_accent).background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(2).toFloat()
            setColor(primaryColor)
        }
        findViewById<TextView>(R.id.btn_close).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(primaryColor)
            }
            setOnClickListener { dismiss() }
        }

        content = findViewById(R.id.ll_content)
        loading = findViewById(R.id.pb_loading)
        message = findViewById(R.id.tv_message)
        loading.isIndeterminate = true
        loading.setIndicatorColor(primaryColor)
    }

    fun status(text: String, busy: Boolean = false, refresh: (() -> Unit)? = null) {
        if (!isShowing) return
        loading.visibility = if (busy) View.VISIBLE else View.GONE
        message.visibility = View.VISIBLE
        message.text = text
        findViewById<View>(R.id.btn_grade_share).apply {
            isEnabled = !busy || latest != null
            alpha = if (isEnabled) 1f else 0.45f
        }
        findViewById<View>(R.id.btn_detail_refresh).apply {
            visibility = if (refresh != null && !busy) View.VISIBLE else View.GONE
            setOnClickListener { refresh?.invoke() }
        }
    }

    fun previous(text: String, open: (() -> Unit)?) {
        findViewById<TextView>(R.id.btn_detail_previous).apply {
            visibility = if (open == null) View.GONE else View.VISIBLE
            this.text = text
            setOnClickListener { open?.invoke() }
        }
    }

    fun bind(detail: GradeDetail? = null) {
        if (!isShowing) return
        content.visibility = View.VISIBLE
        content.removeAllViews()
        latest = detail
        val score = grade.score.ifBlank { grade.percentageScore }.ifBlank { detail?.totalScore ?: "—" }
        content.row(if (GradeStats.isVoided(grade)) "总评成绩 · 作废" else "总评成绩", score, featured = true)
        if (detail != null) {
            content.breakdown(detail)
        }
        content.section("学分与绩点", "学分" to GradeStats.formatCreditValue(grade),
            "绩点" to grade.gradePoint, "学分绩点" to grade.creditGradePoint)
        val fields = listOf(
            "学期" to com.cherry.wakeupschedule.service.SemesterManager.getAll().find { it.id == grade.semesterId }?.label,
            "教师" to grade.teacherName, "课程性质" to grade.courseNature,
            "考试性质" to grade.examNature, "考核方式" to grade.assessmentMethod,
            "发布时间" to grade.publishedAt, "教学班" to grade.classId
        ).filterNot { it.second.isNullOrBlank() }
        if (fields.isNotEmpty()) content.addView(TextView(context).apply {
            text = if (expanded) "收起课程信息  −" else "展开课程信息  ＋"
            setTextColor(primaryColor)
            minHeight = dp(48)
            gravity = android.view.Gravity.CENTER_VERTICAL
            setOnClickListener {
                expanded = !expanded
                bind(latest)
            }
        })
        if (expanded) fields.forEach { (label, value) -> content.row(label, value.orEmpty()) }
    }

    fun actions(impact: () -> Unit, share: (GradeDetail?) -> Unit, course: () -> Unit) {
        findViewById<View>(R.id.btn_grade_share).setOnClickListener { share(latest) }
        findViewById<View>(R.id.btn_grade_more).setOnClickListener {
            StyledDialog.Builder(context).title("成绩操作")
                .items(listOf("反推期末最低分", "查看绩点贡献", "查看对应课表")) {
                    when (it) {
                        0 -> context.targets(detail = latest)
                        1 -> impact()
                        2 -> course()
                    }
                }.negativeButton("取消").show()
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics
        ).toInt()

    /**
     * 立即关闭，不播放退出动画（与 SelectionDialog 一致：内容与遮罩同帧消失更干脆）。
     */
    override fun dismiss() {
        try {
            super.dismiss()
        } catch (_: IllegalArgumentException) {
            // Activity 已销毁，窗口已移除，忽略
        }
    }

    companion object {
        private var activeDialog: GradeDetailDialog? = null

        /** 显示并立即进入 loading 态，返回实例供调用方回填数据 */
        fun show(context: Context, grade: GradeEntity): GradeDetailDialog {
            val dialog = GradeDetailDialog(context, grade)
            activeDialog?.dismiss()
            activeDialog = dialog
            dialog.setOnDismissListener { if (activeDialog === dialog) activeDialog = null }
            dialog.show()
            return dialog
        }
    }
}


/** 当前分项和旧缓存使用同一套字段，避免重复展示教务原始行。 */
internal fun DialogDetails.breakdown(detail: GradeDetail) {
    fun part(name: String, score: String?, ratio: String?): Pair<String, String?> {
        val weight = ratio?.takeIf { it.isNotBlank() }?.let { "（占 ${it.removeSuffix("%")}%）" }
        return (name + weight.orEmpty()) to (score?.takeIf { it.isNotBlank() } ?: weight?.let { "—" })
    }
    val fields = mutableListOf(
        part("平时成绩", detail.usualScore, detail.usualRatio),
        part("期末成绩", detail.finalScore, detail.finalRatio),
        "期末强制达标线" to detail.passLine?.takeIf { it.isNotBlank() }?.let { "$it 分" }
    )
    val extra = detail.rows.distinctBy { it.label to it.value }.filterNot { row ->
        when (row.label.trim('【', '】', ' ')) {
            "总评", "总评成绩" -> detail.totalScore != null
            "平时", "平时成绩" -> detail.usualScore != null
            "期末", "期末成绩" -> detail.finalScore != null
            "期末强制达标线" -> detail.passLine != null
            else -> false
        }
    }
    fields.addAll(extra.map { it.label to it.value })
    section("成绩构成", *fields.toTypedArray())
    if (extra.isEmpty()) GradeStats.contributions(detail.usualScore, detail.usualRatio,
        detail.finalScore, detail.finalRatio)?.let { (a, b) ->
        paragraph("比例试算  平时 ${GradeStats.formatGpa(a)} + 期末 ${GradeStats.formatGpa(b)} = ${GradeStats.formatGpa(a + b)}")
    }
}
