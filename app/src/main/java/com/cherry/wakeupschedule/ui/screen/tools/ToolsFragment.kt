package com.cherry.wakeupschedule.ui.screen.tools

import android.Manifest
import com.cherry.wakeupschedule.ui.screen.exam.ExamScheduleStats
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.doOnNextLayout
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import androidx.recyclerview.widget.LinearLayoutManager
import com.cherry.wakeupschedule.BindJwxtActivity
import com.cherry.wakeupschedule.ClassroomQueryActivity
import com.cherry.wakeupschedule.ExamScheduleActivity
import com.cherry.wakeupschedule.GpaActivity
import com.cherry.wakeupschedule.GradeQueryActivity
import com.cherry.wakeupschedule.LevelExamActivity
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.databinding.FragmentToolsBinding
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.service.SettingsManager
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.screen.export.ScheduleExportDialog
import com.cherry.wakeupschedule.ui.screen.export.ScheduleExportRenderer
import com.cherry.wakeupschedule.ui.screen.export.ScheduleImageSaver
import com.cherry.wakeupschedule.ui.screen.export.ScheduleShare
import com.cherry.wakeupschedule.ui.theme.PageBackground
import com.cherry.wakeupschedule.viewmodel.CourseViewModel
import kotlinx.coroutines.launch

/**
 * 工具页：顶栏 + 搜索 + 推荐大卡 + 分组工具（图标网格 / 双列大卡）。
 * 工具以 [ToolItem] 列表驱动，后续接入新功能只需在 [buildSections] 追加条目，
 * 并给条目配上 [ToolItem.onClick]；未配置的条目自动以「敬请期待」占位。
 */
class ToolsFragment : Fragment() {

    private var _binding: FragmentToolsBinding? = null
    private val binding get() = _binding!!
    private val adapter = ToolsAdapter { from, to -> if (_binding != null) arrange(from, to) }

    /** 当前打开的课表导出预览弹窗（View 销毁时关掉，避免窗口泄漏） */
    private var exportDialog: ScheduleExportDialog? = null

    /** 卡片入场是否已播过：同一屏只播一次（转屏/返回/搜索过滤都不重播） */
    private var entrancePlayed = false

    /** Android 9 及以下保存相册要先申请存储权限：暂存待保存的图片与周次 */
    private var pendingSaveBitmap: Bitmap? = null
    private var pendingSaveWeek: Int = 1

    /** 分享准备中（写缓存 + 拉起面板）：防止连点弹出多个分享面板 */
    private var shareInFlight = false

