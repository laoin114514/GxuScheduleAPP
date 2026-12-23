package com.cherry.wakeupschedule.service

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.cherry.wakeupschedule.ExamScheduleActivity
import com.cherry.wakeupschedule.R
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
    private const val CHANNEL = "exam_reminders"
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
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.notification.channelId == CHANNEL }.forEach {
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

    @SuppressLint("MissingPermission")
    @Synchronized private fun publish(c: Context, list: List<ExamScheduleEntity>) {
        // Remove legacy per-exam alarms before scheduling the global reminder.
        prefs(c).all.keys.filter { it != OFFSET }.forEach { cancel(c, it) }
        val alarms = c.getSystemService(AlarmManager::class.java)
        val manager = c.getSystemService(NotificationManager::class.java)
        val now = System.currentTimeMillis()
        val offset = minutes(c)
        val plan = if (offset == -2) null else nextReminder(list, offset, now)
        if (plan == null) {
            cancel(c, NEXT)
            return
        }
        val active = now >= plan.trigger
        val at = if (active) plan.end else plan.trigger
        val pending = alarm(c, NEXT)
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } catch (_: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
        if (!active || !manager.areNotificationsEnabled()) {
            manager.cancel(NEXT, 1)
            return
        }
        val exam = plan.exam
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "考试提醒", NotificationManager.IMPORTANCE_HIGH))
        val content = PendingIntent.getActivity(c, 0, Intent(c, ExamScheduleActivity::class.java)
            .putExtra("exam_term", exam.semesterId), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val body = "${ExamScheduleStats.timeLabel(exam.examTime)} · ${ExamScheduleStats.locationLabel(exam)}"
        val notice = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_mtrl_event_note)
            .setContentTitle("考试 · ${exam.courseName}").setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(content).setOngoing(true).setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(plan.start).setShowWhen(true)
            .addExtras(android.os.Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            .setTimeoutAfter(plan.end - now).build()
        val previous = manager.activeNotifications.firstOrNull { it.tag == NEXT }
        if (previous != null && previous.notification.`when` != plan.start) manager.cancel(NEXT, 1)
        manager.notify(NEXT, 1, notice)
    }
}

class ExamAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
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

internal data class ExamReminderPlan(val exam: ExamScheduleEntity, val start: Long, val end: Long, val trigger: Long)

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
