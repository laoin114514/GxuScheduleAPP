package com.cherry.wakeupschedule

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.model.SemesterEntity
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.service.SemesterManager
import com.cherry.wakeupschedule.service.TimeTableManager
import com.cherry.wakeupschedule.service.toJwxtYearTerm
import com.cherry.wakeupschedule.ui.component.PageStatusController
import com.cherry.wakeupschedule.ui.component.SearchableOptionDialog
import com.cherry.wakeupschedule.ui.component.SelectOption
import com.cherry.wakeupschedule.ui.component.createAppChip
import com.cherry.wakeupschedule.ui.component.themeColor
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.screen.classroom.ClassroomAdapter
import com.cherry.wakeupschedule.ui.screen.classroom.DEFAULT_PERIOD_BLOCKS
import com.cherry.wakeupschedule.ui.screen.classroom.PeriodBlock
import com.cherry.wakeupschedule.ui.screen.classroom.defaultPeriodBlockIndex
import com.cherry.wakeupschedule.ui.screen.classroom.isoWeekday
import com.cherry.wakeupschedule.ui.screen.classroom.periodMaskOf
import com.cherry.wakeupschedule.ui.screen.classroom.resultHeaderText
import com.cherry.wakeupschedule.ui.screen.classroom.weekOptionLabel
import com.cherry.wakeupschedule.ui.screen.classroom.weekdayLabel
import com.cherry.wakeupschedule.ui.screen.classroom.weekdayShortLabel
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.gxu.jwxt.model.CampusBuilding
import com.gxu.jwxt.model.CampusPeriod
import com.gxu.jwxt.model.Classroom
import com.gxu.jwxt.model.PageQuery
import com.gxu.jwxt.model.PagedResult
import com.gxu.jwxt.model.Term
import com.gxu.jwxt.model.TermWeek
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * 空闲教室查询页（v0.5.15 重做）。
 *
 * **语义**：查的是「某周、星期几、某几节还空着的教室」，不是全校教室目录。
 * 教务接口参数语义已于 2026-12-02 用真实账号抓包确认（见 `gxuJwxtJavaClient/docs/api.md` §7.1）：
 * `jyfs=0` + `zcd`（周次位掩码）/ `xqj`（星期）/ `jcd`（节次位掩码）。
 *
 * 查询条件：
 * - 周次：点字段 → [SearchableOptionDialog] 弹窗选择（带每周日期范围）；
 * - 星期：周一~周日 chips（默认今天）；
 * - 节次：两节一档 chips（默认当前正在上/下一档）；
 * - 教学楼：点字段 → 可搜索弹窗（60 栋楼，横向 chips 已证明不可用）。
 *
 * 结果按教学楼分组展示；结果较多时分页「加载更多」，超过 [MAX_LOADED_ROOMS] 后提示用教学楼筛选缩小范围。
 */
class ClassroomQueryActivity : BaseActivity() {

    private lateinit var adapter: ClassroomAdapter
    private lateinit var recycler: RecyclerView
    private lateinit var status: PageStatusController

    private lateinit var tvCurrentWeek: TextView
    private lateinit var tvWeekValue: TextView
    private lateinit var tvBuildingValue: TextView
    private lateinit var llWeekdays: LinearLayout
    private lateinit var llPeriods: LinearLayout
    private lateinit var btnQuery: View
    private lateinit var btnLoadMore: TextView
    private lateinit var tvResultHeader: TextView
    private lateinit var tvResultHint: TextView

    private var semester: SemesterEntity? = null
    private var yearTerm: Pair<String, Term>? = null

    /** 可查询周（来自教务 nxqzcList，失败时用学期总周数兜底） */
    private var weeks: List<TermWeek> = emptyList()

    /** 教学楼列表（来自教务 lhList，失败时只有「全部教学楼」） */
    private var buildings: List<CampusBuilding> = emptyList()

    /** 节次档位（默认两节一档；服务端节次数更少时裁剪） */
    private var periodBlocks: List<PeriodBlock> = DEFAULT_PERIOD_BLOCKS

