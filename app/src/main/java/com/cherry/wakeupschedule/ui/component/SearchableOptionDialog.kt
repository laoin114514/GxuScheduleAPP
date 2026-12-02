package com.cherry.wakeupschedule.ui.component

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.isVisible
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setTextSizeRes
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 可搜索的单选弹窗（[SelectOption] 列表 + 搜索过滤）。
 *
 * 用于「空闲教室」页的周次 / 教学楼选择：教学楼实测有 60 项，横向 chips 完全不可用，
 * 这里改成「点字段 → 弹窗内搜索 + 点选」，选项再多也能几秒内定位。
 *
 * 视觉与交互沿用 [SelectionDialog]：暗色半透明卡片、主题色装饰线、选中行主题色淡底 +
 * 选中标记；点行即选中并关闭，底部「取消」只关闭。
 */
class SearchableOptionDialog private constructor(
    context: Context,
    private val title: String,
    private val searchHint: String?,
    private val options: List<SelectOption>,
    private val selectedIndex: Int,
    private val onSelected: (Int) -> Unit
) : Dialog(context, R.style.RoundedDialog) {

    private val primaryColor: Int by lazy { ThemeManager.currentPalette(context).primary }

    private val density = context.resources.displayMetrics.density

    /** 当前过滤后的选项下标（保持原始 options 下标，回调用） */
    private var filteredIndexes: List<Int> = options.indices.toList()

    private lateinit var optionsContainer: LinearLayout
    private lateinit var optionsScroll: ScrollView
    private lateinit var emptyView: TextView

    private fun dp(value: Int): Int = (value * density).roundToInt()

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        // 与 SelectionDialog 一致：补调色板 overlay，避免弹窗底色回落到 M3 基线色
        ThemeManager.applyPaletteOverlay(this)
        AppToast.registerDialogHost(this)
        setContentView(R.layout.dialog_searchable_option)
        setupWindow()
        setupTitle()
        setupAccentLine()
        optionsContainer = findViewById(R.id.ll_dialog_options)
        optionsScroll = findViewById(R.id.sv_dialog_options)
        emptyView = findViewById(R.id.tv_dialog_empty)
        setupSearch()
        renderOptions()
        findViewById<TextView>(R.id.btn_dialog_cancel).setOnClickListener { dismiss() }
    }

    private fun setupWindow() {
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val screenWidth = context.resources.displayMetrics.widthPixels
            setLayout(min((screenWidth * 0.85f).roundToInt(), dp(380)), ViewGroup.LayoutParams.WRAP_CONTENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
    }

    private fun setupTitle() {
        findViewById<TextView>(R.id.tv_dialog_title).text = title
    }

    private fun setupAccentLine() {
        val accent = findViewById<View>(R.id.v_dialog_accent)
        accent.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                primaryColor,
                primaryColor and 0x40FFFFFF.toInt(),
                primaryColor and 0x00FFFFFF.toInt()
            )
        )
    }

    private fun setupSearch() {
        val search = findViewById<EditText>(R.id.et_dialog_search)
        if (searchHint == null || options.size <= 8) {
            // 选项不多时不需要搜索框，省一屏高度
            search.visibility = View.GONE
            return
        }
        search.hint = searchHint
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                filterOptions(s?.toString().orEmpty())
            }
        })
    }

    private fun filterOptions(query: String) {
        filteredIndexes = filterOptionIndexes(options, query)
        renderOptions()
    }

    private fun renderOptions() {
        optionsContainer.removeAllViews()
        emptyView.isVisible = filteredIndexes.isEmpty()
        filteredIndexes.forEach { index ->
            optionsContainer.addView(createOptionRow(options[index], index))
        }
        // 最多显示 6 行，超出在弹窗内滚动
        optionsScroll.isVisible = filteredIndexes.isNotEmpty()
        if (filteredIndexes.isNotEmpty()) {
            val visibleRows = min(filteredIndexes.size, MAX_VISIBLE_ROWS)
            optionsScroll.layoutParams = optionsScroll.layoutParams.apply {
                height = visibleRows * dp(ROW_HEIGHT_DP)
            }
            // 打开时把当前选中项滚到可视区域
            val selectedPos = filteredIndexes.indexOf(selectedIndex)
            if (selectedPos > 0) {
                optionsScroll.post {
                    optionsScroll.scrollTo(0, selectedPos * dp(ROW_HEIGHT_DP))
                }
            }
        }
    }

    private fun createOptionRow(option: SelectOption, index: Int): LinearLayout {
        val selected = index == selectedIndex
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)
            )
            setPadding(dp(12), 0, dp(12), 0)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(if (selected) primaryColor and 0x20FFFFFF.toInt() else android.graphics.Color.TRANSPARENT)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                onSelected(index)
                dismiss()
            }

            addView(createTextColumn(option, selected))

            // 选中标记：一个简单的「✓」文本，颜色跟随主色，避免新增 drawable
            if (selected) {
                addView(TextView(context).apply {
                    text = "✓"
                    setTextSizeRes(R.dimen.text_body)
                    setTextColor(primaryColor)
                    typeface = Typeface.DEFAULT_BOLD
                })
            }
        }
    }

    private fun createTextColumn(option: SelectOption, selected: Boolean): LinearLayout {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        column.addView(TextView(context).apply {
            text = option.label
            setTextSizeRes(R.dimen.text_body)
            setTextColor(context.themeColor(com.google.android.material.R.attr.colorOnSurface))
            typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        })
        if (!option.subtitle.isNullOrBlank()) {
            column.addView(TextView(context).apply {
                text = option.subtitle
                setTextSizeRes(R.dimen.text_caption)
                setTextColor(context.themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            })
        }
        return column
    }

    companion object {
        private const val ROW_HEIGHT_DP = 52
        private const val MAX_VISIBLE_ROWS = 6

        /**
         * 弹出可搜索单选弹窗。
         *
         * @param selectedIndex 当前选中下标（-1 表示无选中）
         * @param searchHint    搜索框提示文案；传 null 或选项 ≤ 8 个时不显示搜索框
         * @param onSelected    点选回调（返回原始 options 下标），弹窗自动关闭
         */
        fun show(
            context: Context,
            title: String,
            searchHint: String?,
            options: List<SelectOption>,
            selectedIndex: Int = -1,
            onSelected: (Int) -> Unit
        ) {
            if (options.isEmpty()) return
            SearchableOptionDialog(context, title, searchHint, options, selectedIndex, onSelected).show()
        }
    }
}
