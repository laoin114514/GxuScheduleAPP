package com.cherry.wakeupschedule.ui.screen.tools

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.cherry.wakeupschedule.ui.feedback.AppToast
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.theme.setTextSizeRes
import com.cherry.wakeupschedule.ui.theme.ThemeManager

/**
 * 工具页列表适配器：推荐大卡 + 分组标题 + 自适应图标网格 / 双列大卡。
 * 行视图全部代码构建（与 WeekPagerAdapter 同一风格），颜色走主题属性。
 */
class ToolsAdapter(private val arrange: (String, String) -> Unit) : RecyclerView.Adapter<ToolsAdapter.RowViewHolder>() {

    private var rows: List<ToolsRow> = emptyList()

    fun render(rows: List<ToolsRow>) {
        this.rows = rows
        notifyDataSetChanged()
    }

    /**
     * 首次进入工具页时的卡片入场：卡片行依次上浮淡入，
     * 卡内图标随后轻微 pop；分组标题行不参与入场。
     *
     * 由页面在数据落位、RecyclerView 完成布局后调用；同一屏只播一次，
     * 滚动复用/返回不会重播（onBind 里会复位 transform 兜底）。
     */
    fun playEntrance(recyclerView: RecyclerView) {
        if (!Motion.enabled()) return
        // 入场动画被列表回收流程取消时，缓存视图重新挂载可能残留 alpha=0/位移，挂守卫兜底
        Motion.guardEntranceRecycling(recyclerView)
        recyclerView.post {
            if (!recyclerView.isAttachedToWindow) return@post
            var cardIndex = 0
            for (index in 0 until recyclerView.childCount) {
                val rowView = recyclerView.getChildAt(index) ?: continue
                val row = rows.getOrNull(recyclerView.getChildAdapterPosition(rowView)) ?: continue
                // 只对卡片 item（推荐大卡 / 图标网格卡 / 双列大卡组）做入场，分组标题保持静态
                if (row is ToolsRow.SectionTitle) continue
                val delay = cardIndex.coerceAtMost(Motion.STAGGER_MAX_ITEMS) * Motion.STAGGER_STEP
                cardIndex++
                Motion.enter(
                    rowView,
                    delay = delay,
                    duration = Motion.ENTRANCE,
                    fromAlpha = 0.6f,
                    fromY = 8f
                )
                // 图标随卡片轻微 pop：只动缩放，保留「占位项」原本的低透明度
                iconViews(rowView).forEachIndexed { iconIndex, icon ->
                    popIcon(icon, delay + 60L + iconIndex * 18L)
                }
            }
        }
    }

    /** 递归收集卡片里的图标（图标格 icon / 大卡圆底 icon / 推荐卡箭头） */
    private fun iconViews(view: View): List<View> {
        val result = mutableListOf<View>()
        fun collect(current: View) {
            if (current is ImageView) {
                result += current
                return
            }
            if (current is ViewGroup) {
                for (index in 0 until current.childCount) {
                    current.getChildAt(index)?.let(::collect)
                }
            }
        }
        collect(view)
        return result
    }

    private fun popIcon(icon: View, delay: Long) {
        if (!Motion.enabled()) return
        icon.animate().cancel()
        icon.scaleX = ICON_POP_FROM_SCALE
        icon.scaleY = ICON_POP_FROM_SCALE
        icon.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(delay)
            .setDuration(Motion.ENTRANCE)
            .setInterpolator(Motion.spring)
            .start()
    }

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is ToolsRow.Featured -> TYPE_FEATURED
        is ToolsRow.SectionTitle -> TYPE_TITLE
        is ToolsRow.IconGrid -> TYPE_ICON_GRID
        is ToolsRow.CardGrid -> TYPE_CARD_GRID
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowViewHolder {
        val ctx = parent.context
        return when (viewType) {
            TYPE_FEATURED -> RowViewHolder(buildHero(ctx), TYPE_FEATURED)
            TYPE_TITLE -> RowViewHolder(buildSectionTitle(ctx), TYPE_TITLE)
            TYPE_ICON_GRID -> RowViewHolder(buildGridCard(ctx), TYPE_ICON_GRID)
            else -> RowViewHolder(buildCardGrid(ctx), TYPE_CARD_GRID)
        }
    }

