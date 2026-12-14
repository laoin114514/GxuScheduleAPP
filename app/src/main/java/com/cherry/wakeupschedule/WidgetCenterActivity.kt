package com.cherry.wakeupschedule

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RemoteViews
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.cherry.wakeupschedule.databinding.ActivityWidgetCenterBinding
import com.cherry.wakeupschedule.databinding.DialogWidgetHelpBinding
import com.cherry.wakeupschedule.ui.adapter.WidgetCenterPagerAdapter
import com.cherry.wakeupschedule.ui.adapter.WidgetPage
import com.cherry.wakeupschedule.ui.component.StyledDialog
import com.cherry.wakeupschedule.ui.component.createAppChip
import com.cherry.wakeupschedule.ui.component.themeColor
import com.cherry.wakeupschedule.ui.feedback.AppToast
import com.cherry.wakeupschedule.ui.motion.Motion
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import com.cherry.wakeupschedule.ui.theme.setupPageHeader
import com.cherry.wakeupschedule.widget.WidgetAppearance
import com.cherry.wakeupschedule.widget.WidgetPinPolicy
import com.cherry.wakeupschedule.widget.WidgetPinSupport
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 小组件中心（我的 → 小组件）。
 *
 * 4 个小组件各占一页，进入即落在「下课倒计时」；每页内可独立上下滚动。
 * 顶部 chip 切页，右下角「?」弹窗给出使用说明与「找不到小组件」的排查。
 * 部分手机在系统小组件列表找不到本应用（冻结 / SD 卡安装 / 桌面缓存等），
 * 这里通过 requestPinAppWidget 提供应用内一键添加；桌面不支持时回退手动添加引导。
 *
 * ### 为什么「一键添加」必须自己核验结果
 * `requestPinAppWidget` 的返回值只表示**桌面声称支持主动添加**，与「有没有真的加上」无关。
 * 国内 ROM 上它经常返回 true 却什么都不发生：vivo/iQOO 的桌面直接吞掉请求（既不弹框也不添加），
 * 小米/红米在缺少「桌面快捷方式」权限时静默不添加，华为/荣耀则无论成败都不回调 PendingIntent。
 * 老实现只按返回值判断，于是这些机型上「返回值 true → 不走兜底引导」+「没有系统确认框」+
 * 「没有成功回调」三者叠加，页面就变成了「点了完全没反应」，而桌面却能正常从系统选择器添加。
 *
 * 现在统一以**桌面上该组件的个数有没有变多**作为唯一判据：
 * 发起请求 → 记下基线 → 定时 / 回前台时核验 → 变多则刷状态并出卡，没变多则按机型给出可操作的手动添加引导。
 *
 * ### 小米的「假取消」
 * 小米桌面失败时会短暂拉起 `AddItemActivity` 再立刻退出（日志
 * `add widget failed, <pkg> has no permission`），本页因此收到一次 onPause。
 * 若按「离开过前台 = 用户取消」处理，就只会给一句「没有检测到新添加的小组件」，
 * 而用户既没看到确认框、也不知道要去开「桌面快捷方式」权限。
 * 所以小米/红米/POCO 上「没加成功」一律按桌面拒绝处理，直接给带权限入口的引导。
 */
class WidgetCenterActivity : BaseActivity() {

    private lateinit var binding: ActivityWidgetCenterBinding
    private lateinit var pagerAdapter: WidgetCenterPagerAdapter
    private val dots = mutableListOf<View>()

    /** 已播放入场的小组件页；转屏/返回不重播（随实例状态保存） */
    private val entrancePlayedPages = mutableSetOf<Int>()

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 上次进入本页时各 provider 的添加数；null = 尚未建立基线（首次进入只记录不比较） */
    private var lastAddedCounts: Map<Class<*>, Int>? = null

    /** 正在等待落地结果的一键添加请求；null = 当前没有待核验的请求 */
    private var pendingPin: PendingPin? = null

    /** 本页是否在前台，用于把「用户还在系统确认框上」和「桌面根本没响应」分开 */
    private var isForeground = false

