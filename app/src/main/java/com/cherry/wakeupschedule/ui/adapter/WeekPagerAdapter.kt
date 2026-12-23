package com.cherry.wakeupschedule.ui.adapter

import android.content.Context
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.ui.screen.exam.ExamScheduleStats
import com.cherry.wakeupschedule.ui.screen.schedule.placeExam
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.text.style.RelativeSizeSpan
import androidx.core.view.isVisible
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.text.inSpans
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.model.Course
import com.cherry.wakeupschedule.service.TimeTableManager
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.screen.schedule.SchedulePageDetailDialog
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.widget.OverlapBadgeView
import com.cherry.wakeupschedule.ui.widget.VerticalScrollView
import com.cherry.wakeupschedule.ui.theme.setTextSizeRes
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * ViewPager2 适配器。
 * 完全模仿原始 app：RecyclerView.Adapter + 代码构建 View（网格零 XML inflation）+ 每页直接渲染。
 *
 * 每页结构：日期栏（item_date_header.xml）+ 周网格。日期栏放在页内是为了让它随页面一起横向滚动，
 * 这样左右滑周时日期栏与课表天然 1:1 跟手，不需要任何滚动同步代码。
 */
class WeekPagerAdapter(
    totalWeeks: Int,
    initialCellHeightDp: Int,
    var onImport: (() -> Unit)? = null
) : RecyclerView.Adapter<WeekPagerAdapter.WeekViewHolder>() {

    /** 当前课程格子高度（设计 dp），随「我的 → 外观 → 课表」的设置变化 */
    var cellHeightDp: Int = initialCellHeightDp
        private set

    /** 课程格子是否显示教室 / 教师（课程名恒显示），随「课表外观 → 课程内容」的设置变化 */
    var showClassroom: Boolean = true
        private set
    var showTeacher: Boolean = true
        private set

    /** 课程格子边框颜色（ARGB），随「课表外观 → 边框颜色」的设置变化 */
    var borderColor: Int = DEFAULT_BORDER_COLOR
        private set

    /** 边框是否跟随课程颜色：开启后每格描边 = 该课不透明课程色，自定义色暂不生效 */
    var borderFollowCourse: Boolean = false
        private set

    /**
     * 课表底部留白：**写死常开**，不再提供开关（滚动内容末尾追加约 15% 屏高的空白）。
     *
     * 需求：默认就有，用户不需要/不应该关掉它；导出图不需要这段空白，[createExportPage] 里单独传 false。
     */
    private val bottomBlankEnabled: Boolean = true

    /** 「高亮当日」：**写死常开**，不再提供开关（日期蓝框之外，为当日整列追加主色淡底） */
    private val highlightToday: Boolean = true

    private var allCourses: List<Course> = emptyList()

    // 只在新数据第一次展示时错峰入场，预加载的相邻周始终可见。
    private var entrancePosition: Int? = null

    /**
     * 每周预计算的课程分组（过滤「本周有课 + 有固定时间」→ 按重叠分组 → 组内优先级排序）。
     * 只依赖课程数据，bind 不再每次全量 filter + groupBy + sort；updateData 时整体失效。
     *
     * 结构：外层 = 卡片（组），内层 = 该格重叠的课程（已按优先级排序，第 0 个即主课程）。
     */
    private var weekGroupsCache = arrayOfNulls<List<List<Course>>>(totalWeeks)
    private val totalWeeks get() = weekGroupsCache.size

    /** 切学期和刷新都可能改变周数，页数与分组缓存始终使用同一长度。 */
    fun updateTotalWeeks(weeks: Int) {
        if (weeks == totalWeeks) return
        require(weeks > 0)
        weekGroupsCache = arrayOfNulls(weeks)
        entrancePosition = null
        notifyDataSetChanged()
    }

    /** 学期开始日期（epoch ms；0 = 未设置 → 日期栏保留占位文案） */
    private var semesterStartDate: Long = 0L

    /** 当前周，用于日期栏「今天」高亮（0 = 不高亮） */
    private var currentWeek: Int = 0

    fun updateData(courses: List<Course>) {
        // 同一份列表重复下发（LiveData 重复通知）时内容不会变，没必要整页重绑
        if (courses === allCourses) return
        allCourses = courses
        // 课程数据变了：按周预计算的筛选/分组结果全部失效（外观设置变化不影响它）
        weekGroupsCache.fill(null)
        entrancePosition = null
        notifyDataSetChanged()
    }

    fun requestEntrance(position: Int) {
        if (position in 0 until totalWeeks && Motion.enabled()) entrancePosition = position
    }

    /**
     * 强制第 [position] 页重播一次格子入场。
     * 用于刷新成功这类"数据已落位、但入场被 loading 遮罩挡住"的场景，等遮罩收起后再调用。
     */
    fun replayEntranceForCurrent(pager: ViewPager2, position: Int) {
        if (!Motion.enabled()) return
        if (position !in 0 until totalWeeks) return
        val holder = findViewHolder(pager, position)
        entrancePosition = if (holder == null) position else null
        holder?.playCourseEntrance()
    }

    /** 取某页当前绑定的 ViewHolder（ViewPager2 内部的 RecyclerView 直接按 adapter position 查） */
    private fun findViewHolder(pager: ViewPager2, position: Int): WeekViewHolder? {
        val recycler = pager.getChildAt(0) as? RecyclerView ?: return null
        return recycler.findViewHolderForAdapterPosition(position) as? WeekViewHolder
    }

    /**
     * 取第 [week] 周要渲染的课程分组（首次访问该周时计算并缓存）。
     * 分组顺序与旧实现一致：groupBy 保持「首次出现顺序」，决定卡片叠放（z 序）；
     * 组内用 sortedBy（稳定排序）与旧实现的 sortedWith(compareBy) 结果逐一相同。
     */
    private fun weekCourseGroups(week: Int): List<List<Course>> {
        val index = week - 1
        if (index !in weekGroupsCache.indices) return emptyList()
        weekGroupsCache[index]?.let { return it }
        // 实践课没有固定星期/节次，放不进网格（只在总课表列出）
        val weekCourses = allCourses.filter { it.isActiveInWeek(week) && it.hasFixedTime() }
        val groups: List<List<Course>> = if (weekCourses.isEmpty()) {
            emptyList()
        } else {
            weekCourses.groupBy { Triple(it.dayOfWeek, it.startTime, it.endTime) }
                .map { (_, group) -> group.sortedBy { courseSortKey(it) } }
        }
        weekGroupsCache[index] = groups
        return groups
    }

    /**
     * 更新日期栏所需的学期上下文。
     * 日期栏在每页内部，值变了只需重绑日期栏，不必重建课程卡片（走 payload 分支）。
     */
    fun setWeekContext(semesterStartDate: Long, currentWeek: Int) {
        if (this.semesterStartDate == semesterStartDate && this.currentWeek == currentWeek) return
        this.semesterStartDate = semesterStartDate
        this.currentWeek = currentWeek
        notifyItemRangeChanged(0, totalWeeks, PAYLOAD_WEEK_CONTEXT)
    }

    /**
     * 更新格子高度并重排课表；值未变时直接返回，避免每次切 tab 白刷一遍。
     * 时间轴行高缓存在 ViewHolder 里，所以必须让 bind 重跑（见 WeekViewHolder 的重建条件）。
     */
    fun setCellHeightDp(dp: Int) {
        if (dp == cellHeightDp) return
        cellHeightDp = dp
        notifyDataSetChanged()
    }

    /**
     * 更新课程格子的显示内容（教室 / 教师）；值未变时直接返回，避免每次切 tab 白刷一遍。
     * 文字是 bind 时拼进同一个 TextView 的，所以改开关同样要重绑。
     */
    fun setContentVisibility(showClassroom: Boolean, showTeacher: Boolean) {
        if (showClassroom == this.showClassroom && showTeacher == this.showTeacher) return
        this.showClassroom = showClassroom
        this.showTeacher = showTeacher
        notifyDataSetChanged()
    }

    /** 更新格子边框颜色；值未变时直接返回，避免每次切 tab 白刷一遍 */
    fun setBorderColor(color: Int) {
        if (color == borderColor) return
        borderColor = color
        notifyDataSetChanged()
    }

    /** 更新「边框跟随课程颜色」；值未变时直接返回 */
    fun setBorderFollowCourse(follow: Boolean) {
        if (follow == borderFollowCourse) return
        borderFollowCourse = follow
        notifyDataSetChanged()
    }

    private var exams = emptyList<ExamScheduleEntity>()

    fun updateExams(entries: List<ExamScheduleEntity>) {
        val ordered = entries.sortedBy { ExamScheduleStats.startAt(it.examTime) ?: Long.MAX_VALUE }
        if (ordered == exams) return
        exams = ordered
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = totalWeeks

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): WeekViewHolder {
        return WeekViewHolder(parent.context)
    }

    override fun onBindViewHolder(holder: WeekViewHolder, position: Int) {
        val week = position + 1
        holder.bind(week, weekCourseGroups(week), cellHeightDp, semesterStartDate, currentWeek,
            showClassroom, showTeacher, borderColor, borderFollowCourse, bottomBlankEnabled,
            highlightToday, if (allCourses.isEmpty()) onImport else null, exams, allCourses)
        if (entrancePosition == position) {
            entrancePosition = null
            holder.playCourseEntrance()
        }
    }

    /**
     * 导出用：按当前数据 + 外观设置构建「第 [week] 周」的整页课表视图（未 attach 到窗口）。
     *
     * 与屏幕上显示的一页复用同一套代码（[WeekViewHolder.buildPageRoot] 建结构 +
     * [WeekViewHolder.bind] 绑数据），只是把容器从「屏幕内滚动」改成「按内容展开」，
     * 见 [WeekViewHolder.prepareForExport]。调用方（[ScheduleExportRenderer]）负责
     * 离屏 measure/layout/draw，因此这里返回的 View 不要再手动加到任何父容器。
     */
    fun createExportPage(context: Context, week: Int): View {
        val holder = WeekViewHolder(context)
        holder.bind(
            week, weekCourseGroups(week), cellHeightDp, semesterStartDate, currentWeek,
            showClassroom, showTeacher, borderColor, borderFollowCourse,
            // 底部留白只服务于屏幕滚动，导出图里不要
            bottomBlankEnabled = false,
            highlightToday = highlightToday, exams = exams, courses = allCourses
        )
        val density = context.resources.displayMetrics.density
        holder.prepareForExport(
            maxNodes = TimeTableManager.getInstance(context).getMaxNodes(),
            cellHeightPx = (cellHeightDp * density).roundToInt()
        )
        return holder.itemView
    }

    /** 页面被 ViewPager2 回收复用：先落终态，避免入场动效残留到下一次使用 */
    override fun onViewRecycled(holder: WeekViewHolder) {
        super.onViewRecycled(holder)
        holder.showCourseCardsFinal()
    }

    /** 页面移出窗口（含进缓存）时也落终态：缓存视图可能不再走 bind 就被复用，残留 alpha=0 会变成空白格子 */
    override fun onViewDetachedFromWindow(holder: WeekViewHolder) {
        super.onViewDetachedFromWindow(holder)
        holder.showCourseCardsFinal()
    }

    /** 只有日期栏上下文变化时走这条轻量分支，避免整页重建课程卡片 */
    override fun onBindViewHolder(
        holder: WeekViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (exams.isEmpty() && payloads.contains(PAYLOAD_WEEK_CONTEXT)) {
            holder.bindDateHeader(position + 1, semesterStartDate, currentWeek)
            // 周上下文变化可能改变「今天在哪列/是否本周」，列淡底跟着日期栏一起轻量刷新
            holder.bindTodayColumn(highlightToday, 0f)
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    class WeekViewHolder(context: Context) : RecyclerView.ViewHolder(
        buildPageRoot(context)
    ) {
        // ── 缓存的 view 引用 ──
        private val dateHeader: ViewGroup
        private val scrollView: VerticalScrollView
        private val timeAxis: LinearLayout
        private val courseContainer: FrameLayout
        private var emptyView: View? = null
        private val bottomSpacer: View
        private var monday: java.time.LocalDate? = null

        // ── 日期栏 ──
        private val dateViews: Array<TextView>
        private val yearView: TextView

        /** 「高亮当日」的当日列淡底：holder 级复用，attach/detach 由 bindTodayColumn 管理 */
        private val todayColumnView = View(itemView.context)

        /** 当日列淡底的 drawable：holder 级复用，每次按当前主题重设颜色/圆角（避免每 bind new 一个） */
        private val todayColumnDrawable = GradientDrawable()

        /** 今天在本页的列下标（bindDateHeader 算出；-1 = 学期未设置或今天不在本页） */
        private var todayColumnIndex = -1

        /** 当日列最近一次使用的列宽 px（payload 轻量刷新时复用，避免重算） */
        private var lastCellWidthPx = 0f

        /** 日期栏渲染复用实例，避免每次 bind 重新分配 Calendar / Formatter */
        private val headerCal = Calendar.getInstance()
        private val todayCal = Calendar.getInstance()
        private val headerDateFormat = SimpleDateFormat("M月d日", Locale.CHINA)

        /** 解析主题属性复用的 TypedValue（bind / 时间轴构建里会多次用到，避免每次 new） */
        private val themeTypedValue = android.util.TypedValue()

        private var axisBuilt = false
        private var builtNodes = 0

        /** 上次构建时间轴所用的格子高度 px；高度变了必须重建，否则行高停在旧值 */
        private var builtCellHeight = 0
        private val courseColors: IntArray get() = ThemeManager.getCourseColors()

        /** 当前这页创建的课程卡片（bind 时重建），用于错峰入场；顺序即创建顺序 */
        private val courseCards = ArrayList<View>()

        /** 当前显示的重叠课程弹窗，防止连点叠加 */
        private var overlapPickerDialog: android.app.Dialog? = null

        init {
            val root = itemView as LinearLayout
            // 页面结构：日期栏 + 周网格。日期栏在页内，因此和网格共用同一次横向滚动
            dateHeader = root.getChildAt(0) as ViewGroup
            scrollView = root.getChildAt(1) as VerticalScrollView
            // 滚动内容：网格行 + 可选的底部留白（见 bind）
            val scrollContent = scrollView.getChildAt(0) as LinearLayout
            val contentLayout = scrollContent.getChildAt(0) as LinearLayout
            bottomSpacer = scrollContent.getChildAt(1)
            timeAxis = contentLayout.getChildAt(0) as LinearLayout
            courseContainer = contentLayout.getChildAt(1) as FrameLayout

            dateViews = arrayOf(
                R.id.tv_date_1, R.id.tv_date_2, R.id.tv_date_3,
                R.id.tv_date_4, R.id.tv_date_5, R.id.tv_date_6, R.id.tv_date_7
            ).map { dateHeader.findViewById<TextView>(it) }.toTypedArray()
            yearView = dateHeader.findViewById(R.id.tv_year_value)
        }

        /**
         * 渲染本页日期栏（本页 = 第 week 周）。
         * 未设置学期日期时只显示周几，避免复用旧学期日期。
         * 「今天」仍用蓝框标出；命中时记下 [todayColumnIndex]，
         * 供 [bindTodayColumn] 在「高亮当日」开启时画整列淡底。
         */
        fun bindDateHeader(week: Int, semesterStartDate: Long, currentWeek: Int) {
            todayColumnIndex = -1
            val weekdays = "一二三四五六日"
            monday = null
            if (semesterStartDate == 0L) {
                yearView.text = "节次"
                dateViews.forEachIndexed { index, tv ->
                    tv.text = weekdays[index].toString()
                    tv.contentDescription = "星期" + tv.text
                    tv.background = null
                    tv.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
                }
                return
            }

            headerCal.timeInMillis = semesterStartDate
            headerCal.add(Calendar.WEEK_OF_YEAR, week - 1)
            headerCal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            monday = java.time.LocalDate.of(headerCal.get(Calendar.YEAR), headerCal.get(Calendar.MONTH) + 1,
                headerCal.get(Calendar.DAY_OF_MONTH))
            yearView.text = headerCal.get(Calendar.YEAR).toString() + "\n" +
                    (headerCal.get(Calendar.MONTH) + 1) + "月"

            val today = todayCal
            // 复用同一个 Calendar，只更新时间；取到的年月日与每次新建实例完全一致
            today.timeInMillis = System.currentTimeMillis()
            // 今天方块底色是 colorPrimary（浅色主题为深色、深色主题为亮色），
            // 字体用 colorOnPrimary 与之反色：浅色主题白字、深色主题深字
            val todayTextColor = themeColor(com.google.android.material.R.attr.colorOnPrimary)
            val normalTextColor =
                themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant)
            val isCurrentWeek = week == currentWeek

            dateViews.forEachIndexed { index, tv ->
                val day = headerCal.get(Calendar.DAY_OF_MONTH)
                val number = if (index > 0 && day == 1) {
                    (headerCal.get(Calendar.MONTH) + 1).toString() + "/1"
                } else day.toString()
                tv.text = buildSpannedString {
                    append(weekdays[index])
                    append('\n')
                    inSpans(RelativeSizeSpan(1.26f)) { bold { append(number) } }
                }
                val isToday = isCurrentWeek &&
                        headerCal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) &&
                        headerCal.get(Calendar.YEAR) == today.get(Calendar.YEAR)
                tv.contentDescription = (if (isToday) "今天，" else "") +
                        headerDateFormat.format(headerCal.time) + "，星期" + weekdays[index]
                if (isToday) {
                    tv.setBackgroundResource(R.drawable.bg_date_selected)
                    // 颜色没变不重设：setTextColor(int) 每次都会新建 ColorStateList
                    if (tv.currentTextColor != todayTextColor) tv.setTextColor(todayTextColor)
                    todayColumnIndex = index
                } else {
                    tv.background = null
                    if (tv.currentTextColor != normalTextColor) tv.setTextColor(normalTextColor)
                }
                headerCal.add(Calendar.DAY_OF_MONTH, 1)
            }
        }

        /**
         * 「高亮当日」的当日列淡底：周微缩地图小组件同款画法——主色 10% 淡底、8dp 圆角，
         * 作为 courseContainer 第一个孩子垫在课程卡之下（半透明卡片与 2dp 间隙处会透出）。
         * 依赖 [bindDateHeader] 算出的 [todayColumnIndex]，须在其后调用；空课表页不画。
         * [cellWidthPx] 传 0 表示复用上次的列宽（payload 轻量刷新路径）。
         */
        fun bindTodayColumn(highlightToday: Boolean, cellWidthPx: Float) {
            if (cellWidthPx > 0f) lastCellWidthPx = cellWidthPx
            val show = highlightToday && todayColumnIndex >= 0 &&
                    scrollView.isVisible && lastCellWidthPx > 0f
            if (!show) {
                (todayColumnView.parent as? ViewGroup)?.removeView(todayColumnView)
                return
            }
            if (todayColumnView.parent == null) courseContainer.addView(todayColumnView, 0)
            val density = itemView.context.resources.displayMetrics.density
            // 复用同一个 drawable，只重设颜色/圆角：最终视觉与「每次新建同参数 drawable」逐像素一致
            todayColumnDrawable.cornerRadius = 8 * density
            todayColumnDrawable.setColor(
                ColorUtils.setAlphaComponent(
                    themeColor(com.google.android.material.R.attr.colorPrimary), 26
                )
            )
            if (todayColumnView.background !== todayColumnDrawable) {
                todayColumnView.background = todayColumnDrawable
            }
            val widthPx = lastCellWidthPx.toInt()
            val marginPx = (todayColumnIndex * lastCellWidthPx).toInt()
            val lp = todayColumnView.layoutParams
            // 宽/位置没变就不重设 LayoutParams，省掉一次整列淡底的重新布局
            if (lp !is FrameLayout.LayoutParams || lp.width != widthPx ||
                lp.height != ViewGroup.LayoutParams.MATCH_PARENT || lp.marginStart != marginPx
            ) {
                todayColumnView.layoutParams = FrameLayout.LayoutParams(
                    widthPx, ViewGroup.LayoutParams.MATCH_PARENT
                ).apply { marginStart = marginPx }
            }
        }

        /** 取主题色（浅色/深色自适应） */
        private fun themeColor(attr: Int): Int {
            itemView.context.theme.resolveAttribute(attr, themeTypedValue, true)
            return themeTypedValue.data
        }

        fun bind(
            week: Int,
            groups: List<List<Course>>,
            cellHeightDp: Int,
            semesterStartDate: Long,
            currentWeek: Int,
            showClassroom: Boolean,
            showTeacher: Boolean,
            borderColor: Int,
            borderFollowCourse: Boolean,
            bottomBlankEnabled: Boolean,
            highlightToday: Boolean,
            onImport: (() -> Unit)? = null,
            exams: List<ExamScheduleEntity> = emptyList(),
            courses: List<Course> = emptyList()
        ) {
            // 复用页时先复位上一轮的翻页景深（缩放/透明度/日期栏视差），避免继承残留状态
            resetPageDepthTransform(itemView)
            // 日期栏先渲染：下面「暂无课程」会提前 return，不能漏掉日期栏；
            // 且当日列淡底依赖它算出的 todayColumnIndex
            bindDateHeader(week, semesterStartDate, currentWeek)
            // 重建卡片前先清空入场候选列表（本页的卡片会全部重建）
            courseCards.clear()

            val ctx = itemView.context
            val timeTable = TimeTableManager.getInstance(ctx)
            val maxNodes = timeTable.getMaxNodes()
            val weekExams = monday?.let { first ->
                val slots = timeTable.getTimeSlots().filter { it.node in 1..maxNodes }
                exams.mapNotNull { placeExam(it, first, week, courses, slots) }
            }.orEmpty()
            val hasBlocks = groups.isNotEmpty() || weekExams.isNotEmpty()
            // 空状态用可视区域居中，避免节次轴把绑定入口挤到屏幕之外。
            scrollView.isVisible = hasBlocks
            if (!hasBlocks) {
                courseContainer.removeAllViews()
                // 只在遇到空周时创建插画和导入按钮，翻到有课的周无需加载。
                val root = itemView as ViewGroup
                val empty = emptyView ?: LayoutInflater.from(ctx)
                    .inflate(R.layout.view_empty_week, root, false).also {
                        val config = ctx.resources.configuration
                        if (config.screenHeightDp < 650 || config.fontScale >= 1.5f) {
                            val art = it.findViewById<View>(R.id.empty_campus)
                            if (config.screenHeightDp < 450) art.visibility = View.GONE
                            else art.layoutParams.height = (64 * ctx.resources.displayMetrics.density).toInt()
                        }
                        root.addView(it)
                        emptyView = it
                    }
                empty.isVisible = true
                empty.findViewById<TextView>(R.id.empty_title).setText(
                    if (onImport == null) R.string.empty_week else R.string.empty_welcome
                )
                empty.findViewById<TextView>(R.id.empty_hint).setText(
                    if (onImport == null) R.string.empty_week_hint else R.string.tools_hero_subtitle
                )
                empty.findViewById<View>(R.id.import_schedule).apply {
                    isVisible = onImport != null
                    setOnClickListener { onImport?.invoke() }
                }
                return
            }
            emptyView?.isVisible = false
            val density = ctx.resources.displayMetrics.density
            // 按 dp × 当前密度换算：与「字体大小」档位（改写 densityDpi）保持一致，格子与文字同步缩放
            val cellHeight = (cellHeightDp * density).roundToInt()

            // ── 时间轴（只构建一次，或节点数/格子高度变化时重建） ──
            if (!axisBuilt || builtNodes != maxNodes || builtCellHeight != cellHeight) {
                timeAxis.removeAllViews()
                val slots = timeTable.getTimeSlots()
                for (node in 1..maxNodes) {
                    val slot = slots.find { it.node == node }
                    val timeView = buildTimeSlotView(ctx, node, slot?.startTime, slot?.endTime, cellHeight)
                    timeAxis.addView(timeView)
                }
                axisBuilt = true
                builtNodes = maxNodes
                builtCellHeight = cellHeight
            }

            // ── 同步计算 cell 宽度（时间轴宽度与日期栏占位列同源） ──
            val timeAxisWidth = ctx.resources.getDimensionPixelSize(R.dimen.time_axis_width)
            val contentWidth = ctx.resources.displayMetrics.widthPixels - timeAxisWidth
            if (contentWidth <= 0) return

            // ── 底部留白（写死常开）：网格之下追加 BOTTOM_BLANK_RATIO(15%) 屏高的空白，
            //    让底部课程能上滑到屏幕中部查看；空白不带时间轴与行线，与页面背景无缝 ──
            if (bottomBlankEnabled) {
                bottomSpacer.visibility = View.VISIBLE
                val blankHeight =
                    (ctx.resources.displayMetrics.heightPixels * BOTTOM_BLANK_RATIO).toInt()
                // 高度没变就不重排滚动内容（旧实现每次 bind 都 requestLayout 一次）
                if (bottomSpacer.layoutParams.height != blankHeight) {
                    bottomSpacer.layoutParams.height = blankHeight
                    bottomSpacer.requestLayout()
                }
            } else {
                bottomSpacer.visibility = View.GONE
            }

            // ── 重建课程卡片 ──
            courseContainer.removeAllViews()
            val gapPx = (2 * density).toInt()
            val cellWidth = contentWidth / 7f
            // 「高亮当日」（写死常开）：当日列淡底垫在卡片之下（clear 后第 0 位，先于卡片循环）
            bindTodayColumn(highlightToday, cellWidth)
            val colors = courseColors
            val palette = ThemeManager.currentPalette(ctx)

            // 考试后绘制，覆盖的课程和其他考试仍可从 +N 打开。
            val blocks = groups + weekExams.map { listOf(it.cell) }
            for ((index, group) in blocks.withIndex()) {
                val entry = weekExams.getOrNull(index - groups.size)
                val exam = entry?.exam
                val sorted = if (entry == null) group else group + blocks.filter { other ->
                    val cell = other.first()
                    cell !== entry.cell && cell.dayOfWeek == entry.cell.dayOfWeek &&
                        cell.startTime <= entry.cell.endTime && cell.endTime >= entry.cell.startTime
                }.flatten()
                // 组内已按优先级排序：第 0 个就是主课程（决定颜色/位置）
                val primary = sorted[0]

                val ci = if (primary.color > 0) (primary.color - 1) % colors.size else 0
                val bgColor = palette.scheduleBlock(colors[ci])
                val strokeColor = if (borderFollowCourse) colors[ci] else borderColor

                val rowStart = (primary.startTime - 1).coerceIn(0, maxNodes - 1)
                val span = (primary.endTime - primary.startTime + 1).coerceAtLeast(1)
                    .coerceAtMost(maxNodes - rowStart)
                val dayCol = (primary.dayOfWeek - 1).coerceIn(0, 6)

                val cardW = (cellWidth - 2 * gapPx).toInt()
                val cardH = cellHeight * span - 2 * gapPx
                val leftMargin = (dayCol * cellWidth + gapPx).toInt()
                val topMargin = rowStart * cellHeight + gapPx

                val cardBg = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = 10 * density
                    setStroke((2 * density).toInt(), strokeColor)
                }

                val card = FrameLayout(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(cardW, cardH).apply {
                        setMargins(leftMargin, topMargin, 0, 0)
                    }
                    background = RippleDrawable(
                        ColorStateList.valueOf(ColorUtils.setAlphaComponent(Color.WHITE, 38)), cardBg, null
                    )
                    setOnClickListener { v ->
                        // 入场还没播完就被点击：先落到终态，避免 pulse 取消入场动画后
                        // 卡片停在半透明/位移未归零（列表复用安全）
                        v.alpha = 1f
                        v.translationY = 0f
                        // 点击确认：卡片轻微脉冲（B3 弹层是自底部滑入的 bottom sheet，不做 pivot 缩放）
                        Motion.pulse(this, scale = 1.04f, duration = Motion.FAST)
                        if (exam != null) {
                            SchedulePageDetailDialog.show(ctx, listOf(primary), colors,
                                SchedulePageDetailDialog.Source.WEEK, week, exam)
                        } else if (sorted.size > 1) {
                            showOverlapPicker(ctx, sorted, colors, week) { cell ->
                                weekExams.firstOrNull { it.cell === cell }?.exam
                            }
                        } else {
                            SchedulePageDetailDialog.show(
                                ctx, listOf(primary), colors,
                                SchedulePageDetailDialog.Source.WEEK, displayWeek = week
                            )
                        }
                    }
                    // 不要在 DOWN 上做缩放按压：课程格在 VerticalScrollView 里，
                    // 手指按下准备上下滚动时格子会先缩再回弹，纵向滑动会变得「粘手」。
                    // 按压反馈只保留点击成功后的 Motion.pulse（上面 onClick 里），
                    // 不影响滚动手感，也保留了「点到了」的 Q 弹确认。
                }

                // 课程名恒显示；教室/教师按「课表外观 → 课程内容」的开关取舍，空值本来就跳过
                val label = buildSpannedString {
                    bold { append(primary.name) }
                    inSpans(RelativeSizeSpan(0.92f)) {
                        if (entry != null) append('\n').append(entry.start)
                        if ((entry != null || showClassroom) && primary.classroom.isNotBlank()) append('\n').append(primary.classroom)
                        if (entry == null && showTeacher && primary.teacher.isNotBlank()) append('\n').append(primary.teacher)
                    }
                }

                // 调课是按「具体周次」命中的：只有本周这次课被调课才标角标。
                // v1 用的是课程级 isAdjusted，导致某周有调课整学期都显示；v2 改为按当前绑定周判断
                val tagged = exam != null || primary.isAdjustedInWeek(week)

                val tv = TextView(ctx).apply {
                    text = label
                    includeFontPadding = false
                    setTextSizeRes(if (cardW >= 51 * density) R.dimen.text_course else R.dimen.text_label)
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(Color.WHITE)
                    setShadowLayer(density, 0f, 0.5f * density, 0x55000000)
                    gravity = Gravity.CENTER
                    // 本周调课：顶部让出角标高度，课程名（及教室/教师行）从角标下方开始，避免被压住。
                    // 卡片足够高时底部补同样 14dp，让文字块仍以卡片中心居中、与同排普通卡基线齐平；
                    // 矮卡片（主要是单节卡）优先保证不压字，底部保持 2dp（补齐会把仅有的文字空间挤没）。
                    val padTopDp = if (tagged) ADJUST_TAG_TEXT_TOP_DP else 2
                    val padBottomDp = if (tagged &&
                        cardH >= ADJUST_TAG_CENTER_MIN_CARD_HEIGHT_DP * density
                    ) ADJUST_TAG_TEXT_TOP_DP else 2
                    setPadding(
                        (3 * density).toInt(), (padTopDp * density).toInt(),
                        (3 * density).toInt(), (padBottomDp * density).toInt()
                    )
                    val available = cardH - paddingTop - paddingBottom
                    maxLines = (available / lineHeight).coerceAtLeast(1)
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
                card.addView(tv)

                // 「调课」角标：仅当本周这次课命中教务调课记录时标在右上角。
                // 判断粒度是「课程 × 周次」（同一门课其他周仍正常显示），与右下角 +N 重叠角标错开位置；
                // 点击事件不单独处理，交给卡片本身（点角标等同点卡片并弹出课程详情）
                if (tagged) {
                    card.addView(buildAdjustTag(ctx, density).apply {
                        if (exam != null) text = "考试"
                    })
                }

                // 角标：组内多于1门课时显示 +N
                if (sorted.size > 1) {
                    val badge = OverlapBadgeView(ctx).apply {
                        setCount(sorted.size - 1)
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply {
                            gravity = Gravity.BOTTOM or Gravity.END
                            setMargins(0, 0, (4 * density).toInt(), (4 * density).toInt())
                        }
                        setOnClickListener {
                            showOverlapPicker(ctx, sorted, colors, week) { cell ->
                                weekExams.firstOrNull { it.cell === cell }?.exam
                            }
                        }
                    }
                    card.addView(badge)
                }

                courseContainer.addView(card)
                courseCards.add(card)
            }
        }

        fun playCourseEntrance() {
            if (courseCards.isEmpty()) return
            if (!Motion.enabled()) {
                showCourseCardsFinal()
                return
            }
            val ordered = courseCards.sortedWith(
                compareBy<View>(
                    { (it.layoutParams as? FrameLayout.LayoutParams)?.topMargin ?: 0 },
                    { (it.layoutParams as? FrameLayout.LayoutParams)?.leftMargin ?: 0 }
                )
            )
            ordered.forEachIndexed { index, card ->
                if (index >= COURSE_ENTRANCE_MAX_ITEMS) {
                    showCourseCardFinal(card)
                } else {
                    Motion.enter(
                        card,
                        delay = index * COURSE_ENTRANCE_STEP_MS,
                        duration = Motion.ENTRANCE,
                        fromAlpha = 0.65f,
                        fromY = 6f,
                        fromScale = COURSE_ENTRANCE_SCALE
                    )
                }
            }
        }

        /** 直接落终态（系统关闭动画、程序化跳周、复用时兜底） */
        fun showCourseCardsFinal() {
            courseCards.forEach { showCourseCardFinal(it) }
        }

        private fun showCourseCardFinal(card: View) {
            card.animate().cancel()
            card.alpha = 1f
            card.scaleX = 1f
            card.scaleY = 1f
            card.translationY = 0f
        }

        /**
         * 导出成整页图片前的排版调整：把「填满屏幕、内部滚动」的页面改成
         * 「宽度不变、高度按内容展开」的整页，供离屏 measure/layout/draw 直接绘制。
         *
         * 只改容器约束，不动任何子 View 的内容/样式：日期栏、时间轴、课程卡片的
         * 构建与绑定代码与屏幕上完全同一套，所以导出的像素就是课表 UI 本身。
         *
         * - 滚动容器：height=0 + weight=1（撑满剩余空间）→ wrap_content
         * - 右侧内容区：MATCH_PARENT（跟随滚动容器高度）→ 固定为「节次数 × 格子高度」，
         *   让课程容器、「暂无课程」空态在离屏测量时也能拿到完整高度
         * - 底部留白是「屏幕可滚动」的交互补偿，导出图不需要，[bind] 时已传 false
         */
        fun prepareForExport(maxNodes: Int, cellHeightPx: Int) {
            scrollView.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            scrollView.isFillViewport = false
            emptyView?.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, cellHeightPx * maxNodes
            )
            courseContainer.layoutParams = LinearLayout.LayoutParams(
                0, cellHeightPx * maxNodes, 1f
            )
            itemView.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        /**
         * 周课表卡片的「调课」角标（右上角）。
         *
         * 调用方仅在 `primary.isAdjustedInWeek(week)` 为 true（本周这次课被调课）时添加本 View；
         * 卡片宽度只有约 50dp，若把标签做成占一整行的 pill 会挤掉课程名，
         * 因此在角上压一个 8sp 小角标（琥珀底 + 深棕字），并配合课程文字的 top padding
         * [ADJUST_TAG_TEXT_TOP_DP] 让课程名从角标下方开始，保证二者不重叠。
         * 角标用代码构建而非 XML：周网格本就是零 XML inflation 的代码构建体系。
         */
        private fun buildAdjustTag(ctx: Context, density: Float): TextView {
            return TextView(ctx).apply {
                text = ctx.getString(R.string.course_adjusted_tag)
                setTextSizeRes(R.dimen.text_tag)
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.adjust_tag_text))
                // 8sp 中文在默认字体内边距下上下各会多出约 1dp 空白，角标会更「胖」，
                // 在多行课程名旁边容易压到第一行字；关掉字体内边距让角标尽量紧凑
                includeFontPadding = false
                setPadding(
                    (ADJUST_TAG_HORIZONTAL_PADDING_DP * density).toInt(), (1 * density).toInt(),
                    (ADJUST_TAG_HORIZONTAL_PADDING_DP * density).toInt(), (1 * density).toInt()
                )
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 4 * density
                    setColor(ContextCompat.getColor(ctx, R.color.adjust_tag_bg))
                    // 1dp 半透明深色描边：琥珀角标落在橙/浅橙课程卡上时亮度对比只有约 1.14:1，
                    // 加一圈深色轮廓让它在任何课程色上边界都清晰；描边画在形状边界内，不增加 View 高度
                    setStroke((1 * density).toInt(), ADJUST_TAG_STROKE_COLOR)
                }
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.END
                    topMargin = (3 * density).toInt()
                    marginEnd = (3 * density).toInt()
                }
            }
        }

        private fun buildTimeSlotView(ctx: Context, node: Int, start: String?, end: String?, cellHeight: Int): LinearLayout {
            return LinearLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, cellHeight
                )
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                fun line(value: String, isNumber: Boolean) {
                    addView(TextView(ctx).apply {
                        text = value
                        includeFontPadding = false
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setTextSizeRes(if (isNumber) R.dimen.text_caption else R.dimen.text_label)
                        if (isNumber) setTypeface(null, Typeface.BOLD)
                        setTextColor(themeColor(if (isNumber) com.google.android.material.R.attr.colorOnSurface
                            else com.google.android.material.R.attr.colorOnSurfaceVariant))
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
                line(node.toString(), true)
                if (!start.isNullOrBlank()) line(start, false)
                if (!end.isNullOrBlank()) line(end, false)
            }
        }

        private fun showOverlapPicker(
            ctx: Context,
            courses: List<Course>,
            colors: IntArray,
            week: Int,
            examFor: (Course) -> ExamScheduleEntity?
        ) {
            val items = courses.mapIndexed { _, c ->
                examFor(c)?.let { return@mapIndexed "考试 · ${c.name}\n${ExamScheduleStats.timeLabel(it.examTime)} · ${c.classroom}" }
                val priority = when {
                    courseSortKey(c) in 1..199 -> "实体课"
                    else -> "网课"
                }
                "${c.name}\n${c.classroom} | ${c.teacher} | [$priority]"
            }

            // 防止连点打开多个重叠课程弹窗：先关闭已存在的
            overlapPickerDialog?.dismiss()
            val dialog = androidx.appcompat.app.AlertDialog.Builder(ctx)
                .setTitle("重叠安排 (${courses.size} 项)")
                .setItems(items.toTypedArray()) { _, which ->
                    SchedulePageDetailDialog.show(
                        ctx, listOf(courses[which]), colors,
                        SchedulePageDetailDialog.Source.WEEK, displayWeek = week, exam = examFor(courses[which])
                    )
                }
                .setNegativeButton("取消", null)
                .create()
            overlapPickerDialog = dialog
            // 登记为提示宿主：本弹窗显示期间的 AppToast 渲染在弹窗窗口之上
            AppToast.registerDialogHost(dialog)
            dialog.setOnDismissListener { if (overlapPickerDialog === dialog) overlapPickerDialog = null }
            dialog.show()
        }
    }

    companion object {
        /** 日期栏上下文（学期开始日期 / 当前周）变化的 payload 标记 */
        private const val PAYLOAD_WEEK_CONTEXT = "week_context"

        private const val COURSE_ENTRANCE_STEP_MS = 10L
        private const val COURSE_ENTRANCE_MAX_ITEMS = 12
        private const val COURSE_ENTRANCE_SCALE = 0.94f

        /**
         * B1 翻页景深：取页根里的「课程格子区」（日期栏之下的滚动内容区）。
         * 页根结构见 [buildPageRoot]：child0 = 日期栏，child1 = 内容滚动区。
         */
        fun pageContentView(page: View): View? = (page as? ViewGroup)?.getChildAt(1)

        /** B1 翻页景深：取页根里的日期栏（做轻微反向视差） */
        fun pageDateHeaderView(page: View): View? = (page as? ViewGroup)?.getChildAt(0)

        /**
         * B1 兜底：把某一页的翻页景深 transform 复位到终态。
         *
         * 页 itemView 会被 RecyclerView/ViewPager2 复用：如果上一轮作为「相邻页」被缩放到 1.04、
         * 透明度压到 0.6 后视图被回收，再作为当前页复用时若没有经过 onPageScrolled 的变换，
         * 就会以半透明/放大状态显示（用户看到的就是「课表变灰」）。
         * bind 时和滑动结束后都调用它，保证任何一次复用都从终态开始。
         */
        fun resetPageDepthTransform(page: View) {
            pageContentView(page)?.let {
                it.scaleX = 1f
                it.scaleY = 1f
                it.alpha = 1f
                it.translationX = 0f
            }
            pageDateHeaderView(page)?.translationX = 0f
        }

        /** 边框默认色：50% 半透明白（十六进制超出 Int 范围需 toInt），与历史版本写死的描边一致 */
        val DEFAULT_BORDER_COLOR = 0x80FFFFFF.toInt()

        /** 底部留白高度占屏高的比例（写死常开） */
        private const val BOTTOM_BLANK_RATIO = 0.15f

        /** 本周调课卡片课程文字的 top padding（dp）：为右上角「调课」角标让位；本周未调课仍为 2dp */
        private const val ADJUST_TAG_TEXT_TOP_DP = 14

        /** 调课卡片文字上下对称内边距的启用门槛（dp）：卡片足够高时底部才补同样 14dp 保持居中 */
        private const val ADJUST_TAG_CENTER_MIN_CARD_HEIGHT_DP = 90

        /** 调课角标左右内边距（dp）：比 v1 的 4dp 收紧 1dp，给约 50dp 宽的卡片减宽约 2dp */
        private const val ADJUST_TAG_HORIZONTAL_PADDING_DP = 3

        /** 调课角标描边色：约 35% 黑；琥珀底在橙/浅橙课卡上对比不足，靠深色轮廓划出清晰边界 */
        private const val ADJUST_TAG_STROKE_COLOR = 0x59000000

        /**
         * 用代码构建页面根布局。
         * 网格沿用原始 app 的零 XML inflation 做法；日期栏复用 XML 里的 style，
         * 按 ViewHolder 构造时 inflate 一次（不是每次 bind），见 item_date_header。
         */
        private fun buildPageRoot(context: Context): LinearLayout {
            // 右侧内容区
            val courseContainer = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            }

            val timeAxis = LinearLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    context.resources.getDimensionPixelSize(R.dimen.time_axis_width),
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                orientation = LinearLayout.VERTICAL
            }

            val contentLayout = LinearLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                orientation = LinearLayout.HORIZONTAL
                addView(timeAxis)
                addView(courseContainer)
            }

            // 底部留白（写死常开）：网格之下追加一段空白（bind 里始终生效），
            // 让底部的课程能上滑到屏幕中部查看
            val bottomSpacer = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0
                )
                visibility = View.GONE
            }

            val scrollContent = LinearLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                orientation = LinearLayout.VERTICAL
                addView(contentLayout)
                addView(bottomSpacer)
            }

            val scrollView = VerticalScrollView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
                isVerticalScrollBarEnabled = false
                isFillViewport = true
                addView(scrollContent)
            }

            val root = LinearLayout(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                orientation = LinearLayout.VERTICAL
            }
            // 以 root 当 parent 才能拿到 XML 根标签生成的 LinearLayout.LayoutParams；
            // 传 null 会退化成 wrap_content，日期栏宽度会塌掉
            root.addView(
                LayoutInflater.from(context).inflate(R.layout.item_date_header, root, false)
            )
            root.addView(scrollView)
            return root
        }
    }
}

/**
 * 课程类别优先级（数字越小越优先）
 */
private fun categoryPriority(category: String): Int = when {
    category.contains("专业核心") -> 1
    category.contains("学类核心") -> 2
    category.contains("通识必修") -> 3
    category.contains("集中实践必修") -> 4
    category.contains("专业选修") -> 5
    else -> 99
}

/**
 * 课程优先级排序：实体课 > 虚拟教室；同级按类别排序。
 * 提前到文件级：既被 Adapter 的按周预计算使用，也被重叠课程弹窗使用，保证两处排序规则同一份实现。
 */
private fun courseSortKey(course: Course): Int {
    val isVirtual = course.classroom.contains("虚拟") ||
                    course.classroom.contains("慕课")
    val tier = if (isVirtual) 2 else 1
    return tier * 100 + categoryPriority(course.courseCategory)
}

