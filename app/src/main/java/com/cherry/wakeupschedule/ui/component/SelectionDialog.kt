package com.cherry.wakeupschedule.ui.component

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView
import android.widget.TextView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setTextSizeRes

/**
 * 统一选择器弹窗组件 — 居中自定义对话框。
 *
 * 用法：
 * ```kotlin
 * SelectionDialog.show(
 *     context = this,
 *     title = "选择学期",
 *     options = listOf(SelectOption("2024-2025 第一学期"), ...),
 *     selectedIndex = currentIndex,
 *     onSelected = { index -> ... }
 * )
 * ```
 *
 * 特性：
 * - 暗色半透明卡片 + 20dp 圆角 + 微弱白色光晕边框
 * - 主题色装饰线 + 圆形 Radio 指示器
 * - 支持 leadingColor 色块预览（色板选择器）
 * - 支持 subtitle 辅助文字（学期 "当前" 标记）
 * - 列表超过 6 项自动可滚动
 * - 入场快速缩放淡入动画（Material 快进慢出曲线）
 * - 确定按钮主题色填充圆角，取消按钮弱化文字
 */
class SelectionDialog private constructor(
    context: Context,
    private val title: String,
    private val options: List<SelectOption>,
    private val selectedIndex: Int,
    private val onSelected: ((Int) -> Unit)?,
    private val onCancel: (() -> Unit)?
) : Dialog(context, R.style.RoundedDialog) {

    private val primaryColor: Int by lazy {
        ThemeManager.currentPalette(context).primary
    }

    private fun onSurfaceColor(): Int {
        val tv = android.util.TypedValue()
        context.theme.resolveAttribute(com.google.android.material.R.attr.colorOnSurface, tv, true)
        return tv.data
    }

    private fun onSurfaceVariantColor(): Int {
        val tv = android.util.TypedValue()
        context.theme.resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, tv, true)
        return tv.data
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 同 StyledDialog：补调色板 overlay，避免弹窗底色回落到 M3 基线色板
        ThemeManager.applyPaletteOverlay(this)
        // 登记为提示宿主：本弹窗显示期间的 AppToast 渲染在弹窗窗口之上，不被遮罩压暗
        AppToast.registerDialogHost(this)
        setContentView(R.layout.dialog_selection)

        setupWindow()
        setupTitle()
        setupAccentLine()
        setupOptions()
        setupButtons()
        setupAnimations()
    }

    // ── Window ──────────────────────────────────────────

    private fun setupWindow() {
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val width = (context.resources.displayMetrics.widthPixels * 0.85).toInt()
            setLayout(
                minOf(width, dp2px(360)),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    // ── Title & Accent ──────────────────────────────────

    private fun setupTitle() {
        val tvTitle = findViewById<TextView>(R.id.tv_title)
        tvTitle.text = title
    }

    private fun setupAccentLine() {
        val vAccent = findViewById<View>(R.id.v_accent)
        val gradient = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                primaryColor,
                primaryColor and 0x40FFFFFF.toInt(),
                primaryColor and 0x00FFFFFF.toInt()
            )
        )
        vAccent.background = gradient
    }

    // ── Option List ─────────────────────────────────────

    private fun setupOptions() {
        val llOptions = findViewById<LinearLayout>(R.id.ll_options)
        val maxVisibleItems = 6
        val itemHeight = dp2px(52)

        options.forEachIndexed { index, option ->
            val row = createOptionRow(option, index == selectedIndex)
            row.setOnClickListener {
                // 更新所有行的选中状态
                for (i in 0 until llOptions.childCount) {
                    updateOptionRowState(llOptions.getChildAt(i) as LinearLayout, i == index)
                }
                // 将选中项滚动到可见区域
                val sv = findViewById<NestedScrollView>(R.id.sv_options)
                val rowTop = index * itemHeight
                val rowBottom = rowTop + itemHeight
                val scrollY = sv.scrollY
                val visibleHeight = minOf(llOptions.childCount, maxVisibleItems) * itemHeight
                if (rowTop < scrollY) {
                    sv.smoothScrollTo(0, rowTop)
                } else if (rowBottom > scrollY + visibleHeight) {
                    sv.smoothScrollTo(0, rowBottom - visibleHeight)
                }
                pendingSelectedIndex = index
            }
            llOptions.addView(row)
        }

        // 选项超过 6 项时限制可见高度
        if (options.size > maxVisibleItems) {
            val sv = findViewById<NestedScrollView>(R.id.sv_options)
            sv.layoutParams = (sv.layoutParams as LinearLayout.LayoutParams).apply {
                height = maxVisibleItems * itemHeight
            }
        }
    }

    private var pendingSelectedIndex: Int = selectedIndex

    private fun createOptionRow(option: SelectOption, isSelected: Boolean): LinearLayout {
        val ctx = context
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp2px(52)
            )
            setPadding(dp2px(12), 0, dp2px(12), 0)
            background = createRowBackground(isSelected)
        }

        // 前置色块（用于色板选择器）
        if (option.leadingColor != null) {
            val colorDot = View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp2px(16), dp2px(16)).apply {
                    marginEnd = dp2px(12)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(option.leadingColor)
                    setStroke(dp2px(1.5f), Color.WHITE and 0x40FFFFFF.toInt())
                }
            }
            row.addView(colorDot)
        }

        // 前置图标（留作扩展）
        if (option.leadingIcon != null) {
            val icon = ImageView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp2px(20), dp2px(20)).apply {
                    marginEnd = dp2px(12)
                }
                setImageResource(option.leadingIcon)
            }
            row.addView(icon)
        }

        // 文字区域
        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
        }

        val tvLabel = TextView(ctx).apply {
            text = option.label
            setTextSizeRes(R.dimen.text_body)
            setTextColor(onSurfaceColor())
        }
        textCol.addView(tvLabel)

        if (option.subtitle != null) {
            val tvSub = TextView(ctx).apply {
                text = option.subtitle
                setTextSizeRes(R.dimen.text_caption)
                setTextColor(onSurfaceVariantColor())
            }
            textCol.addView(tvSub)
        }

        row.addView(textCol)

        // Radio 圆
        val radio = createRadioView(isSelected)
        row.addView(radio)
        row.setTag(R.id.tag_radio_view, radio)
        row.setTag(R.id.tag_is_selected, isSelected)

        return row
    }

    private fun updateOptionRowState(row: LinearLayout, isSelected: Boolean) {
        row.background = createRowBackground(isSelected)
        val radio = row.getTag(R.id.tag_radio_view) as? View
        if (radio != null) {
            updateRadioView(radio, isSelected)
        }
        row.setTag(R.id.tag_is_selected, isSelected)
    }

    // ── Row Background ──────────────────────────────────

    private fun createRowBackground(isSelected: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp2px(12).toFloat()
            if (isSelected) {
                setColor(primaryColor and 0x20FFFFFF.toInt())
            } else {
                setColor(Color.TRANSPARENT)
            }
        }
    }

    // ── Radio ───────────────────────────────────────────

    private fun createRadioView(isSelected: Boolean): View {
        val size = dp2px(20)
        val container = LinearLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginStart = dp2px(8)
            }
            gravity = Gravity.CENTER
        }
        container.addView(buildRadioCircle(isSelected))
        return container
    }

    private fun updateRadioView(radio: View, isSelected: Boolean) {
        (radio as? LinearLayout)?.apply {
            removeAllViews()
            addView(buildRadioCircle(isSelected))
        }
    }

    private fun buildRadioCircle(isSelected: Boolean): View {
        val size = dp2px(20)
        val circle = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = if (isSelected) {
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(primaryColor)
                }
            } else {
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(dp2px(1.5f), onSurfaceVariantColor())
                }
            }
        }
        // 选中状态：实心主题色圆 + 白色对勾
        if (isSelected) {
            val frame = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(size, size)
            }
            frame.addView(circle)
            val check = TextView(context).apply {
                text = "✓"
                setTextSizeRes(R.dimen.text_label)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(size, size)
            }
            frame.addView(check)
            return frame
        }
        return circle
    }

    // ── Buttons ─────────────────────────────────────────

    private fun setupButtons() {
        val btnCancel = findViewById<TextView>(R.id.btn_cancel)
        val btnConfirm = findViewById<TextView>(R.id.btn_confirm)

        // 确定按钮：主题色填充圆角 pill
        btnConfirm.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp2px(24).toFloat()
            setColor(primaryColor)
        }

        btnCancel.setOnClickListener {
            onCancel?.invoke()
            dismiss()
        }

        btnConfirm.setOnClickListener {
            onSelected?.invoke(pendingSelectedIndex)
            dismiss()
        }
    }

    // ── Animations ──────────────────────────────────────

    /** 背景遮罩（window dim）的淡入 animator，关闭时先取消，避免对已移除的窗口设值 */
    private var dimAnimator: ValueAnimator? = null

    /**
     * 入场：整窗 0.9→1 缩放 + 淡入（强调减速曲线，收尾更稳），
     * 内容分区 30ms 步进上浮淡入，背景遮罩同步由浅到深淡入。
     * 退出保持立即消失（见 [dismiss]：两段式淡出只淡内容不淡遮罩，反而像卡顿）。
     */
    private fun setupAnimations() {
        val decorView = window?.decorView ?: return
        // 系统关闭动画：直接落到终态，不能留下半透明/缩放的窗口
        if (!Motion.enabled()) {
            decorView.scaleX = 1f
            decorView.scaleY = 1f
            decorView.alpha = 1f
            return
        }
        // 缩放 pivot 默认是窗口中心，弹窗从中心轻微放大，方向与用户点按位置一致
        decorView.scaleX = 0.9f
        decorView.scaleY = 0.9f
        decorView.alpha = 0f
        decorView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(Motion.LONG)
            .setInterpolator(Motion.emphasizedDecelerate)
            .start()
        // 等窗口 attach 后再播内容与遮罩：onCreate 阶段窗口还没挂上，提前播会白掉一段
        decorView.post {
            if (!decorView.isAttachedToWindow) return@post
            staggerContent()
            fadeInDim()
        }
    }

    /** 内容分区（标题/选项列表/按钮）30ms 步进上浮淡入 */
    private fun staggerContent() {
        val content = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        val root = content.getChildAt(0) as? ViewGroup ?: return
        val sections = (0 until root.childCount)
            .mapNotNull { root.getChildAt(it) }
            // 分割线布局里写死了 alpha=0.6，不能参与动画（enter 会把 alpha 归 1）
            .filter { it.visibility == View.VISIBLE && it.id != R.id.v_divider }
        Motion.stagger(sections, step = 30L, duration = Motion.ENTRANCE, fromY = 12f)
    }

    /** 遮罩淡入：窗口主题里 dimAmount=0.5，这里从 0 渐到原值，避免弹窗与黑遮罩同时硬弹出 */
    private fun fadeInDim() {
        val window = window ?: return
        val decorView = window.decorView
        val targetDim = window.attributes.dimAmount.takeIf { it > 0f } ?: return
        window.setDimAmount(0f)
        dimAnimator = ValueAnimator.ofFloat(0f, targetDim).apply {
            duration = Motion.LONG
            interpolator = Motion.emphasizedDecelerate
            // 窗口在动画中途被移除（如转屏重建）时不能再更新窗口属性，否则会抛未 attach 异常
            addUpdateListener {
                if (decorView.isAttachedToWindow) {
                    window.setDimAmount(it.animatedValue as Float)
                }
            }
            start()
        }
    }

    /**
     * 立即关闭，不播放退出动画。
     * 原因：decorView 淡出只淡化内容、遮罩保持不透明，淡完窗口才被移除，
     * "内容先淡、遮罩后跳"的两段式观感就是关闭时的卡顿来源。
     * 内容与遮罩同帧消失更干脆。
     */
    override fun dismiss() {
        dimAnimator?.cancel()
        dimAnimator = null
        try {
            super.dismiss()
        } catch (_: IllegalArgumentException) {
            // Activity already destroyed (e.g. via recreate()),
            // dialog window already removed — safe to ignore.
        }
    }

    // ── Utility ─────────────────────────────────────────

    private fun dp2px(dp: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp.toFloat(),
            context.resources.displayMetrics
        ).toInt()

    private fun dp2px(dp: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp,
            context.resources.displayMetrics
        ).toInt()

    // ── Companion (show API) ────────────────────────────

    companion object {
        /**
         * 当前正在显示的弹窗。防止连点/重复调用导致多个弹窗叠加。
         * 参照 SchedulePageDetailDialog 的防重模式。
         */
        private var activeDialog: SelectionDialog? = null

        /**
         * 显示选择器弹窗。
         *
         * @param context       Activity/Fragment context
         * @param title         弹窗标题
         * @param options       选项列表
         * @param selectedIndex 当前选中项索引（默认 0）
         * @param onSelected    选中回调（点确定后触发，返回索引）
         * @param onCancel      取消回调（点取消或点击遮罩外区域触发）
         */
        fun show(
            context: Context,
            title: String,
            options: List<SelectOption>,
            selectedIndex: Int = 0,
            onSelected: ((Int) -> Unit)? = null,
            onCancel: (() -> Unit)? = null
        ): SelectionDialog {
            val dialog = SelectionDialog(
                context = context,
                title = title,
                options = options,
                selectedIndex = selectedIndex,
                onSelected = onSelected,
                onCancel = onCancel
            )
            // 防止连点打开多个弹窗：先关闭已存在的弹窗
            activeDialog?.dismiss()
            activeDialog = dialog
            dialog.setOnDismissListener { if (activeDialog === dialog) activeDialog = null }
            dialog.show()
            return dialog
        }
    }
}
