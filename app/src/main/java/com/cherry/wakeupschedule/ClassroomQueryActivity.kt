package com.cherry.wakeupschedule

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.service.SemesterManager
import com.cherry.wakeupschedule.service.toJwxtYearTerm
import com.cherry.wakeupschedule.ui.component.PageStatusController
import com.cherry.wakeupschedule.ui.component.createAppChip
import com.cherry.wakeupschedule.ui.component.themeColor
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.screen.classroom.ClassroomAdapter
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.gxu.jwxt.model.CampusBuilding
import com.gxu.jwxt.model.Classroom
import com.gxu.jwxt.model.PageQuery
import com.gxu.jwxt.model.PagedResult
import com.gxu.jwxt.model.Term
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.roundToInt

/** 空闲教室查询的一个节次档位；[start]/[end] 为空串表示不限定节次（对应教务 qssj/jssj）。 */
private data class ClassroomPeriodOption(
    val label: String,
    val start: String,
    val end: String
)

/**
 * 空闲教室查询页（工具页「教室查询」的落地页）。
 *
 * - 顶部「当前周信息」：进入页面异步查询 [com.gxu.jwxt.model.CurrentWeekInfo]，失败/未绑定直接隐藏，
 *   不阻塞主查询；
 * - 查询条件：节次 chips（全部 / 1-2 … 11-12，选中即换算 qssj/jssj）、教学楼 chips
 *   （来自 `periodOptions()` 的 buildings，首项「全部教学楼」→ lh 为空串）、教室名关键字；
 * - 查询：走 [JwxtAuthManager.doWithAuth] 调 `client.classrooms().search(...)`，year/term 取当前学期，
 *   校区固定 `"1"`；首次查询重置列表，之后「加载更多」按页 append；
 * - 列表：教室名 / 教学楼 / 类型 / 座位数 / 可借用徽标；页脚展示「共 N 间」与「加载更多」；
 * - 状态：加载 / 空 / 失败 / 列表四态统一交给 [PageStatusController]（与考试安排、成绩查询同一份实现）；
 *   未绑定教务时展示「请先绑定教务账号」+「去绑定教务」。
 *
 * 接口不确定性：docs/api.md §7 只给出 qssj/jssj 参数名与语义描述，未用真实账号验证筛选效果。
 * 若服务端忽略这两个参数，页面行为退化为「全部教室 + 教室名/教学楼筛选」，其余交互不变。
 */
class ClassroomQueryActivity : BaseActivity() {

    private lateinit var adapter: ClassroomAdapter
    private lateinit var status: PageStatusController

    private lateinit var recycler: RecyclerView
    private lateinit var btnQuery: View
    private lateinit var periodChipRow: LinearLayout
    private lateinit var buildingChipRow: LinearLayout
    private lateinit var keywordInput: EditText
    private lateinit var currentWeekText: TextView
    private lateinit var listHeader: TextView
    private lateinit var footer: View
    private lateinit var totalText: TextView
    private lateinit var loadMoreButton: TextView

    /** 当前选中的节次档位下标（[PERIOD_OPTIONS]） */
    private var selectedPeriod = 0

    /** 当前选中的教学楼 lh；空串 = 全部教学楼 */
    private var selectedBuildingCode = ""

    /** 教学楼下拉项（不含「全部教学楼」，那一项在 chips 里固定第一） */
    private var buildings: List<CampusBuilding> = emptyList()

    /** 已加载的教室（分页 append 的累积结果） */
    private val items = mutableListOf<Classroom>()

    /** 首页查询进行中（PageStatusController 的 loading 回调会同步维护它） */
    private var querying = false

    /** 「加载更多」进行中（不占用状态层，列表保持可见） */
    private var loadingMore = false

    private var currentPage = 0
    private var totalPage = 0
    private var totalCount = 0