    /**
     * 用户点了「去开启权限」、正在系统权限页里的那次添加。
     * 回到本页且权限已开启时自动续上，省掉「开完权限还要再点一次」。
     */
    private var awaitingShortcutPermission: WidgetPage? = null

    /**
     * 一次「一键添加」请求的核验上下文。
     *
     * [baseline] 是发起请求时桌面上该组件的个数；[leftForeground] 记录请求后本页是否被顶到后台
     * —— 有系统确认框出现过的证据，用来把「用户自己取消了」和「桌面静默吞掉了请求」区分开。
     */
    private class PendingPin(
        val page: WidgetPage,
        val baseline: Int,
        var leftForeground: Boolean = false,
        var attempts: Int = 0,
    )

    /** 延迟核验：把「桌面到底加上没有」从同步返回值里解耦出来 */
    private val pinCheck = Runnable { verifyPendingPin() }

    /** chip 高亮与页指示圆点共用主题主色 */
    private val accentColor: Int by lazy {
        themeColor(com.google.android.material.R.attr.colorPrimary)
    }

    private val pageChangeCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            syncChipRow(position)
            updateDots(position.toFloat())
            playPageEntranceIfNeeded(position)
        }

        override fun onPageScrolled(position: Int, offset: Float, offsetPixels: Int) {
            updateDots(position + offset)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyToTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityWidgetCenterBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        savedInstanceState?.getIntArray(STATE_ENTRANCE_PAGES)?.forEach { entrancePlayedPages += it }

        setupPageHeader(binding.toolbar, "小组件")

        pagerAdapter = WidgetCenterPagerAdapter(::pinWidget)
        // 相邻页预加载，往返滑动不出现空白页
        binding.viewPager.offscreenPageLimit = 1
        binding.viewPager.adapter = pagerAdapter
        binding.viewPager.registerOnPageChangeCallback(pageChangeCallback)

        setupDots()
        // 落地第 1 页「下课倒计时」
        syncChipRow(0)
        // 首屏页有时收不到 onPageSelected：补一次卡片入场
        binding.viewPager.post {
            playPageEntranceIfNeeded(0)
        }

        // 页面渐变是蓝灰调，圆钮用纯白（浅色）才不糊进背景
        binding.btnWidgetHelp.setCircleBackground(R.drawable.bg_widget_help)
        binding.btnWidgetHelp.setOnClickListener { showHelpDialog() }
    }

    override fun onResume() {
        super.onResume()
        isForeground = true
        foregroundRef = WeakReference(this)
        val counts = readAddedCounts()
        pagerAdapter.submitAddedCounts(counts, pendingPin?.page?.providerClass)
        reconcileAddedCounts(counts)
        // 从系统确认框 / 桌面回来：再核验一次刚才的请求有没有真的落地
        if (pendingPin != null) schedulePinCheck(PIN_RESUME_SETTLE_MS)
        // 刚从「桌面快捷方式」权限页回来且已经允许：直接续上那次添加
        awaitingShortcutPermission?.let { awaiting ->
            awaitingShortcutPermission = null
            if (WidgetPinSupport.shortcutPermissionDenied(this) == false) pinWidget(awaiting)
        }
    }

    override fun onPause() {
        isForeground = false
        // 本页被顶到后台，多半是系统确认框或桌面接管了前台：记为「系统界面出现过」，
        // 之后若没加上就按「用户取消」温和提示，而不是甩一整页排查弹窗
        pendingPin?.let { it.leftForeground = true }
        foregroundRef = null
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(pinCheck)
        binding.viewPager.unregisterOnPageChangeCallback(pageChangeCallback)
        super.onDestroy()
    }

    // ── 顶部 chip 行 ──

    /**
     * chip 行与 4 个小组件页一一对应。
     * 选中项填主题主色，并自动滚到行中间 —— 4 个 chip 一屏未必放得下。
     */
    private fun syncChipRow(position: Int) {
        val labels = pagerAdapter.widgetPages.map { it.title }
        binding.llWidgetChips.removeAllViews()
        labels.forEachIndexed { index, label ->
            val chip = createAppChip(label = label, selected = index == position) {
                binding.viewPager.setCurrentItem(index, true)
            }
            binding.llWidgetChips.addView(chip)
            if (index == position) scrollChipToCenter(chip)
        }
    }

    private fun scrollChipToCenter(chip: View) {
        binding.hsvWidgetChips.post {
            val centered = chip.left + chip.width / 2 - binding.hsvWidgetChips.width / 2
            binding.hsvWidgetChips.smoothScrollTo(centered.coerceAtLeast(0), 0)
        }
    }

    // ── 底部页指示圆点：滑动过程中跟手放大 / 加深 ──

    private fun setupDots() {
        val size = dp(DOT_SIZE_DP)
        val margin = dp(DOT_MARGIN_DP)
        repeat(pagerAdapter.itemCount) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginStart = margin
                    marginEnd = margin
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accentColor)
                }
            }
            binding.llPageDots.addView(dot)
            dots += dot
        }
        updateDots(0f)
    }

    /** [progress] 为「页序 + 滑动偏移」，距当前越近的点越大越实 */
    private fun updateDots(progress: Float) {
        dots.forEachIndexed { index, dot ->
            val closeness = (1f - abs(index - progress)).coerceIn(0f, 1f)
            dot.alpha = DOT_MIN_ALPHA + (1f - DOT_MIN_ALPHA) * closeness
            val scale = DOT_MIN_SCALE + (1f - DOT_MIN_SCALE) * closeness
            dot.scaleX = scale
            dot.scaleY = scale
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()


    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        menu.add("外观").apply {
            setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
            setOnMenuItemClickListener {
                showWidgetAppearance()
                true
            }
        }
        return true
    }

    private fun showWidgetAppearance() {
        val original = WidgetAppearance.read(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val page = pagerAdapter.widgetPages[binding.viewPager.currentItem]
        var current = page
        lateinit var preview: View
        val sample = android.widget.FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(ThemeManager.currentPalette(context).primaryContainer,
                    ThemeManager.currentPalette(context).surfaceContainerHigh)
            ).apply { cornerRadius = dp(18).toFloat() }
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val title = android.widget.TextView(this).apply {
            setTextColor(ThemeManager.currentPalette(context).onSurface)
            gravity = android.view.Gravity.CENTER_VERTICAL
            textSize = 14f
        }
        val header = LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = dp(42)
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        fun loadPreview() {
            title.text = current.displayName
            sample.removeAllViews()
            preview = layoutInflater.inflate(current.previewLayoutRes, sample, false)
            val w = if (current.sizeLabel == "2×2") 172 else 320
            val h = if (current.sizeLabel == "4×4") 344 else 172
            val cap = if (h > 200) 218 else 158
            sample.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(cap + 24))
            val child = preview
            sample.addView(child, android.widget.FrameLayout.LayoutParams(dp(w), dp(h), android.view.Gravity.CENTER))
            child.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val scale = minOf((sample.width - dp(24)).toFloat() / v.width, dp(cap).toFloat() / v.height)
                v.scaleX = scale
                v.scaleY = scale
            }
        }
        val themed = com.google.android.material.materialswitch.MaterialSwitch(this).apply {
            text = "跟随应用主题渐变"
            isChecked = original.themed
            minHeight = dp(52)
        }
        val label = android.widget.TextView(this)
        val slider = com.google.android.material.slider.Slider(this).apply {
            valueFrom = 0f
            valueTo = 100f
            stepSize = 1f
            value = (100 - original.opacity).toFloat()
            isTickVisible = false
            contentDescription = "背景透明度"
        }
        fun selection() = WidgetAppearance(themed.isChecked, 100 - slider.value.roundToInt())
        fun render() {
            selection().preview(preview)
            label.text = "背景透明度  ${slider.value.roundToInt()}%"
        }
        themed.setOnCheckedChangeListener { _, _ -> render() }
        slider.addOnChangeListener { _, _, _ -> render() }
        page.smallVariant?.let { small ->
            val swap = com.google.android.material.button.MaterialButton(
                this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                text = "查看 ${small.sizeLabel}"
                setOnClickListener {
                    val other = current
                    current = if (current == page) small else page
                    text = "查看 ${other.sizeLabel}"
                    loadPreview()
                    render()
                }
            }
            header.addView(swap)
        }
        loadPreview()
        content.addView(header)
        content.addView(sample)
        content.addView(themed)
        content.addView(label)
        content.addView(slider)
        content.addView(android.widget.TextView(this).apply {
            text = "应用到所有桌面小组件。透明度较高时，请注意壁纸与文字的对比度。"
            setTextColor(ThemeManager.currentPalette(context).onSurfaceVariant)
            textSize = 13f
        })
        render()
        // 限制预览区高度，横屏和大字体下仍能访问底部操作。
        val scroll = object : android.widget.ScrollView(this) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                val limit = (resources.configuration.screenHeightDp * resources.displayMetrics.density * .56f).roundToInt()
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
            }
        }.apply { addView(content) }
        StyledDialog.Builder(this).title("小组件外观").view(scroll)
            .negativeButton("取消")
            .positiveButton("应用") {
                if (selection() != original) {
                    selection().save(this)
                    pagerAdapter.notifyDataSetChanged()
                }
            }.show()
    }

    private fun showHelpDialog() {
        StyledDialog.Builder(this)
            .title("使用说明与排查")
            .view(DialogWidgetHelpBinding.inflate(layoutInflater).root)
            .positiveButton("知道了")
            .show()
    }

    // ── 添加到桌面 ──

    /** 各小组件在桌面上已添加的个数（含同页次变体，如今日课程的 2×2） */
    private fun readAddedCounts(): Map<Class<*>, Int> {
        val manager = AppWidgetManager.getInstance(this)
        val classes = pagerAdapter.widgetPages
            .flatMap { listOfNotNull(it.providerClass, it.smallVariant?.providerClass) }
            .distinct()
        return classes.associateWith { clazz ->
            manager.getAppWidgetIds(ComponentName(this, clazz)).size
        }
    }

    private fun countOf(provider: Class<*>): Int =
        AppWidgetManager.getInstance(this).getAppWidgetIds(ComponentName(this, provider)).size

    /**
     * 兜底的「已添加」感知：与上次进入本页的计数比对，多出来的部分出卡。
     * 覆盖成功回调丢失的桌面（华为/荣耀）、从系统小组件选择器手动添加、
     * 以及人已离开页面后才落地的情况；一键添加自己的核验路径会同步 [lastAddedCounts]，
     * 因此同一笔添加不会被两条路径重复出卡。
     */
    private fun reconcileAddedCounts(counts: Map<Class<*>, Int>) {
        val baseline = lastAddedCounts
        lastAddedCounts = counts
        baseline ?: return
        counts.forEach { (provider, count) ->
            val delta = count - (baseline[provider] ?: 0)
            if (delta > 0) showAddedToast(provider, delta)
        }
    }

    private fun showAddedToast(provider: Class<*>, count: Int) {
        val page = pagerAdapter.widgetPages
            .flatMap { listOfNotNull(it, it.smallVariant) }
            .firstOrNull { it.providerClass == provider } ?: return
        val suffix = if (count > 1) " ×$count" else ""
        AppToast.success(toastHost(), "已添加到桌面：${page.displayName}$suffix")
    }

    /**
     * 提示卡的宿主：本页在前台就出在本页上，已退后台则给 applicationContext ——
     * 否则 AppToast 会把卡片画进看不见的页面里，用户回来时早就自超时消失了。
     * 传 applicationContext 时它会暂存到下一个页面 resume 再补发。
     */
    private fun toastHost(): Context = if (isForeground) this else applicationContext

    private fun pinWidget(page: WidgetPage) {
        val manager = AppWidgetManager.getInstance(this)
        val component = ComponentName(this, page.providerClass)
        if (!manager.isRequestPinAppWidgetSupported) {
            showManualGuide(page, PinFailure.UNSUPPORTED)
            return
        }
        // 小米/红米：先查「桌面快捷方式」开关。关着时桌面必然静默拒绝，
        // 与其让用户等一轮核验再弹引导，不如直接把系统权限页递到手上。
        if (WidgetPinSupport.shortcutPermissionDenied(this) == true) {
            showManualGuide(page, PinFailure.PERMISSION)
            return
        }

        val requested = try {
            manager.requestPinAppWidget(component, pinExtras(page), pinSuccessPendingIntent(page))
        } catch (e: Exception) {
            false
        }
        if (!requested) {
            showManualGuide(page, PinFailure.REJECTED)
            return
        }

        // 返回值只说明「桌面声称支持」，不保证真的加上（见类注释），所以必须自己核验：
        // 期间状态行显示「正在添加到桌面…」，结果由 verifyPendingPin 落到成功卡或手动引导。
        pendingPin = PendingPin(page, countOf(page.providerClass))
        pagerAdapter.submitAddedCounts(readAddedCounts(), page.providerClass)
        schedulePinCheck(PIN_FIRST_CHECK_MS)
    }

    /**
     * requestPinAppWidget 的 extras。
     * API 31 起可以让系统确认框直接展示真实预览（而不是桌面默认渲染）。
     * 预览布局若混进 RemoteViews 白名单外的控件会整卡 inflate 失败，
     * 这里兜住异常 → 退回系统默认预览，不让整个一键添加跟着挂掉。
     */
    private fun pinExtras(page: WidgetPage): Bundle {
        val extras = Bundle()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val preview = try {
                RemoteViews(packageName, page.previewLayoutRes)
            } catch (e: Exception) {
                null
            }
            if (preview != null) {
                extras.putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview)
            }
        }
        return extras
    }

    /**
     * 一键添加的成功回调：requestPinAppWidget 的 successCallback，桌面放置完成后由系统发出。
     * requestCode 按 provider 类名派生 —— 同变体重发覆盖旧 PendingIntent，不同变体互不覆盖。
     *
     * 回调只当作「可以去核验了」的触发器，不直接出卡：华为/荣耀根本不发这个回调，
     * 而真正有没有加上要以桌面上的组件个数为准（见 [verifyPendingPin]）。
     */
    private fun pinSuccessPendingIntent(page: WidgetPage): PendingIntent {
        val intent = Intent(this, WidgetPinResultReceiver::class.java).apply {
            putExtra(WidgetPinResultReceiver.EXTRA_PROVIDER, page.providerClass.name)
        }
        // FLAG_MUTABLE：系统要往 intent 里回填 EXTRA_APPWIDGET_ID，immutable 收不到；
        // API 31 以下默认就是 mutable，没有该标志位
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(this, page.providerClass.name.hashCode(), intent, flags)
    }

    // ── 一键添加的结果核验 ──

    private fun schedulePinCheck(delayMs: Long) {
        mainHandler.removeCallbacks(pinCheck)
        mainHandler.postDelayed(pinCheck, delayMs)
    }

    /**
     * 核验一次待处理的一键添加，结论由 [WidgetPinPolicy] 给出：
     * - 组件数比请求前多 → 成功：刷新状态行，未被回调路径报过就补一张「已添加」卡；
     * - 还没多 → 继续等（桌面落地有延迟；系统确认框压在本页之上时本页拿不到焦点，也在这里等）；
     * - 等满了仍没多 → 判定失败：出现过系统界面就温和提示（多半是用户自己取消），
     *   压根没出现过就弹手动添加引导 —— 这正是「点了没反应」的那批机型。
     */
    private fun verifyPendingPin() {
        val pending = pendingPin ?: return
        val counts = readAddedCounts()
        val count = counts[pending.page.providerClass] ?: 0
        pending.attempts += 1

        val outcome = WidgetPinPolicy.evaluate(
            baselineCount = pending.baseline,
            currentCount = count,
            attempts = pending.attempts,
            leftForeground = pending.leftForeground,
            foregroundWithFocus = isForeground && hasWindowFocus(),
            // 小米桌面失败时只短暂拉起 AddItemActivity 再退出，本页的 onPause 不能
            // 当成「用户取消」；改判为桌面拒绝，才能给出开「桌面快捷方式」的引导
            desktopRejectsSilently = WidgetPinSupport.pinRejectedSilently(),
        )

        when (outcome) {
            WidgetPinPolicy.Outcome.RETRY -> schedulePinCheck(PIN_CHECK_INTERVAL_MS)

            WidgetPinPolicy.Outcome.ADDED -> {
                pendingPin = null
                // 回调路径 / onResume 的兜底路径已经报过这笔添加就不再重复出卡
                val alreadyReported =
                    (lastAddedCounts?.get(pending.page.providerClass) ?: 0) >= count
                lastAddedCounts = counts
                pagerAdapter.submitAddedCounts(counts)
                if (!alreadyReported) {
                    showAddedToast(pending.page.providerClass, count - pending.baseline)
                }
            }

            WidgetPinPolicy.Outcome.CANCELED -> {
                pendingPin = null
                pagerAdapter.submitAddedCounts(counts)
                AppToast.warn(toastHost(), "没有检测到新添加的小组件，可再试一次或手动添加")
            }

            WidgetPinPolicy.Outcome.NO_RESPONSE -> {
                pendingPin = null
                pagerAdapter.submitAddedCounts(counts)
                showManualGuide(pending.page, PinFailure.NO_RESPONSE)
            }
        }
    }

    /** 一键添加没能落地的几种情形，决定引导弹窗的标题与首句 */
    private enum class PinFailure { UNSUPPORTED, REJECTED, NO_RESPONSE, PERMISSION }

    private fun showManualGuide(page: WidgetPage, failure: PinFailure) {
        if (isFinishing || isDestroyed) return
        val title = when (failure) {
            PinFailure.UNSUPPORTED -> "当前桌面不支持一键添加"
            PinFailure.REJECTED -> "桌面拒绝了本次添加请求"
            PinFailure.NO_RESPONSE -> "桌面没有响应，请手动添加"
            PinFailure.PERMISSION -> "需要「桌面快捷方式」权限"
        }
        val intro = when (failure) {
            PinFailure.NO_RESPONSE ->
                "已经向桌面发起了添加，但既没有弹出确认框，也没有检测到新增的小组件。" +
                        "部分手机的桌面不支持应用内一键添加，请按下面的方式手动添加："

            PinFailure.PERMISSION ->
                "一键添加小组件需要系统的「桌面快捷方式」权限，当前未开启。" +
                        "开启后回到本页会自动继续添加；也可以先按下面的方式手动添加："

            else -> "请按下面的方式手动添加："
        }
        val steps = "长按桌面空白处 → 小组件（窗口小工具）→ 找到「西大课栈」→ " +
                "长按「${page.displayName}」拖到桌面。"
        // 机型提示放在手动步骤之前：小米/红米要先去开「桌面快捷方式」，
        // 开了之后一键添加就能用，手动拖组件只是备选
        val message = listOfNotNull(intro, WidgetPinSupport.manualHint(), steps)
            .joinToString("\n\n")
        val builder = StyledDialog.Builder(this)
            .title(title)
            .message(message)
        // 小米/红米：桌面拒绝的根因是「桌面快捷方式」权限，直接给系统权限页入口；
        // 用户开启后回来（onResume）会自动续上这次添加，不用再点一遍
        if (WidgetPinSupport.pinRejectedSilently() &&
            (failure == PinFailure.PERMISSION || failure == PinFailure.NO_RESPONSE)
        ) {
            builder.positiveButton("去开启权限") {
                awaitingShortcutPermission = page
                openShortcutPermissionSettings()
            }
            builder.negativeButton("知道了")
        } else {
            builder.positiveButton("知道了")
        }
        builder.show()
    }

    /** 小米/红米的「桌面快捷方式」权限页；打不开时回落到应用详情页 */
    private fun openShortcutPermissionSettings() {
        runCatching { startActivity(WidgetPinSupport.shortcutPermissionIntent(this)) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putIntArray(STATE_ENTRANCE_PAGES, entrancePlayedPages.toIntArray())
    }

    // ── 动效：卡片入场 / 预览卡按压 ──

    /**
     * 小组件页首次显示时，页内元素（标题/说明/卡片，卡片里是小组件预览）错峰上浮淡入。
     * 每页只播一次，已播页保存在实例状态里，转屏/从系统设置返回不重播。
     */
    private fun playPageEntranceIfNeeded(position: Int) {
        if (!Motion.enabled()) {
            entrancePlayedPages += position
            return
        }
        if (!entrancePlayedPages.add(position)) return
        attemptPageEntrance(position, retries = 1)
    }

    private fun attemptPageEntrance(position: Int, retries: Int) {
        binding.viewPager.post {
            val pageRoot = pageRootOf(position)
            if (pageRoot == null) {
                // 页还没布局出来：再等一帧；仍拿不到就允许下次页面选中时重试
                if (retries > 0) attemptPageEntrance(position, retries - 1)
                else entrancePlayedPages.remove(position)
                return@post
            }
            val content = (pageRoot as? ViewGroup)?.getChildAt(0) as? ViewGroup
            if (content == null || content.childCount == 0) {
                entrancePlayedPages.remove(position)
                return@post
            }
            val items = (0 until content.childCount).mapNotNull { content.getChildAt(it) }
            Motion.stagger(
                items,
                step = Motion.STAGGER_STEP,
                duration = Motion.ENTRANCE,
                fromY = 8f
            )
        }
    }

    /**
     * 取 ViewPager2 里指定页的根 View。
     * ViewPager2 内部就是一个 RecyclerView（唯一子 View），据此按页序找 ViewHolder。
     */
    private fun pageRootOf(position: Int): View? {
        val recycler = binding.viewPager.getChildAt(0) as? RecyclerView ?: return null
        recycler.findViewHolderForAdapterPosition(position)?.let { return it.itemView }
        for (index in 0 until recycler.childCount) {
            val child = recycler.getChildAt(index) ?: continue
            if (recycler.getChildAdapterPosition(child) == position) return child
        }
        return null
    }

    companion object {
        /** 已播放入场的小组件页（实例状态 key） */
        private const val STATE_ENTRANCE_PAGES = "widget_center_entrance_pages"

        private const val DOT_SIZE_DP = 8
        private const val DOT_MARGIN_DP = 4
        private const val DOT_MIN_ALPHA = 0.3f
        private const val DOT_MIN_SCALE = 0.75f

        /** 发起请求后首次核验的延迟：桌面静默添加（小米）也要来得及反映到 getAppWidgetIds */
        private const val PIN_FIRST_CHECK_MS = 900L

        /** 核验间隔 */
        private const val PIN_CHECK_INTERVAL_MS = 1200L

        /** 成功回调到达后多久核验（等桌面把 appWidgetId 提交完） */
        private const val PIN_CALLBACK_SETTLE_MS = 300L

        /** 回到本页后多久核验 */
        private const val PIN_RESUME_SETTLE_MS = 400L

        /** 前台中的小组件中心：成功回调到达时在这里续上核验（onResume/onPause 维护） */
        private var foregroundRef: WeakReference<WidgetCenterActivity>? = null

        /**
         * 添加成功回调入口（[WidgetPinResultReceiver] 调用，主线程）。
         *
         * 只做一件事：让还活着的本页去核验刚发起的那笔请求是否真的落地。
         * 页面已退后台时不做任何事 —— 回到页面时 onResume 会自己补一次核验，
         * 这样华为/荣耀不发回调的情况也走同一条路径。
         */
        internal fun notifyPinSuccess(providerName: String) {
            val activity = foregroundRef?.get() ?: return
            // 陈旧回调（上一笔请求的）不触发核验
            if (activity.pendingPin?.page?.providerClass?.name != providerName) return
            activity.schedulePinCheck(PIN_CALLBACK_SETTLE_MS)
        }
    }
}
