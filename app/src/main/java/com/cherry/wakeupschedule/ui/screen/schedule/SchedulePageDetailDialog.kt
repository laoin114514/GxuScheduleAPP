package com.cherry.wakeupschedule.ui.screen.schedule

import android.animation.ValueAnimator
import android.app.Activity
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.ui.component.DialogDetails
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.text.inSpans
import androidx.core.widget.NestedScrollView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.model.Course
import com.cherry.wakeupschedule.service.SettingsManager
import com.cherry.wakeupschedule.service.TimeTableManager
import com.cherry.wakeupschedule.ui.component.SheetWindow
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.widget.CourseWeeksView
import com.google.android.material.color.MaterialColors

/** 课程详情 Bottom Sheet Dialog，从原始 WeekPageFragment 提取 */
object SchedulePageDetailDialog {

    private var currentDialog: Dialog? = null

    /** 弹层入场：自底部弹簧滑入的初始位移（dp）与时长（ms） */
    private const val ENTER_FROM_Y_DP = 48f
    private const val ENTER_DURATION_MS = 300L

    /** 详情行错峰入场：35ms 步进，单行 220ms（约 6 行总时长封顶 400ms 左右） */
    private const val ROW_STAGGER_MS = 35L
    private const val ROW_ENTER_DURATION_MS = 220L

    /**
     * 详情弹层来源，决定版式：
     * - [Source.WEEK]：周课表点某个节次的卡片，保持原始版式（时间 / QQ群 / 教师 / 学分 / 教室 / 周次）；
     * - [Source.OVERVIEW]：总课表列表，合并上课时间，展示理论课·实践课标签与教务带回的课程信息。
     */
    enum class Source { WEEK, OVERVIEW }

