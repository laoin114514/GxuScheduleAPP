package com.cherry.wakeupschedule

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.ui.component.SelectOption
import com.cherry.wakeupschedule.ui.component.filterOptionIndexes
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader

/**
 * 教学楼选择页（空闲教室的「教学楼」筛选）。
 *
 * 为什么从自定义 Dialog 改成 Activity（v0.5.15beta6）：
 * 自定义 Dialog 的搜索框在部分机型上会出现「键盘弹出来但点不动」——Dialog 窗口的
 * 输入法行为受窗口焦点/大小/ROM 实现影响很大；改成独立 Activity 后输入法走系统标准流程
 * （与页面里「查具体教室」输入框一致），键盘点击恢复正常。
 *
 * 交互：
 * - 进入页面**不自动聚焦、不弹键盘**，直接展示「全部教学楼 + 教学楼列表」，点一下即选中返回；
 * - 想按名称搜索时，点顶部搜索框再输入（支持部分匹配）；
 * - 选中项打 ✓；点「全部教学楼」清除筛选。
 *
 * 教学楼数据由调用方（空闲教室页）通过 Intent 传入，避免重复请求教务接口。
 */
class BuildingPickerActivity : BaseActivity() {

    private lateinit var adapter: BuildingPickerAdapter
    private lateinit var searchView: EditText
    private lateinit var emptyView: TextView

    /** 全部可选教学楼（code, label），来自 Intent */
    private var allBuildings: List<Pair<String, String>> = emptyList()
    private var selectedCode: String = ""

    /** 过滤用：label 列表与 code 一一对应（复用 OptionSearch 的包含匹配） */
    private var searchOptions: List<SelectOption> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.applyToTheme(this)
        setContentView(R.layout.activity_building_picker)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setupPageHeader(findViewById(R.id.toolbar), "选择教学楼")

        searchView = findViewById(R.id.et_building_search)
        emptyView = findViewById(R.id.tv_building_empty)
        val recycler = findViewById<RecyclerView>(R.id.rv_buildings)

        allBuildings = readBuildingsFromIntent()
        selectedCode = intent.getStringExtra(EXTRA_SELECTED_CODE).orEmpty()
        searchOptions = allBuildings.map { SelectOption(it.second) }

        adapter = BuildingPickerAdapter { row ->
            setResult(
                RESULT_OK,
                Intent().putExtra(EXTRA_RESULT_CODE, row.code)
            )
            finish()
        }
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        searchView.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                renderRows(s?.toString().orEmpty())
            }
        })
        searchView.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                true
            } else {
                false
            }
        }

        renderRows("")
    }

    private fun readBuildingsFromIntent(): List<Pair<String, String>> {
        val names = intent.getStringArrayListExtra(EXTRA_NAMES).orEmpty()
        val codes = intent.getStringArrayListExtra(EXTRA_CODES).orEmpty()
        return names.mapIndexed { index, name -> codes.getOrElse(index) { "" } to name }
    }

    private fun renderRows(query: String) {
        val matchedIndexes = filterOptionIndexes(searchOptions, query)
        val rows = mutableListOf<BuildingRow>()
        // 「全部教学楼」固定在首行（搜索时也保留，方便一键清除筛选）
        rows += BuildingRow(code = "", label = "全部教学楼", selected = selectedCode.isEmpty())
        matchedIndexes.forEach { index ->
            val (code, label) = allBuildings[index]
            rows += BuildingRow(code = code, label = label, selected = code == selectedCode)
        }
        adapter.submit(rows)
        emptyView.isVisible = matchedIndexes.isEmpty() && query.isNotBlank()
        emptyView.text = "没有匹配的教学楼"
    }

    private fun hideKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java) ?: return
        imm.hideSoftInputFromWindow(searchView.windowToken, 0)
    }

    // ── 列表 ────────────────────────────────────────────────

    private data class BuildingRow(val code: String, val label: String, val selected: Boolean)

    private class BuildingPickerAdapter(
        private val onPick: (BuildingRow) -> Unit
    ) : RecyclerView.Adapter<BuildingPickerAdapter.Holder>() {

        private val rows = mutableListOf<BuildingRow>()

        fun submit(list: List<BuildingRow>) {
            rows.clear()
            rows.addAll(list)
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_building_picker, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(rows[position])
        }

        inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val label: TextView = itemView.findViewById(R.id.tv_building_label)
            private val check: TextView = itemView.findViewById(R.id.tv_building_check)

            fun bind(row: BuildingRow) {
                label.text = row.label
                check.isVisible = row.selected
                itemView.setOnClickListener { onPick(row) }
            }
        }
    }

    companion object {
        const val EXTRA_NAMES = "names"
        const val EXTRA_CODES = "codes"
        const val EXTRA_SELECTED_CODE = "selected_code"
        const val EXTRA_RESULT_CODE = "result_code"
    }
}
