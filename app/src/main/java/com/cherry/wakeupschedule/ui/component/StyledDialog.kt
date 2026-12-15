package com.cherry.wakeupschedule.ui.component

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.view.WindowManager
import android.widget.EditText
import androidx.core.view.descendants
import androidx.core.view.SoftwareKeyboardControllerCompat
import android.widget.TextView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setTextSizeRes

/**
 * 通用风格化弹窗组件 — 统一 App 内所有对话框的视觉风格。
 *
 * 支持三种模式：
 * 1. **确认框**：title + message + positive/negative/neutral 按钮
 * 2. **动作菜单**：title + 选项列表（点击立即执行）
 * 3. **自定义 View**：title + 自定义视图 + 按钮
 *
 * 用法：
 * ```kotlin
 * // 确认框
 * StyledDialog.Builder(context)
 *     .title("确认清除数据")
 *     .message("确定要清除所有课程数据吗？此操作不可恢复。")
 *     .positiveButton("确定清除") { ... }
 *     .negativeButton("取消")
 *     .show()
 *
 * // 动作菜单
 * StyledDialog.Builder(context)
 *     .title("选择反馈方式")
 *     .items(listOf("GitHub Issue", "发送邮件")) { index -> ... }
 *     .negativeButton("取消")
 *     .show()
 *
 * // 自定义 View
 * StyledDialog.Builder(context)
 *     .title("编辑时间段")
 *     .view(customView)
 *     .positiveButton("保存") { ... }
 *     .negativeButton("删除") { ... }
 *     .neutralButton("取消")
 *     .show()
 * ```
 */
