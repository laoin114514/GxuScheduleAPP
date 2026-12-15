package com.cherry.wakeupschedule

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import com.cherry.wakeupschedule.ui.screen.grade.AcademicAnalysis
import com.cherry.wakeupschedule.ui.screen.grade.PlanRow
import androidx.lifecycle.repeatOnLifecycle
import com.cherry.wakeupschedule.model.AppDatabase
import com.cherry.wakeupschedule.ui.component.DialogDetails
import com.cherry.wakeupschedule.ui.component.StyledDialog
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.cherry.wakeupschedule.ui.feedback.AppToast
import androidx.annotation.DimenRes
import androidx.core.view.WindowCompat
import androidx.core.widget.addTextChangedListener
import androidx.lifecycle.lifecycleScope
import com.cherry.wakeupschedule.model.GradeEntity
import com.cherry.wakeupschedule.model.SemesterEntity
import com.cherry.wakeupschedule.service.GpaResult
import com.cherry.wakeupschedule.service.GpaResultStore
import com.cherry.wakeupschedule.service.GradeDataManager
import com.cherry.wakeupschedule.service.GradeImportService
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.service.SemesterManager
import com.cherry.wakeupschedule.ui.component.createAppChip
import com.cherry.wakeupschedule.ui.component.themeColor
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.screen.grade.GradeStats
import com.cherry.wakeupschedule.ui.screen.grade.GradeSummary
import com.cherry.wakeupschedule.ui.screen.grade.SimulatedCourse
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setTextSizeRes
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.google.android.material.progressindicator.CircularProgressIndicator
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 绩点计算页。
 *
 * - 计算：点「计算」**一次拉取全部学期成绩**（[GradeImportService.fetchAndSaveAllGrades]），
 *   按「学年+学期」分组整学期覆盖入库；原先按学期串行 N 次请求的写法已废弃
 * - 汇总：入库后按**所有**已有成绩计算平均学分绩点等指标，并把结果持久化（[GpaResultStore]），
 *   下次打开只用保存值比较变化，所有当前数值来自同一份本地成绩
 * - 明细：按学期列出各学期绩点与学分
 * - 模拟试算：填入学分 + 预期成绩（或绩点），实时推演平均学分绩点变化，不写库
 *
 * 页面只在点「计算」时联网。
 */
class GpaActivity : BaseActivity() {

    /** 模拟试算的输入口径 */
    private enum class SimMode { SCORE, GRADE_POINT }

    private lateinit var gradeDataManager: GradeDataManager
    private lateinit var resultStore: GpaResultStore

    private lateinit var btnCalc: View
    private lateinit var btnSpinner: CircularProgressIndicator
    private lateinit var calcLabel: TextView
    private lateinit var calcStatus: TextView
    private lateinit var lastCalcText: TextView
    private lateinit var gpaText: TextView
    private lateinit var weightedText: TextView
    private lateinit var creditsText: TextView
    private lateinit var coursesText: TextView
    private lateinit var failedText: TextView
    private lateinit var emptyCard: View
    private lateinit var emptyText: TextView
    private lateinit var semesterRows: LinearLayout
    private lateinit var modeChips: LinearLayout
    private lateinit var simRows: LinearLayout
    private lateinit var simHint: TextView
    private lateinit var simGpaText: TextView
    private lateinit var simDeltaText: TextView
    private lateinit var simCreditsText: TextView

    private var simMode = SimMode.SCORE
    private var allGrades: List<GradeEntity> = emptyList()
    private var semesters: List<SemesterEntity> = emptyList()

    /** 最近一次「计算」的持久化结果；null 表示还没计算过 */
    private var lastResult: GpaResult? = null

    /** onCreate 已加载过：避免 onResume 立刻重复查库 */
    private var comparison: GpaResult? = null

    /** 计算进行中：防止重复触发 */
    private var calculating = false

