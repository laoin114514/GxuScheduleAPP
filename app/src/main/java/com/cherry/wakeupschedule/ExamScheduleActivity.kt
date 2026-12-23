package com.cherry.wakeupschedule

import android.os.Bundle
import android.os.Build
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.cherry.wakeupschedule.service.ExamNotifications
import com.cherry.wakeupschedule.service.ExamAlarms
import com.cherry.wakeupschedule.ui.screen.exam.ExamEvents
import com.cherry.wakeupschedule.ui.component.DialogDetails
import com.cherry.wakeupschedule.ui.component.StyledDialog
import androidx.lifecycle.repeatOnLifecycle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.cherry.wakeupschedule.ui.component.PageStatusController
import com.cherry.wakeupschedule.ui.feedback.AppToast
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.doOnNextLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.model.SemesterEntity
import com.cherry.wakeupschedule.service.ExamScheduleDataManager
import com.cherry.wakeupschedule.service.ExamScheduleImportService
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.service.SemesterManager
import com.cherry.wakeupschedule.ui.component.SemesterExpandPicker
import com.cherry.wakeupschedule.ui.component.createAppChip
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.component.themeColor
import com.cherry.wakeupschedule.ui.screen.exam.ExamFilter
import com.cherry.wakeupschedule.ui.screen.exam.ExamScheduleAdapter
import com.cherry.wakeupschedule.ui.screen.exam.ExamScheduleStats
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import kotlinx.coroutines.launch

/**
 * 考试安排页。
 *
 * - 学期选择：浮层下拉（[SemesterExpandPicker]），**只筛选本页**，不改课表的当前学期
 * - 查询：从教务拉取所选学期的考试（[ExamScheduleImportService]），**整学期覆盖**写入本地；
 *   查询期间「查询」按钮置灰禁用，loading 覆盖层盖住整个考试列表
 * - 列表：筛选（全部/未开始/进行中/已结束）；排序固定为「未开始优先，再按距现在最近」
 * - 场地只展示教务的 cdmc（为空显示「地点待定」）
 */
class ExamScheduleActivity : BaseActivity() {

    private lateinit var examDataManager: ExamScheduleDataManager
    private lateinit var adapter: ExamScheduleAdapter
    private lateinit var picker: SemesterExpandPicker

    private lateinit var recycler: RecyclerView
    private lateinit var statusContainer: View
    private lateinit var status: PageStatusController
    private lateinit var loadingIndicator: View
    private lateinit var filterRow: LinearLayout
    private lateinit var btnQuery: View

    private var currentFilter = ExamFilter.ALL

    /** 当前学期全量考试（不筛选），用于判断该学期是否已有缓存 */
    private var semesterExams: List<ExamScheduleEntity> = emptyList()

    /** 列表入场是否已播过：转屏/返回不重播（随实例状态保存） */
    private var listEntrancePlayed = false

    /** 列表数据替换的世代号：延迟入场只在世代未变时生效，避免旧结果盖掉新结果 */
    private var listRevealGeneration = 0

    /** 首帧渲染完成前 onResume 不重复渲染（loadSemesters 自己会渲染一次） */
    private var renderedOnce = false

