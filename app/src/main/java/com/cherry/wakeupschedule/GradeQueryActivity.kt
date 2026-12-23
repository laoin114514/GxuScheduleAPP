package com.cherry.wakeupschedule

import android.os.Bundle
import com.cherry.wakeupschedule.ui.screen.grade.GradeExport
import com.cherry.wakeupschedule.ui.screen.grade.GradeShare
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.cherry.wakeupschedule.ui.feedback.AppToast
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.doOnNextLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.model.GradeEntity
import com.cherry.wakeupschedule.model.SemesterEntity
import com.cherry.wakeupschedule.service.GradeDetails
import com.cherry.wakeupschedule.service.GradeDataManager
import com.cherry.wakeupschedule.service.GradeImportService
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.service.SemesterManager
import com.cherry.wakeupschedule.ui.component.createAppChip
import com.cherry.wakeupschedule.ui.component.createChipDivider
import com.cherry.wakeupschedule.ui.component.themeColor
import com.cherry.wakeupschedule.ui.screen.grade.GradeAdapter
import com.cherry.wakeupschedule.ui.screen.grade.GradeDetailDialog
import com.cherry.wakeupschedule.ui.motion.Motion
import androidx.core.widget.doAfterTextChanged
import com.cherry.wakeupschedule.ui.screen.grade.GradeOrder
import com.cherry.wakeupschedule.ui.screen.grade.ExamFilter
import com.cherry.wakeupschedule.ui.screen.grade.GradeFilter
import com.cherry.wakeupschedule.ui.screen.grade.GradeStats
import com.cherry.wakeupschedule.ui.screen.grade.GradeSummary
import com.cherry.wakeupschedule.ui.component.StyledDialog
import com.cherry.wakeupschedule.ui.component.DialogDetails
import com.cherry.wakeupschedule.ui.screen.grade.breakdown
import com.cherry.wakeupschedule.ui.component.PageStatusController
import com.cherry.wakeupschedule.ui.component.SemesterExpandPicker
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.google.android.material.appbar.MaterialToolbar
import kotlinx.coroutines.launch

/**
 * 成绩查询页。
 *
 * - 学期选择：浮层下拉（[SemesterExpandPicker]），**只筛选本页**，不改课表的当前学期
 * - 查询：从教务拉取所选学期成绩，**整学期覆盖**写入本地（[GradeImportService]）；
 *   查询期间「查询」按钮置灰禁用，loading 覆盖层盖住整个成绩列表
 * - 列表：筛选（全部/必修/选修/不及格）+ 按分数排序；点条目看平时/期末详情
 */
class GradeQueryActivity : BaseActivity() {

    private lateinit var gradeDataManager: GradeDataManager
    private lateinit var adapter: GradeAdapter
    private lateinit var picker: SemesterExpandPicker

    private lateinit var recycler: RecyclerView
    private lateinit var status: PageStatusController
    private lateinit var gpaText: TextView
    private lateinit var creditsText: TextView
    private lateinit var filterRow: LinearLayout
    private lateinit var btnQuery: View

    private var currentFilter = GradeFilter.ALL
    private var allTerms = false
    private var hidden = false
    private var query = ""
    private var exam = ExamFilter.ALL
    private var order = GradeOrder.SCORE
    private var generation = 0L
    private var lastSyncTime: Long? = null
    private var querying = false
    private var sortDescending = true

    /** 当前学期全量成绩（不筛选），用于汇总 */
    private var semesterGrades: List<GradeEntity> = emptyList()

    /** 汇总数字上次展示值（滚动的起点）；null = 还没展示过 */
    private var shownGpa: Float? = null
    private var shownCredits: Float? = null

    /** 列表入场是否已播过：转屏/返回不重播（随实例状态保存） */
    private var listEntrancePlayed = false

