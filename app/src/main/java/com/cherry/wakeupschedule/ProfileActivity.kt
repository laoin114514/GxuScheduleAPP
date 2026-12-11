package com.cherry.wakeupschedule

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView
import android.widget.TextView
import androidx.core.view.WindowCompat
import com.cherry.wakeupschedule.service.JwxtAccountManager
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.gxu.jwxt.model.StudentProfile
import com.cherry.wakeupschedule.ui.theme.setTextSizeRes

class ProfileActivity : BaseActivity() {

    private lateinit var scrollProfile: NestedScrollView
    private lateinit var layoutProfile: LinearLayout
    private lateinit var tvError: TextView

    /** 当前分组的卡片内容容器，addRow 塞进这里 */
    private var sectionContent: LinearLayout? = null

    /** 入场动画是否已播过：同一屏只播一次（转屏不重播） */
    private var entrancePlayed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_profile)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setupPageHeader(findViewById(R.id.toolbar), "个人信息")

        scrollProfile = findViewById(R.id.scroll_profile)
        layoutProfile = findViewById(R.id.layout_profile)
        tvError = findViewById(R.id.tv_error)

        // 仅从数据库读取
        val profile = JwxtAccountManager.getProfile()
        if (profile != null) {
            displayProfile(profile)
            scrollProfile.visibility = View.VISIBLE
            tvError.visibility = View.GONE
        } else {
            tvError.text = "未绑定教务账号或个人信息未获取\n\n请先在「我的」页面绑定教务系统账号"
            tvError.visibility = View.VISIBLE
            scrollProfile.visibility = View.GONE
        }
        playEntranceOnce(
            restored = savedInstanceState?.getBoolean(STATE_ENTRANCE_PLAYED) == true,
            hasProfile = profile != null
        )
    }

    // ==================== 入场动效 ====================

    /**
     * 内容错峰上浮淡入（姓名/学号 + 各分组标题与卡片），封顶 10 项；
     * 同一屏只播一次：转屏返回不重复播，避免"每次回来都闪一下"。
     */
    private fun playEntranceOnce(restored: Boolean, hasProfile: Boolean) {
        if (restored || entrancePlayed) return
        entrancePlayed = true
        // 系统关闭动画时不做入场，直接显示终态
        if (!Motion.enabled()) return
        val views: List<View> = if (hasProfile) {
            (0 until layoutProfile.childCount)
                .mapNotNull { layoutProfile.getChildAt(it) }
                .filter { it.visibility == View.VISIBLE }
        } else {
            listOf(tvError)
        }
        // post 一帧再播：避开 Activity 转场窗口动画，入场不会和窗口位移抢同一批帧
        window.decorView.post { Motion.stagger(views) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_ENTRANCE_PLAYED, entrancePlayed)
    }

    private fun displayProfile(p: StudentProfile) {
        layoutProfile.removeAllViews()

        addHeader("${p.name ?: "未知"}", "${p.studentId ?: ""}")

        addSection("基本信息")
        addRow("性别", p.gender)
        addRow("出生日期", p.birthDate)
        addRow("民族", p.ethnicity)
        addRow("政治面貌", p.politicalStatus)
        addRow("身份证号", p.idNumber?.let { maskIdCard(it) })

        addSection("学籍信息")
        addRow("学院", p.college)
        addRow("专业", p.major)
        addRow("班级", p.className)
        addRow("年级", p.grade)
        addRow("培养层次", p.eduLevel)
        addRow("培养方式", p.eduMode)
        addRow("学制", p.schoolingLength)
        addRow("学籍状态", p.status)
        addRow("是否在校", p.isAtSchool)

        addSection("入学信息")
        addRow("入学日期", p.enrollDate)
        addRow("招生年度", p.admitYear)
        addRow("招生专业", p.admitMajor)
        addRow("招生学院", p.admitCollege)
        addRow("考生号", p.examNumber)
        addRow("毕业中学", p.highSchool)
        addRow("入学总分", p.entranceScore)
        addRow("生源地", p.hometown)
    }

    private fun addHeader(name: String, studentId: String) {
        val tvName = TextView(this).apply {
            text = name
            setTextSizeRes(R.dimen.text_display)
            setTypeface(null, Typeface.BOLD)
            val typedValue = android.util.TypedValue()
            theme.resolveAttribute(com.google.android.material.R.attr.colorPrimary, typedValue, true)
            setTextColor(typedValue.data)
            gravity = Gravity.CENTER
        }
        val tvId = TextView(this).apply {
            text = "学号: $studentId"
            setTextSizeRes(R.dimen.text_body_small)
            val typedValue = android.util.TypedValue()
            theme.resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, typedValue, true)
            setTextColor(typedValue.data)
            gravity = Gravity.CENTER
            setPadding(0, 4, 0, 24)
        }
        layoutProfile.addView(tvName)
        layoutProfile.addView(tvId)
    }

    private fun addSection(title: String) {
        // 分组标题（卡外，18sp 加粗，对齐工具页分组标题）
        val tv = TextView(this).apply {
            text = title
            setTextSizeRes(R.dimen.text_title)
            setTypeface(null, Typeface.BOLD)
            val typedValue = android.util.TypedValue()
            theme.resolveAttribute(com.google.android.material.R.attr.colorOnSurface, typedValue, true)
            setTextColor(typedValue.data)
            setPadding(dp(4), dp(22), 0, dp(10))
        }
        layoutProfile.addView(tv)

        // 白色大圆角卡片承载该组信息行（对齐工具页卡片）
        val card = com.google.android.material.card.MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            radius = dp(24).toFloat()
            cardElevation = dp(1).toFloat()
            strokeWidth = 0
            val bg = android.util.TypedValue()
            theme.resolveAttribute(
                com.google.android.material.R.attr.colorSurfaceContainerLowest, bg, true
            )
            setCardBackgroundColor(bg.data)
        }
        sectionContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(sectionContent)
        layoutProfile.addView(card)
    }

    private fun addRow(label: String, value: String?) {
        val displayValue = if (value.isNullOrBlank()) "—" else value
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(9), dp(16), dp(9))
        }
        val tvLabel = TextView(this).apply {
            text = label
            setTextSizeRes(R.dimen.text_body_small)
            val typedValue = android.util.TypedValue()
            theme.resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, typedValue, true)
            setTextColor(typedValue.data)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.4f)
        }
        val tvValue = TextView(this).apply {
            text = displayValue
            setTextSizeRes(R.dimen.text_body_small)
            val typedValue = android.util.TypedValue()
            theme.resolveAttribute(com.google.android.material.R.attr.colorOnSurface, typedValue, true)
            setTextColor(typedValue.data)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.6f)
        }
        row.addView(tvLabel)
        row.addView(tvValue)
        (sectionContent ?: layoutProfile).addView(row)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun maskIdCard(id: String): String {
        if (id.length < 8) return id
        return id.substring(0, 4) + "**********" + id.substring(id.length - 4)
    }

    companion object {
        /** 入场动画已播标记（savedInstanceState 键）：重建/转屏不重复播 */
        private const val STATE_ENTRANCE_PLAYED = "profile_entrance_played"
    }
}
