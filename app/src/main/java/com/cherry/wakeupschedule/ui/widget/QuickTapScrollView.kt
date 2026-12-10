package com.cherry.wakeupschedule.ui.widget

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView

/**
 * 惯性滚动没完全停下时，第一次点按会被系统 ScrollView 吞掉（只用来「刹车」），
 * 用户感受就是「必须等页面完全停住才能点进去」。
 *
 * 系统 ScrollView 的拦截逻辑（AOSP `ScrollView.onInterceptTouchEvent`）在 ACTION_DOWN 时：
 *
 * ```
 * mScroller.computeScrollOffset()
 * mIsBeingDragged = !mScroller.isFinished() || ...
 * ```
 *
 * fling 还没结束时 `mIsBeingDragged = true`，DOWN 被 ScrollView 自己消费，子 View 收不到，
 * 抬手自然不会触发点击——这一次点按只起到「刹停」的作用。
 *
 * 这里在 ACTION_DOWN 分发给子 View 之前，先用公开 API 把正在跑的 fling 刹停：
 * ScrollView 没有暴露 stopScroll()，但 [smoothScrollBy] 连续调用两次可以做到——
 * 第一次（距上次 smoothScroll 超过 250ms）走 `mScroller.startScroll(..., 0, 0)` 分支并刷新
 * 内部 `mLastScroll` 时间戳；紧接着第二次距离不足 250ms，走 else 分支，
 * 内部执行 `mScroller.abortAnimation()` 且 `scrollBy(0, 0)`，正好把 fling 停住且不移动内容。
 *
 * 停住之后：
 * - 若是一次点按（没有超过 touch slop 的移动），DOWN/UP 都交给子 View，点击立即生效；
 * - 若用户接着拖动，超过 slop 后照旧由 ScrollView 接管，滚动参数与原生一致。
 *
 * 说明：Android 14/15 的 ScrollView 在端点回弹（EdgeEffect 拉伸/发光）动画没结束时也会吞
 * 第一次点按，且 EdgeEffect 没有公开的停止入口。构造器默认把 `overScrollMode` 设为 `never`
 * （本 App 滚动容器的既有约定），布局里显式写 `android:overScrollMode` 可覆盖。
 *
 * 子类复用：需要额外的拦截逻辑时（如 [VerticalScrollView] 处理 ViewPager2 嵌套冲突）可直接继承。
 */
open class QuickTapScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ScrollView(context, attrs, defStyleAttr) {

    init {
        // 兜底：漏写 overScrollMode 时自动关掉端点回弹，否则 AOSP 15 上本类的技法会失效
        if (overScrollMode == View.OVER_SCROLL_IF_CONTENT_SCROLLS) {
            overScrollMode = View.OVER_SCROLL_NEVER
        }
    }

    /** 最近一次由惯性/程序滚动推动内容的时间（触摸拖动不算） */
    private var lastMomentumScrollAt = 0L

    override fun computeScroll() {
        val yBefore = scrollY
        super.computeScroll()
        if (scrollY != yBefore) {
            lastMomentumScrollAt = SystemClock.uptimeMillis()
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            stopMomentumBeforeTap()
        }
        return super.dispatchTouchEvent(ev)
    }

    /** 只有「刚刚还在被惯性推动」时才刹停，避免每次按下都调用 smoothScrollBy */
    private fun stopMomentumBeforeTap() {
        if (SystemClock.uptimeMillis() - lastMomentumScrollAt > MOMENTUM_WINDOW_MS) return
        // 两次连续调用，第二次进入 ScrollView.smoothScrollBy 的 abortAnimation 分支
        smoothScrollBy(0, 0)
        smoothScrollBy(0, 0)
    }

    private companion object {
        /** 距上一帧惯性滚动多久以内算「正在滚动」（一个多帧的余量） */
        const val MOMENTUM_WINDOW_MS = 80L
    }
}