class StyledDialog private constructor(
    context: Context,
    private val config: DialogConfig
) : Dialog(context, R.style.RoundedDialog) {

    private val primaryColor: Int by lazy {
        ThemeManager.currentPalette(context).primary
    }

    private val dangerColor: Int by lazy {
        context.getColor(R.color.danger_color)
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
        // 弹窗主题默认会回落到 M3 基线色板（偏粉/偏紫），这里补一次调色板 overlay，
        // 让弹窗底色/文字/主色跟随当前主题（详见 ThemeManager.applyPaletteOverlay）
        ThemeManager.applyPaletteOverlay(this)
        // 登记为提示宿主：本弹窗显示期间的 AppToast 渲染在弹窗窗口之上，不被遮罩压暗
        AppToast.registerDialogHost(this)
        setContentView(R.layout.dialog_styled)

        val hasTitle = !config.title.isNullOrBlank()

        setupWindow()
        if (hasTitle) {
            setupTitle()
            setupAccentLine()
        } else {
            hideHeader()
        }
        setupMessage()
        setupItems()
        setupCustomView()
        if (config.hasAnyButton) {
            setupButtons()
        } else {
            hideButtons()
        }
        setupAnimations()
    }

    private fun hideHeader() {
        findViewById<View>(R.id.tv_title).visibility = View.GONE
        findViewById<View>(R.id.v_accent).visibility = View.GONE
        // 减小顶部间距
        (findViewById<View>(R.id.tv_title).layoutParams as? LinearLayout.LayoutParams)?.apply {
            topMargin = dp2px(8)
        }
    }

    private fun hideButtons() {
        findViewById<View>(R.id.v_divider).visibility = View.GONE
        findViewById<View>(R.id.ll_buttons).visibility = View.GONE
    }

    // ── Window ──────────────────────────────────────────

    private fun setupWindow() {
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            // 让系统为输入法缩小正文，按钮留在可见区域。
            clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            val width = context.resources.displayMetrics.widthPixels - dp2px(32)
            setLayout(
                minOf(width, dp2px(400)),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    // ── Title & Accent ──────────────────────────────────

    private fun setupTitle() {
        val tvTitle = findViewById<TextView>(R.id.tv_title)
        tvTitle.text = config.title
    }

    private fun setupAccentLine() {
        val vAccent = findViewById<View>(R.id.v_accent)
        // 危险弹窗装饰线使用危险色，与红色确认按钮统一；普通弹窗沿用主题色
        val accentBase = if (config.isDanger) dangerColor else primaryColor
        val gradient = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                accentBase,
                accentBase and 0x40FFFFFF.toInt(),
                accentBase and 0x00FFFFFF.toInt()
            )
        )
        vAccent.background = gradient
    }

    // ── Message ─────────────────────────────────────────

    private fun setupMessage() {
        val tvMessage = findViewById<TextView>(R.id.tv_message)
        if (config.message != null) {
            tvMessage.text = config.message
            tvMessage.visibility = View.VISIBLE
        }
    }

    // ── Items (action menu) ─────────────────────────────

    private fun setupItems() {
        if (config.items.isNullOrEmpty()) return

        val llItems = findViewById<LinearLayout>(R.id.ll_items)
        config.items.forEachIndexed { index, label ->
            val row = createItemRow(label)
            row.setOnClickListener {
                config.onItemClick?.invoke(index)
                dismiss()
            }
            llItems.addView(row)
        }
    }

    private fun createItemRow(label: String): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            minimumHeight = dp2px(48)
            setPadding(dp2px(16), dp2px(6), dp2px(16), dp2px(6))

            val ripple = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
            setBackgroundResource(ripple.resourceId)
            isFocusable = true
            val lines = label.split('\n', limit = 2)
            val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            column.addView(TextView(context).apply {
                text = lines.first()
                setTextSizeRes(R.dimen.text_body)
                setTextColor(onSurfaceColor())
            })
            if (lines.size > 1) column.addView(TextView(context).apply {
                text = lines.last()
                setPadding(0, dp2px(4), 0, dp2px(4))
                setLineSpacing(0f, 1.2f)
                setTextSizeRes(R.dimen.text_body_small)
                setTextColor(onSurfaceVariantColor())
            })
            addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            // 右箭头提示可点击
            val arrow = TextView(context).apply {
                text = "›"
                setTextSizeRes(R.dimen.text_title)
                setTextColor(onSurfaceVariantColor())
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp2px(8) }
            }
            addView(arrow)
        }
    }

    // ── Custom View ─────────────────────────────────────

    private fun setupCustomView() {
        if (config.customView == null) return

        val flCustom = findViewById<FrameLayout>(R.id.fl_custom)
        flCustom.visibility = View.VISIBLE
        flCustom.addView(config.customView)
        flCustom.descendants.filterIsInstance<EditText>().forEach { it.useDialogKeyboard() }
        val editor = config.initialFocus ?: return
        if (editor.requestFocus()) pendingInput = editor
    }

    private var pendingInput: EditText? = null

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val editor = pendingInput ?: return
        pendingInput = null
        if (editor.hasFocus()) SoftwareKeyboardControllerCompat(editor).show()
    }

    // ── Buttons ─────────────────────────────────────────

    private fun setupButtons() {
        val btnNegative = findViewById<TextView>(R.id.btn_negative)
        val btnNeutral = findViewById<TextView>(R.id.btn_neutral)
        val btnPositive = findViewById<TextView>(R.id.btn_positive)

        // Positive → 主题色填充圆角 pill（危险操作时用红色）
        if (config.positiveText != null) {
            btnPositive.text = config.positiveText
            btnPositive.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp2px(24).toFloat()
                setColor(if (config.isDanger) dangerColor else primaryColor)
            }
            // 危险按钮强制白色文字：danger_color 为固定红，配白字对比最佳；
            // 避免主题 colorOnPrimary（如海洋蓝深色下的深藏蓝）与红色背景不搭
            if (config.isDanger) {
                btnPositive.setTextColor(android.graphics.Color.WHITE)
            }
            btnPositive.visibility = View.VISIBLE
            btnPositive.setOnClickListener {
                // 校验不通过时不关窗，把错误留在输入框旁边（见 ScheduleAppearanceControls 的用法）
                if (config.positiveValidate?.invoke() == false) return@setOnClickListener
                config.positiveAction?.invoke()
                dismiss()
            }
        }

        // Negative → 弱化文字按钮
        if (config.negativeText != null) {
            btnNegative.text = config.negativeText
            btnNegative.visibility = View.VISIBLE
            btnNegative.setOnClickListener {
                config.negativeAction?.invoke()
                dismiss()
            }
        }

        // Neutral → 弱化文字按钮
        if (config.neutralText != null) {
            btnNeutral.text = config.neutralText
            btnNeutral.visibility = View.VISIBLE
            btnNeutral.setOnClickListener {
                config.neutralAction?.invoke()
                dismiss()
            }
        }

        // 如果三个按钮都不可见，隐藏分割线
        if (config.positiveText == null && config.negativeText == null && config.neutralText == null) {
            findViewById<View>(R.id.v_divider).visibility = View.GONE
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

    /** 内容分区（标题/正文/选项/自定义内容/按钮）30ms 步进上浮淡入 */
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

    companion object {
        /**
         * 当前正在显示的弹窗。防止连点/重复调用导致多个弹窗叠加。
         * 参照 SchedulePageDetailDialog 的防重模式。
         */
        private var activeDialog: StyledDialog? = null
    }

    // ── Builder ─────────────────────────────────────────

    class Builder(private val context: Context) {
        private var title: String? = null
        private var message: String? = null
        private var items: List<String>? = null
        private var onItemClick: ((Int) -> Unit)? = null
        private var customView: View? = null
        private var initialFocus: EditText? = null
        private var positiveText: String? = null
        private var positiveAction: (() -> Unit)? = null
        private var positiveValidate: (() -> Boolean)? = null
        private var negativeText: String? = null
        private var negativeAction: (() -> Unit)? = null
        private var neutralText: String? = null
        private var neutralAction: (() -> Unit)? = null
        private var isDanger = false

        fun title(text: String) = apply { title = text }
        fun message(text: String) = apply { message = text }
        fun items(list: List<String>, onClick: (Int) -> Unit) = apply {
            items = list
            onItemClick = onClick
        }
        fun items(array: Array<String>, onClick: (Int) -> Unit) = apply {
            items = array.toList()
            onItemClick = onClick
        }
        /** 单独的输入框默认自动聚焦，复合表单可指定首个输入框。 */
        fun view(v: View, focus: EditText? = v as? EditText) = apply {
            customView = v
            initialFocus = focus
        }
        /**
         * 主按钮。[validate] 返回 false 时不关闭弹窗（用于表单校验：
         * 以前校验失败也会无条件 dismiss，用户看不到错误提示，只觉得"点了没反应"）。
         */
        fun positiveButton(
            text: String,
            validate: (() -> Boolean)? = null,
            action: (() -> Unit)? = null
        ) = apply {
            positiveText = text
            positiveValidate = validate
            positiveAction = action
        }
        /**
         * 危险操作的确认按钮（红色填充），用于清除/删除/解绑等破坏性操作。
         */
        fun dangerButton(text: String, action: (() -> Unit)? = null) = apply {
            positiveText = text
            positiveAction = action
            isDanger = true
        }
        fun negativeButton(text: String, action: (() -> Unit)? = null) = apply {
            negativeText = text
            negativeAction = action
        }
        fun neutralButton(text: String, action: (() -> Unit)? = null) = apply {
            neutralText = text
            neutralAction = action
        }

        fun show(): StyledDialog {
            val config = DialogConfig(
                title = title,
                message = message,
                items = items,
                onItemClick = onItemClick,
                customView = customView,
                initialFocus = initialFocus,
                positiveText = positiveText,
                positiveAction = positiveAction,
                positiveValidate = positiveValidate,
                negativeText = negativeText,
                negativeAction = negativeAction,
                neutralText = neutralText,
                neutralAction = neutralAction,
                hasAnyButton = positiveText != null || negativeText != null || neutralText != null,
                isDanger = isDanger
            )
            val dialog = StyledDialog(context, config)
            // 防止连点打开多个弹窗：先关闭已存在的弹窗
            activeDialog?.dismiss()
            activeDialog = dialog
            dialog.setOnDismissListener { if (activeDialog === dialog) activeDialog = null }
            dialog.show()
            return dialog
        }
    }
}

/**
 * 弹窗配置（内部使用）
 */
internal data class DialogConfig(
    val title: String?,
    val message: String?,
    val items: List<String>?,
    val onItemClick: ((Int) -> Unit)?,
    val customView: View?,
    val initialFocus: EditText?,
    val positiveText: String?,
    val positiveAction: (() -> Unit)?,
    val positiveValidate: (() -> Boolean)? = null,
    val negativeText: String?,
    val negativeAction: (() -> Unit)?,
    val neutralText: String?,
    val neutralAction: (() -> Unit)?,
    val hasAnyButton: Boolean,
    val isDanger: Boolean = false
)

/** 与 XML 输入框一致，避免触控笔模式替代软键盘。动态新增的输入框也要设置。 */
internal fun EditText.useDialogKeyboard() {
    if (android.os.Build.VERSION.SDK_INT >= 33) setAutoHandwritingEnabled(false)
}
