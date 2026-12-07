package com.cherry.wakeupschedule

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.view.WindowCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.model.GradeEntity
import com.cherry.wakeupschedule.model.SemesterEntity
import com.cherry.wakeupschedule.service.GradeDataManager
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.service.SemesterManager
import com.cherry.wakeupschedule.service.toJwxtYearTerm
import com.cherry.wakeupschedule.ui.component.PageStatusController
import com.cherry.wakeupschedule.ui.component.SemesterExpandPicker
import com.cherry.wakeupschedule.ui.component.themeColor
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.screen.selection.ConfirmState
import com.cherry.wakeupschedule.ui.screen.selection.MAX_MISSING_GRADE_CHIPS
import com.cherry.wakeupschedule.ui.screen.selection.SelectionAdapter
import com.cherry.wakeupschedule.ui.screen.selection.SelectionBundle
import com.cherry.wakeupschedule.ui.screen.selection.SelectionCourseUi
import com.cherry.wakeupschedule.ui.screen.selection.SelectionOpenState
import com.cherry.wakeupschedule.ui.screen.selection.SelectionSummaryUi
import com.cherry.wakeupschedule.ui.screen.selection.buildCourseUi
import com.cherry.wakeupschedule.ui.screen.selection.buildMissingGradesUi
import com.cherry.wakeupschedule.ui.screen.selection.buildSummary
import com.cherry.wakeupschedule.ui.screen.selection.missingGradeCourseNames
import com.cherry.wakeupschedule.ui.screen.selection.selectionOpenState
import com.cherry.wakeupschedule.ui.screen.selection.sortForReview
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setTextSizeRes
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.gxu.jwxt.model.CourseConfirmation
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 选课核对页（只读）。
 *
 * 开学季用来核对「本学期选了哪些课」和「学分确认到哪一步」：
 * - 学期选择：[SemesterExpandPicker] 浮层下拉，默认 [SemesterManager.getCurrent]，切换后重新查询；
 * - 数据：`gxuJwxtJavaClient` 的 [com.gxu.jwxt.module.SelectionModule]——选课确认列表、
 *   学分汇总、是否已确认、正选开放状态**四个只读接口**，本页没有任何选课/退课/确认写操作；
 *   其中后三个接口单独降级（单项失败只隐藏对应区块，不整页失败）；
 * - 汇总卡：已选 N 门 / 未确认学分 / 已确认学分 / 确认状态徽标 / 确认时间窗 /
 *   正选开放状态 chip；「已选但本地未出成绩」的课程名以 chips 展示（本地无成绩数据则整块隐藏）；
 * - 列表：课程名、教师、学分、上课时间/地点、已确认/未确认徽标、必修/重修/辅修标签；
 * - 四态用 [PageStatusController]；未绑定教务给「去绑定教务」引导；查询失败保留旧列表可重试。
 */
class CourseSelectionActivity : BaseActivity() {

    private lateinit var adapter: SelectionAdapter
    private lateinit var picker: SemesterExpandPicker

    private lateinit var recycler: RecyclerView
    private lateinit var status: PageStatusController
    private lateinit var btnQuery: View

    private lateinit var summaryCard: View
    private lateinit var tvSummaryCount: TextView
    private lateinit var tvSummaryUnconfirmed: TextView
    private lateinit var tvSummaryConfirmed: TextView
    private lateinit var tvConfirmState: TextView
    private lateinit var tvOpenState: TextView
    private lateinit var llConfirmWindow: View
    private lateinit var tvConfirmWindow: TextView
    private lateinit var llMissingBlock: View
    private lateinit var llMissingChips: LinearLayout

    /** 当前选中的学期（页面私有，不改 [SemesterManager] 的全局当前学期） */
    private var selectedSemester: SemesterEntity? = null

    /** 最近一次成功查询的结果，只对 [lastDataSemesterId] 对应的学期有效 */
    private var lastData: SelectionBundle? = null
    private var lastDataSemesterId: Long = 0L

    /** 最近一次成功查询对应学期的本地成绩课程名（「未出成绩」对比用） */
    private var lastGradeNames: Set<String> = emptySet()

