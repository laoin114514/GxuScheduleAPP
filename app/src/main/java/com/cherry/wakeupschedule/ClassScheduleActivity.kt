package com.cherry.wakeupschedule

import android.content.Intent
import android.os.Bundle
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.view.WindowCompat
import androidx.core.view.doOnNextLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.model.SemesterEntity
import com.cherry.wakeupschedule.service.JwxtAccountManager
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.service.JwxtImportService
import com.cherry.wakeupschedule.service.SemesterManager
import com.cherry.wakeupschedule.service.toJwxtYearTerm
import com.cherry.wakeupschedule.ui.component.PageStatusController
import com.cherry.wakeupschedule.ui.component.createAppChip
import com.cherry.wakeupschedule.ui.component.themeColor
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.screen.classschedule.ClassCourseUi
import com.cherry.wakeupschedule.ui.screen.classschedule.ClassScheduleAdapter
import com.cherry.wakeupschedule.ui.screen.classschedule.NO_FIXED_DAY
import com.cherry.wakeupschedule.ui.screen.classschedule.currentWeekOf
import com.cherry.wakeupschedule.ui.screen.classschedule.filterByWeek
import com.cherry.wakeupschedule.ui.screen.classschedule.groupByDay
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.gxu.jwxt.JwxtClient
import com.gxu.jwxt.model.ClassScheduleResponse
import com.gxu.jwxt.model.CourseEntry
import com.gxu.jwxt.model.StudentProfile
import com.google.android.material.progressindicator.CircularProgressIndicator
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 班级课表页（只读）。
 *
 * - 顶部信息卡：班级 / 年级 / 专业（来自 [JwxtAccountManager.getProfile]）+ 当前学期
 *   （[SemesterManager.getCurrent]）。profile 为空说明未绑定教务或未导入个人信息，
 *   给「去绑定教务」入口；
 * - 已绑定则打开即自动查询一次：[JwxtAuthManager.doWithAuth] 里先把个人信息里的
 *   **展示名解析成教务 ID**（`classList()` 按班级名取 `bh_id`；专业名末尾括号取 `zyh_id`；
 *   年级直接用 `njdm_id`），再调
 *   `client.schedule().classDetail(year, term, classId, grade, majorCode)`；
 *   year/term 由当前学期 [toJwxtYearTerm] 换算（与导入流程同一口径）；
 * - 周次 chips：1..N 周（N 优先取响应 `getWeeks()` 的条数，回退学期总周数）。
 *   **切周只重排内存数据，不重新请求网络**；默认周由学期开始日期推算并夹在 1..N；
 * - 列表按「星期一…星期日」分组，组内按起始节次升序；周次过滤优先 oldzc 位掩码，
 *   再用 zcd 周次原文解析（复用 [JwxtImportService.parseWeekMask] / parseWeekBitmap）；
 * - 四态统一交给 [PageStatusController]：加载中 / 该周空课 / 查询失败（可重试）/ 内容。
 */
class ClassScheduleActivity : BaseActivity() {

    private lateinit var adapter: ClassScheduleAdapter
    private lateinit var recycler: RecyclerView
    private lateinit var status: PageStatusController

    private lateinit var weekRow: LinearLayout
    private lateinit var weekScroll: HorizontalScrollView
    private lateinit var classValue: TextView
    private lateinit var gradeValue: TextView
    private lateinit var majorValue: TextView
    private lateinit var semesterValue: TextView

    /** 当前学期的全量课程（内存缓存）：切周只在这份数据上过滤，不重新请求 */
    private var allCourses: List<ClassCourseUi> = emptyList()

    /** 可选周总数：响应 weeks.size 优先，回退当前学期 totalWeeks */
    private var weekCount = 0

    /** 当前选中的周（1 起） */
    private var selectedWeek = 1

    /** 由学期开始日期推算出的「本周」，用于空态文案与「回到本周」 */
    private var homeWeek = 1

