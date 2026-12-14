package com.cherry.wakeupschedule.ui.screen.tools

import android.content.Context
import androidx.annotation.DrawableRes

/**
 * 工具页数据模型。后续新增工具只需在 ToolsFragment 的 [ToolsFragment.buildSections]
 * 里追加条目；onClick 为 null 时视为「开发中」，点击提示敬请期待。
 */
data class ToolItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    @DrawableRes val icon: Int,
    /** 大卡分组里是否通栏（横排布局） */
    val wide: Boolean = false,
    /** 非空时点击执行真实跳转；空则占位提示 */
    val onClick: ((Context) -> Unit)? = null,
) {
    /** 未接入跳转 = 占位功能（点击只弹"功能开发中"），列表里要显式标出来 */
    val isComingSoon: Boolean get() = onClick == null

    fun matches(query: String): Boolean =
        when (id) {
            "grades" -> "查分 挂科 分数 成绩单"
            "exams" -> "考场 考试时间 提醒 日历"
            "classroom" -> "自习 空教室 座位"
            "gpa" -> "GPA 平均分 学业分析 期末反推"
            "level_exam" -> "四六级 四级 六级 CET 等级"
            "export" -> "分享 保存课表 导出图片"
            else -> ""
        }.contains(query, ignoreCase = true) ||
        title.contains(query, ignoreCase = true) ||
                (subtitle?.contains(query, ignoreCase = true) ?: false)
}

/** 工具分组：图标网格或大卡（双列） */
data class ToolSection(
    val title: String,
    val style: Style,
    val items: List<ToolItem>,
) {
    enum class Style { ICON_GRID, CARDS }
}

/** 工具页内容行（扁平化后的 RecyclerView 行） */
sealed class ToolsRow {
    data class Featured(val item: ToolItem) : ToolsRow()
    data class SectionTitle(val title: String) : ToolsRow()
    data class IconGrid(val items: List<ToolItem>) : ToolsRow()
    data class CardGrid(val items: List<ToolItem>) : ToolsRow()
}
