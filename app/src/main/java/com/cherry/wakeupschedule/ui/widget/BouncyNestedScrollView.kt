package com.cherry.wakeupschedule.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.widget.NestedScrollView

/**
 * 带端点回弹的 NestedScrollView（iOS 式「拖出边界 → 松手弹回」）。
 *
 * 回弹本身交给系统：Android 12+ 的 overscroll stretch 效果会在拖到顶/底后继续跟手拉伸，
 * 松手自动弹回；本类只做两件事：
 * 1. 默认 `overScrollMode = ALWAYS`（内容不足一屏也能拉出回弹，和 iOS 一致）；
 * 2. `ACTION_DOWN` 时结束正在跑的回弹动画——否则 `NestedScrollView.onInterceptTouchEvent` 的
 *    `mIsBeingDragged = stopGlowAnimations(ev) || ...` 会把回弹期间的第一次点按当成「刹车」吞掉。
 *    点击会打断回弹、内容立即归位，随后正常触发点击。
 *
 * 停止入口用的是 [NestedScrollView] 公开的 `mEdgeGlowTop/mEdgeGlowBottom` 字段 +
 * [android.widget.EdgeEffect.finish]；不存在反射/隐藏 API 限制。
 * 布局里显式写 `android:overScrollMode` 可覆盖默认值。
 */
open class BouncyNestedScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : NestedScrollView(context, attrs, defStyleAttr) {

    init {
        overScrollMode = View.OVER_SCROLL_ALWAYS
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            finishGlowAnimations()
        }
        return super.dispatchTouchEvent(ev)
    }

    /** 结束正在跑的回弹动画（没有动画时 no-op） */
    private fun finishGlowAnimations() {
        runCatching {
            if (!mEdgeGlowTop.isFinished) mEdgeGlowTop.finish()
        }
        runCatching {
            if (!mEdgeGlowBottom.isFinished) mEdgeGlowBottom.finish()
        }
    }
}