    override fun onBindViewHolder(holder: RowViewHolder, position: Int) {
        // 列表复用兜底：入场动画被复用打断时，复位 transform，避免行视图带着半截动画出现
        Motion.resetScale(holder.itemView)
        holder.itemView.alpha = 1f
        holder.itemView.translationY = 0f
        when (val row = rows[position]) {
            is ToolsRow.Featured -> bindHero(holder.itemView as FrameLayout, row.item)
            is ToolsRow.SectionTitle -> (holder.itemView as TextView).text = row.title
            is ToolsRow.IconGrid -> bindIconGrid(holder.itemView as ViewGroup, row)
            is ToolsRow.CardGrid -> bindCardGrid(holder.itemView as ViewGroup, row.items)
        }
    }

    // ── 行容器构建 ──────────────────────────────────────────────

    private fun buildHero(ctx: Context): FrameLayout {
        return FrameLayout(ctx).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(ctx, 20), dp(ctx, 6), dp(ctx, 20), dp(ctx, 4))
            }
            clipToOutline = true
        }
    }

    private fun buildSectionTitle(ctx: Context): TextView {
        return TextView(ctx).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(ctx, 22), dp(ctx, 18), dp(ctx, 20), dp(ctx, 10)) }
            setTextSizeRes(R.dimen.text_subtitle)
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(attr(ctx, com.google.android.material.R.attr.colorOnSurface))
        }
    }

    private fun buildGridCard(ctx: Context): com.google.android.material.card.MaterialCardView {
        return com.google.android.material.card.MaterialCardView(ctx).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(ctx, 20), 0, dp(ctx, 20), 0) }
            radius = dp(ctx, 24).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor(attr(ctx, com.cherry.wakeupschedule.R.attr.appPanelColor))
            // 内容在 bind 时按条目数重建
        }
    }

    /**
     * 双列卡容器。
     *
     * 原来用 android.widget.GridLayout + weight 分配列宽：GridLayout 算列宽时
     * **不含子项的 margin**，两张卡各带 4dp 外边距后就比父宽多出 16dp，
     * 右列被裁掉一截（截图里「快速笔记」右边永远缺一块）。
     * 换成竖向 LinearLayout + 每行两个 weight=1 的卡，宽度由父容器精确分配。
     */
    private fun buildCardGrid(ctx: Context): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(ctx, 14), 0, dp(ctx, 14), 0) }
        }
    }

    // ── 行内容绑定 ──────────────────────────────────────────────

    private fun bindHero(hero: FrameLayout, item: ToolItem) {
        val ctx = hero.context
        hero.removeAllViews()

        val palette = ThemeManager.currentPalette(ctx)
        val banner = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(palette.primaryContainer, ColorUtils.blendARGB(palette.primaryContainer, palette.primary, 0.16f))
        ).apply { cornerRadius = dp(ctx, 24).toFloat() }
        hero.background = banner
        hero.foreground = RippleDrawable(
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(palette.primary, 38)),
            null, roundedMask(ctx, 24)
        )
        val config = ctx.resources.configuration
        val artWidth = minOf(config.screenWidthDp * 0.4f,
            config.screenWidthDp - 60 - 154 * config.fontScale).toInt().coerceIn(76, 180)
        hero.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.art_campus)
            scaleType = ImageView.ScaleType.FIT_END
        }, FrameLayout.LayoutParams(dp(ctx, artWidth), dp(ctx, 108), Gravity.END or Gravity.BOTTOM))

        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 116)
            setPadding(dp(ctx, 18), dp(ctx, 14), dp(ctx, artWidth), dp(ctx, 14))
            addView(TextView(ctx).apply {
                text = item.title
                setTextSizeRes(R.dimen.text_headline)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.onPrimaryContainer)
            })
            addView(TextView(ctx).apply {
                text = item.subtitle
                setTextSizeRes(R.dimen.text_caption)
                setTextColor(palette.onPrimaryContainer)
                setPadding(0, dp(ctx, 4), 0, dp(ctx, 10))
            })
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_mtrl_arrow_forward)
                setColorFilter(palette.onPrimary)
                background = GradientDrawable().apply {
                    setColor(palette.primary)
                    cornerRadius = dp(ctx, 16).toFloat()
                }
                setPadding(0, dp(ctx, 3), 0, dp(ctx, 3))
            }, LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 24)))
        }
        hero.addView(content)
        hero.setOnClickListener { handleClick(it, item) }
    }

    private fun bindIconGrid(card: ViewGroup, row: ToolsRow.IconGrid) {
        val ctx = card.context
        card.removeAllViews()

        val palette = ThemeManager.currentPalette(ctx)
        val grid = com.cherry.wakeupschedule.ui.widget.BalancedGrid(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(ctx, 12), 0, dp(ctx, 12)) }
        }
        row.items.forEach { item ->
            val baseAccent = when (item.id) {
                "grades" -> palette.primary
                "exams" -> 0xFFEF8246.toInt()
                "classroom" -> 0xFF15A386.toInt()
                "gpa" -> 0xFF916ADC.toInt()
                "level_exam" -> 0xFFE95D8C.toInt()
                else -> palette.secondary
            }
            val accent = ColorUtils.blendARGB(baseAccent, palette.primary, if (palette.isDark) 0.22f else 0.14f)
            val boxColor = ColorUtils.blendARGB(palette.surface, accent, if (palette.isDark) 0.28f else 0.13f)
            val iconColor = palette.labelInk(ColorUtils.blendARGB(accent, palette.onSurface, if (palette.isDark) 0.45f else 0.15f), boxColor, 3.0)
            val cell = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                // 列表内不做按压缩放（起滑会「粘」），用圆角水波纹表达按压
                foreground = RippleDrawable(
                    ColorStateList.valueOf(
                        ColorUtils.setAlphaComponent(
                            attr(ctx, com.google.android.material.R.attr.colorOnSurface), 0x1F
                        )
                    ),
                    null,
                    roundedMask(ctx, 16)
                )

                val box = FrameLayout(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(ctx, 14).toFloat()
                        setColor(boxColor)
                    }
                    addView(ImageView(ctx).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22), Gravity.CENTER)
                        setImageResource(item.icon)
                        setColorFilter(iconColor)
                        // 占位项（点击只弹"功能开发中"）图标降一档，和可用项区分开
                        if (item.isComingSoon) alpha = 0.5f
                    })
                }
                addView(box)
                addView(TextView(ctx).apply {
                    text = item.title
                    setTextSizeRes(R.dimen.text_caption)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setTextColor(attr(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant))
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(ctx, 7) })

                setOnClickListener { handleClick(it, item) }
                if (!item.isComingSoon && item.id != "export") {
                    setOnLongClickListener {
                        it.startDragAndDrop(android.content.ClipData.newPlainText("工具", item.id),
                            View.DragShadowBuilder(it), item, 0)
                    }
                    setOnDragListener { view, event ->
                        val source = event.localState as? ToolItem ?: return@setOnDragListener false
                        when (event.action) {
                            android.view.DragEvent.ACTION_DRAG_ENTERED -> view.alpha = .55f
                            android.view.DragEvent.ACTION_DRAG_EXITED,
                            android.view.DragEvent.ACTION_DRAG_ENDED -> view.alpha = 1f
                            android.view.DragEvent.ACTION_DROP -> view.post { arrange(source.id, item.id) }
                        }
                        true
                    }
                }
            }
            grid.addView(cell)
        }
        card.addView(grid)
    }

    private fun bindCardGrid(grid: ViewGroup, items: List<ToolItem>) {
        val ctx = grid.context
        grid.removeAllViews()

        val circleColor = attr(ctx, com.google.android.material.R.attr.colorSecondaryContainer)
        val onCircleColor = attr(ctx, com.google.android.material.R.attr.colorOnSecondaryContainer)
        val outlineColor = attr(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant)

        var currentRow: LinearLayout? = null
        var cardsInRow = 0
        val config = ctx.resources.configuration
        val singleColumn = config.screenWidthDp < 340 * config.fontScale

        items.forEach { item ->
            val card = com.google.android.material.card.MaterialCardView(ctx).apply {
                radius = dp(ctx, 20).toFloat()
                cardElevation = 0f
                strokeWidth = 0
                setCardBackgroundColor(attr(ctx, com.cherry.wakeupschedule.R.attr.appPanelColor))
            }

            val iconCircle = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(circleColor)
                }
                addView(ImageView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20), Gravity.CENTER)
                    setImageResource(item.icon)
                    setColorFilter(onCircleColor)
                    // 占位项降一档不透明度：可用项"亮"，未上线项"淡"
                    if (item.isComingSoon) alpha = 0.55f
                })
            }

            val textCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                // 标题行：标题 +（占位功能）「即将上线」小胶囊
                val stackBadge = config.screenWidthDp < 300 * config.fontScale
                val titleRow = LinearLayout(ctx).apply {
                    orientation = if (stackBadge) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                titleRow.addView(TextView(ctx).apply {
                    text = item.title
                    setTextSizeRes(R.dimen.text_body)
                    setTypeface(Typeface.DEFAULT_BOLD)
                    setTextColor(
                        attr(ctx, com.google.android.material.R.attr.colorOnSurface)
                    )
                })
                if (item.isComingSoon) {
                    titleRow.addView(TextView(ctx).apply {
                        text = ctx.getString(R.string.tools_coming_soon)
                        setTextSizeRes(R.dimen.text_label)
                        setTextColor(attr(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(ctx, 99).toFloat()
                            setColor(attr(ctx, com.google.android.material.R.attr.colorSurfaceContainerHigh))
                        }
                        setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 2))
                    }, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (stackBadge) topMargin = dp(ctx, 4) else marginStart = dp(ctx, 6)
                    })
                }
                addView(titleRow, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
                if (!item.subtitle.isNullOrBlank()) {
                    addView(TextView(ctx).apply {
                        text = item.subtitle
                        setTextSizeRes(R.dimen.text_caption)
                        setTextColor(outlineColor)
                    }, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(ctx, 2) })
                }
            }

            if (item.wide || singleColumn) {
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(ctx, 14), dp(ctx, 14), dp(ctx, 14), dp(ctx, 14))
                    addView(iconCircle)
                    addView(textCol, LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    ).apply { marginStart = dp(ctx, 12) })
                }
                card.addView(row)
            } else {
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(ctx, 14), dp(ctx, 14), dp(ctx, 14), dp(ctx, 14))
                    addView(iconCircle)
                    addView(textCol, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(ctx, 10) })
                }
                card.addView(col)
            }

            card.setOnClickListener { handleClick(it, item) }

            if (item.wide || singleColumn) {
                // 通栏卡：独占一行（前面若有半行，先把那半行封口）
                currentRow?.let { (grid as LinearLayout).addView(it) }
                currentRow = null
                cardsInRow = 0
                card.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6)) }
                (grid as LinearLayout).addView(card)
            } else {
                if (currentRow == null) {
                    currentRow = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                }
                card.layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ).apply { setMargins(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6)) }
                currentRow!!.addView(card)
                cardsInRow++
                if (cardsInRow == 2) {
                    (grid as LinearLayout).addView(currentRow)
                    currentRow = null
                    cardsInRow = 0
                }
            }
        }
        // 收尾：最后一行只有一张卡时也要加进去
        currentRow?.let { (grid as LinearLayout).addView(it) }
    }

    // ── 工具方法 ────────────────────────────────────────────────

    /** 已配置跳转的工具直接执行；未配置的以「敬请期待」占位 */
    private fun handleClick(v: View, item: ToolItem) {
        val action = item.onClick
        if (action != null) {
            if (item.id in setOf("grades", "exams", "classroom", "gpa", "level_exam", "export")) {
                val prefs = v.context.getSharedPreferences("tools_layout", 0)
                val used = prefs.getString("recent", "").orEmpty().split(",").filter { it.isNotBlank() }
                prefs.edit().putString("recent", (listOf(item.id) + used).distinct().take(4).joinToString(",")).apply()
            }
            action(v.context)
        } else {
            AppToast.info(v.context, v.context.getString(R.string.tools_coming_soon_toast))
        }
    }

    private fun attr(ctx: Context, attrRes: Int): Int {
        val tv = android.util.TypedValue()
        ctx.theme.resolveAttribute(attrRes, tv, true)
        return tv.data
    }

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    /** 圆角矩形遮罩：给 RippleDrawable 限出水波纹形状 */
    private fun roundedMask(ctx: Context, radiusDp: Int) = GradientDrawable().apply {
        setColor(Color.WHITE)
        cornerRadius = dp(ctx, radiusDp).toFloat()
    }

    class RowViewHolder(itemView: View, val viewType: Int) : RecyclerView.ViewHolder(itemView)

    companion object {
        /** 图标入场起始缩放（随卡片轻微 pop） */
        private const val ICON_POP_FROM_SCALE = 0.8f

        private const val TYPE_FEATURED = 0
        private const val TYPE_TITLE = 1
        private const val TYPE_ICON_GRID = 2
        private const val TYPE_CARD_GRID = 3
    }
}
