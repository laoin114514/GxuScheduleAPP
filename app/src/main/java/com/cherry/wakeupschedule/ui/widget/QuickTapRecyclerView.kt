package com.cherry.wakeupschedule.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 惯性滚动没完全停下时，第一次点按会被系统 RecyclerView 吞掉（只用来「刹车」），
 * 用户感受就是「必须等列表完全停住才能点进去」。
 *
 * 系统 RecyclerView 的拦截逻辑（AndroidX `RecyclerView.onInterceptTouchEvent`）在 ACTION_DOWN 时：
 *
 * ```
 * if (stopGlowAnimations(e) || mScrollState == SCROLL_STATE_SETTLING) {
 *     setScrollState(SCROLL_STATE_DRAGGING)
 * }
 * ...
 * return mScrollState == SCROLL_STATE_DRAGGING   // settling 时恒为 true → DOWN 被吞
 * ```
 *
 * 解决方式：在 DOWN 分发给列表项之前，若列表还在惯性滚动，就调用公开的
 * [RecyclerView.stopScroll]（内部会把滚动状态置为 IDLE 并停掉 ViewFlinger），
 * 这样 RecyclerView 自己的拦截判断不再命中，DOWN 正常落到列表项上，抬手就是一次点击。
 * 用户若接着拖动，超过 touch slop 后照旧进入拖动/滚动，参数与原生一致。
 *
 * 端点回弹（EdgeEffect）没有公开的停止入口，构造器默认把 `overScrollMode` 设为 `never`
 * （本 App 既有约定），布局里显式写 `android:overScrollMode` 可覆盖。
 *
 * 注意：[RecyclerView.stopScroll] 也会停掉程序化 smooth 滚动，并同步派发一次
 * `SCROLL_STATE_IDLE`。当前使用处没有滚动监听 / ItemTouchHelper / 程序化滚动；
 * 以后若给使用本类的列表加这些能力，需要重新评估。
 */
class QuickTapRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : androidx.recyclerview.widget.RecyclerView(context, attrs, defStyleAttr) {

    init {
        if (overScrollMode == View.OVER_SCROLL_IF_CONTENT_SCROLLS) {
            overScrollMode = View.OVER_SCROLL_NEVER
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN && scrollState == SCROLL_STATE_SETTLING) {
            stopScroll()
        }
        return super.onInterceptTouchEvent(e)
    }
}
