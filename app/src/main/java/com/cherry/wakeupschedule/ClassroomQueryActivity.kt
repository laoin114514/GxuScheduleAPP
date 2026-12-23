package com.cherry.wakeupschedule

import android.content.Intent
import android.os.Bundle
import com.cherry.wakeupschedule.ui.component.DialogDetails
import com.cherry.wakeupschedule.ui.component.StyledDialog
import com.cherry.wakeupschedule.ui.screen.classroom.RoomShortcut
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateFormat
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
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
import com.cherry.wakeupschedule.ui.screen.classroom.ClassroomQueryMode
import com.cherry.wakeupschedule.ui.screen.classroom.allLoadedText
import com.cherry.wakeupschedule.ui.screen.classroom.DEFAULT_PERIOD_BLOCKS
import com.cherry.wakeupschedule.ui.screen.classroom.PeriodBlock
import com.cherry.wakeupschedule.ui.screen.classroom.allWeeksMaskOf
import com.cherry.wakeupschedule.ui.screen.classroom.blockTimeRange
import com.cherry.wakeupschedule.ui.screen.classroom.classroomEmptyMessage
import com.cherry.wakeupschedule.ui.screen.classroom.dateForWeekDay
import com.cherry.wakeupschedule.ui.screen.classroom.dateForWeekLocal
import com.cherry.wakeupschedule.ui.screen.classroom.defaultPeriodBlockIndex
import com.cherry.wakeupschedule.ui.screen.classroom.formatMinutes
import com.cherry.wakeupschedule.ui.screen.classroom.isValidTimeRange
import com.cherry.wakeupschedule.ui.screen.classroom.isoWeekday
import com.cherry.wakeupschedule.ui.screen.classroom.noFreeRoomMessage
import com.cherry.wakeupschedule.ui.screen.classroom.periodMaskOf
import com.cherry.wakeupschedule.ui.screen.classroom.resultHeaderText
import com.cherry.wakeupschedule.ui.screen.classroom.timePresets
import com.cherry.wakeupschedule.ui.screen.classroom.timeRangeLabel
import com.cherry.wakeupschedule.ui.screen.classroom.weekOptionLabel
import com.cherry.wakeupschedule.ui.screen.classroom.weekdayLabel
import com.cherry.wakeupschedule.ui.screen.classroom.weekdayShortLabel
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.gxu.jwxt.JwxtClient
import com.gxu.jwxt.model.CampusBuilding
import com.gxu.jwxt.model.CampusPeriod
import com.gxu.jwxt.model.Classroom
import com.gxu.jwxt.model.PageQuery
import com.gxu.jwxt.model.PagedResult
import com.gxu.jwxt.model.Term
import com.gxu.jwxt.model.TermWeek
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * 空闲教室查询页（v0.5.15）。
 *
 * **语义**：查的是「某周、星期几、某时段还空着的教室」，不是全校教室目录。
 * 两种查询方式（可通过顶部按钮切换，对应教务页面两种 jyfs 模式，均于 2026-12-02 真实账号验证）：
 * - **按节次**：周次 + 星期 + 节次（两节一档）→ `jyfs=0` + `zcd/xqj/jcd` 位掩码；
 * - **按时间段**：周次 + 星期换算成实际日期 + 任意起止时间 → `jyfs=1` + `qssj/jssj/qssd/jssd`；
 *   实测与节次模式等价（如 2026-12-02 14:00-15:30 = 第13周周三 5-6 节 = 1445 间）。
 *
 * **查具体教室**：输入教室名关键字（`cdmc`），查这间教室在所选时段是否空闲；
 * 若有空闲结果则列出该教室；结果为空时再查一次教室目录，区分「被占用」和「教室名不存在」。
 *
 * 选项数据：周次来自 `cdjy_cxQtlb.html`、教学楼/节次来自 `cdjy_cxXqjc.html`、
 * 周次↔日期换算来自 `cdjy_cxDateInforma.html`（一次拉全学期 133 个日期，节假日以教务为准）。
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
    private lateinit var llQueryModes: LinearLayout
    private lateinit var llPeriodSection: LinearLayout
    private lateinit var llTimeSection: LinearLayout
    private lateinit var tvStartTime: TextView
    private lateinit var tvEndTime: TextView
    private lateinit var tvQueryDate: TextView
    private lateinit var etClassroomKeyword: EditText
    private lateinit var btnQuery: View
    private lateinit var btnLoadMore: TextView
    private lateinit var tvResultHeader: TextView
    private lateinit var tvResultHint: TextView
    private lateinit var tvStaleHint: TextView
    private lateinit var tvResultFooter: TextView
    private lateinit var ivWeekPrev: ImageView
    private lateinit var ivWeekNext: ImageView
    private lateinit var llTimePresets: LinearLayout

    private var semester: SemesterEntity? = null
    private var yearTerm: Pair<String, Term>? = null

    /** 可查询周（来自教务 nxqzcList，失败时用学期总周数兜底） */
    private var weeks: List<TermWeek> = emptyList()

    /** 教学楼列表（来自教务 lhList，失败时只有「全部教学楼」） */
    private var buildings: List<CampusBuilding> = emptyList()

    /** 节次档位（默认两节一档；服务端节次数更少时裁剪） */
    private var periodBlocks: List<PeriodBlock> = DEFAULT_PERIOD_BLOCKS

    /** 每个档位的分钟区间，用于算「当前正上哪一档」/时间段默认值 */
    private var blockRanges: List<IntRange> = emptyList()

    /** 全学期日期换算（教务返回的每周一~周日实际日期，按周次展开） */
    private var semesterDates: List<String> = emptyList()

    private var currentWeek = 1
    private var selectedWeek = 1
    private var selectedWeekday = 1
    private var selectedBlockIndex = 0
    private var selectedBuilding: CampusBuilding? = null

    /** 查询方式：按节次 / 按时间段 */
    private var queryMode = ClassroomQueryMode.BY_PERIOD

    /** 按时间段模式的起止时间（分钟），默认取当前节次档位的时间 */
    private var startMinutes = 8 * 60
    private var endMinutes = 9 * 60 + 40

    private val rooms = mutableListOf<Classroom>()
    private var currentPage = 1
    private var totalPage = 1
    private var totalCount = 0

    private var queryGeneration = 0
    private var querying = false
    private var loadingMore = false
    private var requestedOnce = false

    /**
     * 一次查询的完整参数快照：加载更多时复用（结果头文案也用快照，避免和用户后来改的选择不一致）。
     */
    private data class QueryRequest(
        val mode: ClassroomQueryMode,
        val week: Int,
        val weekday: Int,
        val blockLabel: String,
        val periodMask: Int,
        val date: String,
        val startMinutes: Int,
        val endMinutes: Int,
        val buildingCode: String,
        val buildingLabel: String,
        val keyword: String
    ) {
        val slotLabel: String
            get() = if (mode == ClassroomQueryMode.BY_PERIOD) blockLabel
            else timeRangeLabel(startMinutes, endMinutes)

        val fullSlotLabel: String
            get() = "第${week}周 ${weekdayLabel(weekday)} $slotLabel"
    }

    /** 一次查询的返回：空闲结果 + （查教室时）名称匹配的目录条数，用于区分「被占用」和「不存在」 */
    private data class QueryOutcome(
        val free: PagedResult<Classroom>,
        val directoryMatches: Int?
    )

    private var lastRequest: QueryRequest? = null

    /**
     * 教学楼选择页结果：独立 Activity 返回楼号（空串 = 全部教学楼）。
     *
     * 从 Dialog 改成 Activity 的原因见 [BuildingPickerActivity] 注释（Dialog 搜索框在部分机型上
     * 键盘弹出后点不动）；这里只接收结果并更新筛选条件。
     */
    private val buildingPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val code = result.data?.getStringExtra(BuildingPickerActivity.EXTRA_RESULT_CODE).orEmpty()
        selectedBuilding = buildings.firstOrNull { it.code == code }
        tvBuildingValue.text = selectedBuilding?.name?.trim().takeUnless { it.isNullOrEmpty() }
            ?: "全部教学楼"
        markConditionsChanged(false)
    }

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
        llQueryModes = findViewById(R.id.ll_query_modes)
        llPeriodSection = findViewById(R.id.ll_period_section)
        llTimeSection = findViewById(R.id.ll_time_section)
        tvStartTime = findViewById(R.id.tv_start_time)
        tvEndTime = findViewById(R.id.tv_end_time)
        tvQueryDate = findViewById(R.id.tv_query_date)
        etClassroomKeyword = findViewById(R.id.et_classroom_keyword)
        btnQuery = findViewById(R.id.btn_query)
        btnLoadMore = findViewById(R.id.btn_load_more)
        tvResultHeader = findViewById(R.id.tv_result_header)
        tvResultHint = findViewById(R.id.tv_result_hint)
        tvStaleHint = findViewById(R.id.tv_stale_hint)
        tvResultFooter = findViewById(R.id.tv_result_footer)
        ivWeekPrev = findViewById(R.id.iv_week_prev)
        ivWeekNext = findViewById(R.id.iv_week_next)
        llTimePresets = findViewById(R.id.ll_time_presets)
        recycler = findViewById(R.id.rv_classrooms)

        adapter = ClassroomAdapter(::roomDetail)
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

        btnQuery.setOnClickListener { query() }
        btnLoadMore.setOnClickListener { loadMore() }
        findViewById<View>(R.id.ll_week_field).setOnClickListener { showWeekPicker() }
        findViewById<View>(R.id.ll_building_field).setOnClickListener { showBuildingPicker() }
        ivWeekPrev.setOnClickListener { moveWeek(-1) }
        ivWeekNext.setOnClickListener { moveWeek(1) }
        etClassroomKeyword.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = markConditionsChanged(false)
        })
        findViewById<View>(R.id.ll_start_time_field).setOnClickListener { showTimePicker(isStart = true) }
        findViewById<View>(R.id.ll_end_time_field).setOnClickListener { showTimePicker(isStart = false) }
        etClassroomKeyword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                query()
                true
            } else {
                false
            }
        }

        shortcuts()
        initSemesterAndDefaults()
        if (JwxtAuthManager.isBound()) {
            loadOptions()
        } else {
            showBindPrompt()
        }
    }

    override fun onResume() {
        super.onResume()
        updateCurrentWeekText()
        updateQueryDateLabel()
        // 从「绑定教务」页返回且绑定成功：重新初始化并加载查询条件（仍然等用户点查询）
        if (!requestedOnce && JwxtAuthManager.isBound()) {
            initSemesterAndDefaults()
            loadOptions()
        }
    }

    // ── 初始化：学期 / 当前周 / 默认节次 / 默认时间 ──────────────

    private fun initSemesterAndDefaults() {
        semester = SemesterManager.getCurrent()
        yearTerm = semester?.toJwxtYearTerm()
        currentWeek = computeCurrentWeek()
        selectedWeek = currentWeek.coerceAtLeast(1)
        selectedWeekday = isoWeekday(Calendar.getInstance())
        periodBlocks = DEFAULT_PERIOD_BLOCKS
        blockRanges = buildBlockRanges(emptyList())
        selectedBlockIndex = defaultPeriodBlockIndex(nowMinutes(), blockRanges)
        queryMode = ClassroomQueryMode.BY_PERIOD
        updateCurrentWeekText()
        tvWeekValue.text = "第${selectedWeek}周"
        tvBuildingValue.text = "全部教学楼"
        renderModeChips()
        renderWeekdayChips()
        renderPeriodChips()
        applyDefaultTimesFromBlock()
        applyModeVisibility()
        updateQueryDateLabel()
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

    // ── 选项加载（周次 / 教学楼 / 节次时间 / 日期换算） ──────────

    /**
     * 拉一次周次列表、教学楼/节次定义和全学期日期换算，**不自动查询**。
     *
     * 进入页面时用户往往还要先挑条件（周次/星期/节次/教学楼），自动查询既浪费一次请求，
     * 也容易让人误以为「结果就是默认条件的结果」；这里只准备选项，等用户点「查询空闲教室」。
     * 三个接口互不依赖，分别 runCatching 降级：任何一个失败都不阻塞查询（用本地默认值兜底）。
     */
    private fun loadOptions() {
        val semester = semester
        if (semester == null) {
            showBindPrompt()
            return
        }
        val (year, term) = semester.toJwxtYearTerm()
        val buildingTime = preferences.getLong("building_time", 0L)
        if (System.currentTimeMillis() - buildingTime in 0L..604800000L) {
            buildings = runCatching { gson.fromJson(preferences.getString("buildings_cache", null),
                Array<CampusBuilding>::class.java)?.toList() }.getOrNull().orEmpty()
        }
        showStatus("正在准备查询条件…", loading = true)
        lifecycleScope.launch {
            val result = JwxtAuthManager.doWithAuth { client ->
                val weekInfo = runCatching { client.classrooms().currentWeek(year, term, CAMPUS_ID) }.getOrNull()
                val options = runCatching { client.classrooms().periodOptions(year, term, CAMPUS_ID) }.getOrNull()
                val weekCount = weekInfo?.weeks?.size?.takeIf { it > 0 }
                    ?: semester.totalWeeks.takeIf { it > 0 }
                    ?: 20
                // 教务按「周次+星期」给出全学期真实日期（含节假日），时间段查询需要具体日期
                val dates = runCatching {
                    client.classrooms().dates(year, term, "1,2,3,4,5,6,7", allWeeksMaskOf(weekCount).toString())
                }.getOrNull()
                Triple(weekInfo, options, dates)
            }
            if (isFinishing || isDestroyed || semester.id != this@ClassroomQueryActivity.semester?.id) return@launch
            result.onSuccess { (weekInfo, options, dates) ->
                weeks = weekInfo?.weeks.orEmpty()
                if (!options?.buildings.isNullOrEmpty()) {
                    buildings = options?.buildings.orEmpty().sortedBy { it.name?.trim().orEmpty() }
                    preferences.edit().putString("buildings_cache", gson.toJson(buildings.toTypedArray()))
                        .putLong("building_time", System.currentTimeMillis()).apply()
                }
                semesterDates = dates.orEmpty()
                val savedRange = if (queryMode == ClassroomQueryMode.BY_TIME) startMinutes to endMinutes else null
                applyPeriodOptions(options?.periods.orEmpty())
                savedRange?.let {
                    startMinutes = it.first
                    endMinutes = it.second
                    updateTimeLabels()
                }
                requestedOnce = true
                showQueryGuidance()
            }.onFailure { error ->
                // 选项接口失败不影响查询本身：用学期/本地默认值兜底，仍可手动查询
                requestedOnce = true
                AppToast.warn(this@ClassroomQueryActivity, "查询条件加载失败：${error.message ?: "网络异常"}")
                showQueryGuidance()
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
        applyDefaultTimesFromBlock()
        updateQueryDateLabel()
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
            val startMinute = parseHM(startText)
            val endMinute = parseHM(endText)
            if (startMinute != null && endMinute != null) startMinute..endMinute else IntRange.EMPTY
        }
    }

    // ── 查询方式切换 ──────────────────────────────────────────

    private fun renderModeChips() {
        llQueryModes.removeAllViews()
        llQueryModes.addView(
            createAppChip("按节次", queryMode == ClassroomQueryMode.BY_PERIOD) {
                switchQueryMode(ClassroomQueryMode.BY_PERIOD)
            }
        )
        llQueryModes.addView(
            createAppChip("按时间段", queryMode == ClassroomQueryMode.BY_TIME) {
                switchQueryMode(ClassroomQueryMode.BY_TIME)
            }
        )
    }

    private fun switchQueryMode(mode: ClassroomQueryMode) {
        if (mode == queryMode) return
        queryMode = mode
        renderModeChips()
        applyModeVisibility()
        if (mode == ClassroomQueryMode.BY_TIME) {
            // 切到时间段模式时，默认带入当前节次的时间，用户再改成任意时间
            applyDefaultTimesFromBlock()
        }
        updateQueryDateLabel()
        markConditionsChanged()
    }

    private fun applyModeVisibility() {
        llPeriodSection.isVisible = queryMode == ClassroomQueryMode.BY_PERIOD
        llTimeSection.isVisible = queryMode == ClassroomQueryMode.BY_TIME
    }

    private fun applyDefaultTimesFromBlock() {
        val (start, end) = blockTimeRange(selectedBlockIndex, blockRanges)
        startMinutes = start
        endMinutes = end
        updateTimeLabels()
    }

    private fun updateTimeLabels() {
        tvStartTime.text = formatMinutes(startMinutes)
        tvEndTime.text = formatMinutes(endMinutes)
        renderTimePresetChips()
    }

    /** 时间段快捷预设 chips：上午 / 下午 / 晚上 / 全天，选中态跟随当前起止时间 */
    private fun renderTimePresetChips() {
        if (!::llTimePresets.isInitialized) return
        llTimePresets.removeAllViews()
        timePresets(blockRanges).forEach { preset ->
            val selected = preset.startMinutes == startMinutes && preset.endMinutes == endMinutes
            llTimePresets.addView(
                createAppChip(preset.label, selected) {
                    startMinutes = preset.startMinutes
                    endMinutes = preset.endMinutes
                    updateTimeLabels()
                    markConditionsChanged()
                }
            )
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
            updateQueryDateLabel()
            markConditionsChanged()
        }
    }

    /** 周次字段左右箭头：快速切换上一周 / 下一周 */
    private fun moveWeek(delta: Int) {
        val choices = weekChoices()
        val index = choices.indexOfFirst { it.first == selectedWeek }
        if (index < 0) return
        val target = choices.getOrNull(index + delta) ?: return
        selectedWeek = target.first
        tvWeekValue.text = "第${selectedWeek}周"
        updateQueryDateLabel()
        markConditionsChanged()
    }

    /** 打开独立的教学楼选择页（列表直接展示、点选即返回；想搜索再点页内搜索框） */
    private fun showBuildingPicker() {
        val names = buildings.map { building ->
            building.name?.trim().takeUnless { it.isNullOrEmpty() } ?: building.code.orEmpty()
        }
        val codes = buildings.map { it.code.orEmpty() }
        val intent = Intent(this, BuildingPickerActivity::class.java)
            .putStringArrayListExtra(BuildingPickerActivity.EXTRA_NAMES, ArrayList(names))
            .putStringArrayListExtra(BuildingPickerActivity.EXTRA_CODES, ArrayList(codes))
            .putExtra(BuildingPickerActivity.EXTRA_SELECTED_CODE, selectedBuilding?.code.orEmpty())
        buildingPickerLauncher.launch(intent)
    }

    private fun showTimePicker(isStart: Boolean) {
        val current = if (isStart) startMinutes else endMinutes
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (DateFormat.is24HourFormat(this)) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(current / 60)
            .setMinute(current % 60)
            .setTitleText(if (isStart) "选择开始时间" else "选择结束时间")
            .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
            .build()
        picker.addOnPositiveButtonClickListener {
            val picked = picker.hour * 60 + picker.minute
            if (isStart) {
                if (!isValidTimeRange(picked, endMinutes)) {
                    AppToast.warn(this, "开始时间需要早于结束时间")
                    return@addOnPositiveButtonClickListener
                }
                startMinutes = picked
            } else {
                if (!isValidTimeRange(startMinutes, picked)) {
                    AppToast.warn(this, "结束时间需要晚于开始时间")
                    return@addOnPositiveButtonClickListener
                }
                endMinutes = picked
            }
            updateTimeLabels()
            markConditionsChanged()
        }
        picker.show(supportFragmentManager, if (isStart) "classroom_start_time" else "classroom_end_time")
    }

    /** 周次 + 星期 → 具体日期：优先用教务日期表，失败时用学期起始日推算。 */
    private fun resolveQueryDate(): String? =
        dateForWeekDay(selectedWeek, selectedWeekday, semesterDates)
            ?: dateForWeekLocal(selectedWeek, selectedWeekday, semester?.startDate ?: 0L)

    private fun updateQueryDateLabel() {
        if (queryMode != ClassroomQueryMode.BY_TIME) return
        val date = resolveQueryDate()
        tvQueryDate.text = if (date != null) {
            "查询日期：$date（第${selectedWeek}周 ${weekdayLabel(selectedWeekday)}）"
        } else {
            "学期日期未初始化，暂时无法按时间段查询，请先刷新课表"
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
                    updateQueryDateLabel()
                    markConditionsChanged()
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
                    if (queryMode == ClassroomQueryMode.BY_TIME) {
                        // 按时间段模式下切换节次只影响默认时间，不覆盖用户已选时间
                        updateTimeLabels()
                    }
                    markConditionsChanged()
                }
            )
        }
    }

    // ── 查询 ─────────────────────────────────────────────────

    private val preferences by lazy { getSharedPreferences("room_preferences", MODE_PRIVATE) }
    private val gson = com.google.gson.Gson()
    private var minimumSeats = 0
    private var roomType = ""
    private var resultStamp = ""
    private var shortcut: RoomShortcut? = null

    private fun shortcuts() {
        val row = findViewById<LinearLayout>(R.id.room_shortcuts)
        row.removeAllViews()
        RoomShortcut.values().forEach { option ->
            row.addView(createAppChip(option.label, false) { applyShortcut(option) })
        }
        row.addView(createAppChip("常用教学楼", false) { favorites(true) })
        row.addView(createAppChip("收藏教室", false) { favorites(false) })
        row.addView(createAppChip("上次条件", false) { restoreRequest() })
    }

    private fun applyShortcut(option: RoomShortcut) {
        val today = java.time.LocalDate.now()
        val date = if (option == RoomShortcut.MORNING) today.plusDays(1) else today
        val range = option.range(nowMinutes())
        if (range == null) {
            AppToast.warn(this, "该时段已结束或跨过午夜，请选择明天或手动分段")
            return
        }
        val day = date.dayOfWeek.value
        val week = (1..(semester?.totalWeeks ?: 0)).firstOrNull {
            (dateForWeekDay(it, day, semesterDates) ?: dateForWeekLocal(it, day, semester?.startDate ?: 0L)) == date.toString()
        }
        if (week == null) {
            AppToast.warn(this, "校历缺失或 $date 不在当前学期，请检查课表日期")
            return
        }
        switchQueryMode(ClassroomQueryMode.BY_TIME)
        selectedWeek = week
        selectedWeekday = day
        startMinutes = range.first
        endMinutes = range.last
        updateFields()
        shortcut = option
    }

    private fun updateFields() {
        tvWeekValue.text = "第${selectedWeek}周"
        tvBuildingValue.text = selectedBuilding?.name ?: "全部教学楼"
        renderWeekdayChips()
        renderPeriodChips()
        updateTimeLabels()
        updateQueryDateLabel()
        markConditionsChanged()
    }

    private fun restoreRequest() {
        val saved = preferences.getString("last_${semester?.id}", null)
        if (saved == null) {
            AppToast.warn(this, "本学期还没有查询记录")
            return
        }
        val data = org.json.JSONObject(saved)
        val code = data.getString("building")
        selectedBuilding = buildings.find { it.code == code }
        etClassroomKeyword.setText(data.getString("keyword"))
        val relative = RoomShortcut.values().find { it.name == data.optString("relative") }
        if (relative != null) {
            updateFields()
            applyShortcut(relative)
        } else {
            switchQueryMode(ClassroomQueryMode.valueOf(data.getString("mode")))
            selectedWeek = data.getInt("week").coerceIn(1, maxOf(1, semester?.totalWeeks ?: 1))
            selectedWeekday = data.getInt("day")
            selectedBlockIndex = data.getInt("block").coerceIn(periodBlocks.indices)
            startMinutes = data.getInt("start")
            endMinutes = data.getInt("end")
            updateFields()
        }
    }

    private fun remember(request: QueryRequest) {
        preferences.edit().putString("last_${semester?.id}", org.json.JSONObject().apply {
            put("relative", shortcut?.name)
            put("mode", request.mode.name)
            put("week", request.week)
            put("day", request.weekday)
            put("block", selectedBlockIndex)
            put("start", request.startMinutes)
            put("end", request.endMinutes)
            put("building", request.buildingCode)
            put("keyword", request.keyword)
        }.toString()).apply()
    }

    private fun favorites(building: Boolean) {
        val key = if (building) "buildings" else "rooms"
        val saved = preferences.getStringSet(key, emptySet()).orEmpty().sorted()
        val selected = selectedBuilding?.name
        val actions = saved.toMutableList()
        if (building && !selected.isNullOrBlank()) actions.add(if (selected in saved) "移除 $selected" else "收藏 $selected")
        if (actions.isEmpty()) {
            AppToast.warn(this, if (building) "请先选择教学楼再添加常用" else "点击查询结果中的教室即可收藏")
            return
        }
        StyledDialog.Builder(this).title(if (building) "常用教学楼" else "收藏教室").items(actions) { i ->
            if (i >= saved.size && selected != null) toggle(key, selected)
            else {
                val value = saved[i]
                selectedBuilding = if (building) buildings.firstOrNull { it.name == value } else null
                if (building && selectedBuilding == null) AppToast.warn(this, "教学楼目录暂无此项")
                etClassroomKeyword.setText(if (building) "" else value)
                updateFields()
            }
        }.show()
    }

    private fun toggle(key: String, value: String) {
        val saved = preferences.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        if (!saved.add(value)) saved.remove(value)
        preferences.edit().putStringSet(key, saved).apply()
    }

    private fun roomDetail(room: Classroom) {
        val name = room.name?.takeIf { it.isNotBlank() } ?: room.code ?: return
        val saved = name in preferences.getStringSet("rooms", emptySet()).orEmpty()
        val key = "note_${room.id ?: name}"
        val note = EditText(this).apply {
            hint = "个人备注，如插座位置"
            setText(preferences.getString(key, ""))
        }
        val details = DialogDetails(this).apply {
            section("教室信息", "教学楼" to room.buildingName, "类型" to room.typeName,
                "容量" to room.seats?.let { "$it 座" }, "说明" to room.remark)
            section("查询信息", "时段" to lastRequest?.fullSlotLabel, "数据" to resultStamp)
            heading("个人备注")
            addView(note)
        }
        StyledDialog.Builder(this).title(name).view(details)
            .negativeButton(if (saved) "取消收藏" else "收藏教室") { toggle("rooms", name) }
            .positiveButton("保存备注") { preferences.edit().putString(key, note.text.toString()).apply() }.show()
    }

    private fun filters() {
        val types = rooms.mapNotNull { it.typeName?.trim()?.takeIf(String::isNotBlank) }.distinct()
        val sizes = listOf(0, 30, 50, 80, 100, 150)
        StyledDialog.Builder(this).title("至少多少座位 · 仅已加载结果")
            .items(sizes.map { if (it == 0) "不限容量" else "$it 座" }) { size ->
                StyledDialog.Builder(this).title("教室类型").items(listOf("不限类型") + types) { type ->
                    minimumSeats = sizes[size]
                    roomType = types.getOrNull(type - 1).orEmpty()
                    renderResults(false)
                }.show()
            }.show()
    }


    private fun query() {
        if (querying || loadingMore) return
        val semester = semester
        if (!JwxtAuthManager.isBound() || semester == null) {
            showBindPrompt()
            return
        }
        val block = periodBlocks.getOrElse(selectedBlockIndex) { DEFAULT_PERIOD_BLOCKS.first() }
        val keyword = etClassroomKeyword.text?.toString()?.trim().orEmpty()
        val buildingLabel = selectedBuilding?.name?.trim().takeUnless { it.isNullOrEmpty() } ?: "全部教学楼"

        var date = resolveQueryDate().orEmpty()
        if (queryMode == ClassroomQueryMode.BY_TIME) {
            if (!isValidTimeRange(startMinutes, endMinutes)) {
                AppToast.warn(this, "结束时间需要晚于开始时间")
                return
            }
            val resolved = resolveQueryDate()
            if (resolved.isNullOrEmpty()) {
                AppToast.warn(this, "学期日期未初始化，暂时无法按时间段查询，请先刷新课表")
                return
            }
            date = resolved
        }

        val request = QueryRequest(
            mode = queryMode,
            week = selectedWeek,
            weekday = selectedWeekday,
            blockLabel = block.label,
            periodMask = periodMaskOf(block.start, block.end),
            date = date,
            startMinutes = startMinutes,
            endMinutes = endMinutes,
            buildingCode = selectedBuilding?.code.orEmpty(),
            buildingLabel = buildingLabel,
            keyword = keyword
        )
        remember(request)
        val account = JwxtAuthManager.getBoundUsername()
        val signature = listOf(account, CAMPUS_ID, semester.id, yearTerm, request.mode, request.date,
            request.week, request.weekday, request.slotLabel, request.buildingCode, request.keyword)
        val cacheKey = java.util.UUID.nameUUIDFromBytes(signature.joinToString("\u0000").toByteArray()).toString()
        val stamp = preferences.getLong("stamp", 0L)
        val matching = preferences.getString("key", "") == cacheKey
        val cached = if (matching) runCatching {
            gson.fromJson(preferences.getString("cache", null), Array<Classroom>::class.java)?.toList()
        }.getOrNull() else null
        fun timestamp(ms: Long) = android.text.format.DateFormat.format("MM-dd HH:mm", ms)
        fun useCache(reason: String) {
            rooms.clear()
            rooms.addAll(cached.orEmpty())
            lastRequest = request
            currentPage = 1
            totalCount = preferences.getInt("total", rooms.size)
            totalPage = preferences.getInt("pages", 1)
            resultStamp = "$reason · ${timestamp(stamp)}"
            renderResults(false)
        }
        val previous = lastRequest
        lastRequest = request
        updateStaleHint(show = false)
        val generation = ++queryGeneration
        if (!cached.isNullOrEmpty() && System.currentTimeMillis() - stamp in 0L..180000L && previous != request) {
            useCache("缓存")
            return
        }
        querying = true
        hideKeyboard()
        val loadingText = when (request.mode) {
            ClassroomQueryMode.BY_PERIOD ->
                "正在查询第${request.week}周 ${weekdayLabel(request.weekday)} ${request.blockLabel}的空闲教室…"
            ClassroomQueryMode.BY_TIME ->
                "正在查询 ${request.date} ${timeRangeLabel(request.startMinutes, request.endMinutes)} 的空闲教室…"
        }
        showStatus(loadingText, loading = true)

        lifecycleScope.launch {
            val result = JwxtAuthManager.doWithAuth { client -> fetch(client, request, page = 1) }
            if (isFinishing || isDestroyed || generation != queryGeneration) return@launch
            querying = false
            if (account != JwxtAuthManager.getBoundUsername()) return@launch
            result.onSuccess { outcome ->
                val time = System.currentTimeMillis()
                resultStamp = "查询于 ${timestamp(time)}"
                preferences.edit().putLong("stamp", time).putString("key", cacheKey)
                    .putString("cache", gson.toJson(outcome.free.items.toTypedArray()))
                    .putInt("total", outcome.free.totalResult).putInt("pages", outcome.free.totalPage).apply()
                rooms.clear()
                rooms.addAll(outcome.free.items)
                applyPaged(outcome.free)
                if (rooms.isEmpty()) {
                    renderEmpty(outcome)
                } else {
                    renderResults(animate = true)
                }
            }.onFailure { error ->
                AppToast.error(this@ClassroomQueryActivity, error.message ?: "查询失败")
                if (!cached.isNullOrEmpty()) {
                    useCache("更新失败，仅供参考 · 历史结果")
                    btnLoadMore.isVisible = false
                    return@onFailure
                }
                lastRequest = previous
                if (rooms.isNotEmpty() && previous != null) {
                    renderResults(false)
                    tvResultHint.text = "更新失败 · 仍显示上次查询\n${tvResultHint.text}"
                    updateStaleHint(true)
                    return@onFailure
                }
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

    /**
     * 执行一次查询。查教室时如果空闲结果为空，再查一次教室目录，
     * 用于区分「教室存在但该时段被占用」和「教室名不存在」。
     */
    private fun fetch(client: JwxtClient, request: QueryRequest, page: Int): QueryOutcome {
        val year = yearTerm!!.first
        val term = yearTerm!!.second
        val free = when (request.mode) {
            ClassroomQueryMode.BY_PERIOD -> client.classrooms().searchFree(
                year, term, CAMPUS_ID,
                request.week, request.weekday.toString(), request.periodMask,
                request.buildingCode, request.keyword, PageQuery(page, PAGE_SIZE)
            )
            ClassroomQueryMode.BY_TIME -> client.classrooms().searchFreeByTime(
                year, term, CAMPUS_ID,
                request.date, formatMinutes(request.startMinutes), formatMinutes(request.endMinutes),
                request.buildingCode, request.keyword, PageQuery(page, PAGE_SIZE)
            )
        }
        val directoryMatches = if (page == 1 && free.items.isEmpty() && request.keyword.isNotEmpty()) {
            runCatching {
                client.classrooms().search(
                    year, term, CAMPUS_ID,
                    request.keyword, request.buildingCode, PageQuery(1, 20)
                )
            }.getOrNull()?.let { maxOf(it.items.size, it.totalResult) }
        } else {
            null
        }
        return QueryOutcome(free, directoryMatches)
    }

    private fun loadMore() {
        if (loadingMore || querying || tvStaleHint.isVisible) return
        if (rooms.isEmpty() || currentPage >= totalPage || rooms.size >= MAX_LOADED_ROOMS) return
        val request = lastRequest ?: return
        val generation = queryGeneration
        loadingMore = true
        btnLoadMore.isEnabled = false
        btnLoadMore.text = "加载中…"

        lifecycleScope.launch {
            val result = JwxtAuthManager.doWithAuth { client -> fetch(client, request, page = currentPage + 1) }
            if (isFinishing || isDestroyed || generation != queryGeneration) return@launch
            loadingMore = false
            btnLoadMore.isEnabled = true
            result.onSuccess { outcome ->
                rooms.addAll(outcome.free.items)
                applyPaged(outcome.free)
                renderResults(false)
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
        val request = lastRequest ?: return
        hideStatus()
        val filtered = rooms.filter {
            (minimumSeats == 0 || (it.seats.toIntOrNull() ?: 0) >= minimumSeats) &&
                (roomType.isEmpty() || it.typeName?.trim() == roomType)
        }
        adapter.submit(filtered)
        tvResultHeader.isVisible = true
        tvResultHeader.text = resultHeaderText(
            request.week, request.weekday, request.slotLabel,
            request.buildingLabel, totalCount,
            request.keyword.takeIf { it.isNotEmpty() }
        )
        tvResultHint.text = buildString {
            append("${request.date} · $resultStamp\n")
            append("教务共 $totalCount 间 · 已加载 ${rooms.size} · 匹配 ${filtered.size}\n")
            append("筛选已加载结果 › ${if (minimumSeats == 0) "不限容量" else "$minimumSeats 座起"} · ${roomType.ifEmpty { "不限类型" }}\n")
            append("仅代表教务未排课，现场可能临时占用")
        }
        tvResultHint.setOnClickListener { filters() }
        tvResultHint.isVisible = true
        renderFooter()
        if (animate && Motion.enabled()) {
            recycler.post { Motion.staggerRecycler(recycler) }
        }
    }

    private fun renderEmpty(outcome: QueryOutcome) {
        val request = lastRequest ?: return
        adapter.submit(emptyList())
        tvResultHeader.isVisible = false
        tvResultHint.isVisible = false
        btnLoadMore.isVisible = false
        tvResultFooter.isVisible = false
        val text = if (request.keyword.isNotEmpty()) {
            if (outcome.directoryMatches == null) "目录查询失败，无法确认该教室是否存在，请重试" else classroomEmptyMessage(
                keyword = request.keyword,
                slotLabel = request.fullSlotLabel,
                matchedRooms = outcome.directoryMatches
            )
        } else {
            noFreeRoomMessage(request.fullSlotLabel)
        }
        showStatus(
            text = text,
            loading = false,
            iconRes = R.drawable.ic_mtrl_meeting_room,
            actionText = "重新查询",
            action = { query() }
        )
    }

    /**
     * 条件变更提示：已有结果、但当前筛选条件与上次查询不一致时，
     * 结果列表淡出并在上方提示「点查询刷新」，避免把旧结果误当新条件的结果。
     */
    private fun markConditionsChanged(resetTime: Boolean = true) {
        if (resetTime) shortcut = null
        if (querying || loadingMore) {
            queryGeneration++
            querying = false
            loadingMore = false
            rooms.clear()
            lastRequest = null
            adapter.submit(emptyList())
            showQueryGuidance()
        }
        val request = lastRequest ?: return
        if (rooms.isEmpty()) {
            updateStaleHint(show = false)
            return
        }
        val block = periodBlocks.getOrElse(selectedBlockIndex) { DEFAULT_PERIOD_BLOCKS.first() }
        val keyword = etClassroomKeyword.text?.toString()?.trim().orEmpty()
        val changed = request.mode != queryMode ||
                request.week != selectedWeek ||
                request.weekday != selectedWeekday ||
                request.buildingCode != selectedBuilding?.code.orEmpty() ||
                request.keyword != keyword ||
                if (request.mode == ClassroomQueryMode.BY_PERIOD) {
                    request.blockLabel != block.label
                } else {
                    request.startMinutes != startMinutes || request.endMinutes != endMinutes
                }
        updateStaleHint(show = changed)
    }

    private fun updateStaleHint(show: Boolean) {
        tvStaleHint.isVisible = show
        recycler.alpha = if (show) 0.55f else 1f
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
        val allLoaded = rooms.isNotEmpty() && currentPage >= totalPage
        tvResultFooter.isVisible = allLoaded
        if (allLoaded) tvResultFooter.text = allLoadedText(rooms.size)
    }

    // ── 状态 ─────────────────────────────────────────────────

    /**
     * 进入页面后的引导：告诉用户先选条件、再点查询。
     *
     * 只在「还没查过」时显示（[lastRequest] 为空），避免覆盖用户已有结果。
     */
    private fun showQueryGuidance() {
        if (lastRequest != null) return
        tvResultHeader.isVisible = false
        tvResultHint.isVisible = false
        tvStaleHint.isVisible = false
        tvResultFooter.isVisible = false
        btnLoadMore.isVisible = false
        showStatus(
            text = "选好周次 / 星期 / 节次（或时间段）后，点「查询空闲教室」查看空闲教室",
            loading = false,
            iconRes = R.drawable.ic_mtrl_meeting_room
        )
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

    /** "HH:mm" → 分钟；解析失败返回 null（教务时间表里个别节次可能为空）。 */
    private fun parseHM(text: String?): Int? {
        val value = text?.trim().orEmpty()
        if (value.length < 4 || !value.contains(":")) return null
        val hour = value.substringBefore(":").toIntOrNull() ?: return null
        val minute = value.substringAfter(":").take(2).toIntOrNull() ?: return null
        return if (hour in 0..23 && minute in 0..59) hour * 60 + minute else null
    }

    private companion object {
        /** 校区号：主校区（docs/api.md §1.5） */
        const val CAMPUS_ID = "1"

        /** 每页条数：教务单页上限 100 */
        const val PAGE_SIZE = 100

        /** 最多加载条数：空闲教室可能上千间，滚动容器 + RecyclerView 全量渲染会卡，超过后引导用教学楼筛选 */
        const val MAX_LOADED_ROOMS = 300

        const val DAY_MILLIS = 24 * 60 * 60 * 1000L
    }
}
