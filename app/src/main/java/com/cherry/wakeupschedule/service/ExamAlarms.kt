package com.cherry.wakeupschedule.service

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.cherry.wakeupschedule.model.AppDatabase
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.ui.screen.exam.ExamEvents
import com.cherry.wakeupschedule.ui.screen.exam.ExamScheduleStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object ExamAlarms {
    private fun prefs(c: Context) = c.getSharedPreferences("exam_alerts", Context.MODE_PRIVATE)
    private fun alarm(c: Context, key: String) = PendingIntent.getBroadcast(c, 0,
        Intent(c, ExamAlarmReceiver::class.java).setData(Uri.parse("gxu://exam/$key")),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private const val OFFSET = "all_offset"
    private const val NEXT = "next"
    private val updates = Mutex()

    fun minutes(c: Context) = prefs(c).getInt(OFFSET, 24 * 60)

    suspend fun configure(c: Context, minutes: Int) {
        prefs(c).edit().putInt(OFFSET, minutes).apply()
        refresh(c)
    }

    fun changes(c: Context) = c.getSharedPreferences("exam_changes", Context.MODE_PRIVATE)

    private fun cancel(c: Context, key: String) {
        c.getSystemService(AlarmManager::class.java).cancel(alarm(c, key))
        c.getSystemService(NotificationManager::class.java).cancel(key, 1)
        prefs(c).edit().remove(key).apply()
    }

    @Synchronized fun clear(c: Context) {
        prefs(c).all.keys.forEach { cancel(c, it) }
        cancel(c, NEXT)
        cancel(c, ExamNotifications.TEST)
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.notification.channelId == ExamNotifications.CHANNEL }.forEach {
            manager.cancel(it.tag, it.id)
        }
        changes(c).edit().clear().apply()
    }

    suspend fun reconcile(c: Context, old: List<ExamScheduleEntity>, exams: List<ExamScheduleEntity>) {
        val updated = exams.groupBy(ExamEvents::key)
        val changes = changes(c).edit()
        for ((key, group) in old.groupBy(ExamEvents::key)) {
            val before = group.singleOrNull()
            val after = updated[key]?.singleOrNull()
            if (before == null || after == null) {
                changes.remove(key)
                continue
            }
            if (before.examTime != after.examTime || before.classroom != after.classroom) {
                changes.putString(key, "原安排  ${before.examTime} ${ExamScheduleStats.locationLabel(before)}\n新安排  ${after.examTime} ${ExamScheduleStats.locationLabel(after)}")
            }
        }
        changes.apply()
        refresh(c)
    }

    suspend fun refresh(c: Context) = updates.withLock {
        val list = if (minutes(c) == -2) emptyList()
            else AppDatabase.getInstance(c).examScheduleDao().getAllExams()
        publish(c, list)
    }

    @Synchronized private fun publish(c: Context, list: List<ExamScheduleEntity>) {
        // Remove legacy per-exam alarms before scheduling the global reminder.
        prefs(c).all.keys.filter { it != OFFSET }.forEach { cancel(c, it) }
        val manager = c.getSystemService(NotificationManager::class.java)
        val now = System.currentTimeMillis()
        val offset = minutes(c)
        val plan = if (offset == -2) null else nextReminder(list, offset, now)
        if (plan == null) {
            cancel(c, NEXT)
            return
        }
        schedule(c, NEXT, plan.nextTransition(now))
        if (now < plan.trigger || !manager.areNotificationsEnabled()) {
            manager.cancel(NEXT, 1)
            return
        }
        ExamNotifications.post(c, NEXT, plan, now)
    }

    fun scheduleTest(c: Context) {
        cancel(c, ExamNotifications.TEST)
        schedule(c, ExamNotifications.TEST, System.currentTimeMillis() + 8_000L)
    }

    fun canScheduleExactly(c: Context) = android.os.Build.VERSION.SDK_INT < 31 ||
        c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun schedule(c: Context, key: String, at: Long) {
        val alarms = c.getSystemService(AlarmManager::class.java)
        val pending = alarm(c, key)
        if (canScheduleExactly(c)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                return
            } catch (_: SecurityException) {
                // 权限可能在检查后被撤销，仍保留非精确提醒。
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }
}

class ExamAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.data?.lastPathSegment == ExamNotifications.TEST) {
            ExamNotifications.postTest(context)
            return
        }
        val token = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (AppInitializer.awaitReady() && JwxtAuthManager.isBound()) {
                    ExamAlarms.refresh(context)
                }
            } finally { token.finish() }
        }
    }
}

internal data class ExamReminderPlan(val exam: ExamScheduleEntity, val start: Long, val end: Long, val trigger: Long) {
    // 提前数天的提醒先显示时间与地点，临近开考才切换为实时倒计时。
    val countdownAt: Long get() = maxOf(trigger, start - 60 * 60_000L)

    fun nextTransition(now: Long): Long = when {
        now < trigger -> trigger
        now < countdownAt -> countdownAt
        now < start -> start
        else -> end
    }
}

internal fun nextReminder(exams: List<ExamScheduleEntity>, minutes: Int, now: Long): ExamReminderPlan? =
    exams.mapNotNull { exam ->
        val start = ExamScheduleStats.startAt(exam.examTime) ?: return@mapNotNull null
        val end = ExamScheduleStats.endAt(exam.examTime) ?: return@mapNotNull null
        if (end <= now) return@mapNotNull null
        val trigger = if (minutes == -1) {
            java.time.Instant.ofEpochMilli(start).atZone(java.time.ZoneId.systemDefault()).withHour(7).withMinute(0)
                .toInstant().toEpochMilli().coerceAtMost(start)
        } else start - minutes * 60000L
        ExamReminderPlan(exam, start, end, trigger)
    }.minByOrNull { it.start }