    /** 查询进行中：期间 onResume 的重渲染会盖掉 loading 遮罩，必须跳过 */
    private var querying = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        listEntrancePlayed = savedInstanceState?.getBoolean(KEY_LIST_ENTRANCE_PLAYED) ?: false
        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_exam_schedule)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setupPageHeader(findViewById(R.id.toolbar), "考试安排")

        examDataManager = ExamScheduleDataManager.getInstance(this)

        recycler = findViewById(R.id.rv_exams)
        // 先拿到按钮：控制器的 onLoadingChanged 回调会在状态切换时用到它
        btnQuery = findViewById(R.id.btn_query)
        val loadingIndicator =
            findViewById<com.google.android.material.progressindicator.CircularProgressIndicator>(
                R.id.pb_loading
            )
        loadingIndicator.isIndeterminate = true
        loadingIndicator.setIndicatorColor(
            themeColor(com.google.android.material.R.attr.colorPrimary)
        )
        // 与成绩查询页共用同一份状态层实现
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
        filterRow = findViewById(R.id.ll_filters)

        loadingIndicator.visibility = View.GONE
        (loadingIndicator as? com.google.android.material.progressindicator.CircularProgressIndicator)
            ?.apply {
                isIndeterminate = true
                setIndicatorColor(themeColor(com.google.android.material.R.attr.colorPrimary))
            }

        adapter = ExamScheduleAdapter(::showDetail)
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
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                while (true) {
                    kotlinx.coroutines.delay(60000L - System.currentTimeMillis() % 60000L)
                    if (renderedOnce && !querying) renderExams()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 状态取决于「现在」：跨过考试开始/结束时刻后重渲染一次，徽标不滞后
        if (renderedOnce && !querying) {
            lifecycleScope.launch { renderExams() }
        }
    }

    // ── 学期 ──────────────────────────────────────────────

    private fun loadSemesters() {
        val semesters = SemesterManager.getAll()
        if (semesters.isEmpty()) {
            picker.submit(emptyList(), emptyMap(), 0L)
            showStatus(
                "请先绑定教务账号，绑定后会自动生成学期",
                loading = false,
                iconRes = R.drawable.ic_mtrl_info,
                actionText = "去绑定教务",
                action = {
                    startActivity(android.content.Intent(this, BindJwxtActivity::class.java))
                }
            )
            adapter.submit(emptyList(), System.currentTimeMillis())
            return
        }

        lifecycleScope.launch {
            val counts = examDataManager.getSemesterExamCounts()
            // 初始选中：上次选的 → 全局当前学期 → 首个已有缓存的学期 → 第一个
            val selected = intent.getLongExtra("exam_term", 0L).takeIf { id -> semesters.any { it.id == id } }
                ?: examDataManager.selectedSemesterId
                .takeIf { id -> semesters.any { it.id == id } }
                ?: SemesterManager.getCurrent()?.id
                ?: counts.keys.firstOrNull()
                ?: semesters.first().id
            examDataManager.selectSemester(selected)
            picker.submit(semesters, counts, selected)
            renderExams()
        }
    }

    private fun onSemesterSelected(semester: SemesterEntity) {
        examDataManager.selectSemester(semester.id)
        lifecycleScope.launch { renderExams() }
    }

    // ── 查询（覆盖入库） ──────────────────────────────────

    private fun querySelectedSemester() {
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
        showStatus("正在从教务获取考试安排…", loading = true)

        lifecycleScope.launch {
            val result = ExamScheduleImportService
                .fetchAndSaveExamsForSemester(this@ExamScheduleActivity, semester)
            if (isFinishing || isDestroyed) return@launch
            result.onSuccess { count ->
                if (count == 0) {
                    toast("该学期暂无考试安排")
                } else {
                    AppToast.success(this@ExamScheduleActivity, "已更新 $count 条考试安排")
                }
                refreshSemesterOptions()
                renderExams()
            }.onFailure { error ->
                // 失败原因走浮层提示（CaptchaRequiredException 等已带友好文案）；
                // 同时把页面还原成「已有数据 / 空态」，不再把错误嵌在列表区域里
                AppToast.error(this@ExamScheduleActivity, error.message ?: "查询失败")
                renderExams()
            }
        }
    }

    private suspend fun refreshSemesterOptions() {
        picker.submit(
            SemesterManager.getAll(),
            examDataManager.getSemesterExamCounts(),
            examDataManager.selectedSemesterId
        )
    }

    // ── 渲染 ──────────────────────────────────────────────

    private var exportText: String? = null
    private var reminder: (() -> Unit)? = null
    private val requestNotifications = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) toast("未授权通知，无法收到考试提醒")
        else if (reminder != null) reminder?.invoke()
        else lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            ExamAlarms.refresh(applicationContext)
        }
        reminder = null
    }

    private val exportFile = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/calendar")
    ) { uri ->
        val data = exportText
        exportText = null
        if (uri != null && data != null) lifecycleScope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { it.write(data.toByteArray()) } }.isSuccess
            }
            toast(if (ok) "已导出考试日历" else "保存失败，请重试")
        }
    }

    private fun export(exams: List<ExamScheduleEntity>) {
        val usable = exams.filter { exam ->
            ExamScheduleStats.startAt(exam.examTime) != null &&
                semesterExams.count { ExamEvents.key(it) == ExamEvents.key(exam) } == 1
        }
        if (usable.isEmpty()) {
            toast("没有时间明确且可唯一识别的场次")
            return
        }
        if (usable.size != exams.size) toast("已跳过 ${exams.size - usable.size} 场时间待定或身份不明确的考试")
        exportText = ExamEvents.ics(usable)
        exportFile.launch("考试安排.ics")
    }

    private fun setReminder(offset: Int) {
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            ExamAlarms.configure(applicationContext, offset)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                invalidateOptionsMenu()
                toast(if (offset == -2) "考试提醒已关闭" else "已开启全部考试提醒，重叠时只显示最近一场")
            }
        }
    }

    private fun reminders() {
        fun enable(offset: Int) {
            val task: () -> Unit = {
                if (!getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) {
                    toast("请先允许应用通知")
                } else setReminder(offset)
            }
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                reminder = task
                requestNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } else task()
        }
        val labels = listOf("提前 7 天", "提前 3 天", "提前 1 天", "当天早上 7 点", "提前 2 小时", "自定义分钟")
        StyledDialog.Builder(this).title("选择提醒时间").items(labels) { i ->
            when (i) {
                5 -> {
                    val field = android.widget.EditText(this).apply {
                        inputType = android.text.InputType.TYPE_CLASS_NUMBER
                        hint = "提前多少分钟"
                    }
                    StyledDialog.Builder(this).title("自定义提醒").view(field)
                        .positiveButton("确定") {
                            val minutes = field.text.toString().toIntOrNull()
                            if (minutes == null || minutes <= 0) toast("请输入正整数") else enable(minutes)
                        }.show()
                }
                else -> enable(listOf(10080, 4320, 1440, -1, 120)[i])
            }
        }.show()
    }

    private fun eventTools(exam: ExamScheduleEntity) {
        StyledDialog.Builder(this).title(exam.courseName).items(listOf("添加到系统日历", "导出本场 ICS", "查看课表")) { i ->
            val start = ExamScheduleStats.startAt(exam.examTime)
            val end = ExamScheduleStats.endAt(exam.examTime)
            if (i == 2) courseTimes(exam.semesterId, exam.courseName, exam.courseCode)
            else if (start == null || end == null) toast("时间待定，暂不能加入日历")
            else when (i) {
                0 -> {
                    val intent = android.content.Intent(android.content.Intent.ACTION_INSERT)
                        .setData(android.provider.CalendarContract.Events.CONTENT_URI)
                        .putExtra(android.provider.CalendarContract.Events.TITLE, exam.courseName)
                        .putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, exam.classroom)
                        .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                        .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, end)
                    runCatching { startActivity(intent) }.onFailure { toast("未找到日历应用，可使用 ICS 导出") }
                }
                1 -> export(listOf(exam))
            }
        }.show()
    }

    private fun promptForNotificationsOnce(afterGrant: (() -> Unit)? = null): Boolean {
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        val prompts = getSharedPreferences("exam_prompts", MODE_PRIVATE)
        if (prompts.getBoolean("asked", false)) return false
        prompts.edit().putBoolean("asked", true).apply()
        reminder = afterGrant
        requestNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        return true
    }

    private val notificationSettings = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {
        // 在通知被禁用时错过了触发点，返回页面后立即补发仍在提醒时段内的考试。
        if (JwxtAuthManager.isBound() && ExamAlarms.minutes(this) != -2) {
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                ExamAlarms.refresh(applicationContext)
            }
        }
    }

    private fun notificationDisplay() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = ExamNotifications.channel(this)
        val ordinary = ExamNotifications.ordinary(this)
        val vivo = ExamNotifications.isVivo()
        val exact = ExamAlarms.canScheduleExactly(this)
        val instructions = buildString {
            append(ExamNotifications.status(this@ExamScheduleActivity))
            if (!exact) append("\n未允许「闹钟与提醒」，通知可能延迟。")
            if (vivo) {
                append("\n\nOriginOS 建议使用普通通知，并开启锁屏和熄屏通知。若亮屏才收到提醒，请在应用信息 → 电量 → 后台耗电管理中允许后台耗电。")
                append("\n\n熄屏可显示图标。原子岛和熄屏卡片尚未接入。")
            } else {
                append("\n\n请在系统设置中允许锁屏通知。锁屏看不到常驻提醒时，可改用普通通知测试。")
                if (Build.VERSION.SDK_INT >= 36) append("\n\n常驻模式下，开考前一小时至考试结束会请求系统实时通知。")
            }
        }
        fun openSettings(action: String) {
            val intent = Intent(action).apply {
                if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS ||
                    action == Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM) {
                    data = Uri.fromParts("package", packageName, null)
                } else {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    if (action == Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS) {
                        putExtra(Settings.EXTRA_CHANNEL_ID, ExamNotifications.CHANNEL)
                    }
                }
            }
            runCatching { notificationSettings.launch(intent) }.onFailure {
                toast("系统未提供此入口，请在设置中查看应用通知")
            }
        }
        val options = mutableListOf<Pair<String, () -> Unit>>()
        fun test() {
            ExamAlarms.scheduleTest(this)
            toast("请现在锁屏，测试通知显示 90 秒后消失")
        }
        options += "锁屏测试（约 8 秒后发送）" to {
            when {
                !manager.areNotificationsEnabled() -> {
                    if (!promptForNotificationsOnce(::test)) openSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                }
                channel.importance == NotificationManager.IMPORTANCE_NONE ->
                    openSettings(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                else -> test()
            }
        }
        options += (if (ordinary) "切换为常驻通知" else "切换为普通通知") to {
            ExamNotifications.setOrdinary(this, !ordinary)
            manager.cancel(ExamNotifications.TEST, 1)
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                ExamAlarms.refresh(applicationContext)
            }
            toast(if (ordinary) "已切换为常驻通知" else "已切换为普通通知")
        }
        options += "应用通知与锁屏设置" to { openSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS) }
        options += "考试提醒类别设置" to { openSettings(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS) }
        if (!exact && Build.VERSION.SDK_INT >= 31) {
            options += "允许闹钟与提醒" to { openSettings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM) }
        }
        if (vivo) {
            options += "应用信息 · 后台耗电管理" to { openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }
        } else if (Build.VERSION.SDK_INT >= 36) {
            options += "Android 实时通知设置" to { openSettings("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS") }
        }
        StyledDialog.Builder(this).title("提醒显示与测试").message(instructions)
            .items(options.map { it.first }) { options[it].second() }.negativeButton("关闭").show()
    }

    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        val offset = ExamAlarms.minutes(this)
        menu.add("全部考试提醒").apply {
            isCheckable = true
            isChecked = offset != -2
            setOnMenuItemClickListener {
                if (isChecked) setReminder(-2) else reminders()
                true
            }
        }
        if (offset != -2) {
            val label = when {
                offset == -1 -> "当天早上 7 点"
                offset % 1440 == 0 -> "提前 ${offset / 1440} 天"
                offset % 60 == 0 -> "提前 ${offset / 60} 小时"
                else -> "提前 $offset 分钟"
            }
            menu.add("提醒时间 · $label").setOnMenuItemClickListener { reminders(); true }
        }
        menu.add("提醒显示与测试").setOnMenuItemClickListener { notificationDisplay(); true }
        menu.add("考试月历").setOnMenuItemClickListener {
            val days = semesterExams.groupBy { ExamScheduleStats.dateOf(it.examTime) }.filterKeys { it != null }
            if (days.isEmpty()) toast("暂无已确定日期的考试") else {
                val dates = days.keys.filterNotNull().sorted()
                val calendar = android.widget.CalendarView(this)
                val first = dates.firstOrNull { it >= java.time.LocalDate.now() } ?: dates.first()
                calendar.date = first.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(calendar) }
                val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                column.addView(list)
                fun select(date: java.time.LocalDate) {
                    list.removeAllViews()
                    val matches = days[date].orEmpty()
                    list.addView(TextView(this).apply {
                        text = "$date · ${matches.size} 场\n考试日期 " + dates.joinToString("、") { "${it.monthValue}/${it.dayOfMonth}" }
                    })
                    matches.forEach { exam ->
                        list.addView(createAppChip(exam.courseName, false) { showDetail(exam) })
                    }
                }
                select(first)
                calendar.setOnDateChangeListener { _, y, m, d -> select(java.time.LocalDate.of(y, m + 1, d)) }
                StyledDialog.Builder(this).title("考试月历").view(column)
                    .positiveButton("关闭") {}.show()
            }
            true
        }
        menu.add("导出全学期 ICS").setOnMenuItemClickListener { export(semesterExams); true }
        return true
    }

    private fun showDetail(exam: ExamScheduleEntity) {
        val date = ExamScheduleStats.dateOf(exam.examTime)
        val start = ExamScheduleStats.startAt(exam.examTime)
        val end = ExamScheduleStats.endAt(exam.examTime)
        val prefs = getSharedPreferences("exam_notes", MODE_PRIVATE)
        val identity = listOf(JwxtAuthManager.getBoundUsername(), exam.semesterId, exam.paperId, exam.courseCode,
            exam.courseName, exam.examName, exam.teachingClassName, if (exam.paperId.isBlank()) exam.examTime else "")
        val key = java.util.UUID.nameUUIDFromBytes(identity.joinToString("\u0000").toByteArray()).toString()
        val note = prefs.getString(key, "").orEmpty()
        val term = currentSemester()
        val week = if (term != null && term.startDate > 0 && date != null) {
            val first = java.time.Instant.ofEpochMilli(term.startDate).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            val days = java.time.temporal.ChronoUnit.DAYS.between(first, date)
            (days / 7 + 1).takeIf { days >= 0 && it <= term.totalWeeks }
        } else null
        val eventId = ExamEvents.key(exam)
        val change = ExamAlarms.changes(this).getString(eventId, null)
        val conflicts = semesterExams.filter { it.id != exam.id }.mapNotNull { other ->
            ExamEvents.conflict(exam, other)?.let { "$it · ${other.courseName}" }
        }
        val details = DialogDetails(this).apply {
            val accent = adapter.accent(exam)
            examSummary(exam, accent)
            section("变动与备注", "变动" to change, "冲突" to conflicts.joinToString("\n"), "个人备注" to note)
            section("考试信息", "考试" to exam.examName, "教学周" to week?.let { "第 $it 周" },
                "时长" to if (start != null && end != null) "${(end - start) / 60000} 分钟" else null,
                "考核方式" to exam.assessmentMethod)
            section("课程信息", "教师" to exam.teacher, "学分" to exam.credits,
                "课程代码" to exam.courseCode, "教学班" to exam.teachingClassName)
        }
        val builder = StyledDialog.Builder(this).title(exam.courseName)
            .view(details)
            .positiveButton("更多操作") { eventTools(exam) }
            .negativeButton("备注") {
                val field = android.widget.EditText(this).apply { setText(note); hint = "仅保存在本机" }
                StyledDialog.Builder(this).title("考试备注").view(field).negativeButton("取消")
                    .positiveButton("保存") {
                        if (currentSemester()?.id == exam.semesterId) prefs.edit().putString(key, field.text.toString().trim()).apply()
                    }.show()
            }
        if (exam.classroom.isNotBlank()) builder.neutralButton("复制考场") {
            getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("考场", exam.classroom))
            toast("考场已复制")
        }
        builder.show()
    }

    private var renderVersion = 0L
    private suspend fun renderExams(revealAfterFade: Boolean = false) {
        val filterAtStart = currentFilter
        // 状态与排序共用同一个「现在」，避免列表顺序和徽标互相矛盾
        val now = System.currentTimeMillis()
        val version = ++renderVersion
        val term = examDataManager.selectedSemesterId
        val data = examDataManager.loadExams()
        val courses = com.cherry.wakeupschedule.model.AppDatabase.getInstance(this).courseDao().getCoursesBySemesterId(term)
        if (version != renderVersion || term != examDataManager.selectedSemesterId) return
        adapter.courseColors = courses.groupBy { it.name }
            .mapValues { (_, entries) -> entries.map { it.color }.distinct().singleOrNull() ?: 0 }
        semesterExams = data
        if (ExamAlarms.minutes(this) != -2 && data.any { (ExamScheduleStats.endAt(it.examTime) ?: 0L) > now }) {
            promptForNotificationsOnce()
        }
        val focus = ExamScheduleStats.focus(data, now)
        findViewById<TextView>(R.id.exam_focus).apply {
            text = when {
                focus != null -> "${ExamScheduleStats.countdown(focus, now)}\n${focus.courseName} · ${ExamScheduleStats.locationLabel(focus)}\n${ExamScheduleStats.timeLabel(focus.examTime)}"
                data.isEmpty() -> "考试安排"
                data.any { ExamScheduleStats.startAt(it.examTime) == null } -> "有考试时间待定"
                else -> "本学期考试已结束"
            }
            setOnClickListener { if (focus != null) showDetail(focus) }
        }

        // 加载期间用户又切了筛选：本次结果作废，等新的渲染（避免旧结果盖掉新结果）
        if (filterAtStart != currentFilter) return

        val sorted = ExamScheduleStats.sort(
            ExamScheduleStats.filter(semesterExams, filterAtStart, now),
            now
        )
        adapter.changes = ExamAlarms.changes(this).all.keys
        val visible = sorted.groupBy { ExamScheduleStats.dateOf(it.examTime) }.values.flatten()
        // 状态层（loading/空态）正显示时：结果落位后等它淡出再播列表入场，顺序更自然；
        // 这种"数据落位"每次查询完成都值得播一次，不属于返回/转屏时的重复入场
        val statusWasShowing = status.isShowing
        submitExams(
            visible = visible,
            now = now,
            animateIn = revealAfterFade || !listEntrancePlayed || statusWasShowing,
            startDelay = if (!revealAfterFade && statusWasShowing) Motion.SHORT else 0L
        )
        renderedOnce = true

        when {
            semesterExams.isEmpty() ->
                showStatus(
                    "该学期还没有考试安排，点「查询」从教务获取",
                    loading = false,
                    iconRes = R.drawable.ic_mtrl_event_note,
                    actionText = if (JwxtAuthManager.isBound()) "立即查询" else "去绑定教务",
                    action = {
                        if (JwxtAuthManager.isBound()) querySelectedSemester()
                        else startActivity(android.content.Intent(this, BindJwxtActivity::class.java))
                    }
                )
            visible.isEmpty() ->
                showStatus(
                    "没有「${currentFilter.label}」的考试安排",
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
    private fun submitExams(
        visible: List<ExamScheduleEntity>,
        now: Long,
        animateIn: Boolean,
        startDelay: Long
    ) {
        val generation = ++listRevealGeneration
        // 先停掉可能还在跑的筛选淡出，避免它的 alpha 动画覆盖下面设置的目标透明度
        recycler.animate().cancel()
        adapter.submit(visible, now)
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

    /** 筛选切换：先淡出旧列表再换数据淡入，避免"啪"地替换（不阻塞 chip 状态切换） */
    private fun reloadWithFade() {
        if (!Motion.enabled()) {
            lifecycleScope.launch { renderExams() }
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
                lifecycleScope.launch { renderExams(revealAfterFade = true) }
            }
            .start()
    }

    // ── 筛选 chip ─────────────────────────────────────────

    private fun buildFilterChips() {
        filterRow.removeAllViews()
        // 排序规则固定（未开始优先 + 距现在最近），因此这里不提供排序切换
        ExamFilter.values().forEach { filter ->
            filterRow.addView(
                createAppChip(
                    label = filter.label,
                    selected = filter == currentFilter,
                    accent = null,
                    leadingIcon = null
                ) {
                    currentFilter = filter
                    buildFilterChips()
                    reloadWithFade()
                }
            )
        }
    }

    // ── 状态 / 工具 ───────────────────────────────────────

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // 转屏重建后不再重播列表入场
        outState.putBoolean(KEY_LIST_ENTRANCE_PLAYED, listEntrancePlayed)
    }

    private fun currentSemester(): SemesterEntity? =
        SemesterManager.getAll().firstOrNull { it.id == examDataManager.selectedSemesterId }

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
        private const val KEY_LIST_ENTRANCE_PLAYED = "exam_list_entrance_played"
    }
}
