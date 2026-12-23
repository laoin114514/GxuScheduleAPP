package com.cherry.wakeupschedule

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.cherry.wakeupschedule.ui.component.StyledDialog
import com.cherry.wakeupschedule.ui.component.useDialogKeyboard
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.screen.grade.GradeStats
import com.cherry.wakeupschedule.ui.screen.grade.GradeSummary
import com.cherry.wakeupschedule.ui.screen.grade.GradeTargets
import com.gxu.jwxt.model.GradeDetail

internal fun Context.targets(summary: GradeSummary? = null, detail: GradeDetail? = null) {
    val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val palette = ThemeManager.currentPalette(this)
    val result = TextView(this).apply {
        textSize = 17f
        setTextColor(palette.primary)
    }
    var calculate: () -> String = { "" }
    var firstField: EditText? = null
    fun field(hintText: String, initial: String? = null): EditText = EditText(this).also { editor ->
        if (firstField == null) firstField = editor
        editor.useDialogKeyboard()
        editor.id = android.view.View.generateViewId()
        editor.setSingleLine()
        editor.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        editor.setText(initial)
        form.addView(TextView(this).apply {
            labelFor = editor.id
            text = hintText
            textSize = 13f
            setTextColor(palette.onSurfaceVariant)
            setPadding(0, (10 * resources.displayMetrics.density).toInt(), 0, 0)
        })
        editor.doAfterTextChanged { result.text = calculate() }
        form.addView(editor)
    }
    fun label(value: String) = form.addView(TextView(this).apply { text = value })
    if (summary != null) {
        label("当前绩点 ${GradeStats.formatGpa(summary.averageGpa)} · 已计入 ${GradeStats.formatCredits(summary.gpaCredits)} 学分")
        val target = field("目标累计绩点")
        val credits = field("后续计划计入的学分")
        calculate = { GradeTargets.average(summary, credits.text.toString().toDoubleOrNull(), target.text.toString().toDoubleOrNull()) }
        label("使用教务学分绩点合计，按 5.0 上限估算。")
    } else {
        label("期末按整数计，总评不提前舍入。请核对教务比例。")
        val goal = field("目标总评")
        val weight = field("期末占比（%）", detail?.finalRatio)
        val line = field("期末强制达标线（可选）", detail?.passLine)
        val rows = mutableListOf<Pair<EditText, EditText>>()
        rows += field("平时成绩", detail?.usualScore) to field("平时占比（%）", detail?.usualRatio)
        val add = TextView(this).apply {
            text = "＋ 添加其他分项"
            minHeight = (resources.displayMetrics.density * 48).toInt()
            gravity = android.view.Gravity.CENTER_VERTICAL
            setOnClickListener {
                form.removeView(this)
                form.removeView(result)
                val n = rows.size + 1
                rows += field("分项 $n 成绩") to field("分项 $n 占比（%）")
                form.addView(this)
                form.addView(result)
            }
        }
        form.addView(add)
        calculate = {
            GradeTargets.finalScore(rows.map { it.first.text.toString() to it.second.text.toString() },
                weight.text.toString(), goal.text.toString(), line.text.toString())
        }
    }
    form.addView(result)
    result.text = calculate()
    StyledDialog.Builder(this).title(if (summary == null) "期末最低分" else "目标绩点")
        .view(form, focus = firstField).positiveButton("关闭") {}.show()
}
