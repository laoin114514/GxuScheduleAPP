package com.cherry.wakeupschedule

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import androidx.core.view.WindowCompat
import androidx.core.view.doOnNextLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.model.SemesterEntity
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.service.SemesterManager
import com.cherry.wakeupschedule.service.toJwxtYearTerm
import com.cherry.wakeupschedule.ui.browser.InAppBrowser
import com.cherry.wakeupschedule.ui.component.PageStatusController
import com.cherry.wakeupschedule.ui.component.SemesterExpandPicker
import com.cherry.wakeupschedule.ui.component.themeColor
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.screen.online.OnlineLearningAdapter
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.gxu.jwxt.model.OnlineLearningAddress
import com.gxu.jwxt.model.PageQuery
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 线上上课页（只读查询）。
 *
 * - 学期选择：浮层下拉（[SemesterExpandPicker]），默认 [SemesterManager.getCurrent]，
 *   切换学期后立即重新查询；只筛选本页，不改课表的当前学期
 * - 查询：`client.onlineLearning().addresses(year, term, PageQuery(1, 200))`，只读不落库
 *   （教务数据本身随时会变，缓存意义不大）
 * - 列表：课程名 / 教师 / 节次 / 学分 / 线上地址 / QQ 群号；地址是 http(s) 时点开内置浏览器，
 *   否则点击或长按复制；QQ 群号点击/长按复制
 * - 状态：加载中 / 空态 / 失败重试 / 内容四态 + 未绑定引导，与考试安排页一致
 */
class OnlineLearningActivity : BaseActivity() {

    private lateinit var adapter: OnlineLearningAdapter
    private lateinit var picker: SemesterExpandPicker

    private lateinit var recycler: RecyclerView
    private lateinit var status: PageStatusController
    private lateinit var btnQuery: View

    /** 页内选中的学期 id；只用于本页筛选 */
    private var selectedSemesterId = 0L

    /** 学期已加载成功（用于从绑定页返回后补加载） */
    private var semestersLoaded = false

    /** 当前已落位的线上上课数据：查询失败时保留，避免把已有内容清空 */
    private var currentItems: List<OnlineLearningAddress> = emptyList()

    /** 查询世代号：学期切换 / 重复查询时丢弃旧结果，避免旧学期数据盖掉新学期 */
    private var queryGeneration = 0

    /** 列表入场是否已播过：转屏/返回不重播（随实例状态保存） */
    private var listEntrancePlayed = false