    /** 列表数据替换的世代号：延迟入场只在世代未变时生效，避免旧结果盖掉新结果 */
    private var listRevealGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        listEntrancePlayed = savedInstanceState?.getBoolean(KEY_LIST_ENTRANCE_PLAYED) ?: false
        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_grade_query)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setupPageHeader(findViewById(R.id.toolbar), "成绩查询")

        gradeDataManager = GradeDataManager.getInstance(this)

        recycler = findViewById(R.id.rv_grades)
        gpaText = findViewById(R.id.tv_gpa)
        creditsText = findViewById(R.id.tv_credits)
        filterRow = findViewById(R.id.ll_filters)

        btnQuery = findViewById(R.id.btn_query)
        val loadingIndicator =
            findViewById<com.google.android.material.progressindicator.CircularProgressIndicator>(
                R.id.pb_loading
            )
        loadingIndicator.isIndeterminate = true
        loadingIndicator.setIndicatorColor(themeColor(com.google.android.material.R.attr.colorPrimary))
        // 状态层（加载/空态/失败）统一由 PageStatusController 管理，与考试安排页共用一份实现
        status = PageStatusController(
            container = findViewById(R.id.ll_status),
            textView = findViewById(R.id.tv_status),
            loadingView = loadingIndicator,
            iconView = findViewById(R.id.iv_status_icon),
            actionView = findViewById(R.id.tv_status_action),
            listView = recycler,
            onLoadingChanged = { loading ->
                btnQuery.isEnabled = !loading && !querying && !allTerms
            },
            loadingDimView = btnQuery
        )

        hidden = getPreferences(MODE_PRIVATE).getBoolean("hideScores", false)
        adapter = GradeAdapter { if (hidden) toast("请先显示成绩") else showDetail(it) }
        findViewById<TextView>(R.id.grade_search).doAfterTextChanged {
            query = it.toString()
            if (!querying && semesterGrades.isNotEmpty()) display()
        }
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        picker = SemesterExpandPicker(
            context = this,
            field = findViewById(R.id.ll_semester_field),
            blockContainer = findViewById(R.id.fl_semester_block),
            labelView = findViewById(R.id.tv_semester_value),
            arrow = findViewById(R.id.iv_expand),
            onSelected = { semester -> onSemesterSelected(semester) }
        )

        // 下拉是独立窗口，页面滚动后不会跟着字段走，滚动时直接收起
        findViewById<View>(R.id.scroll_content).setOnScrollChangeListener { _, _, _, _, _ ->
            picker.collapse()
        }

        btnQuery.setOnClickListener { querySelectedSemester() }

        buildFilterChips()
        loadSemesters()
    }

    // ── 学期 ──────────────────────────────────────────────

    private fun loadSemesters() {
        val semesters = SemesterManager.getAll()
        if (semesters.isEmpty()) {
            picker.submit(emptyList(), emptyMap(), 0L)
            showStatus("请先绑定教务账号，绑定后会自动生成学期", loading = false)
            gpaText.text = "—"
            creditsText.text = "—"
            adapter.submit(emptyList())
            return
        }

        lifecycleScope.launch {
            val courses = com.cherry.wakeupschedule.model.AppDatabase.getInstance(this@GradeQueryActivity)
                .courseDao().getAllCourses()
            adapter.courseColors = courses.groupBy { it.semesterId to it.name }
                .mapValues { (_, entries) -> entries.map { it.color }.distinct().singleOrNull() ?: 0 }
            val counts = gradeDataManager.getSemesterGradeCounts()
            // 初始选中：上次选的 → 全局当前学期 → 首个已有成绩的学期 → 第一个
            val selected = gradeDataManager.selectedSemesterId
                .takeIf { id -> semesters.any { it.id == id } }
                ?: SemesterManager.getCurrent()?.id
                ?: counts.keys.firstOrNull()
                ?: semesters.first().id
            gradeDataManager.selectSemester(selected)
            picker.submit(semesters, counts, selected)
            renderGrades()
        }
    }

    private fun onSemesterSelected(semester: SemesterEntity) {
        allTerms = false
        buildFilterChips()
        gradeDataManager.selectSemester(semester.id)
        lifecycleScope.launch { renderGrades() }
    }

    // ── 查询（覆盖入库） ──────────────────────────────────

    private fun querySelectedSemester() {
        if (querying || allTerms) return
        val semester = currentSemester()
        if (semester == null) {
            AppToast.warn(this, "请先选择学期")
            return
        }
        if (!JwxtAuthManager.isBound()) {
            AppToast.warn(this, "请先绑定教务账号")
            return
        }
        picker.collapse()
        querying = true
        generation++
        showStatus("正在从教务获取成绩…", loading = true)

        lifecycleScope.launch {
            val result = GradeImportService.fetchAndSaveGradesForSemester(this@GradeQueryActivity, semester)
            querying = false
            result.onSuccess { count ->
                if (count == 0) {
                    toast("该学期暂无成绩")
                } else {
                    AppToast.success(this@GradeQueryActivity, "已更新 $count 条成绩")
                }
                refreshSemesterOptions()
                renderGrades()
            }.onFailure { error ->
                // 失败原因走浮层提示（CaptchaRequiredException 等已带友好文案）
                AppToast.error(this@GradeQueryActivity, error.message ?: "查询失败")
                if (semesterGrades.isEmpty() && !allTerms && currentSemester()?.id == semester.id) {
                    // 本来就没数据时，空态换成"失败 + 重试"，而不是继续显示"还没有成绩"
                    showStatus(
                        "查询失败：${error.message ?: "网络异常"}",
                        loading = false,
                        iconRes = R.drawable.ic_mtrl_error_outline,
                        actionText = "重试",
                        action = { querySelectedSemester() }
                    )
                } else {
                    renderGrades()
                }
            }
        }
    }

    private suspend fun refreshSemesterOptions() {
        picker.submit(
            SemesterManager.getAll(),
            gradeDataManager.getSemesterGradeCounts(),
            gradeDataManager.selectedSemesterId
        )
    }

    // ── 渲染 ──────────────────────────────────────────────

    private suspend fun renderGrades(revealAfterFade: Boolean = false) {
        val request = ++generation
        val data = if (allTerms) gradeDataManager.loadAllGrades() else gradeDataManager.loadGrades()
        val times = gradeDataManager.syncs()
        if (request != generation) return
        lastSyncTime = times.filter { allTerms || it.semesterId == gradeDataManager.selectedSemesterId }.maxOfOrNull { it.syncedAt }
        semesterGrades = data
        display(revealAfterFade)
    }

    private fun display(revealAfterFade: Boolean = false) {
        adapter.hidden = hidden
        adapter.labels = SemesterManager.getAll().associate { it.id to it.label }
        val summary = GradeStats.summarize(semesterGrades)
        renderSummaryNumbers(summary)
        val filtered = GradeStats.search(semesterGrades, query, currentFilter, exam)
        val visible = if (hidden) filtered.sortedBy { it.courseName } else GradeStats.sort(filtered, sortDescending, order)
        val scope = if (allTerms) "全部已缓存学期" else currentSemester()?.label.orEmpty()
        val sync = lastSyncTime?.takeIf { it > 0 }
            ?.let { android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", it) } ?: "—"
        val passed = semesterGrades.count(GradeStats::isPassed)
        val rate = if (summary.courseCount == 0) "—" else "${passed * 100 / summary.courseCount}%"
        findViewById<TextView>(R.id.grade_scope).text = buildString {
            append("$scope · 显示 ${visible.size}/${semesterGrades.size} 门")
            if (!hidden) append(" · 全量加权 ${GradeStats.formatGpa(summary.weightedAverageScore)} · 通过率 $rate")
            val changes = semesterGrades.count { it.change.isNotBlank() }
            if (!hidden && changes > 0) append(" · $changes 条未读")
            append("\n最近同步 $sync")
        }
        btnQuery.isEnabled = !allTerms && !querying
        // 状态层（loading/空态）正显示时：结果落位后等它淡出再播列表入场，顺序更自然；
        // 这种"数据落位"每次查询完成都值得播一次，不属于返回/转屏时的重复入场
        val statusWasShowing = status.isShowing
        submitGrades(
            visible = visible,
            animateIn = revealAfterFade || !listEntrancePlayed || statusWasShowing,
            startDelay = if (!revealAfterFade && statusWasShowing) Motion.SHORT else 0L
        )

        when {
            semesterGrades.isEmpty() && allTerms -> showStatus("还没有缓存成绩，请选择学期查询", loading = false)
            semesterGrades.isEmpty() -> showStatus(
                if (lastSyncTime != null) "上次查询暂无成绩" else "还未同步，点「查询」从教务获取",
                loading = false,
                iconRes = R.drawable.ic_mtrl_assignment,
                actionText = if (JwxtAuthManager.isBound()) "立即查询" else "去绑定教务",
                action = {
                    if (JwxtAuthManager.isBound()) querySelectedSemester()
                    else startActivity(
                        android.content.Intent(this, BindJwxtActivity::class.java)
                    )
                }
            )
            visible.isEmpty() -> showStatus(
                "没有匹配的成绩，请调整搜索或筛选条件",
                loading = false,
                iconRes = R.drawable.ic_mtrl_search
            )
            else -> hideStatus()
        }
    }

    /**
     * 列表数据落位。
     *
     * - 首次数据到达 / 筛选切换：等本次 notifyDataSetChanged 完成布局后再对可见项错峰入场
     *   （只做 alpha + 6dp 上浮，不做缩放；封顶 10 项）；
     * - 其它刷新（返回页面、跨时刻重渲染）：只换数据，不重播。
     */
    private fun submitGrades(visible: List<GradeEntity>, animateIn: Boolean, startDelay: Long) {
        val generation = ++listRevealGeneration
        // 先停掉可能还在跑的筛选淡出，避免它的 alpha 动画覆盖下面设置的目标透明度
        recycler.animate().cancel()
        visibleGrades = visible
        adapter.submit(visible)
        if (!animateIn || visible.isEmpty() || !Motion.enabled()) {
            recycler.alpha = 1f
            return
        }
        listEntrancePlayed = true
        // 入场前先把列表隐藏：状态层淡出期间不会先露出"已经铺满"的静态列表，
        // 下一帧再整体淡入并错峰，形成"旧状态退场 → 数据落位"的连续过程
        recycler.alpha = 0f
        // notifyDataSetChanged 之后直接 post 可能早于布局（拿到的还是旧子项），
        // 等 RecyclerView 完成本次布局再错峰，保证动画作用在新列表上
        recycler.doOnNextLayout {
            if (generation != listRevealGeneration) return@doOnNextLayout
            val reveal = Runnable {
                if (generation != listRevealGeneration || isFinishing || isDestroyed) return@Runnable
                recycler.alpha = 1f
                val children = (0 until recycler.childCount).mapNotNull { recycler.getChildAt(it) }
                if (children.isEmpty()) return@Runnable
                // 与 Motion.staggerRecycler 同一套错峰规则；区别是这里需要 6dp 上浮，
                // staggerRecycler 固定 alphaOnly=true 会忽略 fromY（Motion.kt 不归本任务改）
                Motion.stagger(
                    children,
                    step = Motion.STAGGER_STEP,
                    duration = Motion.ENTRANCE,
                    fromY = 6f,
                    fromScale = 1f
                )
            }
            if (startDelay > 0L) recycler.postDelayed(reveal, startDelay) else recycler.post(reveal)
        }
    }

    /** 筛选/排序切换：先淡出旧列表再换数据淡入，避免"啪"地替换（不阻塞 chip 状态切换） */
    private fun reloadWithFade() {
        if (!Motion.enabled()) {
            lifecycleScope.launch { renderGrades() }
            return
        }
        val generation = ++listRevealGeneration
        recycler.animate().cancel()
        recycler.animate()
            .alpha(0f)
            .setDuration(Motion.FAST)
            .setInterpolator(Motion.accelerate)
            .withEndAction {
                if (generation != listRevealGeneration || isFinishing || isDestroyed) {
                    return@withEndAction
                }
                lifecycleScope.launch { renderGrades(revealAfterFade = true) }
            }
            .start()
    }

    /** 汇总数字滚动：从上一次展示值滚到新值；无数据走「—」占位，不滚「0.00」 */
    private fun renderSummaryNumbers(summary: GradeSummary) {
        // 等宽数字：两个指标并排时数字宽度一致，切换学期时不会左右抖
        if (hidden) {
            shownGpa = animateMetric(gpaText, null, null) { "" }
            shownCredits = animateMetric(creditsText, null, null) { "" }
            return
        }
        gpaText.fontFeatureSettings = "'tnum'"
        creditsText.fontFeatureSettings = "'tnum'"
        shownGpa = animateMetric(gpaText, summary.averageGpa?.toFloat(), shownGpa) { value ->
            GradeStats.formatGpa(value.toDouble())
        }
        shownCredits = animateMetric(creditsText, summary.totalCredits.toFloat(), shownCredits) { value ->
            GradeStats.formatCredits(value.toDouble())
        }
    }

    /**
     * 单个指标的数字滚动。返回本次目标值，作为下次滚动的起点。
     *
     * [target] 为 null 时直接落「—」占位；首次展示从 0 滚入，之后从旧值滚到新值，
     * 不会出现先显示 0.00 再跳过去的多余闪烁。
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

    // ── 筛选 chip ─────────────────────────────────────────

    private fun buildFilterChips() {
        filterRow.removeAllViews()
        fun chip(label: String, selected: Boolean, action: () -> Unit) {
            filterRow.addView(createAppChip(label = label, selected = selected, accent = null, leadingIcon = null) { action() })
        }
        fun update() {
            buildFilterChips()
            if (!querying) display()
        }
        chip("全部已缓存学期", allTerms) {
            allTerms = !allTerms
            buildFilterChips()
            lifecycleScope.launch { renderGrades() }
        }
        if (!hidden) chip(order.label + if (sortDescending) " ↓" else " ↑", false) {
            val choices = GradeOrder.values().flatMap { listOf(it.label + " ↓", it.label + " ↑") }
            StyledDialog.Builder(this).title("排序").items(choices) {
                order = GradeOrder.values()[it / 2]
                sortDescending = it % 2 == 0
                update()
            }.show()
        }
        chip(exam.label, exam != ExamFilter.ALL) {
            StyledDialog.Builder(this).title("考试性质").items(ExamFilter.values().map {
                if (it == ExamFilter.ALL) "全部" else it.label
            }) {
                exam = ExamFilter.values()[it]
                update()
            }.show()
        }
        filterRow.addView(createChipDivider())
        GradeFilter.values().filterNot { hidden && it == GradeFilter.FAILED }.forEach { filter ->
            chip(filter.label, filter == currentFilter) {
                currentFilter = filter
                buildFilterChips()
                if (!querying) reloadWithFade()
            }
        }
    }

    // ── 成绩详情 ──────────────────────────────────────────

    private var exportRows: List<List<String>>? = null
    private var visibleGrades = emptyList<GradeEntity>()
    private val csvFile = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv")) { save(it, false) }
    private val pdfFile = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf")) { save(it, true) }

    private fun save(uri: android.net.Uri?, pdf: Boolean) {
        val data = exportRows
        exportRows = null
        if (uri == null) return
        if (data == null || hidden) {
            toast("列表已变化，请重新导出")
            return
        }
        lifecycleScope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    checkNotNull(contentResolver.openOutputStream(uri, "wt")).use {
                        if (pdf) GradeExport.pdf(data, it) else it.write(GradeExport.csv(data).toByteArray())
                    }
                }.isSuccess
            }
            toast(if (ok) "成绩已导出" else "保存失败，请重试")
        }
    }

    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        menu.add("分享本学期成绩").setOnMenuItemClickListener {
            shareGrades(allSemesters = false)
            true
        }
        menu.add("分享全部成绩").setOnMenuItemClickListener {
            shareGrades(allSemesters = true)
            true
        }
        menu.add("导出当前成绩列表").setOnMenuItemClickListener {
            when {
                hidden -> toast("请先显示成绩")
                visibleGrades.isEmpty() || querying -> toast("暂无可导出成绩")
                else -> StyledDialog.Builder(this).title("导出 ${visibleGrades.size} 条成绩")
                    .message("包含总评和绩点，不含姓名、学号及教学班编号。")
                    .items(listOf("表格 CSV", "文档 PDF")) {
                        exportRows = GradeExport.rows(visibleGrades, adapter.labels)
                        if (it == 0) csvFile.launch("成绩.csv") else pdfFile.launch("成绩.pdf")
                    }.show()
            }
            true
        }
        menu.add(if (hidden) "显示成绩" else "隐藏成绩").apply {
            setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM)
            setOnMenuItemClickListener {
                hidden = !hidden
                getPreferences(MODE_PRIVATE).edit().putBoolean("hideScores", hidden).apply()
                if (currentFilter == GradeFilter.FAILED) currentFilter = GradeFilter.ALL
                title = if (hidden) "显示成绩" else "隐藏成绩"
                buildFilterChips()
                display()
                true
            }
        }
        menu.add("缓存本学期详情").setOnMenuItemClickListener {
            val semester = currentSemester()
            val grades = semesterGrades.filter { it.semesterId == semester?.id }
            if (grades.isEmpty() || semester == null) toast("请先查询该学期成绩")
            else StyledDialog.Builder(this).title("缓存${semester.label}成绩详情")
                .message("共 ${grades.size} 条，跳过有效缓存，逐门获取分项。停止后已保存的详情仍可离线查看。")
                .negativeButton("取消")
                .positiveButton("开始缓存") { cacheDetails(grades) }.show()
            true
        }
        return true
    }

    private var sharing = false

    private fun shareGrades(allSemesters: Boolean) {
        val semesterId = if (allSemesters) null else currentSemester()?.id ?: return toast("请先选择学期")
        shareRows(JwxtAuthManager.getBoundUsername()) { account ->
            val grades = if (semesterId == null) gradeDataManager.loadAllGrades()
                else gradeDataManager.loadGrades(semesterId)
            if (grades.isEmpty()) {
                toast(if (allSemesters) "暂无可分享成绩" else "本学期暂无可分享成绩")
                return@shareRows emptyList()
            }
            val labels = SemesterManager.getAll().associate { it.id to it.label }
            val details = GradeDetails.cachedForShare(applicationContext, account, grades)
            GradeShare.rows(grades, labels, details)
        }
    }

    private fun shareRows(account: String, load: suspend (String) -> List<GradeShare.Row>) {
        if (hidden) return toast("请先显示成绩")
        if (querying || sharing) return toast("请稍候再分享")
        fun allowed() = !hidden && account == JwxtAuthManager.getBoundUsername()
        if (!allowed()) return
        sharing = true
        lifecycleScope.launch {
            try {
                val rows = load(account)
                if (rows.isEmpty() || !allowed()) return@launch
                val intent = GradeShare.prepare(this@GradeQueryActivity, rows)
                if (allowed()) startActivity(intent)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                toast("无法分享成绩，请重试")
            } finally {
                sharing = false
            }
        }
    }

    private fun cacheDetails(grades: List<GradeEntity>) {
        val progress = TextView(this).apply { gravity = android.view.Gravity.CENTER }
        var job: kotlinx.coroutines.Job? = null
        val dialog = StyledDialog.Builder(this).title("正在缓存成绩详情").view(progress)
            .negativeButton("停止") { job?.cancel() }.show()
        val failed = mutableListOf<GradeEntity>()
        job = lifecycleScope.launch {
            grades.forEachIndexed { index, grade ->
                if (!dialog.isShowing) return@launch
                progress.text = "${index + 1} / ${grades.size} · ${grade.courseName}"
                try {
                    val record = GradeDetails.Record(this@GradeQueryActivity, grade)
                    check(record.valid())
                    val cached = record.cached()
                    val now = System.currentTimeMillis()
                    if (cached == null || !GradeDetails.fresh(cached, now)) record.refresh()
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    failed.add(grade)
                }
            }
            if (!dialog.isShowing) return@launch
            dialog.dismiss()
            if (failed.isEmpty()) toast("已缓存 ${grades.size} 条成绩详情")
            else StyledDialog.Builder(this@GradeQueryActivity).title("缓存完成")
                .message("已保存 ${grades.size - failed.size} 条，${failed.size} 条未获取。可单独打开课程检查详情。")
                .negativeButton("关闭").positiveButton("重试未获取项") { cacheDetails(failed) }.show()
        }
        dialog.setOnCancelListener { job.cancel() }
    }

    private fun showDetail(grade: GradeEntity) {
        if (grade.change.isNotBlank()) lifecycleScope.launch {
            gradeDataManager.markRead(grade)
            if (!querying) renderGrades()
        }
        val dialog = GradeDetailDialog.show(this, grade)
        dialog.bind()
        val account = JwxtAuthManager.getBoundUsername()
        dialog.actions(share = { detail ->
            shareRows(account) { listOf(GradeShare.row(grade, adapter.labels, detail)) }
        }, course = {
            courseTimes(grade.semesterId, grade.courseName)
        }, impact = {
            lifecycleScope.launch {
                val data = gradeDataManager.loadAllGrades()
                if (!dialog.isShowing) return@launch
                val current = data.find { it.id == grade.id }
                if (current == null) toast("成绩已刷新，请重新打开详情")
                else StyledDialog.Builder(this@GradeQueryActivity).title("全部学期 · 绩点贡献")
                    .view(detailText(com.cherry.wakeupschedule.ui.screen.grade.AcademicAnalysis.contribution(current, GradeStats.summarize(data))))
                    .positiveButton("关闭") {}.show()
            }
        })
        val record = GradeDetails.Record(this, grade)
        var lastSync = ""
        fun load(force: Boolean) {
            dialog.status("正在读取成绩详情…", busy = true)
            lifecycleScope.launch {
                try {
                    if (!record.valid()) {
                        dialog.status("详情参数不足或存在重复记录，请重新查询该学期")
                        return@launch
                    }
                    if (!dialog.isShowing) return@launch
                    val cached = record.cached()
                    val detail = cached?.let { runCatching { GradeDetails.decode(it.payload) }.getOrNull() }
                    if (cached == null) record.outdated()?.let { old ->
                        val previous = runCatching { GradeDetails.decode(old.payload) }.getOrNull() ?: return@let
                        if (!dialog.isShowing || !record.sameAccount()) return@launch
                        val time = android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", old.fetchedAt)
                        dialog.previous("成绩已变化 · 查看 $time 旧分项") {
                            if (record.sameAccount()) {
                                StyledDialog.Builder(this@GradeQueryActivity).title("旧记录 · 待核实")
                                    .view(DialogDetails(this@GradeQueryActivity).apply {
                                        row("缓存时间", time.toString())
                                        previous.totalScore?.let { row("旧总评", it, featured = true) }
                                        breakdown(previous)
                                    })
                                    .positiveButton("关闭") {}.show()
                            }
                        }
                    }
                    val now = System.currentTimeMillis()
                    fun stamp(time: Long) = android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", time).toString()
                    if (detail != null && record.sameAccount()) {
                        dialog.bind(detail)
                        lastSync = (if (detail.hasBreakdown() || detail.rows.isNotEmpty()) "已缓存 · " else "暂无分项 · ") + stamp(cached.fetchedAt)
                        if (!force && GradeDetails.fresh(cached, now)) {
                            dialog.status(lastSync) { load(true) }
                            return@launch
                        }
                    }
                    if (!dialog.isShowing) return@launch
                    dialog.status("正在更新分项成绩…", busy = true)
                    val result = record.refresh()
                    if (!dialog.isShowing || !record.sameAccount()) return@launch
                    dialog.previous("", null)
                    val latest = GradeDetails.decode(result.payload)
                    dialog.bind(latest)
                    lastSync = (if (latest.hasBreakdown() || latest.rows.isNotEmpty()) "已同步 · " else "暂无分项 · ") + stamp(result.fetchedAt)
                    dialog.status(lastSync) { load(true) }
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    val reason = when {
                        error is com.gxu.jwxt.exceptions.LoginException -> "登录已失效，请重新登录教务"
                        generateSequence<Throwable>(error) { it.cause }.take(8).any { it is java.io.IOException } -> "网络不可用，请联网后重试"
                        error is IllegalStateException -> "未能确认有效分项，请刷新后重试"
                        else -> "分项获取失败，请稍后重试"
                    }
                    if (!record.sameAccount()) dialog.dismiss()
                    else dialog.status(listOf(reason, lastSync)
                        .filter { it.isNotBlank() }.joinToString("\n")) { load(true) }
                }
            }
        }
        load(false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // 转屏重建后不再重播列表入场
        outState.putBoolean(KEY_LIST_ENTRANCE_PLAYED, listEntrancePlayed)
    }

    private fun currentSemester(): SemesterEntity? =
        SemesterManager.getAll().firstOrNull { it.id == gradeDataManager.selectedSemesterId }

    private fun showStatus(
        text: String,
        loading: Boolean,
        @androidx.annotation.DrawableRes iconRes: Int? = null,
        actionText: String? = null,
        action: (() -> Unit)? = null
    ) = status.show(text, loading, iconRes, actionText, action)

    private fun hideStatus() = status.hide()

    /** 页面内轻提示；失败类文案请直接用 AppToast.error */
    private fun toast(text: String) =
        AppToast.info(this, text)


    private companion object {
        /** 列表入场是否已播过的实例状态 key */
        private const val KEY_LIST_ENTRANCE_PLAYED = "grade_list_entrance_played"
    }
}
