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
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
 * 输入法处理（修复「搜索框无法正常打字 / 键盘点不动」）：
 * - **不自动弹键盘**：打开弹窗时先展示完整列表（用户常常只是想选一项），
 *   只有点搜索框时才唤起输入法（部分 ROM 自动弹的键盘会因弹窗窗口焦点问题点不动）；
 * - 窗口设置 `SOFT_INPUT_ADJUST_RESIZE`，键盘弹出时弹窗整体被抬到键盘上方（搜索框/取消键不会被遮住）；
 *   部分 ROM 会把 IME insets 派发给弹窗，监听器再把列表从 6 行压到 3 行，小屏上也放得下；
 * - 过滤时不再 `removeAllViews` 重建行，而是预先建好所有行、只切换可见性，
 *   避免每次按键都触发整窗重新布局打断输入法组合输入（中文输入法尤其明显）。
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

    private lateinit var dialogRoot: LinearLayout
    private lateinit var optionsContainer: LinearLayout
    private lateinit var optionsScroll: NestedScrollView
    private lateinit var emptyView: TextView
    private lateinit var searchView: EditText

    /** 每个选项对应的行视图 + 原始下标；过滤只切可见性，不重建 */
    private val rows = mutableListOf<Pair<Int, LinearLayout>>()

    /** 当前列表最多显示几行（IME 弹起时压到 3 行） */
    private var visibleRows = MAX_VISIBLE_ROWS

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
        dialogRoot = findViewById(R.id.ll_dialog_root)
        optionsContainer = findViewById(R.id.ll_dialog_options)
        optionsScroll = findViewById(R.id.sv_dialog_options)
        emptyView = findViewById(R.id.tv_dialog_empty)
        searchView = findViewById(R.id.et_dialog_search)
        buildOptionRows()
        setupSearch()
        applyFilter("")
        scrollToSelectedIfNeeded()
        findViewById<TextView>(R.id.btn_dialog_cancel).setOnClickListener { dismiss() }
    }

    private fun setupWindow() {
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val screenWidth = context.resources.displayMetrics.widthPixels
            setLayout(min((screenWidth * 0.85f).roundToInt(), dp(380)), ViewGroup.LayoutParams.WRAP_CONTENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            // 自定义 Dialog 的软键盘行为要自己声明：
            // - ADJUST_RESIZE：键盘弹出时把弹窗整体抬到键盘上方；
            // - STATE_HIDDEN：打开弹窗时不要自动弹键盘（用户可能只是想选一项，不是搜索），
            //   等用户主动点搜索框时再由 EditText 正常唤起输入法。
            setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
            )
        }
        setCanceledOnTouchOutside(true)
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
        if (searchHint == null || options.size <= 8) {
            // 选项不多（如周次 19 项但用不到过滤）时不需要搜索框，省一屏高度
            searchView.visibility = View.GONE
            return
        }
        searchView.hint = searchHint
        searchView.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                applyFilter(s?.toString().orEmpty())
            }
        })
        searchView.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideIme()
                true
            } else {
                false
            }
        }

        // 不自动聚焦/弹键盘：打开弹窗先让用户看到完整列表，想搜索时再点搜索框。
        // 点搜索框时显式 requestFocus + showSoftInput，兼容部分 ROM 上「首次点输入框不弹键盘」的情况。
        searchView.setOnClickListener {
            searchView.requestFocus()
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(searchView, InputMethodManager.SHOW_IMPLICIT)
        }
        ViewCompat.setOnApplyWindowInsetsListener(dialogRoot) { _, insets ->
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            updateVisibleRows(if (imeBottom > 0) IME_VISIBLE_ROWS else MAX_VISIBLE_ROWS)
            insets
        }
        ViewCompat.requestApplyInsets(dialogRoot)
    }

    /** 打开时把当前选中项滚到第一行，周次（19 项）/ 教学楼（60 项）不用手动翻找 */
    private fun scrollToSelectedIfNeeded() {
        if (selectedIndex < 0 || selectedIndex >= options.size) return
        optionsScroll.post {
            if (optionsScroll.height > 0) {
                optionsScroll.scrollTo(0, selectedIndex * dp(ROW_HEIGHT_DP))
            }
        }
    }

    private fun updateVisibleRows(rowCount: Int) {
        if (rowCount == visibleRows) return
        visibleRows = rowCount
        applyOptionsHeight()
    }

    // ── 选项行 ────────────────────────────────────────────────

    /** 一次性建好所有行并加进容器，过滤时只切换可见性（避免每次按键重建视图打断输入法） */
    private fun buildOptionRows() {
        optionsContainer.removeAllViews()
        rows.clear()
        options.forEachIndexed { index, option ->
            val row = createOptionRow(option, index)
            rows += index to row
            optionsContainer.addView(row)
        }
    }

    private fun applyFilter(query: String) {
        filteredIndexes = filterOptionIndexes(options, query)
        val visibleSet = filteredIndexes.toHashSet()
        rows.forEach { (index, row) -> row.isVisible = index in visibleSet }
        emptyView.isVisible = filteredIndexes.isEmpty()
        optionsScroll.isVisible = filteredIndexes.isNotEmpty()
        if (filteredIndexes.isNotEmpty()) {
            applyOptionsHeight()
            // 每次过滤后回到顶部，避免停留在旧滚动位置看不到匹配项
            optionsScroll.scrollTo(0, 0)
        }
    }

    private fun applyOptionsHeight() {
        val count = min(filteredIndexes.size, visibleRows)
        if (count <= 0) return
        optionsScroll.layoutParams = optionsScroll.layoutParams.apply {
            height = count * dp(ROW_HEIGHT_DP)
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

    private fun hideIme() {
        val imm = context.getSystemService(InputMethodManager::class.java) ?: return
        imm.hideSoftInputFromWindow(searchView.windowToken, 0)
    }

    companion object {
        private const val ROW_HEIGHT_DP = 52
        private const val MAX_VISIBLE_ROWS = 6

        /** 键盘弹起时只留 3 行，保证弹窗整体在键盘上方（小屏 + 大字号也不会被挡住） */
        private const val IME_VISIBLE_ROWS = 3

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