    /** 本地成绩库是否已有该学期数据：没有则整块隐藏「未出成绩」，避免误判"全部未出分" */
    private var hasLocalGrades: Boolean = false

    /** 查询世代号：切换学期/连续刷新时作废旧请求，避免旧结果盖掉新结果 */
    private var queryGeneration = 0

    /** 首次启动时恢复的学期（转屏重建后保持用户选择） */
    private var restoredSemesterId: Long = 0L

    /** 列表入场是否已播过：转屏/返回不重播 */
    private var listEntrancePlayed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restoredSemesterId = savedInstanceState?.getLong(KEY_SELECTED_SEMESTER) ?: 0L
        listEntrancePlayed = savedInstanceState?.getBoolean(KEY_LIST_ENTRANCE_PLAYED) ?: false

        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_course_selection)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setupPageHeader(findViewById(R.id.toolbar), "选课核对")

        recycler = findViewById(R.id.rv_selections)
        btnQuery = findViewById(R.id.btn_query)
        summaryCard = findViewById(R.id.card_summary)
        tvSummaryCount = findViewById(R.id.tv_summary_count)
        tvSummaryUnconfirmed = findViewById(R.id.tv_summary_unconfirmed)
        tvSummaryConfirmed = findViewById(R.id.tv_summary_confirmed)
        tvConfirmState = findViewById(R.id.tv_confirm_state)
        tvOpenState = findViewById(R.id.tv_open_state)
        llConfirmWindow = findViewById(R.id.ll_confirm_window)
        tvConfirmWindow = findViewById(R.id.tv_confirm_window)
        llMissingBlock = findViewById(R.id.ll_missing_block)
        llMissingChips = findViewById(R.id.ll_missing_chips)

        val loadingIndicator =
            findViewById<com.google.android.material.progressindicator.CircularProgressIndicator>(
                R.id.pb_loading
            )
        loadingIndicator.isIndeterminate = true
        loadingIndicator.setIndicatorColor(
            themeColor(com.google.android.material.R.attr.colorPrimary)
        )
        // 与成绩查询页/考试安排页共用同一份状态层实现（加载 / 空态 / 失败 / 列表）
        status = PageStatusController(
            container = findViewById(R.id.ll_status),
            textView = findViewById(R.id.tv_status),
            loadingView = loadingIndicator,
            iconView = findViewById(R.id.iv_status_icon),
            actionView = findViewById(R.id.tv_status_action),
            listView = recycler,
            onLoadingChanged = { loading ->
                btnQuery.isEnabled = !loading
            },
            loadingDimView = btnQuery
        )

        adapter = SelectionAdapter()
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

        btnQuery.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(themeColor(com.google.android.material.R.attr.colorPrimary))
        }
        btnQuery.setOnClickListener { querySelectedSemester(manual = true) }

        loadSemesters()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_SELECTED_SEMESTER, selectedSemester?.id ?: 0L)
        outState.putBoolean(KEY_LIST_ENTRANCE_PLAYED, listEntrancePlayed)
    }

    // ── 学期 ──────────────────────────────────────────────

    private fun loadSemesters() {
        val semesters = SemesterManager.getAll()
        if (semesters.isEmpty()) {
            picker.submit(emptyList(), emptyMap<Long, Int>(), 0L)
            hideSummary()
            adapter.submit(emptyList())
            showBindGuideStatus()
            return
        }

        // 初始选中：转屏前选的 → 全局当前学期 → 第一个
        val restored = restoredSemesterId.takeIf { id ->
            id > 0L && semesters.any { semester -> semester.id == id }
        }
        val selected = semesters.firstOrNull { it.id == restored }
            ?: SemesterManager.getCurrent()?.takeIf { current ->
                semesters.any { it.id == current.id }
            }
            ?: semesters.first()
        selectedSemester = selected
        picker.submit(semesters, emptyMap<Long, Int>(), selected.id)

        if (JwxtAuthManager.isBound()) {
            // 打开即查一次（只读接口开销小），失败也有空态与重试引导兜底
            querySelectedSemester(manual = false)
        } else {
            hideSummary()
            adapter.submit(emptyList())
            showBindGuideStatus()
        }
    }

    private fun onSemesterSelected(semester: SemesterEntity) {
        // 点回当前学期且已有数据：不重复请求
        if (semester.id == selectedSemester?.id && lastData != null) return

        selectedSemester = semester
        // 切学期后旧数据不再适用：清空 + 作废在途请求，避免把上一学期的课程当成这一学期的
        queryGeneration++
        lastData = null
        lastDataSemesterId = 0L
        lastGradeNames = emptySet()
        hasLocalGrades = false
        hideSummary()
        adapter.submit(emptyList())
        recycler.animate().cancel()
        recycler.alpha = 1f

        if (!JwxtAuthManager.isBound()) {
            showBindGuideStatus()
            return
        }
        querySelectedSemester(manual = true)
    }

    // ── 查询 ──────────────────────────────────────────────

    private fun querySelectedSemester(manual: Boolean) {
        if (isFinishing || isDestroyed) return
        val semester = selectedSemester
        if (semester == null) {
            AppToast.warn(this, "请先选择学期")
            return
        }
        if (!JwxtAuthManager.isBound()) {
            AppToast.warn(this, "请先绑定教务账号")
            showBindGuideStatus()
            return
        }

        picker.collapse()
        val generation = ++queryGeneration
        val hasCurrentData = lastData != null && lastDataSemesterId == semester.id
        showStatus(
            if (hasCurrentData) "正在刷新选课信息…" else "正在从教务获取选课信息…",
            loading = true
        )

        lifecycleScope.launch {
            val result = fetchSelection(semester)
            if (generation != queryGeneration || isFinishing || isDestroyed) return@launch

            result.onSuccess { data ->
                // 「未出成绩」对比用的是本地成绩库；读库失败只降级该区块，不影响整页
                val grades = loadLocalGrades(semester, data)
                if (generation != queryGeneration || isFinishing || isDestroyed) return@launch

                lastData = data
                lastDataSemesterId = semester.id
                lastGradeNames = grades.mapTo(mutableSetOf()) { it.courseName }
                hasLocalGrades = grades.isNotEmpty()

                renderSelection(revealAfterFade = true)

                if (manual) {
                    val count = data.confirmations.size
                    if (count == 0) {
                        AppToast.info(this@CourseSelectionActivity, "该学期暂未查询到选课记录")
                    } else {
                        AppToast.success(
                            this@CourseSelectionActivity,
                            "已核对 $count 门选课记录"
                        )
                    }
                }
            }.onFailure { error ->
                if (generation != queryGeneration || isFinishing || isDestroyed) return@launch
                AppToast.error(
                    this@CourseSelectionActivity,
                    error.message ?: "查询失败，请稍后重试"
                )
                if (lastData != null && lastDataSemesterId == semester.id) {
                    // 保留旧列表，用户可再次点「查询」重试
                    renderSelection()
                } else {
                    hideSummary()
                    adapter.submit(emptyList())
                    recycler.animate().cancel()
                    recycler.alpha = 1f
                    showQueryFailedStatus()
                }
            }
        }
    }

    /**
     * 一次查询同时取四个只读接口。
     *
     * 选课确认列表是主查询（失败则整页失败）；学分汇总 / 是否已确认 / 正选开放状态
     * 用 runCatching 单独降级：非选课季或接口受限时页面仍能展示列表，只隐藏对应区块。
     */
    private suspend fun fetchSelection(semester: SemesterEntity): Result<SelectionBundle> {
        val (year, term) = semester.toJwxtYearTerm()
        return JwxtAuthManager.doWithAuth { client ->
            val selections = client.selections()
            val confirmations = selections.confirmations(year, term).items
            val creditSummary = runCatching { selections.creditSummary(year, term) }.getOrNull()
            val confirmed = runCatching { selections.isConfirmed(year, term) }.getOrNull()
            val openStatus = runCatching { selections.regularSelectionStatus() }.getOrNull()
            SelectionBundle(confirmations, creditSummary, confirmed, openStatus)
        }
    }

    /** 本地成绩用于「已选但未出成绩」对比；无本地成绩（或读取失败）时返回空表。 */
    private suspend fun loadLocalGrades(
        semester: SemesterEntity,
        data: SelectionBundle
    ): List<GradeEntity> {
        if (data.confirmations.isEmpty()) return emptyList()
        return runCatching {
            GradeDataManager.getInstance(this).loadGrades(semester.id)
        }.getOrDefault(emptyList())
    }

    // ── 渲染 ──────────────────────────────────────────────

    private fun renderSelection(revealAfterFade: Boolean = false) {
        val semester = selectedSemester ?: return
        val data = lastData
        if (data == null || lastDataSemesterId != semester.id) {
            // 还没有该学期的数据：给「立即查询」引导（首次进入/切学期失败时）
            hideSummary()
            adapter.submit(emptyList())
            recycler.animate().cancel()
            recycler.alpha = 1f
            showStatus(
                "点「查询」从教务获取本学期的选课与学分确认情况",
                loading = false,
                iconRes = R.drawable.ic_mtrl_assignment,
                actionText = "立即查询",
                action = { querySelectedSemester(manual = true) }
            )
            return
        }

        val courses = sortForReview(data.confirmations.map { buildCourseUi(it) })
        if (courses.isEmpty()) {
            // 非选课季 / 尚未选课时列表为空：给重新查询入口，而不是只留一片空白
            hideSummary()
            adapter.submit(emptyList())
            recycler.animate().cancel()
            recycler.alpha = 1f
            showStatus(
                "该学期还没有查询到选课记录（可能尚未选课，或教务暂未开放选课数据）",
                loading = false,
                iconRes = R.drawable.ic_mtrl_search,
                actionText = "重新查询",
                action = { querySelectedSemester(manual = true) }
            )
            return
        }

        renderSummary(
            buildSummary(
                confirmations = data.confirmations,
                creditSummary = data.creditSummary,
                confirmed = data.confirmed,
                openState = selectionOpenState(data.openStatus)
            )
        )
        renderMissingGrades(data.confirmations)
        hideStatus()
        submitCourses(courses, animateIn = revealAfterFade || !listEntrancePlayed)
    }

    private fun renderSummary(summary: SelectionSummaryUi) {
        summaryCard.isVisible = true
        val primaryColor = themeColor(com.google.android.material.R.attr.colorPrimary)
        val errorColor = themeColor(com.google.android.material.R.attr.colorError)
        val onSurfaceVariant = themeColor(
            com.google.android.material.R.attr.colorOnSurfaceVariant
        )

        tvSummaryCount.text = "${summary.courseCount} 门"
        tvSummaryCount.setTextColor(primaryColor)
        tvSummaryUnconfirmed.text = summary.unconfirmedCredits
        // 有未确认学分时用错误色提醒（开学季要办的事），0 / 查询失败保持中性
        val pendingCredits = summary.unconfirmedCredits != "—" &&
            summary.unconfirmedCredits.toDoubleOrNull()?.let { it > 0.0 } == true
        tvSummaryUnconfirmed.setTextColor(if (pendingCredits) errorColor else onSurfaceVariant)
        tvSummaryConfirmed.text = summary.confirmedCredits
        tvSummaryConfirmed.setTextColor(primaryColor)

        tvConfirmState.text = summary.confirmStateLabel
        tvConfirmState.setTextColor(
            when (summary.confirmState) {
                ConfirmState.CONFIRMED -> primaryColor
                ConfirmState.UNCONFIRMED -> errorColor
                ConfirmState.UNKNOWN -> onSurfaceVariant
            }
        )

        val openLabel = summary.openStateLabel
        if (openLabel == null) {
            // 正选状态未知（UNKNOWN）或接口失败：不展示 chip，避免误导"已结束"
            tvOpenState.isVisible = false
        } else {
            tvOpenState.isVisible = true
            tvOpenState.text = openLabel
            tvOpenState.setTextColor(
                if (summary.openState == SelectionOpenState.OPEN) primaryColor else onSurfaceVariant
            )
        }

        val window = summary.confirmationWindow
        if (window == null) {
            llConfirmWindow.isVisible = false
        } else {
            llConfirmWindow.isVisible = true
            tvConfirmWindow.text = window
        }
    }

    /** 「未出成绩」chips：本地没有该学期成绩数据时整块隐藏（不能把"没查过成绩"当成"全都没出分"）。 */
    private fun renderMissingGrades(confirmations: List<CourseConfirmation>) {
        if (!hasLocalGrades) {
            llMissingBlock.isVisible = false
            return
        }
        val missing = buildMissingGradesUi(
            missingGradeCourseNames(
                selectedCourseNames = confirmations.map { it.courseName.orEmpty() },
                gradedCourseNames = lastGradeNames
            ),
            maxVisible = MAX_MISSING_GRADE_CHIPS
        )
        if (missing.names.isEmpty()) {
            llMissingBlock.isVisible = false
            return
        }

        llMissingBlock.isVisible = true
        llMissingChips.removeAllViews()
        val onSecondaryContainer = themeColor(
            com.google.android.material.R.attr.colorOnSecondaryContainer
        )
        val onSurfaceVariant = themeColor(
            com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        missing.names.forEach { name ->
            llMissingChips.addView(
                createPill(name, onSecondaryContainer, R.drawable.bg_chip_credit)
            )
        }
        missing.overflowLabel?.let { label ->
            llMissingChips.addView(
                createPill(label, onSurfaceVariant, R.drawable.bg_chip_exam_status)
            )
        }
    }

    private fun hideSummary() {
        summaryCard.isVisible = false
        llMissingBlock.isVisible = false
        llMissingChips.removeAllViews()
    }

    /** 列表数据落位；首屏数据出现时播一次错峰入场，之后的刷新/返回不重播。 */
    private fun submitCourses(courses: List<SelectionCourseUi>, animateIn: Boolean) {
        val shouldAnimate = animateIn && courses.isNotEmpty() && Motion.enabled() &&
            !listEntrancePlayed
        adapter.submit(courses)
        recycler.animate().cancel()
        if (!shouldAnimate) {
            recycler.alpha = 1f
            return
        }
        listEntrancePlayed = true
        recycler.alpha = 0f
        recycler.doOnNextLayout {
            if (isFinishing || isDestroyed) return@doOnNextLayout
            recycler.alpha = 1f
            Motion.staggerRecycler(recycler, fromY = 6f)
        }
    }

    // ── 状态 / 工具 ───────────────────────────────────────

    private fun showBindGuideStatus() = showStatus(
        "请先绑定教务账号，绑定后即可核对本学期已选课程",
        loading = false,
        iconRes = R.drawable.ic_mtrl_info,
        actionText = "去绑定教务",
        action = {
            startActivity(Intent(this, BindJwxtActivity::class.java))
        }
    )

    private fun showQueryFailedStatus() = showStatus(
        "查询失败，请检查网络后重试",
        loading = false,
        iconRes = R.drawable.ic_mtrl_error_outline,
        actionText = "重试",
        action = { querySelectedSemester(manual = true) }
    )

    private fun showStatus(
        text: String,
        loading: Boolean,
        @DrawableRes iconRes: Int? = null,
        actionText: String? = null,
        action: (() -> Unit)? = null
    ) = status.show(text, loading, iconRes, actionText, action)

    private fun hideStatus() = status.hide()

    /** 页面滚动区里的只读小胶囊（动态创建，底色复用现成 chip drawable）。 */
    private fun createPill(
        label: String,
        textColor: Int,
        @DrawableRes backgroundRes: Int
    ): TextView = TextView(this).apply {
        text = label
        setTextSizeRes(R.dimen.text_caption)
        setTextColor(textColor)
        setBackgroundResource(backgroundRes)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(10), dp(5), dp(10), dp(5))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        /** 转屏重建后保持用户选择的学期 */
        const val KEY_SELECTED_SEMESTER = "course_selection_semester_id"

        /** 列表入场是否已播过 */
        const val KEY_LIST_ENTRANCE_PLAYED = "course_selection_list_entrance_played"
    }
}