    /** 已绑定分支是否已初始化（从绑定页返回后据此补一次自动查询） */
    private var authReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_classroom_query)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setupPageHeader(findViewById(R.id.toolbar), "空闲教室")

        recycler = findViewById(R.id.rv_classrooms)
        btnQuery = findViewById(R.id.btn_query)
        periodChipRow = findViewById(R.id.ll_period_chips)
        buildingChipRow = findViewById(R.id.ll_building_chips)
        keywordInput = findViewById(R.id.et_keyword)
        currentWeekText = findViewById(R.id.tv_current_week)
        listHeader = findViewById(R.id.tv_list_header)
        footer = findViewById(R.id.ll_footer)
        totalText = findViewById(R.id.tv_total)
        loadMoreButton = findViewById(R.id.tv_load_more)

        val loadingIndicator = findViewById<CircularProgressIndicator>(R.id.pb_loading)
        loadingIndicator.isIndeterminate = true
        loadingIndicator.setIndicatorColor(themeColor(com.google.android.material.R.attr.colorPrimary))
        // 与成绩查询 / 考试安排共用同一份状态层实现：loading 时整块盖住列表
        status = PageStatusController(
            container = findViewById(R.id.ll_status),
            textView = findViewById(R.id.tv_status),
            loadingView = loadingIndicator,
            iconView = findViewById(R.id.iv_status_icon),
            actionView = findViewById(R.id.tv_status_action),
            listView = recycler,
            onLoadingChanged = { loading ->
                querying = loading
                btnQuery.isEnabled = !loading
            },
            loadingDimView = btnQuery
        )

        adapter = ClassroomAdapter()
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        btnQuery.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(themeColor(com.google.android.material.R.attr.colorPrimary))
        }
        btnQuery.setOnClickListener { startQuery() }

        // 键盘「搜索」键直接查询，不用先收起键盘再点按钮
        keywordInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                startQuery()
                true
            } else {
                false
            }
        }
        loadMoreButton.setOnClickListener { loadMore() }

        buildPeriodChips()
        buildBuildingChips()

        if (JwxtAuthManager.isBound()) {
            authReady = true
            updateCurrentWeekText()
            loadBuildings()
            // 已绑定：打开页面自动查询一次（默认全部节次 + 全部教学楼）
            startQuery()
        } else {
            showBindPrompt()
        }
    }

    override fun onResume() {
        super.onResume()
        // 跨天返回时刷新当前周；未绑定返回时只做绑定后的补初始化
        updateCurrentWeekText()
        // 从「绑定教务」页返回且绑定成功：补一次初始化 + 自动查询
        if (!authReady && JwxtAuthManager.isBound()) {
            authReady = true
            loadBuildings()
            startQuery()
        }
    }

    // ── 查询 ──────────────────────────────────────────────

    private fun startQuery() {
        if (querying || loadingMore) return
        val yearTerm = currentYearTerm()
        if (yearTerm == null) {
            showStatus(
                text = "请先绑定教务账号，绑定后会自动生成学期",
                loading = false,
                iconRes = R.drawable.ic_mtrl_info,
                actionText = "去绑定教务",
                action = { goBind() }
            )
            return
        }
        if (!JwxtAuthManager.isBound()) {
            showBindPrompt()
            return
        }
        hideKeyboard()
        requestPage(page = 1, append = false)
    }

    private fun loadMore() {
        if (loadingMore || querying || items.isEmpty()) return
        if (currentPage >= totalPage) return
        requestPage(page = currentPage + 1, append = true)
    }

    private fun requestPage(page: Int, append: Boolean) {
        val yearTerm = currentYearTerm() ?: return
        val (year, term) = yearTerm
        val keyword = keywordInput.text?.toString()?.trim().orEmpty()
        val buildingCode = selectedBuildingCode
        val period = PERIOD_OPTIONS.getOrElse(selectedPeriod) { PERIOD_OPTIONS.first() }

        if (append) {
            loadingMore = true
            updateLoadMoreState()
        } else {
            items.clear()
            adapter.submit(emptyList())
            footer.visibility = View.GONE
            showStatus("正在从教务获取空闲教室…", loading = true)
        }

        lifecycleScope.launch {
            val result = JwxtAuthManager.doWithAuth { client ->
                client.classrooms().search(
                    year,
                    term,
                    CAMPUS_ID,
                    keyword,
                    buildingCode,
                    period.start,
                    period.end,
                    PageQuery(page, PAGE_SIZE)
                )
            }
            if (isFinishing || isDestroyed) return@launch
            if (append) loadingMore = false
            result.onSuccess { paged -> handlePage(paged, append, page) }
                .onFailure { error -> handleFailure(error, append) }
        }
    }

    private fun handlePage(paged: PagedResult<Classroom>, append: Boolean, requestedPage: Int) {
        val pageItems = paged.items
        if (append) {
            items.addAll(pageItems)
        } else {
            items.clear()
            items.addAll(pageItems)
        }
        currentPage = paged.currentPage.takeIf { it > 0 } ?: requestedPage
        totalPage = paged.totalPage
        totalCount = paged.totalResult.takeIf { it > 0 } ?: items.size
        adapter.submit(items)
        renderResult()
    }

    private fun handleFailure(error: Throwable, append: Boolean) {
        AppToast.error(this, error.message ?: "查询失败")
        if (append) {
            // 已加载的结果保留，页脚恢复为可重试的「加载更多」
            updateLoadMoreState()
            return
        }
        items.clear()
        adapter.submit(emptyList())
        footer.visibility = View.GONE
        showStatus(
            text = "查询失败：${error.message ?: "网络异常"}",
            loading = false,
            iconRes = R.drawable.ic_mtrl_error_outline,
            actionText = "重试",
            action = { startQuery() }
        )
    }

    // ── 当前周 / 教学楼选项（辅助信息，失败不阻塞主查询） ─────

    /**
     * 当前周信息：**本地按学期起始日推算**，不再请求 `currentWeek()`。
     *
     * 教务该接口在不同调用上下文下返回的 `DQZC/DQXQ` 语义不稳定（实测出现过与真实教学周
     * 不一致的取值），而学期起始日 + 总周数在本地已有，推算结果与课表页「第 N 周」口径一致，
     * 也省一次网络请求。没有学期/日期时整行隐藏。
     */
    private fun updateCurrentWeekText() {
        val semester = SemesterManager.getCurrent()
        if (semester == null || semester.startDate <= 0L) {
            currentWeekText.visibility = View.GONE
            return
        }
        val firstWeekStart = Calendar.getInstance().apply {
            timeInMillis = semester.startDate
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffDays = ((today.timeInMillis - firstWeekStart) / DAY_MILLIS).toInt()
        if (diffDays < 0) {
            currentWeekText.visibility = View.GONE
            return
        }
        val totalWeeks = semester.totalWeeks.takeIf { it > 0 } ?: SemesterManager.getTotalWeeks()
        val week = (diffDays / 7 + 1).coerceIn(1, totalWeeks)
        val weekday = when (today.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "星期一"
            Calendar.TUESDAY -> "星期二"
            Calendar.WEDNESDAY -> "星期三"
            Calendar.THURSDAY -> "星期四"
            Calendar.FRIDAY -> "星期五"
            Calendar.SATURDAY -> "星期六"
            else -> "星期日"
        }
        currentWeekText.text = "第 $week 周 · $weekday"
        currentWeekText.visibility = View.VISIBLE
    }

    private fun loadBuildings() {
        val yearTerm = currentYearTerm() ?: return
        val (year, term) = yearTerm
        lifecycleScope.launch {
            val result = JwxtAuthManager.doWithAuth { client ->
                client.classrooms().periodOptions(year, term, CAMPUS_ID)
            }
            if (isFinishing || isDestroyed) return@launch
            result.onSuccess { options ->
                buildings = options.buildings.filter { !it.code.isNullOrBlank() }
                if (buildings.none { it.code == selectedBuildingCode }) {
                    selectedBuildingCode = ""
                }
                buildBuildingChips()
            }
            // 失败：仅保留「全部教学楼」，仍可用教室名关键字查询
        }
    }

    // ── chip 构建 ─────────────────────────────────────────

    private fun buildPeriodChips() {
        periodChipRow.removeAllViews()
        PERIOD_OPTIONS.forEachIndexed { index, option ->
            periodChipRow.addView(
                createAppChip(
                    label = option.label,
                    selected = index == selectedPeriod,
                    accent = null,
                    leadingIcon = null
                ) {
                    if (selectedPeriod != index) {
                        selectedPeriod = index
                        buildPeriodChips()
                    }
                }
            )
        }
    }

    private fun buildBuildingChips() {
        buildingChipRow.removeAllViews()
        buildingChipRow.addView(
            createAppChip(
                label = "全部教学楼",
                selected = selectedBuildingCode.isEmpty(),
                accent = null,
                leadingIcon = null
            ) {
                if (selectedBuildingCode.isNotEmpty()) {
                    selectedBuildingCode = ""
                    buildBuildingChips()
                }
            }
        )
        buildings.forEach { building ->
            val code = building.code.orEmpty()
            val label = building.name?.takeIf { it.isNotBlank() } ?: code
            buildingChipRow.addView(
                createAppChip(
                    label = label,
                    selected = selectedBuildingCode == code,
                    accent = null,
                    leadingIcon = null
                ) {
                    if (selectedBuildingCode != code) {
                        selectedBuildingCode = code
                        buildBuildingChips()
                    }
                }
            )
        }
    }

    // ── 渲染 ──────────────────────────────────────────────

    private fun renderResult() {
        if (items.isEmpty()) {
            footer.visibility = View.GONE
            showStatus(
                text = "没有符合条件的空闲教室，换个条件再试试",
                loading = false,
                iconRes = R.drawable.ic_mtrl_search
            )
            return
        }
        hideStatus()
        listHeader.text = "空闲教室"
        footer.visibility = View.VISIBLE
        totalText.text = "共 $totalCount 间"
        updateLoadMoreState()
    }

    private fun updateLoadMoreState() {
        if (items.isEmpty()) {
            loadMoreButton.visibility = View.GONE
            return
        }
        loadMoreButton.visibility = if (currentPage < totalPage) View.VISIBLE else View.GONE
        loadMoreButton.isEnabled = !loadingMore
        loadMoreButton.text = if (loadingMore) "加载中…" else "加载更多"
    }

    // ── 未绑定 / 工具 ─────────────────────────────────────

    private fun showBindPrompt() {
        currentWeekText.visibility = View.GONE
        footer.visibility = View.GONE
        items.clear()
        adapter.submit(emptyList())
        hideKeyboard()
        showStatus(
            text = "请先绑定教务账号",
            loading = false,
            iconRes = R.drawable.ic_mtrl_info,
            actionText = "去绑定教务",
            action = { goBind() }
        )
    }

    private fun goBind() {
        startActivity(Intent(this, BindJwxtActivity::class.java))
    }

    private fun currentYearTerm(): Pair<String, Term>? =
        SemesterManager.getCurrent()?.toJwxtYearTerm()

    private fun hideKeyboard() {
        keywordInput.clearFocus()
        val imm = getSystemService(InputMethodManager::class.java) ?: return
        imm.hideSoftInputFromWindow(keywordInput.windowToken, 0)
    }

    private fun showStatus(
        text: String,
        loading: Boolean,
        @androidx.annotation.DrawableRes iconRes: Int? = null,
        actionText: String? = null,
        action: (() -> Unit)? = null
    ) = status.show(text, loading, iconRes, actionText, action)

    private fun hideStatus() = status.hide()

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        /** 校区号：主校区（docs/api.md §1.5） */
        const val CAMPUS_ID = "1"

        /** 一整天的毫秒数：当前周按「距学期第一周周一」的天数推算 */
        const val DAY_MILLIS = 24 * 60 * 60 * 1000L

        /** 每页条数：与接口文档「单页 100 条」一致 */
        const val PAGE_SIZE = 100

        /** 节次档位：全部 + 两节一档；选中后换算成 qssj/jssj */
        val PERIOD_OPTIONS = listOf(
            ClassroomPeriodOption("全部", "", ""),
            ClassroomPeriodOption("1-2", "1", "2"),
            ClassroomPeriodOption("3-4", "3", "4"),
            ClassroomPeriodOption("5-6", "5", "6"),
            ClassroomPeriodOption("7-8", "7", "8"),
            ClassroomPeriodOption("9-10", "9", "10"),
            ClassroomPeriodOption("11-12", "11", "12")
        )
    }
}