    /**
     * 展示课程详情。
     *
     * [courses] 为同一门课的全部课程行：周课表传入单门；总课表传入同名课程的全部时段。
     * [displayWeek] 周课表当前打开的周次（1..显示总周数；0 = 未知）。仅周课表来源使用：
     * 只有这一周确实被调课时，才在详情里展示「调课原因」行。
     */
    fun show(
        context: Context,
        courses: List<Course>,
        courseColors: IntArray,
        source: Source,
        displayWeek: Int = 0,
        exam: ExamScheduleEntity? = null
    ) {
        if (courses.isEmpty()) return
        // 防止连点打开多个详情弹窗（旧弹窗可能已随 Activity 销毁，安全关闭）
        dismissCurrent()
        val dialog = Dialog(context, R.style.BottomSheetDialog)
        currentDialog = dialog
        // 登记为提示宿主：本弹层显示期间的 AppToast 渲染在弹层窗口之上，不被遮罩压住
        AppToast.registerDialogHost(dialog)
        val lifecycle = (context as? androidx.lifecycle.LifecycleOwner)?.lifecycle
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_DESTROY && dialog.isShowing) dialog.dismiss()
        }
        lifecycle?.addObserver(observer)
        dialog.setOnDismissListener {
            lifecycle?.removeObserver(observer)
            if (currentDialog === dialog) currentDialog = null
        }
        val inflater = LayoutInflater.from(context)
        val sheetView = inflater.inflate(R.layout.dialog_course_detail, null)
        val density = context.resources.displayMetrics.density
        // 窗口铺满整屏后，内容要自己避让手势条（否则最后一排「周次」会被压住）
        SheetWindow.applyNavigationBarInset(sheetView, context)

        val topRadius = 24 * density
        val sheetBg = GradientDrawable().apply {
            cornerRadii = floatArrayOf(topRadius, topRadius, topRadius, topRadius, 0f, 0f, 0f, 0f)
        }
        val typedValue = android.util.TypedValue()
        // 弹层底色提升一级到 colorSurfaceContainer：暗色模式下与蒙版压暗的背景拉开亮度差
        context.theme.resolveAttribute(
            com.google.android.material.R.attr.colorSurfaceContainer, typedValue, true
        )
        sheetBg.setColor(typedValue.data)
        val palette = com.cherry.wakeupschedule.ui.theme.ThemeManager.currentPalette(context)
        sheetView.background = sheetBg

        val primary = courses.first()
        val courseColor = if (courseColors.isEmpty()) 0
            else courseColors[if (primary.color > 0) (primary.color - 1) % courseColors.size else 0]

        // ── 头部：课程色头像（取课程名首字） ──
        sheetView.findViewById<TextView>(R.id.iv_detail_avatar)?.apply {
            text = primary.name.trim().take(1).ifEmpty { "课" }
            background = GradientDrawable().apply {
                cornerRadius = 16 * density
                setColor(courseColor)
            }
        }

        // ── 头部：课程类别徽章（组内第一个非空值，都没有则隐藏） ──
        val category = courses.firstOrNull { it.courseCategory.isNotBlank() }
            ?.courseCategory?.trim() ?: ""
        sheetView.findViewById<TextView>(R.id.tv_detail_category)?.apply {
            if (category.isEmpty()) {
                visibility = View.GONE
            } else {
                visibility = View.VISIBLE
                text = category
                setTextColor(palette.labelInk(courseColor, ColorUtils.compositeColors(
                    ColorUtils.setAlphaComponent(courseColor, 38), typedValue.data
                )))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 6 * density
                    setColor(ColorUtils.setAlphaComponent(courseColor, 38))
                }
            }
        }

        val isOverview = source == Source.OVERVIEW

        sheetView.findViewById<TextView>(R.id.tv_detail_name)?.text = primary.name
        if (exam != null) {
            val body = sheetView.findViewById<NestedScrollView>(R.id.scroll_detail).getChildAt(0) as LinearLayout
            // 保留课程色头像、标题和类别，替换下方的上课信息。
            body.removeViews(1, body.childCount - 1)
            body.addView(DialogDetails(context).apply {
                examSummary(exam, courseColor)
                section("考试信息", "场次" to exam.examName, "教学周" to "第 $displayWeek 周",
                    "考核方式" to exam.assessmentMethod, "教师" to exam.teacher,
                    "课程代码" to exam.courseCode, "教学班" to exam.teachingClassName)
            })
        } else {
            sheetView.findViewById<TextView>(R.id.tv_detail_teacher)?.text =
                joinDistinct(courses) { it.teacher }.ifBlank { "未知" }
            sheetView.findViewById<TextView>(R.id.tv_detail_classroom)?.text =
                joinDistinct(courses) { it.classroom }.ifBlank { "未知" }
            val weekBitmap = courses.fold(0L) { acc, c -> acc or c.weekBitmap }
            sheetView.findViewById<TextView>(R.id.tv_detail_week).text = formatWeekRanges(weekBitmap)
            sheetView.findViewById<CourseWeeksView>(R.id.course_weeks_strip).bind(
                weekBitmap, SettingsManager(context).getTotalWeeks(), courseColor
            )
            sheetView.findViewById<TextView>(R.id.tv_detail_credit)?.text =
                courses.firstOrNull { it.credits.isNotBlank() }?.credits?.trim().orEmpty().ifBlank { "未设置" }
            bindMeetingTimes(sheetView, courses, weekBitmap, isOverview)

            // 类型标签与「课程信息」卡是总课表详情新增的内容，周课表保持原始版式
            if (isOverview) {
                bindTypeBadge(sheetView, courses.any { it.isPractice }, density)
                bindExtraInfo(sheetView, courses, density)
            } else {
                sheetView.findViewById<TextView>(R.id.tv_detail_type)?.visibility = View.GONE
                (sheetView.findViewById<View>(R.id.ll_detail_extra)?.parent as? View)?.visibility =
                    View.GONE
            }

            // 「调课原因」行只有周课表详情展示，且仅当本次打开的这一周确实被调课时出现
            bindAdjustReason(sheetView, courses, displayWeek, isOverview)

            // 「调课」标签与来源无关：两种详情都展示。
            // 总课表详情的「课程信息」卡另有「调课周次」行精确说明具体哪几周被调课，
            // 避免把课程级标签误读成「整个学期的课都是调课来的」。
            bindAdjustBadge(sheetView, courses.any { it.isAdjusted })

            setupQqGroupJump(sheetView, courses.firstOrNull { it.qqGroup.isNotBlank() } ?: primary)
        }

        dialog.setContentView(sheetView)
        // B3：遮罩用系统 dim 层逐帧渐变（窗口配置见 SheetWindow），内容层不再叠自绘遮罩
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        (sheetView.parent as? ViewGroup)?.removeView(sheetView)
        sheetView.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        // B3 退场：下拉 + 淡出，干脆利落（返回键 / 点遮罩都走这里，与入场手感一致）
        var closing = false
        fun dismissAnimated() {
            if (closing) return
            closing = true
            if (!Motion.enabled()) {
                dialog.dismiss()
                return
            }
            sheetView.animate().cancel()
            sheetView.animate()
                .translationY(sheetView.translationY + Motion.dp(sheetView, 48f))
                .alpha(0f)
                .setDuration(Motion.FAST)
                .setInterpolator(Motion.accelerate)
                .withEndAction { dialog.dismiss() }
                .start()
            ValueAnimator.ofFloat(
                SheetWindow.currentDim(dialog), 0f
            ).apply {
                duration = Motion.FAST
                interpolator = Motion.accelerate
                addUpdateListener {
                    SheetWindow.setDim(
                        dialog, it.animatedValue as Float
                    )
                }
                start()
            }
        }
        SheetWindow.bindHandle(sheetView, { closing }, ::dismissAnimated)
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                dismissAnimated()
                true
            } else {
                false
            }
        }

        container.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setOnClickListener { dismissAnimated() }
        })
        container.addView(sheetView)
        dialog.setContentView(container)

        // 内容超高时限制高度并允许内部滚动（小屏手机友好）；顺带收集详情卡片行给入场错峰用
        var detailRows: List<View> = emptyList()
        try {
            val display = context.resources.displayMetrics
            val scroll = sheetView.findViewById<NestedScrollView>(R.id.scroll_detail)
            val inner = scroll.getChildAt(0) as? LinearLayout
            if (inner != null) {
                detailRows = (0 until inner.childCount)
                    .map { inner.getChildAt(it) }
                    .filter { it.visibility == View.VISIBLE }
            }
            inner?.measure(
                View.MeasureSpec.makeMeasureSpec(display.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val desired = inner?.measuredHeight ?: 0
            val maxH = (display.heightPixels * 0.72f).toInt()
            scroll.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (desired > 0) desired.coerceAtMost(maxH) else maxH
            )
        } catch (_: Exception) { }

        // 入场起始态在 show 之前设好，避免第一帧闪在终态
        if (Motion.enabled()) {
            sheetView.alpha = 0f
            sheetView.translationY = Motion.dp(sheetView, ENTER_FROM_Y_DP)
        }
        // 窗口铺满整屏（含状态栏/手势条），自绘遮罩才能盖住系统栏区域
        SheetWindow.configure(dialog)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()

        // B3 入场：bottom sheet 自底部弹簧滑入 + 淡入，遮罩同步淡入，详情卡片行 35ms 错峰上浮
        if (Motion.enabled()) {
            ValueAnimator.ofFloat(0f, SheetWindow.DIM_AMOUNT).apply {
                duration = Motion.MEDIUM
                interpolator = Motion.standard
                addUpdateListener {
                    SheetWindow.setDim(
                        dialog, it.animatedValue as Float
                    )
                }
                start()
            }
            sheetView.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(ENTER_DURATION_MS)
                .setInterpolator(OvershootInterpolator(1.06f))
                .start()
            Motion.stagger(
                detailRows,
                step = ROW_STAGGER_MS,
                duration = ROW_ENTER_DURATION_MS,
                fromY = 8f,
                fromScale = 1f
            )
        } else {
            SheetWindow.setDim(
                dialog, SheetWindow.DIM_AMOUNT
            )
            sheetView.translationY = 0f
        }
    }

    /**
     * 安全关闭当前弹窗。
     *
     * 承载弹窗的 Activity 销毁/重建后，旧弹窗的 DecorView 已脱离 WindowManager，
     * 直接 dismiss() 会抛 "not attached to window manager" 崩溃（本单例持有旧引用，
     * 属于 Activity 生命周期管理不到的对象）。这里先查 isShowing，再 try-catch 兜底。
     */
    private fun dismissCurrent() {
        val d = currentDialog ?: return
        if (!d.isShowing) {
            currentDialog = null
            return
        }
        try {
            d.dismiss()
        } catch (_: Exception) {
            // 窗口已解绑（Activity 已销毁/重建），忽略并清引用
            currentDialog = null
        }
    }

    /**
     * 设置 QQ 群行：有群号时显示跳转箭头，点击拉起 QQ 加群；
     * 无群号时退化为纯展示。
     *
     * 群号取文本中第一段连续数字（≥5 位），兼容 "12345678" / "群号：12345678" 等格式。
     * 跳转使用 QQ 官方 mqqapi scheme，未安装 QQ 时捕获异常并提示。
     */
    private fun setupQqGroupJump(view: View, course: Course) {
        val row = view.findViewById<View>(R.id.row_detail_qq) ?: return
        val tv = view.findViewById<TextView>(R.id.tv_detail_qq)
        val arrow = view.findViewById<View>(R.id.iv_detail_qq_arrow)

        val raw = course.qqGroup.trim()
        val groupId = Regex("\\d{5,}").find(raw)?.value
        tv?.text = raw.ifBlank { "未设置" }

        if (groupId == null) {
            arrow?.visibility = View.GONE
            row.isClickable = false
            row.setOnClickListener(null)
            return
        }

        arrow?.visibility = View.VISIBLE
        row.isClickable = true
        row.setOnClickListener {
            val ctx = view.context
            try {
                val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(
                        "mqqapi://card/show_pslcard?src_type=internal&version=1" +
                            "&uin=$groupId&card_type=group&source=external"
                    )
                )
                if (ctx is Activity) {
                    ctx.startActivity(intent)
                } else {
                    ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            } catch (e: Exception) {
                AppToast.warn(ctx, "未检测到 QQ，无法跳转加群")
            }
        }
    }

    /** 将同一时段的地点和周次放在下一行，避免长文本挤在一起。 */
    private fun bindMeetingTimes(view: View, courses: List<Course>, weeks: Long, overview: Boolean) {
        val times = if (overview) {
            courses.filter { it.hasFixedTime() }
                .distinctBy { CourseOverviewSession(it.dayOfWeek, it.startTime, it.endTime, it.classroom, it.weekBitmap) }
                .sortedWith(compareBy({ it.dayOfWeek }, { it.startTime }))
        } else listOf(courses.first())
        if (times.isEmpty()) {
            view.findViewById<View>(R.id.group_detail_time).visibility = View.GONE
            return
        }
        val value = view.findViewById<TextView>(R.id.tv_detail_time)
        val muted = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurfaceVariant)
        value.setTypeface(null, android.graphics.Typeface.NORMAL)
        value.setLineSpacing(Motion.dp(view, 2f), 1f)
        value.text = buildSpannedString {
            times.forEachIndexed { index, course ->
                if (index > 0) append('\n')
                bold { append(weekTimeText(view.context, course)) }
                if (times.size > 1) {
                    val note = listOfNotNull(
                        course.classroom.takeIf { it.isNotBlank() },
                        formatWeekRanges(course.weekBitmap).takeIf { course.weekBitmap != weeks }
                    ).joinToString("  ·  ")
                    if (note.isNotEmpty()) {
                        append('\n')
                        color(muted) { inSpans(RelativeSizeSpan(0.9f)) { append(note) } }
                    }
                }
            }
        }
    }

    /**
     * 周课表详情的时间行文案（原始版式）：
     * 查时间表得 "08:00 - 09:40"，查不到退回 "第X-Y节"，前面拼星期。
     */
    private fun weekTimeText(context: Context, course: Course): String {
        val slots = TimeTableManager.getInstance(context).getTimeSlots()
        val startSlot = slots.find { it.node == course.startTime }
        val endSlot = slots.find { it.node == course.endTime }
        val timeText = if (startSlot != null && endSlot != null) {
            "${startSlot.startTime} - ${endSlot.endTime}"
        } else {
            "第${course.startTime}-${course.endTime}节"
        }
        return "${dayOfWeekLabel(course.dayOfWeek)} $timeText"
    }

    /** 头部「理论课 / 实践课」标签：实践课走 tertiary，理论课走 primary */
    private fun bindTypeBadge(view: View, isPractice: Boolean, density: Float) {
        val badge = view.findViewById<TextView>(R.id.tv_detail_type) ?: return
        val color = MaterialColors.getColor(
            view,
            if (isPractice) com.google.android.material.R.attr.colorTertiary
            else com.google.android.material.R.attr.colorPrimary
        )
        badge.text = if (isPractice) "实践课" else "理论课"
        badge.setTextColor(color)
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 6 * density
            setColor(ColorUtils.setAlphaComponent(color, 38))
        }
    }

    /**
     * 「调课原因」卡（仅周课表详情，放在详情最底部）。
     *
     * 显示条件：本次是从周课表某一周打开、且该课程行在**这一周**确实被调课（按
     * [Course.adjustWeeksBitmap] 判断），同时记录里带回了原因文案。这样同一门课只在
     * 被调课的那一节显示原因，正常周次不显示。总课表详情（OVERVIEW）一律隐藏该卡。
     */
    private fun bindAdjustReason(
        view: View,
        courses: List<Course>,
        displayWeek: Int,
        isOverview: Boolean
    ) {
        val card = view.findViewById<View>(R.id.card_detail_adjust_reason) ?: return
        if (isOverview || displayWeek !in 1..64) {
            card.visibility = View.GONE
            return
        }
        val reason = courses
            .filter { it.isAdjustedInWeek(displayWeek) }
            .map { it.adjustReason.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("；")
        if (reason.isEmpty()) {
            card.visibility = View.GONE
            return
        }
        card.visibility = View.VISIBLE
        view.findViewById<TextView>(R.id.tv_detail_adjust_reason)?.text = reason
    }

    /**
     * 头部「调课」标签：整教学班有教务调课记录时显示。
     *
     * 固定琥珀底 + 深棕字（与总课表列表 pill、周课表角标同一套颜色，浅深色主题通用）。
     * 该标签只表达「这门课有调课记录」，具体周次由总课表详情的「调课周次」行说明；
     * 不要新增网络请求去解析调课明细。
     */
    private fun bindAdjustBadge(view: View, hasAdjustment: Boolean) {
        val badge = view.findViewById<TextView>(R.id.tv_detail_adjust) ?: return
        if (!hasAdjustment) {
            badge.visibility = View.GONE
            return
        }
        badge.visibility = View.VISIBLE
        badge.setTextColor(ContextCompat.getColor(view.context, R.color.adjust_tag_text))
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(ContextCompat.getColor(view.context, R.color.adjust_tag_bg))
        }
    }

    /**
     * 填充「课程信息」卡：教务返回的补充字段逐行展示，值为空的整行不渲染；
     * 一行都没有时整张卡隐藏。行布局 item_course_detail_row.xml，行间补一条细分隔线。
     */
    private fun bindExtraInfo(view: View, courses: List<Course>, density: Float) {
        val container = view.findViewById<LinearLayout>(R.id.ll_detail_extra) ?: return
        container.removeAllViews()

        // 调课周次：总课表头部的「调课」pill 是课程级的，这里展开成具体周次（组内各行位图并集），
        // 精确回答「到底哪几周被调课」，避免误读成整学期调课；没有调课周次时不渲染该行。
        // 本函数只在总课表（OVERVIEW）来源调用，周课表详情保持原版式。
        val adjustWeeks = courses.fold(0L) { acc, c -> acc or c.adjustWeeksBitmap }
        val rows = listOf(
            view.context.getString(R.string.course_adjust_weeks) to
                if (adjustWeeks != 0L) formatWeekRanges(adjustWeeks) else "",
            "课程性质" to firstNonBlank(courses) { it.courseNature },
            "课程代码" to firstNonBlank(courses) { it.courseCode },
            "教学班" to firstNonBlank(courses) { it.teachingClass },
            "教学班组成" to firstNonBlank(courses) { it.classComposition },
            "选课人数" to formatEnrollment(
                firstNonBlank(courses) { it.enrolled },
                firstNonBlank(courses) { it.maxStudents }
            ),
            "总学时" to firstNonBlank(courses) { it.totalHours },
            "学时组成" to firstNonBlank(courses) { it.hourComposition },
            "考核方式" to firstNonBlank(courses) { it.assessmentMethod },
            "实践说明" to firstNonBlank(courses) { it.practiceDetail }
        ).filter { it.second.isNotEmpty() }

        if (rows.isEmpty()) {
            // 连带把承载它的卡片一起藏掉，避免留一张空卡
            (container.parent as? View)?.visibility = View.GONE
            return
        }
        (container.parent as? View)?.visibility = View.VISIBLE

        val dividerColor = ColorUtils.setAlphaComponent(
            MaterialColors.getColor(view, com.google.android.material.R.attr.colorOutlineVariant),
            0x59
        )
        rows.forEachIndexed { index, (label, value) ->
            val row = LayoutInflater.from(view.context)
                .inflate(R.layout.item_course_detail_row, container, false)
            row.findViewById<TextView>(R.id.tv_detail_row_label).text = label
            row.findViewById<TextView>(R.id.tv_detail_row_value).text = value
            container.addView(row)

            if (index != rows.lastIndex) {
                container.addView(View(view.context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, (0.5f * density).toInt()
                    ).apply { marginStart = (84 * density).toInt() }
                    setBackgroundColor(dividerColor)
                })
            }
        }
    }

    /** 组内第一个非空值（同名课程合并后，补充字段取第一个有值的） */
    private fun firstNonBlank(courses: List<Course>, selector: (Course) -> String): String =
        courses.map { selector(it).trim() }.firstOrNull { it.isNotEmpty() } ?: ""

    /** 组内某字段的非空去重值，用「、」连接（教师 / 教室等） */
    private fun joinDistinct(courses: List<Course>, selector: (Course) -> String): String =
        courses.map { selector(it).trim() }.filter { it.isNotEmpty() }.distinct().joinToString("、")
}
