package com.cherry.wakeupschedule.ui.component

/**
 * 可搜索选择弹窗的过滤逻辑（纯函数，便于 JVM 单测）。
 *
 * 匹配规则：查询词去首尾空白后，与 [SelectOption.label] / [SelectOption.subtitle]
 * 做忽略大小写的「包含」匹配；空查询返回全部下标（保持原顺序）。
 * 返回的是**原始下标**，调用方用它回传选中项，不能用过滤后的位置。
 */
fun filterOptionIndexes(options: List<SelectOption>, query: String): List<Int> {
    val q = query.trim()
    if (q.isEmpty()) return options.indices.toList()
    return options.indices.filter { index ->
        val option = options[index]
        option.label.contains(q, ignoreCase = true) ||
                option.subtitle?.contains(q, ignoreCase = true) == true
    }
}