    /** 列表数据替换的世代号：延迟入场只在世代未变时生效 */
    private var listRevealGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        listEntrancePlayed = savedInstanceState?.getBoolean(KEY_LIST_ENTRANCE_PLAYED) ?: false
        selectedSemesterId = savedInstanceState?.getLong(KEY_SELECTED_SEMESTER_ID) ?: 0L
        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_online_learning)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setupPageHeader(findViewById(R.id.toolbar), "线上上课")

        recycler = findViewById(R.id.rv_online_learning)
        btnQuery = findViewById(R.id.btn_query)
        val loadingIndicator = findViewById<CircularProgressIndicator>(R.id.pb_loading)
        loadingIndicator.isIndeterminate = true
        loadingIndicator.setIndicatorColor(themeColor(com.google.android.material.R.attr.colorPrimary))

        // 与成绩查询页 / 考试安排页共用同一份状态层实现
        status = PageStatusController(
            container = findViewById(R.id.ll_status),
            textView = findViewById(R.id.tv_status),
            loadingView = loadingIndicator,
            iconView = findViewById(R.id.iv_status_icon),
            actionView = findViewById(R.id.tv_status_action),
            listView = recycler,
            onLoadingChanged = { loading -> btnQuery.isEnabled = !loading },
            loadingDimView = btnQuery
        )

        adapter = OnlineLearningAdapter(
            onAddressClick = { address -> onAddressClick(address) },
            onCopyText = { text -> copyToClipboard(text) }
        )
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
        btnQuery.setOnClickListener { queryAddresses() }

        loadSemesters()
    }

    override fun onResume() {
        super.onResume()
        // 从教务绑定页返回：绑定成功后学期才生成，此时补加载并自动查询
        if (!semestersLoaded && SemesterManager.getAll().isNotEmpty()) loadSemesters()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LIST_ENTRANCE_PLAYED, listEntrancePlayed)
        outState.putLong(KEY_SELECTED_SEMESTER_ID, selectedSemesterId)
    }

    // ── 学期 ──────────────────────────────────────────────

    private fun loadSemesters() {
        val semesters = SemesterManager.getAll()
        if (semesters.isEmpty()) {
            picker.submit(emptyList(), emptyMap(), 0L)
            adapter.submit(emptyList())
            currentItems = emptyList()
            val bound = JwxtAuthManager.isBound()
            // 未绑定引导：先去绑定教务，绑定成功后会自动生成学期
            showStatus(
                if (bound) "学期列表为空，请重新绑定教务账号以初始化学期"
                else "请先绑定教务账号，绑定后会自动生成学期",
                loading = false,
                iconRes = R.drawable.ic_mtrl_info,
                actionText = "去绑定教务",
                action = { startActivity(Intent(this, BindJwxtActivity::class.java)) }
            )
            return
        }

        semestersLoaded = true
        // 初始选中：上次选的 → 全局当前学期 → 第一个（与考试安排页同一套规则）
        val selected = selectedSemesterId
            .takeIf { id -> semesters.any { it.id == id } }
            ?: SemesterManager.getCurrent()?.id
            ?: semesters.first().id
        selectedSemesterId = selected
        picker.submit(semesters, emptyMap(), selected)
        queryAddresses()
    }

    private fun onSemesterSelected(semester: SemesterEntity) {
        selectedSemesterId = semester.id
        // 切换学期后旧数据不再属于当前学期：立即清空，查询失败时不会展示上学期的数据
        currentItems = emptyList()
        adapter.submit(emptyList())
        queryAddresses()
    }

    private fun currentSemester(): SemesterEntity? =
        SemesterManager.getAll().firstOrNull { it.id == selectedSemesterId }

    // ── 查询 ──────────────────────────────────────────────

    private fun queryAddresses() {
        val semester = currentSemester()
        if (semester == null) {
            AppToast.warn(this, "请先选择学期")
            return
        }
        if (!JwxtAuthManager.isBound()) {
            showStatus(
                "请先绑定教务账号，绑定后即可查询线上上课地址",
                loading = false,
                iconRes = R.drawable.ic_mtrl_info,
                actionText = "去绑定教务",
                action = { startActivity(Intent(this, BindJwxtActivity::class.java)) }
            )
            return
        }

        picker.collapse()
        val generation = ++queryGeneration
        showStatus("正在从教务获取线上上课地址…", loading = true)

        lifecycleScope.launch {
            val (year, term) = semester.toJwxtYearTerm()
            val result = JwxtAuthManager.doWithAuth { client ->
                client.onlineLearning().addresses(year, term, PageQuery(1, PAGE_SIZE)).items
            }
            if (isFinishing || isDestroyed) return@launch
            // 查询期间用户又切了学期 / 重新查询：本次结果作废，等新的查询落位
            if (generation != queryGeneration) return@launch

            result.onSuccess { items ->
                currentItems = items
                // 状态层（loading）正显示时：结果落位后等它淡出再播列表入场
                val statusWasShowing = status.isShowing
                submitItems(
                    items = items,
                    animateIn = !listEntrancePlayed || statusWasShowing,
                    startDelay = if (statusWasShowing) Motion.SHORT else 0L
                )
                if (items.isEmpty()) {
                    showStatus(
                        "该学期暂无线上上课地址，可在教务系统「网上上课地址」登记后重新查询",
                        loading = false,
                        iconRes = R.drawable.ic_mtrl_link,
                        actionText = "重新查询",
                        action = { queryAddresses() }
                    )
                } else {
                    hideStatus()
                }
            }.onFailure { error ->
                // 失败原因走浮层提示（CaptchaRequiredException 等已带友好文案）
                AppToast.error(this@OnlineLearningActivity, error.message ?: "查询失败")
                if (currentItems.isEmpty()) {
                    showStatus(
                        "获取线上上课地址失败：${error.message ?: "网络异常"}",
                        loading = false,
                        iconRes = R.drawable.ic_mtrl_error_outline,
                        actionText = "重试",
                        action = { queryAddresses() }
                    )
                } else {
                    // 已有数据：保留列表，只收起 loading 遮罩
                    hideStatus()
                }
            }
        }
    }

    // ── 地址打开 / 复制 ───────────────────────────────────

    /** 地址点击：http(s) 走内置浏览器；其余（教室、平台名称等）没有可打开的目标，直接复制 */
    private fun onAddressClick(address: String) {
        val target = address.trim()
        if (target.isEmpty()) return
        if (target.startsWith("http://", ignoreCase = true) ||
            target.startsWith("https://", ignoreCase = true)
        ) {
            if (InAppBrowser.open(this, target, "线上上课")) return
        }
        copyToClipboard(target)
    }

    /** 复制到剪贴板并轻提示；地址与 QQ 群号共用 */
    private fun copyToClipboard(text: String) {
        val target = text.trim()
        if (target.isEmpty()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("线上上课", target))
        AppToast.success(this, "已复制")
    }

    // ── 渲染 ──────────────────────────────────────────────

    /**
     * 列表数据落位。
     *
     * - 首次数据到达 / loading 收起后：等本次 notifyDataSetChanged 完成布局，再对可见项错峰入场；
     * - 已有内容刷新失败后重渲染：只换数据，不重播入场。
     */
    private fun submitItems(
        items: List<OnlineLearningAddress>,
        animateIn: Boolean,
        startDelay: Long
    ) {
        val generation = ++listRevealGeneration
        // 先停掉可能还在跑的动画，避免它的 alpha 覆盖下面设置的目标透明度
        recycler.animate().cancel()
        adapter.submit(items)
        if (!animateIn || items.isEmpty() || !Motion.enabled()) {
            recycler.alpha = 1f
            return
        }
        listEntrancePlayed = true
        // 入场前先把列表隐藏：状态层淡出期间不会先露出"已经铺满"的静态列表
        recycler.alpha = 0f
        // notifyDataSetChanged 之后直接 post 可能早于布局，等 RecyclerView 完成本次布局再错峰
        recycler.doOnNextLayout {
            if (generation != listRevealGeneration) return@doOnNextLayout
            val reveal = Runnable {
                if (generation != listRevealGeneration || isFinishing || isDestroyed) return@Runnable
                recycler.alpha = 1f
                val children = (0 until recycler.childCount).mapNotNull { recycler.getChildAt(it) }
                if (children.isEmpty()) return@Runnable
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

    // ── 状态 / 工具 ───────────────────────────────────────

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
        /** 线上上课地址按课程返回，一学期 200 条足够（教务上限 500） */
        private const val PAGE_SIZE = 200

        /** 列表入场是否已播过的实例状态 key */
        private const val KEY_LIST_ENTRANCE_PLAYED = "online_list_entrance_played"

        /** 页内选中学期的实例状态 key */
        private const val KEY_SELECTED_SEMESTER_ID = "online_selected_semester_id"
    }
}