    /** 每个档位的分钟区间，用于算「当前正上哪一档」 */
    private var blockRanges: List<IntRange> = emptyList()

    private var currentWeek = 1
    private var selectedWeek = 1
    private var selectedWeekday = 1
    private var selectedBlockIndex = 0
    private var selectedBuilding: CampusBuilding? = null

    private val rooms = mutableListOf<Classroom>()
    private var currentPage = 1
    private var totalPage = 1
    private var totalCount = 0

    private var queryGeneration = 0
    private var querying = false
    private var loadingMore = false
    private var requestedOnce = false

    /** 上一次查询的参数快照：加载更多只追加数据，结果头文案必须用发起查询时的参数，避免和用户后来改的选择不一致 */
    private data class QuerySnapshot(
        val week: Int,
        val weekday: Int,
        val blockLabel: String,
        val buildingLabel: String
    )

    private var lastSnapshot: QuerySnapshot? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_classroom_query)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setupPageHeader(findViewById(R.id.toolbar), "空闲教室")

        tvCurrentWeek = findViewById(R.id.tv_current_week)
        tvWeekValue = findViewById(R.id.tv_week_value)
        tvBuildingValue = findViewById(R.id.tv_building_value)
        llWeekdays = findViewById(R.id.ll_weekdays)
        llPeriods = findViewById(R.id.ll_periods)
        btnQuery = findViewById(R.id.btn_query)
        btnLoadMore = findViewById(R.id.btn_load_more)
        tvResultHeader = findViewById(R.id.tv_result_header)
        tvResultHint = findViewById(R.id.tv_result_hint)
        recycler = findViewById(R.id.rv_classrooms)

        adapter = ClassroomAdapter()
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter
        recycler.itemAnimator = null

        val loadingIndicator =
            findViewById<CircularProgressIndicator>(R.id.pb_loading)
        loadingIndicator.isIndeterminate = true
        loadingIndicator.setIndicatorColor(themeColor(com.google.android.material.R.attr.colorPrimary))
        status = PageStatusController(
            container = findViewById(R.id.ll_status),
            textView = findViewById(R.id.tv_status),
            loadingView = loadingIndicator,
            iconView = findViewById(R.id.iv_status_icon),
            actionView = findViewById(R.id.tv_status_action),
            listView = recycler,
            onLoadingChanged = { loading ->
                btnQuery.isEnabled = !loading
                btnQuery.alpha = if (loading) 0.7f else 1f
            },
            loadingDimView = btnQuery
        )

        btnQuery.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(themeColor(com.google.android.material.R.attr.colorPrimary))
        }
        btnQuery.setOnClickListener { query() }
        setupLoadMoreButton()
        findViewById<View>(R.id.ll_week_field).setOnClickListener { showWeekPicker() }
        findViewById<View>(R.id.ll_building_field).setOnClickListener { showBuildingPicker() }

        initSemesterAndDefaults()
        if (JwxtAuthManager.isBound()) {
            loadOptionsThenQuery()
        } else {
            showBindPrompt()
        }
    }

    override fun onResume() {
        super.onResume()
        updateCurrentWeekText()
        // 从「绑定教务」页返回且绑定成功：重新初始化并自动查询一次
        if (!requestedOnce && JwxtAuthManager.isBound()) {
            initSemesterAndDefaults()
            loadOptionsThenQuery()
        }
    }

    // ── 初始化：学期 / 当前周 / 默认节次 ─────────────────────

    private fun initSemesterAndDefaults() {
        semester = SemesterManager.getCurrent()
        yearTerm = semester?.toJwxtYearTerm()
        currentWeek = computeCurrentWeek()
        selectedWeek = currentWeek.coerceAtLeast(1)
        selectedWeekday = isoWeekday(Calendar.getInstance())
        periodBlocks = DEFAULT_PERIOD_BLOCKS
        blockRanges = buildBlockRanges(emptyList())
        selectedBlockIndex = defaultPeriodBlockIndex(nowMinutes(), blockRanges)
        updateCurrentWeekText()
        tvWeekValue.text = "第${selectedWeek}周"
        tvBuildingValue.text = "全部教学楼"
        renderWeekdayChips()
        renderPeriodChips()
    }

    private fun computeCurrentWeek(): Int {
        val entity = semester ?: return 1
        val start = entity.startDate
        if (start <= 0L) return 1
        val startOfFirstWeek = Calendar.getInstance().apply {
            timeInMillis = start
            clearTime()
        }.timeInMillis
        val today = Calendar.getInstance().apply { clearTime() }
        val diffDays = ((today.timeInMillis - startOfFirstWeek) / DAY_MILLIS).toInt()
        if (diffDays < 0) return 1
        val totalWeeks = entity.totalWeeks.takeIf { it > 0 } ?: SemesterManager.getTotalWeeks()
        return (diffDays / 7 + 1).coerceIn(1, totalWeeks)
    }

    private fun updateCurrentWeekText() {
        val entity = semester
        if (entity == null || entity.startDate <= 0L) {
            tvCurrentWeek.isVisible = false
            return
        }
        val today = Calendar.getInstance()
        tvCurrentWeek.text =
            "当前：${entity.label} · 第${currentWeek}周 ${weekdayLabel(isoWeekday(today))}"
        tvCurrentWeek.isVisible = true
    }

    // ── 选项加载（周次 / 教学楼 / 节次时间） ──────────────────

    /**
     * 拉一次周次列表、教学楼列表和节次定义，成功后自动查询一次。
     *
     * 三个接口互不依赖，分别 runCatching 降级：任何一个失败都不阻塞查询（用本地默认值兜底）。
     */
    private fun loadOptionsThenQuery() {
        val semester = semester
        if (semester == null) {
            showBindPrompt()
            return
        }
        val (year, term) = semester.toJwxtYearTerm()
        showStatus("正在准备查询条件…", loading = true)
        lifecycleScope.launch {
            val result = JwxtAuthManager.doWithAuth { client ->
                val weekInfo = runCatching { client.classrooms().currentWeek(year, term, CAMPUS_ID) }.getOrNull()
                val options = runCatching { client.classrooms().periodOptions(year, term, CAMPUS_ID) }.getOrNull()
                weekInfo to options
            }
            if (isFinishing || isDestroyed) return@launch
            result.onSuccess { (weekInfo, options) ->
                weeks = weekInfo?.weeks.orEmpty()
                buildings = options?.buildings.orEmpty().sortedBy { it.name?.trim().orEmpty() }
                applyPeriodOptions(options?.periods.orEmpty())
                requestedOnce = true
                query()
            }.onFailure { error ->
                // 选项接口失败不影响查询本身：用学期数据兜底后仍尝试查询
                requestedOnce = true
                AppToast.warn(this@ClassroomQueryActivity, "查询条件加载失败：${error.message ?: "网络异常"}")
                query()
            }
        }
    }

    private fun applyPeriodOptions(periods: List<CampusPeriod>) {
        val maxPeriod = periods.mapNotNull { it.periodNumber.takeIf { n -> n > 0 } }.maxOrNull()
        if (maxPeriod != null && maxPeriod > 0) {
            periodBlocks = DEFAULT_PERIOD_BLOCKS.mapNotNull { block ->
                when {
                    block.start > maxPeriod -> null
                    block.end > maxPeriod -> block.copy(end = maxPeriod)
                    else -> block
                }
            }.ifEmpty { DEFAULT_PERIOD_BLOCKS }
        }
        blockRanges = buildBlockRanges(periods)
        // 选项加载完成后按教务时间重算「当前档位」（用户还没改过选择，直接用默认值更准）
        selectedBlockIndex = defaultPeriodBlockIndex(nowMinutes(), blockRanges)
            .coerceIn(0, (periodBlocks.size - 1).coerceAtLeast(0))
        renderPeriodChips()
    }

    /**
     * 每个档位的分钟区间：优先用教务 jcList 的 SJD（如 08:00-08:45），缺失时退回本地时间表。
     */
    private fun buildBlockRanges(periods: List<CampusPeriod>): List<IntRange> {
        val slots = TimeTableManager.getInstance(this).getTimeSlots()
        return periodBlocks.map { block ->
            val startText = periods.firstOrNull { it.periodNumber == block.start }?.timeRange
                ?.substringBefore("-")
                ?: slots.firstOrNull { it.node == block.start }?.startTime
            val endText = periods.firstOrNull { it.periodNumber == block.end }?.timeRange
                ?.substringAfter("-", "")
                ?: slots.firstOrNull { it.node == block.end }?.endTime
            val startMinute = startText.toMinutesOrNull()
            val endMinute = endText.toMinutesOrNull()
            if (startMinute != null && endMinute != null) startMinute..endMinute else IntRange.EMPTY
        }
    }

    // ── 选择器弹窗 ────────────────────────────────────────────

    private fun weekChoices(): List<Pair<Int, String>> {
        if (weeks.isNotEmpty()) {
            return weeks.mapIndexed { index, week ->
                val number = week.label?.trim()?.toIntOrNull()
                    ?: week.number?.trim()?.toIntOrNull()
                    ?: (index + 1)
                number to weekOptionLabel(number, week.dateRange)
            }
        }
        val total = semester?.totalWeeks?.takeIf { it > 0 } ?: SemesterManager.getTotalWeeks()
        return (1..total).map { it to weekOptionLabel(it, null) }
    }

    private fun showWeekPicker() {
        val choices = weekChoices()
        if (choices.isEmpty()) return
        val options = choices.map { (week, label) ->
            SelectOption(label, subtitle = if (week == currentWeek) "当前周" else null)
        }
        val selectedIndex = choices.indexOfFirst { it.first == selectedWeek }.coerceAtLeast(0)
        SearchableOptionDialog.show(
            context = this,
            title = "选择周次",
            searchHint = null,
            options = options,
            selectedIndex = selectedIndex
        ) { index ->
            selectedWeek = choices.getOrElse(index) { choices.first() }.first
            tvWeekValue.text = "第${selectedWeek}周"
        }
    }

    private fun showBuildingPicker() {
        val options = mutableListOf(SelectOption("全部教学楼"))
        options += buildings.map { building ->
            SelectOption(building.name?.trim().takeUnless { it.isNullOrEmpty() } ?: building.code.orEmpty())
        }
        val selectedIndex = if (selectedBuilding == null) {
            0
        } else {
            val index = buildings.indexOfFirst { it.code == selectedBuilding?.code }
            if (index >= 0) index + 1 else 0
        }
        SearchableOptionDialog.show(
            context = this,
            title = "选择教学楼",
            searchHint = "搜索教学楼名称",
            options = options,
            selectedIndex = selectedIndex
        ) { index ->
            selectedBuilding = if (index <= 0) null else buildings.getOrNull(index - 1)
            tvBuildingValue.text = selectedBuilding?.name?.trim().takeUnless { it.isNullOrEmpty() }
                ?: "全部教学楼"
        }
    }

    // ── chips ────────────────────────────────────────────────

    private fun renderWeekdayChips() {
        llWeekdays.removeAllViews()
        for (day in 1..7) {
            llWeekdays.addView(
                createAppChip(
                    label = weekdayShortLabel(day),
                    selected = day == selectedWeekday
                ) {
                    selectedWeekday = day
                    renderWeekdayChips()
                }
            )
        }
    }

    private fun renderPeriodChips() {
        llPeriods.removeAllViews()
        periodBlocks.forEachIndexed { index, block ->
            val label = if (block.start == block.end) "${block.start}" else "${block.start}-${block.end}"
            llPeriods.addView(
                createAppChip(
                    label = label,
                    selected = index == selectedBlockIndex
                ) {
                    selectedBlockIndex = index
                    renderPeriodChips()
                }
            )
        }
    }

    // ── 查询 ─────────────────────────────────────────────────

    private fun query() {
        if (querying || loadingMore) return
        val semester = semester
        if (!JwxtAuthManager.isBound() || semester == null) {
            showBindPrompt()
            return
        }
        val block = periodBlocks.getOrElse(selectedBlockIndex) { DEFAULT_PERIOD_BLOCKS.first() }
        val mask = periodMaskOf(block.start, block.end)
        val (year, term) = yearTerm ?: semester.toJwxtYearTerm()
        val week = selectedWeek
        val weekday = selectedWeekday
        val buildingCode = selectedBuilding?.code.orEmpty()
        val buildingLabel = selectedBuilding?.name?.trim().takeUnless { it.isNullOrEmpty() } ?: "全部教学楼"
        val generation = ++queryGeneration
        lastSnapshot = QuerySnapshot(week, weekday, block.label, buildingLabel)
        querying = true
        hideKeyboard()
        showStatus("正在查询第${week}周 ${weekdayLabel(weekday)} ${block.label}的空闲教室…", loading = true)

        lifecycleScope.launch {
            val result = JwxtAuthManager.doWithAuth { client ->
                client.classrooms().searchFree(
                    year, term, CAMPUS_ID,
                    week, weekday.toString(), mask, buildingCode,
                    PageQuery(1, PAGE_SIZE)
                )
            }
            if (isFinishing || isDestroyed || generation != queryGeneration) return@launch
            querying = false
            result.onSuccess { paged ->
                rooms.clear()
                rooms.addAll(paged.items)
                applyPaged(paged)
                renderResults(animate = true)
            }.onFailure { error ->
                AppToast.error(this@ClassroomQueryActivity, error.message ?: "查询失败")
                showStatus(
                    text = "查询失败：${error.message ?: "网络异常"}",
                    loading = false,
                    iconRes = R.drawable.ic_mtrl_error_outline,
                    actionText = "重试",
                    action = { query() }
                )
            }
        }
    }

    private fun loadMore() {
        if (loadingMore || querying) return
        if (rooms.isEmpty() || currentPage >= totalPage || rooms.size >= MAX_LOADED_ROOMS) return
        val snapshot = lastSnapshot ?: return
        val semester = semester ?: return
        val (year, term) = yearTerm ?: semester.toJwxtYearTerm()
        val block = periodBlocks.firstOrNull { it.label == snapshot.blockLabel } ?: return
        val buildingCode = buildings.firstOrNull {
            (it.name?.trim().takeUnless { name -> name.isNullOrEmpty() } ?: it.code) == snapshot.buildingLabel
        }?.code.orEmpty()
        val generation = queryGeneration
        loadingMore = true
        btnLoadMore.isEnabled = false
        btnLoadMore.text = "加载中…"

        lifecycleScope.launch {
            val result = JwxtAuthManager.doWithAuth { client ->
                client.classrooms().searchFree(
                    year, term, CAMPUS_ID,
                    snapshot.week, snapshot.weekday.toString(),
                    periodMaskOf(block.start, block.end), buildingCode,
                    PageQuery(currentPage + 1, PAGE_SIZE)
                )
            }
            if (isFinishing || isDestroyed || generation != queryGeneration) return@launch
            loadingMore = false
            btnLoadMore.isEnabled = true
            result.onSuccess { paged ->
                rooms.addAll(paged.items)
                applyPaged(paged)
                adapter.submit(rooms)
                renderFooter()
                tvResultHeader.text = resultHeaderText(
                    lastSnapshot?.week ?: selectedWeek,
                    lastSnapshot?.weekday ?: selectedWeekday,
                    lastSnapshot?.blockLabel.orEmpty(),
                    lastSnapshot?.buildingLabel,
                    totalCount
                )
            }.onFailure { error ->
                AppToast.error(this@ClassroomQueryActivity, error.message ?: "加载更多失败")
                renderFooter()
            }
        }
    }

    private fun applyPaged(paged: PagedResult<Classroom>) {
        totalCount = paged.totalResult
        currentPage = paged.currentPage.takeIf { it > 0 } ?: 1
        totalPage = paged.totalPage
    }

    private fun renderResults(animate: Boolean) {
        val snapshot = lastSnapshot
        if (rooms.isEmpty()) {
            adapter.submit(emptyList())
            tvResultHeader.isVisible = false
            tvResultHint.isVisible = false
            btnLoadMore.isVisible = false
            val label = snapshot?.let { "第${it.week}周 ${weekdayLabel(it.weekday)} ${it.blockLabel}" } ?: "该时段"
            showStatus(
                text = "$label 没有空闲教室\n换个节次或教学楼试试",
                loading = false,
                iconRes = R.drawable.ic_mtrl_meeting_room,
                actionText = "重新查询",
                action = { query() }
            )
            return
        }
        hideStatus()
        adapter.submit(rooms)
        tvResultHeader.isVisible = true
        tvResultHeader.text = resultHeaderText(
            snapshot?.week ?: selectedWeek,
            snapshot?.weekday ?: selectedWeekday,
            snapshot?.blockLabel.orEmpty(),
            snapshot?.buildingLabel,
            totalCount
        )
        tvResultHint.isVisible = true
        renderFooter()
        if (animate && Motion.enabled()) {
            recycler.post { Motion.staggerRecycler(recycler) }
        }
    }

    private fun renderFooter() {
        val canLoadMore = currentPage < totalPage && rooms.size < MAX_LOADED_ROOMS
        when {
            canLoadMore -> {
                btnLoadMore.isVisible = true
                btnLoadMore.isEnabled = true
                btnLoadMore.text = "加载更多（已显示 ${rooms.size} / 共 ${totalCount} 间）"
            }
            currentPage < totalPage && rooms.size >= MAX_LOADED_ROOMS -> {
                btnLoadMore.isVisible = true
                btnLoadMore.isEnabled = false
                btnLoadMore.text = "结果较多，已显示前 ${rooms.size} 间，建议用教学楼筛选缩小范围"
            }
            else -> btnLoadMore.isVisible = false
        }
    }

    // ── 状态 ─────────────────────────────────────────────────

    private fun setupLoadMoreButton() {
        btnLoadMore.setOnClickListener { loadMore() }
    }

    private fun showBindPrompt() {
        showStatus(
            text = "请先绑定教务账号，绑定后即可查询空闲教室",
            loading = false,
            iconRes = R.drawable.ic_mtrl_meeting_room,
            actionText = "去绑定教务",
            action = { startActivity(Intent(this, BindJwxtActivity::class.java)) }
        )
        tvResultHeader.isVisible = false
        tvResultHint.isVisible = false
        btnLoadMore.isVisible = false
        adapter.submit(emptyList())
    }

    private fun showStatus(
        text: String,
        loading: Boolean,
        @androidx.annotation.DrawableRes iconRes: Int? = null,
        actionText: String? = null,
        action: (() -> Unit)? = null
    ) = status.show(text, loading, iconRes, actionText, action)

    private fun hideStatus() = status.hide()

    // ── 工具 ─────────────────────────────────────────────────

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun hideKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java) ?: return
        imm.hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    private fun Calendar.clearTime() {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun nowMinutes(): Int {
        val now = Calendar.getInstance()
        return now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    }

    private fun String?.toMinutesOrNull(): Int? {
        val text = this?.trim().orEmpty()
        if (text.length < 5 || !text.contains(":")) return null
        val hour = text.substringBefore(":").toIntOrNull() ?: return null
        val minute = text.substringAfter(":").take(2).toIntOrNull() ?: return null
        return hour * 60 + minute
    }

    private companion object {
        /** 校区号：主校区（docs/api.md §1.5） */
        const val CAMPUS_ID = "1"

        /** 每页条数：教务单页上限 100 */
        const val PAGE_SIZE = 100

        /** 最多加载条数：空闲教室可能上千间，NestedScrollView + RecyclerView 全量渲染会卡，超过后引导用教学楼筛选 */
        const val MAX_LOADED_ROOMS = 300

        const val DAY_MILLIS = 24 * 60 * 60 * 1000L
    }
}
