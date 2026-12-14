package com.cherry.wakeupschedule

import android.content.Intent
import android.os.Bundle
import com.cherry.wakeupschedule.ui.screen.levelexam.LevelHistory
import com.cherry.wakeupschedule.ui.component.StyledDialog
import android.view.View
import androidx.core.view.WindowCompat
import androidx.core.view.doOnNextLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.ui.component.PageStatusController
import com.cherry.wakeupschedule.ui.component.themeColor
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.screen.levelexam.LevelExamAdapter
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.gxu.jwxt.model.ExamEntry
import com.gxu.jwxt.model.PageQuery
import kotlinx.coroutines.launch

/**
 * 等级考试页（只读查询）。
 *
 * - 无学期选择：优先读取本地历史，顶部提供「重新查询」
 * - 查询：`client.profile().exams(PageQuery(1, 200))`，一次拉取全部等级考试成绩（CET-4/6 等），保存最近完整响应
 * - 列表：考试名称 / 类别 / 成绩 / 通过徽标 / 学年学期 / 准考证号 / 证书编号，
 *   空字段对应的行隐藏
 * - 状态：加载中 / 空态 / 失败重试 / 内容四态 + 未绑定引导，与考试安排页一致
 */
class LevelExamActivity : BaseActivity() {

    private lateinit var adapter: LevelExamAdapter
    private lateinit var recycler: RecyclerView
    private lateinit var status: PageStatusController
    private lateinit var btnQuery: View

    /** 当前已落位的成绩数据：查询失败时保留，避免把已有内容清空 */
    private var currentItems: List<ExamEntry> = emptyList()

    /** 查询世代号：重复查询时丢弃旧结果，避免旧结果盖掉新结果 */
    private var queryGeneration = 0

    /** 当前是否停在「未绑定」引导态（从绑定页返回后据此自动补查询） */
    private var showingUnbound = false

    /** 列表入场是否已播过：转屏/返回不重播（随实例状态保存） */
    private var listEntrancePlayed = false