    /** 汇总指标上次展示值：数字滚动的起点（null = 还没展示过） */
    private var shownGpa: Float? = null
    private var shownWeighted: Float? = null
    private var shownCredits: Float? = null
    private var shownCourses: Float? = null
    private var shownFailed: Float? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_gpa)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setupPageHeader(findViewById(R.id.toolbar), "绩点计算")

        gradeDataManager = GradeDataManager.getInstance(this)
        resultStore = GpaResultStore(this)
        lastResult = resultStore.load()
        comparison = lastResult

        btnCalc = findViewById(R.id.btn_calc)
        btnSpinner = findViewById(R.id.pb_calc_button)
        calcLabel = findViewById(R.id.tv_calc_label)
        calcStatus = findViewById(R.id.tv_calc_status)
        lastCalcText = findViewById(R.id.tv_last_calc)
        gpaText = findViewById(R.id.tv_gpa)
        weightedText = findViewById(R.id.tv_metric_weighted)
        creditsText = findViewById(R.id.tv_metric_credits)
        coursesText = findViewById(R.id.tv_metric_courses)
        failedText = findViewById(R.id.tv_metric_failed)
        emptyCard = findViewById(R.id.card_empty)
        emptyText = findViewById(R.id.tv_empty)
        semesterRows = findViewById(R.id.ll_semester_rows)
        modeChips = findViewById(R.id.ll_mode_chips)
        simRows = findViewById(R.id.ll_sim_rows)
        simHint = findViewById(R.id.tv_sim_hint)
        simGpaText = findViewById(R.id.tv_sim_gpa)
        simDeltaText = findViewById(R.id.tv_sim_delta)
        simCreditsText = findViewById(R.id.tv_sim_credits)

        // 不做按压缩放：计算按钮在可滚动页面里，起滑时缩放会显得「粘手」；
        // 反馈改为主色底上的白色水波纹（自定义背景不是 Material 状态层，需要手动包一层）
        btnCalc.background = RippleDrawable(
            ColorStateList.valueOf(0x33FFFFFF),
            primaryButtonBackground(),
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.WHITE)
            }
        )
        btnCalc.setOnClickListener { calculate() }
        findViewById<View>(R.id.btn_add_course).setOnClickListener { addSimRow(focus = true) }
        findViewById<View>(R.id.btn_clear_sim).setOnClickListener { resetSimRows() }

        btnSpinner.isIndeterminate = true
        btnSpinner.setIndicatorColor(themeColor(com.google.android.material.R.attr.colorOnPrimary))

        val actions = findViewById<LinearLayout>(R.id.gpa_actions)
        actions.addView(createAppChip("学业分析", false) { analysis() })
        actions.addView(createAppChip("目标绩点", false) { targets(GradeStats.summarize(allGrades)) })
        actions.addView(createAppChip("期末反推", false) { targets() })
        actions.addView(createAppChip("本学期预测", false) { forecast() })
        actions.addView(createAppChip("保存方案", false) { savePlan() })
        actions.addView(createAppChip("对比与载入", false) { comparePlans() })
        buildModeChips()
        addSimRow(focus = false)
        renderSummary()
        lastCalcText.setOnClickListener { ledger("全部学期", allGrades) }
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                AppDatabase.getInstance(this@GpaActivity).gradeDao().getAllGradesFlow().collect { grades ->
                    allGrades = grades
                    semesters = SemesterManager.getAll()
                    renderSummary()
                    render()
                }
            }
        }
    }

    private fun analysis() {
        val terms = semesters.sortedBy { it.sortOrder }
        val snapshot = allGrades
        val titles = terms.map { term ->
            val data = snapshot.filter { it.semesterId == term.id }
            if (data.isEmpty()) "${term.label} · 暂无数据" else {
                val ids = terms.filter { it.sortOrder <= term.sortOrder }.map { it.id }.toSet()
                val total = GradeStats.summarize(snapshot.filter { it.semesterId in ids })
                val local = GradeStats.summarize(data)
                "${term.label} · 学期 ${GradeStats.formatGpa(local.averageGpa)} · 累计 ${GradeStats.formatGpa(total.averageGpa)}"
            }
        }
        StyledDialog.Builder(this).title("绩点趋势 · 选择统计范围")
            .items(listOf("全部已缓存学期") + titles) { index ->
                val term = terms.getOrNull(index - 1)
                val grades = snapshot.filter { term == null || term.id == it.semesterId }
                if (grades.isEmpty()) toast("该范围暂无成绩")
                else distribution(term?.label ?: "全部学期", grades)
            }.show()
    }

    private fun distribution(title: String, grades: List<GradeEntity>) {
        val categories = linkedMapOf("全部" to grades, "必修" to grades.filter(GradeStats::isRequired),
            "选修" to grades.filter(GradeStats::isElective),
            "其他性质" to grades.filter { !GradeStats.isRequired(it) && !GradeStats.isElective(it) })
        val bands = grades.groupBy(AcademicAnalysis::band)
        val labels = categories.map { (name, list) -> "$name · ${AcademicAnalysis.summary(list)}" } +
            bands.map { (name, list) -> "$name · ${list.size} 门" }
        val groups = categories.toList() + bands.toList()
        StyledDialog.Builder(this).title("$title · 成绩分析").items(labels) { index ->
            val (name, list) = groups[index]
            if (list.isEmpty()) toast("该分类暂无成绩") else ledger("$title · $name", list)
        }.show()
    }

    private fun ledger(scope: String, grades: List<GradeEntity>) {
        val summary = GradeStats.summarize(grades)
        val cumulative = GradeStats.summarize(allGrades)
        val details = DialogDetails(this).apply {
            section("统计范围", "已获学分" to GradeStats.formatCredits(summary.totalCredits),
                "绩点计入学分" to GradeStats.formatCredits(summary.gpaCredits),
                "加权计入学分" to GradeStats.formatCredits(summary.weightedCredits))
            if (summary.gpaCredits > 0) row("平均绩点", "${summary.points} ÷ ${summary.gpaCredits} = ${GradeStats.formatGpa(summary.averageGpa)}")
            else paragraph("暂无可计算数据")
            paragraph("保留教务各次修读记录，未自行去重。")
            for (g in grades) {
                val term = semesters.find { it.id == g.semesterId }?.label.orEmpty()
                heading(g.courseName)
                paragraph(listOf(term, g.examNature, GradeStats.formatCreditBadge(g)).filter(String::isNotBlank).joinToString(" · "))
                paragraph("总评 ${g.score.ifBlank { g.percentageScore }.ifBlank { "—" }} · 绩点 ${g.gradePoint.ifBlank { "—" }} · 学分绩点 ${g.creditGradePoint.ifBlank { "—" }}")
                paragraph(AcademicAnalysis.contribution(g, cumulative))
            }
        }
        StyledDialog.Builder(this).title("$scope · 计算明细").view(details).positiveButton("关闭").show()
    }

    // ── 计算（一次拉全量成绩，按学期分组入库） ──────────────

    private fun calculate() {
        if (calculating) return
        if (!JwxtAuthManager.isBound()) {
            AppToast.warn(this, "请先绑定教务账号")
            return
        }
        val targets = SemesterManager.getAll()
        if (targets.isEmpty()) {
            AppToast.warn(this, "没有可用学期，请先绑定教务账号")
            return
        }

        setCalculating(true)
        showCalcStatus("正在从教务获取全部学期成绩…")

        lifecycleScope.launch {
            // 一次请求拉回全部学期的成绩（原先按学期串行 N 次，每次都可能触发重登），
            // 由 GradeImportService 按「学年+学期」分组覆盖入库
            val result = GradeImportService.fetchAndSaveAllGrades(this@GpaActivity)
            if (isFinishing || isDestroyed) return@launch
            val error = result.exceptionOrNull()
            if (error != null) {
                setCalculating(false)
                showCalcError(error.message ?: "获取成绩失败")
                return@launch
            }
            val info = result.getOrThrow()
            showCalcStatus("正在汇总计算绩点…")

            val grades = gradeDataManager.loadAllGrades()
            if (isFinishing || isDestroyed) return@launch
            allGrades = grades
            semesters = SemesterManager.getAll()

            val saved = GradeStats.summarize(grades).toResult(System.currentTimeMillis())
            comparison = lastResult
            resultStore.save(saved)
            lastResult = saved

            setCalculating(false)
            renderSummary()
            render()
            AppToast.success(this@GpaActivity, buildString {
                append("已更新 ${info.totalCount} 条成绩（${info.semesterCount} 个学期）")
                if (info.unmatchedCount > 0) {
                    append("；${info.unmatchedCount} 条未匹配到本地学期，未写入")
                }
            })
        }
    }

    /**
     * 计算态开关：同时负责 [calculating] 标志与按钮/状态文案的显隐。
     *
     * 标志必须在这里复位——之前只切换了按钮样式、没复位标志，导致算过一次后
     * 再点「计算」会被 [calculate] 开头的防重入判断直接拦掉（点了没反应）。
     */
    private fun setCalculating(loading: Boolean) {
        calculating = loading
        btnCalc.isEnabled = !loading
        btnCalc.alpha = if (loading) 0.7f else 1f
        calcLabel.text = if (loading) "计算中…" else "计算"
        // 按钮内转圈：只在计算时出现并在原地旋转
        btnSpinner.visibility = if (loading) View.VISIBLE else View.GONE
        if (!loading) {
            calcStatus.visibility = View.GONE
        }
    }

    /**
     * 计算状态文案。
     *
     * 现在「计算」是一次请求拉回全部学期成绩（不再逐学期查询），没有可展示的进度比例，
     * 所以去掉进度条，只保留文案 + 按钮内转圈作为过程反馈。
     */
    private fun showCalcStatus(text: String) {
        calcStatus.visibility = View.VISIBLE
        calcStatus.setTextColor(primaryColor)
        calcStatus.text = text
    }

    private fun showCalcError(message: String) {
        calcStatus.visibility = View.VISIBLE
        calcStatus.setTextColor(errorColor)
        calcStatus.text = message
        renderLastCalc()
    }

    private fun renderLastCalc() {
        val summary = GradeStats.summarize(allGrades)
        val previous = comparison?.averageGpa
        lastCalcText.setTextColor(onSurfaceVariantColor)
        lastCalcText.text = buildString {
            append("覆盖 ${allGrades.map { it.semesterId }.distinct().size} 个学期 · 逐门明细 ›")
            allGrades.maxOfOrNull { it.updatedAt }?.takeIf { it > 0 }?.let { append("\n最近同步 ${formatTime(it)}") }
            append("\n本地计算 ${formatTime(System.currentTimeMillis())}")
            if (summary.averageGpa == null) append("\n暂无可计算数据")
            else if (previous != null) append(String.format(Locale.ROOT, "\n较上次计算 %+.2f", summary.averageGpa - previous))
        }
    }

    private fun formatTime(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

    // ── 渲染 ──────────────────────────────────────────────

    private fun renderSummary() {
        val summary = GradeStats.summarize(allGrades)
        // 等宽数字：四个指标并排，切换学期时数字不会左右抖
        listOf(gpaText, weightedText, creditsText, coursesText, failedText)
            .forEach { it.fontFeatureSettings = "'tnum'" }
        // 数字滚动：首次从 0 滚入，之后从上次展示值滚到新值；「—」占位不参与滚动
        shownGpa = animateMetric(gpaText, summary.averageGpa?.toFloat(), shownGpa) {
            GradeStats.formatGpa(it.toDouble())
        }
        shownWeighted = animateMetric(
            weightedText, summary.weightedAverageScore?.toFloat(), shownWeighted
        ) {
            GradeStats.formatGpa(it.toDouble())
        }
        shownCredits = animateMetric(creditsText, summary.totalCredits.toFloat(), shownCredits) {
            GradeStats.formatCredits(it.toDouble())
        }
        shownCourses = animateMetric(coursesText, summary.courseCount.toFloat(), shownCourses) {
            it.roundToInt().toString()
        }
        shownFailed = animateMetric(failedText, summary.failedCount.toFloat(), shownFailed) {
            it.roundToInt().toString()
        }
        // 不及格是唯一带负向语义的指标：有挂科时才转红，没有时保持中性
        val errorColor = com.google.android.material.color.MaterialColors.getColor(
            failedText, com.google.android.material.R.attr.colorError
        )
        val neutralColor = com.google.android.material.color.MaterialColors.getColor(
            failedText, com.google.android.material.R.attr.colorOnSurface
        )
        failedText.setTextColor(if (summary.failedCount > 0) errorColor else neutralColor)
        renderLastCalc()
    }

    /**
     * 单个指标的数字滚动。返回本次目标值，作为下次滚动的起点。
     *
     * [target] 为 null 时直接落「—」占位；首次展示从 0 滚入、之后从旧值滚到新值，
     * 格式/小数位/颜色逻辑与原来 setText 完全一致。
     */
    private fun animateMetric(
        textView: TextView,
        target: Float?,
        previous: Float?,
        format: (Float) -> String
    ): Float? {
        if (target == null) {
            // 先取消可能在跑的滚动（Motion 内部按 TextView 去重），再落占位符
            Motion.countUp(textView, 0f, duration = 0L) { "" }
            textView.text = "—"
            return null
        }
        if (previous == null) {
            if (target == 0f || !Motion.enabled()) {
                textView.text = format(target)
            } else {
                Motion.countUp(textView, target, format = format)
            }
            return target
        }
        if (previous == target || !Motion.enabled()) {
            textView.text = format(target)
            return target
        }
        Motion.countUp(textView, target, from = previous, format = format)
        return target
    }

    private fun render() {
        emptyCard.visibility = if (allGrades.isEmpty()) View.VISIBLE else View.GONE
        emptyText.text = if (semesters.isEmpty()) {
            "还没有学期数据，先绑定教务账号，再点上面的「计算」"
        } else {
            "本地还没有成绩数据，点上面的「计算」从教务获取全部学期成绩"
        }

        renderSemesterRows()
        renderSimulation()
    }

    private fun renderSemesterRows() {
        semesterRows.removeAllViews()
        val rows = semesters
            .map { semester -> semester to allGrades.filter { it.semesterId == semester.id } }
            .filter { it.second.isNotEmpty() }
            .reversed()

        if (rows.isEmpty()) {
            semesterRows.addView(
                labelView("还没有学期成绩，先点「计算」", R.dimen.text_body_small, onSurfaceVariantColor).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(16), 0, dp(16))
                }
            )
            return
        }

        rows.forEach { (semester, grades) ->
            semesterRows.addView(buildSemesterRow(semester, GradeStats.summarize(grades)).apply {
                setOnClickListener { ledger(semester.label, grades) }
            })
        }
    }

    private fun buildSemesterRow(semester: SemesterEntity, summary: GradeSummary): View {
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(labelView(GradeStats.semesterTitle(semester), R.dimen.text_body, onSurfaceColor, bold = true))
            addView(
                labelView(
                    "${summary.courseCount} 门 · 已获 ${GradeStats.formatCredits(summary.totalCredits)} 学分 · 明细 ›",
                    R.dimen.text_caption,
                    onSurfaceVariantColor
                ).apply { setPadding(0, dp(2), 0, 0) }
            )
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(labelView(GradeStats.formatGpa(summary.averageGpa), R.dimen.text_title, primaryColor, bold = true))
        }
    }

    // ── 模拟试算 ──────────────────────────────────────────

    private fun buildModeChips() {
        modeChips.removeAllViews()
        modeChips.addView(createAppChip("按成绩", simMode == SimMode.SCORE) {
            setSimMode(SimMode.SCORE)
        })
        modeChips.addView(createAppChip("按绩点", simMode == SimMode.GRADE_POINT) {
            setSimMode(SimMode.GRADE_POINT)
        })
        updateSimHint()
    }

    private fun setSimMode(mode: SimMode) {
        if (simMode == mode) return
        simMode = mode
        buildModeChips()
        // 口径变了，已有行的输入提示也要跟着变
        for (i in 0 until simRows.childCount) {
            simRows.getChildAt(i).findViewById<EditText>(R.id.et_value).hint = valueHint()
        }
        renderSimulation()
    }

    private fun updateSimHint() {
        simHint.text = when (simMode) {
            SimMode.SCORE ->
                "填入学分与预期成绩，绩点按 (成绩−50)/10 估算（60 分以下计 0），仅供参考"
            SimMode.GRADE_POINT ->
                "填入学分与预期绩点（0–5，绩点 ≥ 1 记为通过）"
        }
    }

    private fun valueHint(): String = if (simMode == SimMode.SCORE) "成绩" else "绩点"

    /** 新增一行假设课程；[focus] 为真时把光标放进学分输入框 */
    private fun addSimRow(focus: Boolean, entry: PlanRow? = null) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_gpa_sim_row, simRows, false)
        row.tag = entry
        row.findViewById<EditText>(R.id.et_value).hint = valueHint()
        row.findViewById<EditText>(R.id.et_value).setText(entry?.value)
        row.findViewById<EditText>(R.id.et_credits).setText(entry?.credit)
        listOf(R.id.et_credits, R.id.et_value).forEach { id ->
            row.findViewById<EditText>(id).addTextChangedListener { renderSimulation() }
        }
        row.findViewById<View>(R.id.btn_remove).setOnClickListener {
            if (simRows.childCount <= 1) {
                row.tag = null
                renumberSimRows()
                // 只剩一行时「删除」= 清空输入，避免出现没有输入行的空卡
                row.findViewById<EditText>(R.id.et_credits).text?.clear()
                row.findViewById<EditText>(R.id.et_value).text?.clear()
                renderSimulation()
            } else {
                simRows.removeView(row)
                renumberSimRows()
                renderSimulation()
            }
        }
        simRows.addView(row)
        renumberSimRows()
        if (focus) row.findViewById<EditText>(R.id.et_credits).requestFocus()
        renderSimulation()
    }

    private fun resetSimRows() {
        simRows.removeAllViews()
        addSimRow(focus = false)
    }

    private fun renumberSimRows() {
        for (i in 0 until simRows.childCount) {
            val row = simRows.getChildAt(i)
            val entry = row.tag as? PlanRow
            val label = row.findViewById<TextView>(R.id.tv_index)
            label.text = entry?.course?.takeIf { it.isNotBlank() } ?: (i + 1).toString()
            label.layoutParams.width = dp(if (entry?.course.isNullOrBlank()) 22 else 74)
        }
    }

    private val plans by lazy { getSharedPreferences("gpa_plans", MODE_PRIVATE) }

    private fun rows(): List<PlanRow> = List(simRows.childCount) { i ->
        val row = simRows.getChildAt(i)
        val course = row.tag as? PlanRow
        PlanRow(course?.semester ?: 0, course?.course.orEmpty(),
            row.findViewById<EditText>(R.id.et_credits).text.toString(),
            row.findViewById<EditText>(R.id.et_value).text.toString())
    }

    private fun readSimulatedCourses() = rows().mapNotNull { it.simulation(simMode == SimMode.SCORE, allGrades) }

    private fun forecast() {
        val term = SemesterManager.getCurrent() ?: return toast("请先选择课表学期")
        lifecycleScope.launch {
            val courses = AppDatabase.getInstance(this@GpaActivity).courseDao().getCoursesBySemesterId(term.id)
                .distinctBy { listOf(it.courseCode, it.name, it.teachingClass, it.teacher, it.credits) }
            val existing = rows()
            val candidates = courses.filter { c ->
                existing.none { it.semester == term.id && it.course == c.name } &&
                    !PlanRow(term.id, c.name, "", "").released(allGrades)
            }
            if (candidates.isEmpty()) {
                toast("没有可添加的未出分课程。同名已出分记录已排除，补考或重修请单独确认后手动试算")
                return@launch
            }
            StyledDialog.Builder(this@GpaActivity).title("${term.label} · 确认未出分课程")
                .items(candidates.map { c ->
                    listOf(c.name, c.teachingClass, c.teacher, c.credits.ifBlank { "请补学分" }).filter(String::isNotBlank).joinToString(" · ")
                }) { index ->
                    val c = candidates[index]
                    val credits = GradeStats.parseNumber(c.credits)?.toString().orEmpty()
                    if (existing.singleOrNull()?.let { it.course.isBlank() && it.credit.isBlank() && it.value.isBlank() } == true)
                        simRows.removeAllViews()
                    addSimRow(false, PlanRow(term.id, c.name, credits, ""))
                }.show()
        }
    }

    private fun savePlan() {
        val field = EditText(this).apply { hint = "保守、正常、理想或自定义名称" }
        StyledDialog.Builder(this).title("保存方案 · 改名可另存副本").view(field)
            .negativeButton("取消").positiveButton("保存", validate = { field.text.isNotBlank() }) {
                val name = field.text.toString().trim()
                val data = org.json.JSONArray().put(simMode.name)
                rows().forEach { data.put(org.json.JSONArray().put(it.semester).put(it.course).put(it.credit).put(it.value)) }
                fun save() {
                    plans.edit().putString(name, data.toString()).apply()
                    toast("方案已保存")
                }
                if (plans.contains(name)) StyledDialog.Builder(this).title("覆盖「$name」？")
                    .negativeButton("取消").positiveButton("覆盖") { save() }.show()
                else save()
            }.show()
    }

    private fun comparePlans() {
        val list = plans.all.keys.sorted().map { name ->
            val data = org.json.JSONArray(plans.getString(name, "[]"))
            val mode = SimMode.valueOf(data.getString(0))
            val entries = (1 until data.length()).map {
                val row = data.getJSONArray(it)
                PlanRow(row.getLong(0), row.getString(1), row.getString(2), row.getString(3))
            }
            Triple(name, mode, entries)
        }
        if (list.isEmpty()) return toast("请先保存一个方案")
        StyledDialog.Builder(this).title("方案对比 · 基于当前真实成绩").items(list.map { (name, mode, rows) ->
            val sim = rows.mapNotNull { it.simulation(mode == SimMode.SCORE, allGrades) }
            val summary = GradeStats.summarize(allGrades, sim)
            "$name · 绩点 ${GradeStats.formatGpa(summary.averageGpa)} · 计入 ${sim.size}/${rows.size} 门"
        }) { i ->
            val (name, mode, entries) = list[i]
            StyledDialog.Builder(this).title(name).message("载入将替换当前试算草稿，已发布成绩的关联课程将自动排除。")
                .negativeButton("取消").neutralButton("删除方案") {
                    StyledDialog.Builder(this).title("删除「$name」？").negativeButton("取消")
                        .positiveButton("删除") { plans.edit().remove(name).apply() }.show()
                }.positiveButton("载入副本") {
                    simRows.removeAllViews()
                    simMode = mode
                    buildModeChips()
                    entries.forEach { addSimRow(false, it) }
                }.show()
        }.show()
    }

    private fun renderSimulation() {
        val released = rows().filter { it.released(allGrades) }
        updateSimHint()
        if (released.isNotEmpty()) simHint.append("\n已出分，已排除，请移除 " + released.joinToString("、") { it.course })
        val simulated = readSimulatedCourses()
        val omitted = rows().count { it.value.isNotBlank() && !it.released(allGrades) && it.simulation(simMode == SimMode.SCORE, allGrades) == null }
        if (omitted > 0) simHint.append("\n$omitted 门学分或预期值无效，未计入")
        val summary = GradeStats.summarize(allGrades, simulated)
        simGpaText.text = GradeStats.formatGpa(summary.averageGpa)

        val baseGpa = GradeStats.summarize(allGrades).averageGpa
        val delta = if (summary.averageGpa != null && baseGpa != null) {
            summary.averageGpa - baseGpa
        } else {
            null
        }

        when {
            simulated.isEmpty() -> {
                simDeltaText.text = "填入假设课程后显示变化"
                simDeltaText.setTextColor(onSurfaceVariantColor)
            }
            delta == null -> {
                // 没有真实成绩可对比：只展示模拟值，说明清楚为什么没有差值
                simDeltaText.text = if (baseGpa == null) "（当前没有成绩）" else ""
                simDeltaText.setTextColor(onSurfaceVariantColor)
            }
            else -> {
                val arrow = if (delta >= 0) "▲" else "▼"
                simDeltaText.text = String.format(Locale.ROOT, "%s %+.2f", arrow, delta)
                simDeltaText.setTextColor(if (delta >= 0) primaryColor else errorColor)
            }
        }

        simCreditsText.text = "模拟已获学分 ${GradeStats.formatCredits(summary.totalCredits)}"
    }

    // ── 视图工具 ──────────────────────────────────────────

    private fun labelView(
        text: String,
        @DimenRes sizeRes: Int,
        color: Int,
        bold: Boolean = false
    ): TextView = TextView(this).apply {
        this.text = text
        setTextSizeRes(sizeRes)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun primaryButtonBackground(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(12).toFloat()
        setColor(primaryColor)
    }

    private fun GradeSummary.toResult(now: Long): GpaResult = GpaResult(
        averageGpa = averageGpa,
        weightedAverageScore = weightedAverageScore,
        totalCredits = totalCredits,
        courseCount = courseCount,
        failedCount = failedCount,
        calculatedAt = now
    )

    private val primaryColor: Int
        get() = themeColor(com.google.android.material.R.attr.colorPrimary)

    private val errorColor: Int
        get() = themeColor(com.google.android.material.R.attr.colorError)

    private val onSurfaceColor: Int
        get() = themeColor(com.google.android.material.R.attr.colorOnSurface)

    private val onSurfaceVariantColor: Int
        get() = themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant)

    /** 页面内轻提示；失败类文案请直接用 AppToast.error */
    private fun toast(text: String) =
        AppToast.info(this, text)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