    /** 是否已发起过查询：从绑定页返回时仅当从未查过才自动补查（失败交给状态层重试） */
    private var requested = false

    /** 上次发起查询时的「个人信息 + 学期」指纹：重绑/换学期后返回页面会自动重查 */
    private var loadedProfileKey: String? = null

    /** 查询进行中（由状态层的加载态驱动），避免重复请求 */
    private var querying = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_class_schedule)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setupPageHeader(findViewById(R.id.toolbar), "班级课表")

        weekRow = findViewById(R.id.ll_weeks)
        weekScroll = findViewById(R.id.scroll_weeks)
        classValue = findViewById(R.id.tv_class_value)
        gradeValue = findViewById(R.id.tv_grade_value)
        majorValue = findViewById(R.id.tv_major_value)
        semesterValue = findViewById(R.id.tv_semester_value)
        recycler = findViewById(R.id.rv_class_schedule)

        val loadingIndicator = findViewById<CircularProgressIndicator>(R.id.pb_loading)
        loadingIndicator.isIndeterminate = true
        loadingIndicator.setIndicatorColor(
            themeColor(com.google.android.material.R.attr.colorPrimary)
        )

        // 与成绩查询/考试安排页共用同一份四态实现
        status = PageStatusController(
            container = findViewById(R.id.ll_status),
            textView = findViewById(R.id.tv_status),
            loadingView = loadingIndicator,
            iconView = findViewById(R.id.iv_status_icon),
            actionView = findViewById(R.id.tv_status_action),
            listView = recycler,
            onLoadingChanged = { loading -> querying = loading }
        )

        adapter = ClassScheduleAdapter()
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        bindProfileInfo()
        if (JwxtAccountManager.isBound() && JwxtAccountManager.getProfile() != null) {
            queryClassSchedule()
        } else {
            showMissingProfileState()
        }
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        bindProfileInfo()

        val profile = JwxtAccountManager.getProfile()
        if (profile == null || !JwxtAccountManager.isBound()) {
            // 在别的页面解绑后返回：回到「去绑定」提示态（从未查询过的页面 onCreate 已展示）
            if (requested) showMissingProfileState()
            return
        }
        // 从绑定页返回、或当前学期在别处被切换过：自动重查；同一份数据不重复请求
        val key = profileKey(profile, SemesterManager.getCurrent()?.id ?: 0L)
        if (!querying && (!requested || key != loadedProfileKey)) {
            queryClassSchedule()
        }
    }

    // ── 信息卡 ────────────────────────────────────────────

    /** 顶部信息卡：班级/年级/专业来自个人信息，学期来自当前学期 */
    private fun bindProfileInfo() {
        val semester = SemesterManager.getCurrent()
        semesterValue.text = semester?.let {
            "${it.label} · ${it.academicYear} ${it.termName}"
        } ?: "未设置学期"

        val profile = JwxtAccountManager.getProfile()
        if (profile == null) {
            classValue.text = "—"
            gradeValue.text = "—"
            majorValue.text = "—"
            return
        }
        classValue.text = profile.className?.trim().orEmpty().ifBlank { "未填写" }
        gradeValue.text = formatGrade(profile.grade)
        majorValue.text = profile.major?.trim().orEmpty().ifBlank { "未填写" }
    }

    private fun formatGrade(grade: String?): String {
        val raw = grade?.trim().orEmpty()
        if (raw.isEmpty()) return "未填写"
        // 教务年级是年级代码（如 "2024"），补成便于阅读的「2024级」
        return if (raw.all { it.isDigit() }) "${raw}级" else raw
    }

    /** 查询上下文指纹：个人信息或当前学期任一变化，都视为需要重新查询 */
    private fun profileKey(profile: StudentProfile, semesterId: Long): String =
        "${profile.className}|${profile.grade}|${profile.major}|$semesterId"

    private fun openBindPage() {
        startActivity(Intent(this, BindJwxtActivity::class.java))
    }

    // ── 查询 ──────────────────────────────────────────────

    /**
     * 打开页面（以及首次绑定返回）后自动查询本班课表。
     *
     * 前置校验：个人信息里的班级/年级是 classDetail 的必填参数，缺失时直接给
     * 「去绑定教务」状态，不发无意义请求。
     *
     * 个人信息里存的是**展示名**（`className` = 「计算机科学与技术241」、
     * `major` = 「计算机科学与技术(0711)」），而 classDetail 要的是
     * `bh_id`（班级 ID，如「24071101」）/ `njdm_id`（年级代码）/ `zyh_id`（专业号，如「0711」）。
     * 直接传展示名服务端会查不到（返回空课表），因此在一次查询内先解析 ID：
     * - 班级 ID：`client.profile().classList()` 按班级名匹配取 `getId()`，匹配不到取第一个，
     *   整个解析异常时回退展示名（不阻断）；
     * - 专业号：先从专业展示名末尾括号提取（「计算机科学与技术(0711)」→「0711」），
     *   提取不到再用 `client.dictionary().majors(grade)` 按专业名匹配，仍取不到传空串。
     * classList / majors 只在「每次页面查询」时调用，切周不重复请求。
     */
    private fun queryClassSchedule() {
        if (querying) return

        val profile = JwxtAccountManager.getProfile()
        if (profile == null) {
            showMissingProfileState()
            return
        }
        val className = profile.className?.trim().orEmpty()
        val grade = profile.grade?.trim().orEmpty()
        if (className.isEmpty() || grade.isEmpty()) {
            showMissingClassInfoState()
            return
        }
        val semester = SemesterManager.getCurrent()
        if (semester == null) {
            showMissingSemesterState()
            return
        }

        val (year, term) = semester.toJwxtYearTerm()
        loadedProfileKey = profileKey(profile, semester.id)
        requested = true
        showStatus("正在从教务获取班级课表…", loading = true)

        lifecycleScope.launch {
            val result = JwxtAuthManager.doWithAuth { client ->
                // 展示名 → 教务 ID（一次查询解析一次，不随切周重复）
                val classId = resolveClassId(client, className)
                val majorCode = resolveMajorCode(client, profile, grade)

                val response = client.schedule().classDetail(year, term, classId, grade, majorCode)
                if (majorCode.isNotEmpty() && isCoursesEmpty(response)) {
                    // 专业号猜错时整班都可能查不到：退化为「只按班级 ID」再试一次
                    client.schedule().classDetail(year, term, classId, grade, "")
                } else {
                    response
                }
            }
            if (isFinishing || isDestroyed) return@launch
            result.onSuccess { response ->
                if (response == null) {
                    showQueryFailure("教务没有返回班级课表数据")
                } else {
                    renderResponse(response, semester)
                }
            }.onFailure { error ->
                showQueryFailure(error.message ?: "班级课表查询失败")
            }
        }
    }

    // ── 教务参数解析（展示名 → 接口 ID） ─────────────────

    /**
     * 解析 classDetail 的 `bh_id`（班级 ID）。
     *
     * `profile.className` 是展示名（如「计算机科学与技术241」），接口要的是班级 ID
     * （如「24071101」）：优先用 `StudentClass.getName` 精确匹配班级列表取
     * `StudentClass.getId`，匹配不到取列表第一个；解析失败回退展示名（保持不阻断）。
     */
    private fun resolveClassId(client: JwxtClient, className: String): String = try {
        val classes = client.profile().classList() ?: emptyList()
        val matched = classes.firstOrNull { it.name?.trim() == className } ?: classes.firstOrNull()
        matched?.id?.trim()?.takeIf { it.isNotEmpty() } ?: className
    } catch (_: Exception) {
        className
    }

    /**
     * 解析 classDetail 的 `zyh_id`（专业号，如「0711」）。
     *
     * 先取专业展示名末尾括号里的数字；没有括号时用 [client] 的专业字典
     * （`client.dictionary().majors(grade)`，需要年级代码）按去掉括号的专业名匹配；
     * 都取不到返回空串（classDetail 允许 zyh_id 为空，服务端按班级+年级查）。
     */
    private fun resolveMajorCode(client: JwxtClient, profile: StudentProfile, grade: String): String {
        val raw = profile.major?.trim().orEmpty()
        majorCodeInName(raw)?.let { return it }
        if (raw.isEmpty()) return ""
        val majorName = raw.substringBefore('(').substringBefore('（').trim()
        if (majorName.isEmpty()) return ""
        return try {
            val majors = client.dictionary().majors(grade) ?: emptyList()
            val matched = majors.firstOrNull { it.name?.trim() == majorName }
            matched?.id?.trim()?.takeIf { it.isNotEmpty() }
                ?: matched?.code?.trim()?.takeIf { it.isNotEmpty() }
                ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * 从「计算机科学与技术(0711)」这种专业展示名里提取**末尾括号**中的专业号。
     * 括号必须紧贴字符串结尾（允许括号后无其他内容），避免误取名称中间的括号。
     */
    private fun majorCodeInName(name: String): String? {
        val match = MAJOR_CODE_IN_NAME.find(name) ?: return null
        if (match.range.last != name.lastIndex) return null
        return match.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() }
    }

    /** 响应里是否没有任何理论课条目（实践课 sjkList 通常是空壳，不能用来判断「班里有课」） */
    private fun isCoursesEmpty(response: ClassScheduleResponse): Boolean =
        (response.getCourses() ?: emptyList()).isEmpty()

    private fun showQueryFailure(message: String) {
        AppToast.error(this, message)
        showStatus(
            text = "班级课表查询失败，请检查网络后重试",
            loading = false,
            iconRes = R.drawable.ic_mtrl_error_outline,
            actionText = "重试",
            action = { queryClassSchedule() }
        )
    }

    // ── 渲染 ──────────────────────────────────────────────

    /** 查询成功：转换课程、计算周数/默认周、建 chip 并渲染 */
    private fun renderResponse(response: ClassScheduleResponse, semester: SemesterEntity) {
        val theory = (response.getCourses() ?: emptyList()).mapNotNull { toCourseUi(it) }

        // 实践课（sjkList）通常是空壳条目：只并入「有周次信息 + 不与理论课重复」的，
        // 字段缺失的（没有课程名/周次）直接跳过，避免刷出一堆无信息卡片
        val theoryKeys = theory.mapTo(HashSet<String>()) { "${it.courseName}|${it.teacher}" }
        val practice = (response.getPracticeCourses() ?: emptyList())
            .mapNotNull { toCourseUi(it) }
            .filter { it.weekBitmap != 0L || it.weekText.isNotBlank() }
            .filterNot { "${it.courseName}|${it.teacher}" in theoryKeys }
            .distinctBy { "${it.courseName}|${it.teacher}|${it.weekText}" }

        allCourses = theory + practice

        weekCount = response.getWeeks()?.size?.takeIf { it > 0 }
            ?: SemesterManager.getTotalWeeks()
        homeWeek = currentWeekOf(resolveStartDate(semester, response), System.currentTimeMillis(), weekCount)
        selectedWeek = homeWeek

        buildWeekChips()
        renderSelectedWeek()
    }

    /**
     * 学期第一周周一 0 点：优先用本地学期记录的 startDate；
     * 尚未导入过日期时（0），退回班级课表响应里的 weekNum 起始日期（yyyy-MM-dd）。
     */
    private fun resolveStartDate(semester: SemesterEntity, response: ClassScheduleResponse): Long {
        if (semester.startDate > 0L) return semester.startDate
        val text = response.getSemesterStartDate() ?: return 0L
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(text)?.time ?: 0L
        }.getOrDefault(0L)
    }

    /** 只重排本地缓存：按当前周过滤 → 按星期分组 → 提交给列表 */
    private fun renderSelectedWeek() {
        if (allCourses.isEmpty()) {
            adapter.submit(emptyList())
            showStatus(
                text = "本学期暂无班级排课（可能该学期班级课表未开放）",
                loading = false,
                iconRes = R.drawable.ic_mtrl_calendar_month,
                actionText = "重新查询",
                action = { queryClassSchedule() }
            )
            return
        }

        val visible = filterByWeek(allCourses, selectedWeek)
        adapter.submit(groupByDay(visible))

        if (visible.isEmpty()) {
            if (selectedWeek == homeWeek) {
                showStatus(
                    text = "本周没有排课",
                    loading = false,
                    iconRes = R.drawable.ic_mtrl_calendar_month
                )
            } else {
                showStatus(
                    text = "第${selectedWeek}周没有排课",
                    loading = false,
                    iconRes = R.drawable.ic_mtrl_calendar_month,
                    actionText = "回到本周",
                    action = {
                        selectedWeek = homeWeek
                        buildWeekChips()
                        renderSelectedWeek()
                    }
                )
            }
        } else {
            hideStatus()
        }
    }

    // ── 周次 chips ────────────────────────────────────────

    private fun buildWeekChips() {
        weekRow.removeAllViews()
        if (weekCount <= 0) return
        for (week in 1..weekCount) {
            weekRow.addView(
                createAppChip(
                    label = "第${week}周",
                    selected = week == selectedWeek
                ) {
                    if (week != selectedWeek) {
                        selectedWeek = week
                        buildWeekChips()
                        renderSelectedWeek()
                    }
                }
            )
        }
        // 重建之后把选中周滚到可见范围（打开页面默认停在本周）
        weekScroll.doOnNextLayout { scrollSelectedChipIntoView() }
    }

    private fun scrollSelectedChipIntoView() {
        val chip = weekRow.getChildAt(selectedWeek - 1) ?: return
        weekScroll.smoothScrollTo((chip.left - dp(12)).coerceAtLeast(0), 0)
    }

    // ── 状态层 / 前置状态 ─────────────────────────────────

    private fun showMissingProfileState() {
        resetLoadedState()
        val bound = JwxtAuthManager.isBound()
        showStatus(
            text = if (bound) {
                "请先在教务导入中获取个人信息（重新绑定教务账号即可重新导入）"
            } else {
                "请先绑定教务账号，绑定后会自动导入个人信息"
            },
            loading = false,
            iconRes = R.drawable.ic_mtrl_info,
            actionText = "去绑定教务",
            action = { openBindPage() }
        )
    }

    private fun showMissingClassInfoState() {
        resetLoadedState()
        showStatus(
            text = "个人信息缺少班级或年级，无法查询班级课表，请重新绑定教务账号",
            loading = false,
            iconRes = R.drawable.ic_mtrl_info,
            actionText = "去绑定教务",
            action = { openBindPage() }
        )
    }

    private fun showMissingSemesterState() {
        resetLoadedState()
        showStatus(
            text = "还没有学期信息，请重新绑定教务账号以初始化学期",
            loading = false,
            iconRes = R.drawable.ic_mtrl_info,
            actionText = "去绑定教务",
            action = { openBindPage() }
        )
    }

    private fun resetLoadedState() {
        allCourses = emptyList()
        weekCount = 0
        selectedWeek = 1
        homeWeek = 1
        adapter.submit(emptyList())
        weekRow.removeAllViews()
    }

    // ── 教务条目 → UI 模型 ────────────────────────────────

    /**
     * [CourseEntry] → [ClassCourseUi]。
     *
     * - 星期取 `xqj`（1..7），缺失/非法归入「未安排时间」；
     * - 教师直接取 [CourseEntry.getTeacherName]（其内部已实现 `xm` 为空时回退 `jsxm`）；
     * - 节次文本优先 `jcs`，为空回退 `jc`；
     * - 周次原文优先 `zcd`，实践课回退 `qsjsz`；
     * - 周次位图见 [weekBitmapOf]；没有课程名的条目直接跳过。
     */
    private fun toCourseUi(entry: CourseEntry): ClassCourseUi? {
        val courseName = entry.getCourseName()?.trim().orEmpty()
        if (courseName.isEmpty()) return null

        val dayOfWeek = entry.getWeekday()
            ?.trim()
            ?.toIntOrNull()
            ?.takeIf { it in 1..7 }
            ?: NO_FIXED_DAY
        val teacher = entry.getTeacherName()?.trim().orEmpty()
        val classroom = entry.getClassroom()?.trim().orEmpty()
        val weeks = entry.getWeeks()?.trim()?.takeIf { it.isNotEmpty() }
            ?: entry.getPracticePeriodRange()?.trim().orEmpty()

        return ClassCourseUi(
            dayOfWeek = dayOfWeek,
            courseName = courseName,
            teacher = teacher,
            classroom = classroom,
            periodText = periodLabel(entry),
            weekText = weeks,
            weekBitmap = weekBitmapOf(entry),
            startPeriod = startPeriodOf(entry)
        )
    }

    /**
     * 周次位图：优先 `oldzc` 位掩码（[JwxtImportService.parseWeekMask]），
     * 其次 `zcd` 周次原文，最后实践课的 `qsjsz`（起止教学周）。
     * 都解析不出返回 0L —— 此时 [ClassCourseUi.weekText] 是否为空决定该课是否每周都显示。
     */
    private fun weekBitmapOf(entry: CourseEntry): Long {
        var bitmap = JwxtImportService.parseWeekMask(entry.getWeekMask())
        if (bitmap == 0L) {
            bitmap = JwxtImportService.parseWeekBitmap(entry.getWeeks()?.trim().orEmpty())
        }
        if (bitmap == 0L) {
            bitmap = JwxtImportService.parseWeekBitmap(
                entry.getPracticePeriodRange()?.trim().orEmpty()
            )
        }
        return bitmap
    }

    /** 原始节次文本：优先 jcs（如 "1-2"），为空回退 jc（如 "1-2节"） */
    private fun rawPeriod(entry: CourseEntry): String =
        entry.getPeriodNum()?.trim()?.takeIf { it.isNotEmpty() }
            ?: entry.getPeriod()?.trim()?.takeIf { it.isNotEmpty() }
            ?: ""

    /** 展示用节次文本：统一成「第1-2节」 */
    private fun periodLabel(entry: CourseEntry): String {
        val raw = rawPeriod(entry)
        if (raw.isEmpty()) return ""
        val cleaned = raw.removePrefix("第").removeSuffix("节")
        return if (cleaned.isEmpty()) raw else "第${cleaned}节"
    }

    /** 起始节次（用于组内排序）；解析不出返回 0 */
    private fun startPeriodOf(entry: CourseEntry): Int =
        PERIOD_START.find(rawPeriod(entry))?.value?.toIntOrNull() ?: 0

    // ── 状态 / 工具 ───────────────────────────────────────

    private fun showStatus(
        text: String,
        loading: Boolean,
        @DrawableRes iconRes: Int? = null,
        actionText: String? = null,
        action: (() -> Unit)? = null
    ) = status.show(text, loading, iconRes, actionText, action)

    private fun hideStatus() = status.hide()

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        /** 节次文本里的第一个数字（起始节次） */
        private val PERIOD_START = Regex("""\d+""")

        /** 专业展示名末尾括号里的专业号，如「计算机科学与技术(0711)」→「0711」 */
        private val MAJOR_CODE_IN_NAME = Regex("""[（(](\d{4,})[)）]""")
    }
}
