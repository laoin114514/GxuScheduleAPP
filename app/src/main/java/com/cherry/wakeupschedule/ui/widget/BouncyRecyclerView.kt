package com.cherry.wakeupschedule.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.EdgeEffect
import androidx.recyclerview.widget.RecyclerView

/**
 * 带端点回弹的 RecyclerView（iOS 式「拖出边界 → 松手弹回」）。
 *
 * 回弹交给系统（Android 12+ stretch 效果），本类只做两件事：
 * 1. 默认 `overScrollMode = ALWAYS`（短列表也能拉出回弹）；
 * 2. 通过自定义 [RecyclerView.EdgeEffectFactory] 持有系统创建的 EdgeEffect 实例，
 *    在 ACTION_DOWN 时结束还没跑完的回弹动画——否则 RecyclerView 的
 *    `onInterceptTouchEvent(DOWN)` 会因 EdgeEffect 距离非 0 把这次点击当成刹车吞掉。
 *    点击会打断回弹、列表瞬移归位，随后正常触发点击。
 */
open class BouncyRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    /** 系统创建的回弹实例（top/bottom 等），用于在按下时结束回弹动画 */
    private val edgeEffects = ArrayList<EdgeEffect>(4)

    init {
        overScrollMode = View.OVER_SCROLL_ALWAYS
        edgeEffectFactory = object : EdgeEffectFactory() {
            override fun createEdgeEffect(view: RecyclerView, direction: Int): EdgeEffect {
                val effect = EdgeEffect(view.context)
                if (edgeEffects.size >= 8) edgeEffects.clear()
                edgeEffects += effect
                return effect
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            for (effect in edgeEffects) {
                try {
                    if (!effect.isFinished) effect.finish()
                } catch (_: Throwable) {
                    // 忽略：保持系统原生行为
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}