    /** 存储权限结果：授权后继续保存刚才的导出图，拒绝则提示 */
    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val bitmap = pendingSaveBitmap
        val week = pendingSaveWeek
        pendingSaveBitmap = null
        if (!isAdded) return@registerForActivityResult
        if (granted && bitmap != null) {
            saveBitmapToGallery(bitmap, week)
        } else {
            AppToast.warn(requireContext(), R.string.export_storage_permission_denied)
        }
    }

    /** 推荐位：教务一键导入（绑定引导，只在未绑定教务账号时展示） */
    private val importTool by lazy {
        ToolItem(
            id = "jwxt_import",
            title = getString(R.string.tools_hero_title),
            subtitle = getString(R.string.tools_hero_subtitle),
            icon = R.drawable.ic_mtrl_school,
            onClick = { ctx -> ctx.startActivity(Intent(ctx, BindJwxtActivity::class.java)) },
        )
    }

    private val exportTool by lazy {
        ToolItem(
            id = "export",
            title = getString(R.string.tools_export),
            subtitle = getString(R.string.tools_export_sub),
            icon = R.drawable.ic_mtrl_file_upload,
            wide = true,
            onClick = { exportSchedule() },
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentToolsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // 页面底渐变按当前调色板派生（换配色时页面底色跟着变，而不是永远是蓝灰）
        PageBackground.apply(view)
        entrancePlayed = savedInstanceState?.getBoolean(KEY_ENTRANCE_PLAYED) ?: false

        binding.recyclerTools.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerTools.adapter = adapter
        refresh("")

        var hasQuery = false
        binding.etToolsSearch.addTextChangedListener { text ->
            val filled = !text.isNullOrEmpty()
            if (filled != hasQuery) {
                hasQuery = filled
                Motion.showPop(binding.btnToolsClear, filled)
            }
            binding.recyclerTools.scrollToPosition(0)
            refresh(text?.toString().orEmpty())
        }
        binding.btnShowAllTools.setOnClickListener {
            val input = binding.etToolsSearch
            input.text.clear()
            input.clearFocus()
            requireContext().getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(input.windowToken, 0)
        }
        binding.btnToolsClear.setOnClickListener { binding.etToolsSearch.text.clear() }
        binding.etToolsSearch.setOnEditorActionListener { input, action, _ ->
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            input.clearFocus()
            requireContext().getSystemService(InputMethodManager::class.java)
                .hideSoftInputFromWindow(input.windowToken, 0)
            true
        }

        // 顶栏头像：跳到「我的」页签
        binding.btnToolsAvatar.setOnClickListener { goTab(R.id.nav_profile) }
    }

    override fun onResume() {
        super.onResume()
        // 绑定/解绑后会原地回到本页（View 不重建），登录态可能已变，重算一次列表。
        // 传当前搜索词：否则正在搜索时切出去回来，过滤会被静默清掉。
        val b = _binding ?: return
        loadHighlights()
        refresh(b.etToolsSearch.text.toString())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // 转屏重建后不再重播卡片入场
        outState.putBoolean(KEY_ENTRANCE_PLAYED, entrancePlayed)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // 弹窗挂在 Activity 窗口上，Fragment 的 View 没了就要关掉，否则旋转/切页后窗口泄漏
        exportDialog?.dismiss()
        exportDialog = null
        pendingSaveBitmap = null
        // 协程会被 viewLifecycleOwner 取消，复位防抖标记，避免同一实例重建后永远点不动分享
        shareInFlight = false
        _binding = null
    }

    // ── 数据 ────────────────────────────────────────────────────

    private fun buildSections() = listOf(
        ToolSection(getString(R.string.tools_section_academic), ToolSection.Style.ICON_GRID, listOf(
            ToolItem("grades", getString(R.string.tools_grades), icon = R.drawable.ic_mtrl_assignment,
                onClick = { ctx -> ctx.startActivity(Intent(ctx, GradeQueryActivity::class.java)) }),
            ToolItem("exams", getString(R.string.tools_exams), icon = R.drawable.ic_mtrl_event_note,
                onClick = { ctx -> ctx.startActivity(Intent(ctx, ExamScheduleActivity::class.java)) }),
            ToolItem("classroom", getString(R.string.tools_classroom), icon = R.drawable.ic_mtrl_meeting_room,
                onClick = { ctx -> ctx.startActivity(Intent(ctx, ClassroomQueryActivity::class.java)) }),
            ToolItem("gpa", getString(R.string.tools_gpa), icon = R.drawable.ic_mtrl_chart,
                onClick = { ctx -> ctx.startActivity(Intent(ctx, GpaActivity::class.java)) }),
            // 等级考试：唯一保留的「教务只读查询」入口（实测数据稳定、页面已验收）
            ToolItem("level_exam", getString(R.string.tools_level_exam), icon = R.drawable.ic_mtrl_badge,
                onClick = { ctx -> ctx.startActivity(Intent(ctx, LevelExamActivity::class.java)) }),
        )),
        // 以下教务查询入口先关闭，功能代码与页面保留，等打磨完成后在 buildSections 里恢复即可：
        // 班级课表（ClassScheduleActivity）/ 选课核对（CourseSelectionActivity）/ 线上上课（OnlineLearningActivity）；
        // 字符串资源 tools_class_schedule / tools_selection / tools_online_course 未删除。
        ToolSection(getString(R.string.tools_section_campus), ToolSection.Style.ICON_GRID, listOf(
            ToolItem("library", getString(R.string.tools_library), icon = R.drawable.ic_mtrl_book),
            ToolItem("campus_card", getString(R.string.tools_campus_card), icon = R.drawable.ic_mtrl_credit_card),
            ToolItem("map", getString(R.string.tools_campus_map), icon = R.drawable.ic_mtrl_map),
            ToolItem("dining", getString(R.string.tools_dining), icon = R.drawable.ic_mtrl_restaurant),
        )),
        ToolSection(getString(R.string.tools_section_study), ToolSection.Style.CARDS, listOf(
            ToolItem("pomodoro", getString(R.string.tools_pomodoro), subtitle = getString(R.string.tools_pomodoro_sub), icon = R.drawable.ic_mtrl_timer),
            ToolItem("notes", getString(R.string.tools_notes), subtitle = getString(R.string.tools_notes_sub), icon = R.drawable.ic_mtrl_note),
            exportTool,
        )),
    )

    private val preferences get() = requireContext().getSharedPreferences("tools_layout", 0)
    private var highlights = emptyList<ToolItem>()
    private var refreshNumber = 0

    private fun ids(key: String) = preferences.getString(key, "").orEmpty().split(",").filter(String::isNotBlank)

    private fun loadHighlights() {
        val account = JwxtAuthManager.getBoundUsername()
        val version = ++refreshNumber
        highlights = emptyList()
        if (account.isBlank() || !JwxtAuthManager.isBound()) return
        val app = requireContext().applicationContext
        val tools = buildSections().flatMap { it.items }.associateBy { it.id }
        viewLifecycleOwner.lifecycleScope.launch {
            val db = com.cherry.wakeupschedule.model.AppDatabase.getInstance(app)
            val count = db.gradeDao().getAllGrades().count { it.change.isNotBlank() }
            val exams = db.examScheduleDao().getAllExams()
            val next = ExamScheduleStats.focus(exams, System.currentTimeMillis())
            val timeline = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.cherry.wakeupschedule.widget.NextCourseTimeline.resolve(app)
            }
            val remaining = timeline.todayCourses.count {
                com.cherry.wakeupschedule.widget.CourseTimeUtils.getEndMinutes(app, it) > timeline.nowMinutes
            }
            val rooms = app.getSharedPreferences("room_preferences", 0).getStringSet("rooms", emptySet()).orEmpty()
            if (version != refreshNumber || account != JwxtAuthManager.getBoundUsername()) return@launch
            highlights = buildList {
                if (count > 0) add(tools.getValue("grades").copy(title = "$count 条成绩动态", subtitle = "点按查看未读记录"))
                if (next != null) add(tools.getValue("exams").copy(title = next.courseName,
                    subtitle = ExamScheduleStats.countdown(next, System.currentTimeMillis()), onClick = { ctx ->
                        ctx.startActivity(Intent(ctx, ExamScheduleActivity::class.java).putExtra("exam_term", next.semesterId))
                    }))
                if (remaining > 0) add(ToolItem("today", "今天还有 $remaining 门课", "查看课表",
                    R.drawable.ic_mtrl_event_note, onClick = { goTab(R.id.nav_schedule) }))
                if (rooms.isNotEmpty()) add(tools.getValue("classroom").copy(title = "收藏教室", subtitle = rooms.sorted().take(2).joinToString(" · ")))
            }
            refresh(binding.etToolsSearch.text.toString())
        }
    }

    private fun arrange(from: String, to: String) {
        val order = ids("order").toMutableList()
        buildSections().first().items.map { it.id }.forEach { if (it !in order) order.add(it) }
        val favorites = ids("favorites").toMutableList()
        if (from == to) {
            val removed = favorites.remove(from)
            if (!removed) favorites.add(from)
            AppToast.info(requireContext(), if (removed) "已取消收藏" else "已收藏")
        } else {
            val items = if (from in favorites && to in favorites) favorites else order
            val index = items.indexOf(to)
            if (index >= 0 && items.remove(from)) items.add(index.coerceAtMost(items.size), from)
        }
        preferences.edit().putString("order", order.joinToString(","))
            .putString("favorites", favorites.joinToString(",")).apply()
        refresh(binding.etToolsSearch.text.toString())
    }

    private fun refresh(query: String) {
        val q = query.trim()
        // 已绑定时把导出提到头图。未绑定时仍可从学习工具导出本地课表。
        val promoted = if (JwxtAuthManager.isBound()) exportTool else importTool
        val feat = promoted.takeIf { q.isEmpty() || it.matches(q) }
        val expanded = preferences.getBoolean("expanded", false)
        val sections = buildSections()
        val tools = sections.flatMap { it.items }.associateBy { it.id }
        val order = ids("order")
        val secs = sections
            .map { section ->
                section.copy(items = section.items.filter {
                    it.id != promoted.id && (q.isEmpty() || it.matches(q)) &&
                        (expanded || q.isNotEmpty() || !it.isComingSoon)
                }.sortedBy { order.indexOf(it.id).takeIf { pos -> pos >= 0 } ?: Int.MAX_VALUE })
            }
            .filter { it.items.isNotEmpty() }

        val rows = mutableListOf<ToolsRow>()
        feat?.let { rows += ToolsRow.Featured(it) }
        if (q.isEmpty()) {
            if (highlights.isNotEmpty()) rows += ToolsRow.CardGrid(highlights)
            val favorite = ids("favorites").mapNotNull(tools::get)
            val recent = ids("recent").mapNotNull(tools::get).filter { it !in favorite && it.id != promoted.id }
            if (favorite.isNotEmpty()) {
                rows += ToolsRow.SectionTitle("我的收藏")
                rows += ToolsRow.IconGrid(favorite)
            }
            if (recent.isNotEmpty()) {
                rows += ToolsRow.SectionTitle("最近使用")
                rows += ToolsRow.IconGrid(recent)
            }
        }
        secs.forEach {
            val hint = if (q.isEmpty() && it.title == sections.first().title) " · 长按松手收藏，拖动排序" else ""
            rows += ToolsRow.SectionTitle(it.title + hint)
            when (it.style) {
                ToolSection.Style.ICON_GRID -> rows += ToolsRow.IconGrid(it.items)
                ToolSection.Style.CARDS -> rows += ToolsRow.CardGrid(it.items)
            }
        }
        if (q.isEmpty()) rows += ToolsRow.CardGrid(listOf(ToolItem("collapse",
            if (expanded) "收起未开放工具" else "查看未开放工具", icon = R.drawable.ic_mtrl_swap_horiz, wide = true,
            onClick = {
                preferences.edit().putBoolean("expanded", !expanded).apply()
                refresh("")
            })))
        adapter.render(rows)
        playCardEntranceIfNeeded()

        val empty = feat == null && secs.isEmpty()
        updateEmptyState(empty)
    }

    /**
     * 首次进入工具页：等 RecyclerView 完成布局后播卡片错峰入场。
     * 之后刷新（搜索过滤、绑定态变化、返回页面）都不重播。
     */
    private fun playCardEntranceIfNeeded() {
        if (entrancePlayed) return
        entrancePlayed = true
        if (!Motion.enabled()) return
        val recycler = binding.recyclerTools
        // notifyDataSetChanged 后直接 post 可能早于布局，等本次布局完成后再错峰
        recycler.doOnNextLayout {
            recycler.post { adapter.playEntrance(recycler) }
        }
    }

    /** 搜索无结果空态：由「无」切到「有」时图标回弹 + 文案上浮（不做循环动画） */
    private fun updateEmptyState(empty: Boolean) {
        val emptyView = binding.layoutToolsEmpty
        if (!empty) {
            emptyView.visibility = View.GONE
            return
        }
        if (emptyView.visibility == View.VISIBLE) return
        emptyView.visibility = View.VISIBLE
        if (!Motion.enabled()) return
        Motion.stagger((0 until emptyView.childCount).map { emptyView.getChildAt(it) }, fromY = 8f)
    }

    // ── 课表导出 ────────────────────────────────────────────────

    /**
     * 工具页「课表导出」入口：把当前显示的周课表按屏幕宽度离屏排版成整页 Bitmap
     * （复用课表页自身的布局构建代码，见 [ScheduleExportRenderer]），
     * 然后弹出预览，由用户选择「保存到相册」或「分享」。
     */
    private fun exportSchedule() {
        val ctx = requireContext()
        val viewModel = ViewModelProvider(requireActivity())[CourseViewModel::class.java]
        // 导出用户正在看的那一周：优先课表页记录的显示周，兜底当前周
        val displayWeek = viewModel.displayWeek.takeIf { it > 0 }
            ?: viewModel.currentWeek.takeIf { it > 0 }
            ?: 1
        val totalWeeks = SettingsManager(ctx).getTotalWeeks().coerceAtLeast(1)
        val week = displayWeek.coerceIn(1, totalWeeks)

        val bitmap = try {
            ScheduleExportRenderer.renderWeek(ctx, week, viewModel.currentWeek)
        } catch (t: Throwable) {
            Log.e(TAG, "render schedule export bitmap failed", t)
            AppToast.error(ctx, R.string.export_generate_failed)
            return
        }

        exportDialog?.dismiss()
        exportDialog = ScheduleExportDialog.show(
            ctx, bitmap, week,
            onSave = { saveBitmapToGallery(bitmap, week) },
            onShare = { shareBitmap(bitmap, week) },
        )
    }

    /**
     * 保存到相册前先过权限：Android 10+ 走 MediaStore 分区存储无需权限；
     * Android 9 及以下写公共 Pictures 目录需要 WRITE_EXTERNAL_STORAGE。
     */
    private fun saveBitmapToGallery(bitmap: Bitmap, week: Int) {
        val ctx = context ?: return
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(
                    ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingSaveBitmap = bitmap
            pendingSaveWeek = week
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        doSaveBitmap(bitmap, week)
    }

    /** 落盘（IO 线程）+ 结果提示；保存期间弹窗保持打开，用户可继续查看预览 */
    private fun doSaveBitmap(bitmap: Bitmap, week: Int) {
        val appContext = requireContext().applicationContext
        val fileName = ScheduleExportRenderer.buildFileName(week)
        viewLifecycleOwner.lifecycleScope.launch {
            val saved = ScheduleImageSaver.saveToGallery(appContext, bitmap, fileName)
            if (!isAdded) return@launch
            if (saved) {
                AppToast.success(requireContext(), R.string.export_saved_success)
            } else {
                AppToast.error(requireContext(), R.string.export_saved_failed)
            }
        }
    }

    /**
     * 分享：先把整页课表写成 cache 里的 PNG，再用 FileProvider 的 content:// URI
     * 拉起系统分享面板（不需要存储权限；接收方能否收到取决于系统已安装的应用）。
     * 失败或没有可分享应用时提示重试。分享期间弹窗保持打开，返回后仍可保存/关闭。
     */
    private fun shareBitmap(bitmap: Bitmap, week: Int) {
        if (shareInFlight) return
        val ctx = context ?: return
        shareInFlight = true
        val appContext = ctx.applicationContext
        val fileName = ScheduleExportRenderer.buildFileName(week)
        viewLifecycleOwner.lifecycleScope.launch {
            val file = ScheduleShare.prepareShareFile(appContext, bitmap, fileName)
            shareInFlight = false
            if (file == null) {
                if (isAdded) AppToast.error(requireContext(), R.string.export_share_failed)
                return@launch
            }
            if (!isAdded) return@launch
            try {
                val chooser = ScheduleShare.buildShareIntent(
                    requireContext(), file,
                    requireContext().getString(R.string.export_share_chooser_title)
                )
                requireContext().startActivity(chooser)
            } catch (t: Throwable) {
                Log.e(TAG, "launch share chooser failed", t)
                AppToast.error(requireContext(), R.string.export_share_failed)
            }
        }
    }

    /** 顶层页签式跳转（与底部导航一致的栈行为） */
    private fun goTab(id: Int) {
        val nav = findNavController()
        nav.navigate(id, null, navOptions {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        })
    }

    private companion object {
        private const val TAG = "ToolsFragment"

        /** 卡片入场是否已播过的实例状态 key */
        private const val KEY_ENTRANCE_PLAYED = "tools_entrance_played"
    }
}
