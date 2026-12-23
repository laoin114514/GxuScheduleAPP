package com.cherry.wakeupschedule.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.cherry.wakeupschedule.ExamScheduleActivity
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.model.AppDatabase
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.service.AppInitializer
import com.cherry.wakeupschedule.service.JwxtAuthManager
import com.cherry.wakeupschedule.ui.screen.exam.ExamScheduleStats
import com.cherry.wakeupschedule.ui.screen.exam.ExamStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class ExamWidgetProvider : AdaptiveWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        update(context) { pending?.finish() }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                onUpdate(context, AppWidgetManager.getInstance(context), intArrayOf())
            else -> super.onReceive(context, intent)
        }
    }

    override fun onDisabled(context: Context) {
        WidgetPresence.markAbsent(javaClass)
        generation.incrementAndGet()
        context.getSystemService(AlarmManager::class.java).cancel(tick(context))
    }

    companion object {
        private const val ACTION = "com.cherry.wakeupschedule.EXAM_TICK"
        private val generation = AtomicLong()
        private val scope = CoroutineScope(Dispatchers.IO)
        private fun tick(context: Context) = PendingIntent.getBroadcast(context, 0,
            Intent(context, ExamWidgetProvider::class.java).setAction(ACTION), PendingIntent.FLAG_IMMUTABLE)

        fun update(context: Context, done: () -> Unit = {}) {
            val app = context.applicationContext
            val version = generation.incrementAndGet()
            scope.launch {
                try {
                    val manager = AppWidgetManager.getInstance(app)
                    val ids = manager.getAppWidgetIds(ComponentName(app, ExamWidgetProvider::class.java))
                    WidgetPresence.markUpdated(ExamWidgetProvider::class.java, ids)
                    if (ids.isEmpty()) return@launch
                    val account = if (AppInitializer.awaitReady() && JwxtAuthManager.isBound()) JwxtAuthManager.getBoundUsername() else ""
                    val exams = if (account.isNotBlank()) AppDatabase.getInstance(app).examScheduleDao().getAllExams() else emptyList()
                    if (version != generation.get() || account.isNotBlank() && account != JwxtAuthManager.getBoundUsername()) return@launch
                    val now = System.currentTimeMillis()
                    manager.submitStyled(app, ids, render(app, exams, now, account.isNotBlank()))
                    val alarms = app.getSystemService(AlarmManager::class.java)
                    alarms.cancel(tick(app))
                    val boundary = exams.flatMap { listOfNotNull(ExamScheduleStats.startAt(it.examTime),
                        ExamScheduleStats.endAt(it.examTime)) }.filter { it > now }.minOrNull() ?: return@launch
                    if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                        runCatching { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, boundary, tick(app)) }
                            .getOrElse { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, boundary, tick(app)) }
                    } else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, boundary, tick(app))
                } finally { done() }
            }
        }

        internal fun render(context: Context, exams: List<ExamScheduleEntity>, now: Long, bound: Boolean): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_exam)
            val focus = if (bound) ExamScheduleStats.focus(exams, now) else null
            val pending = exams.firstOrNull { ExamScheduleStats.status(it, now) == ExamStatus.UNKNOWN }
            val shown = if (bound) focus ?: pending else null
            val ongoing = focus != null && ExamScheduleStats.status(focus, now) == ExamStatus.ONGOING
            val label = when {
                !bound -> "请先绑定教务账号"
                exams.isEmpty() -> "暂无考试安排"
                shown == null -> "考试已全部结束"
                focus == null -> "时间待定"
                ongoing -> "进行中 · 距结束"
                else -> "距开考"
            }
            views.setTextViewText(R.id.exam_widget_label, label)
            views.setTextColor(R.id.exam_widget_label, widgetAccent(context))
            views.setTextViewText(R.id.exam_widget_title, shown?.courseName ?: "考试安排")
            views.setViewVisibility(R.id.exam_widget_clock, if (focus == null) View.GONE else View.VISIBLE)
            if (focus != null) {
                val target = if (ongoing) ExamScheduleStats.endAt(focus.examTime) else ExamScheduleStats.startAt(focus.examTime)
                views.setChronometerCountDown(R.id.exam_widget_clock, true)
                views.setChronometer(R.id.exam_widget_clock, SystemClock.elapsedRealtime() + (target!! - now), null, true)
            }
            views.setTextViewText(R.id.exam_widget_place, shown?.let { ExamScheduleStats.locationLabel(it) + " · " +
                it.examTime.ifBlank { "时间待定" } } ?: "点按查看考试安排")
            val next = if (focus == null) null else ExamScheduleStats.focus(exams.filter { it !== focus }, now)
            views.setTextViewText(R.id.exam_widget_next, next?.let { "下一场 · ${it.courseName}  ${it.examTime}" }.orEmpty())
            views.setViewVisibility(R.id.exam_widget_next, if (next == null) View.GONE else View.VISIBLE)
            val intent = Intent(context, ExamScheduleActivity::class.java).putExtra("exam_term", shown?.semesterId ?: 0L)
            views.setOnClickPendingIntent(R.id.widget_container, PendingIntent.getActivity(context, 4103, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            return views
        }
    }
}