    /** 列表数据替换的世代号：延迟入场只在世代未变时生效 */
    private var listRevealGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        listEntrancePlayed = savedInstanceState?.getBoolean(KEY_LIST_ENTRANCE_PLAYED) ?: false
        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_level_exam)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setupPageHeader(findViewById(R.id.toolbar), "等级考试")

        recycler = findViewById(R.id.rv_level_exams)
        btnQuery = findViewById(R.id.btn_query)
        val loadingIndicator = findViewById<CircularProgressIndicator>(R.id.pb_loading)
        loadingIndicator.isIndeterminate = true
        loadingIndicator.setIndicatorColor(themeColor(com.google.android.material.R.attr.colorPrimary))

        // 与成绩查询页 / 考试安排页 / 线上上课页共用同一份状态层实现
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

        adapter = LevelExamAdapter(::actions)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        btnQuery.setOnClickListener { queryExams() }

        if (!restore()) queryExams()
    }

    override fun onResume() {
        super.onResume()
        // 停在「未绑定」引导态时从绑定页返回：绑定成功后自动补查询
        if (displayedAccount.isNotBlank() && displayedAccount != JwxtAuthManager.getBoundUsername()) {
            displayedAccount = ""
            currentItems = emptyList()
            adapter.submit(emptyList())
            findViewById<android.widget.TextView>(R.id.level_status).text = "等级考试成绩"
            if (!restore()) queryExams()
        } else if (showingUnbound && JwxtAuthManager.isBound()) queryExams()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LIST_ENTRANCE_PLAYED, listEntrancePlayed)
    }

    // ── 查询 ──────────────────────────────────────────────

    private val cache by lazy { getSharedPreferences("level_history", MODE_PRIVATE) }
    private val gson = com.google.gson.Gson()
    private var displayedAccount = ""

    private fun cacheKey(account: String) = java.util.UUID.nameUUIDFromBytes(account.toByteArray()).toString()

    private fun historyLabel(cached: Boolean) {
        val time = cache.getLong("time", 0)
        val label = if (cached) "本地记录" else "已同步"
        findViewById<android.widget.TextView>(R.id.level_status).text =
            "$label · ${android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", time)}\n点按记录可查看编号或分享脱敏成绩"
    }

    private fun restore(): Boolean {
        if (!JwxtAuthManager.isBound()) return false
        val user = JwxtAuthManager.getBoundUsername()
        if (user.isBlank()) return false
        val entries = runCatching {
            gson.fromJson(cache.getString(cacheKey(user), null), Array<ExamEntry>::class.java)?.toList()
        }.getOrNull().orEmpty()
        if (entries.isEmpty()) return false
        displayedAccount = user
        currentItems = LevelHistory.sorted(entries)
        submitItems(currentItems, animateIn = true, startDelay = 0)
        historyLabel(true)
        hideStatus()
        return true
    }

    private fun actions(entry: ExamEntry) {
        val fields = listOf("准考证号" to entry.ticketNumber, "证书编号" to entry.certNumber).filterNot { it.second.isNullOrBlank() }
        StyledDialog.Builder(this).title(entry.examName ?: "等级考试")
            .items(listOf("分享成绩图 · 不含姓名与编号") + fields.map { "查看${it.first}" }) { index ->
                if (index == 0) shareCard(LevelHistory.shareLines(entry))
                else {
                    val (label, number) = fields[index - 1]
                    StyledDialog.Builder(this).title(label).message(number).negativeButton("关闭")
                        .positiveButton("复制编号") {
                            val clip = android.content.ClipData.newPlainText(label, number)
                            if (android.os.Build.VERSION.SDK_INT >= 33) {
                                clip.description.extras = android.os.PersistableBundle().apply {
                                    putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                                }
                            }
                            getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
                        }.show()
                }
            }.show()
    }

    private fun queryExams() {
        if (!JwxtAuthManager.isBound()) {
            showingUnbound = true
            // 未绑定引导：先去绑定教务
            showStatus(
                "请先绑定教务账号，绑定后即可查询等级考试成绩",
                loading = false,
                iconRes = R.drawable.ic_mtrl_info,
                actionText = "去绑定教务",
                action = { startActivity(Intent(this, BindJwxtActivity::class.java)) }
            )
            return
        }

        showingUnbound = false
        val account = JwxtAuthManager.getBoundUsername()
        val generation = ++queryGeneration
        showStatus("正在从教务获取等级考试成绩…", loading = true)

        lifecycleScope.launch {
            // ProfileModule.exams() 内部会自动补学号；显式取 200 条，避免默认单页 100 条截断历史等级考试记录
            val result = JwxtAuthManager.doWithAuth { client ->
                val data = client.profile().exams(PageQuery(1, LEVEL_EXAM_PAGE_SIZE))
                check(data.totalPage <= 1 && (data.totalResult == 0 || data.items.size == data.totalResult)) { "返回数据不完整" }
                check(data.items.isNotEmpty() || currentItems.isEmpty()) { "返回为空，已保留历史记录" }
                LevelHistory.sorted(data.items)
            }
            if (isFinishing || isDestroyed) return@launch
            // 查询期间用户又点了重新查询：本次结果作废，等新的查询落位
            if (generation != queryGeneration || account.isBlank() || account != JwxtAuthManager.getBoundUsername()) return@launch

            result.onSuccess { items ->
                displayedAccount = account
                cache.edit().clear().putString(cacheKey(account), gson.toJson(items.toTypedArray()))
                    .putLong("time", System.currentTimeMillis()).apply()
                historyLabel(false)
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
                        "暂无等级考试成绩，教务系统同步成绩后可在本页查看",
                        loading = false,
                        iconRes = R.drawable.ic_mtrl_badge,
                        actionText = "重新查询",
                        action = { queryExams() }
                    )
                } else {
                    hideStatus()
                }
            }.onFailure { error ->
                // 失败原因走浮层提示（CaptchaRequiredException 等已带友好文案）
                AppToast.error(this@LevelExamActivity, error.message ?: "查询失败")
                if (currentItems.isEmpty()) {
                    showStatus(
                        "获取等级考试成绩失败：${error.message ?: "网络异常"}",
                        loading = false,
                        iconRes = R.drawable.ic_mtrl_error_outline,
                        actionText = "重试",
                        action = { queryExams() }
                    )
                } else {
                    historyLabel(true)
                    hideStatus()
                }
            }
        }
    }

    // ── 渲染 ──────────────────────────────────────────────

    /**
     * 列表数据落位。
     *
     * - 首次数据到达 / loading 收起后：等本次 notifyDataSetChanged 完成布局，再对可见项错峰入场；
     * - 重查询失败后保留旧数据：不重播入场。
     */
    private fun submitItems(items: List<ExamEntry>, animateIn: Boolean, startDelay: Long) {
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


    private companion object {
        /** 等级考试成绩单页拉取条数：历史上限远小于 200，一次拉完不分页 */
        const val LEVEL_EXAM_PAGE_SIZE = 200

        /** 列表入场是否已播过的实例状态 key */
        private const val KEY_LIST_ENTRANCE_PLAYED = "level_exam_list_entrance_played"
    }
}
