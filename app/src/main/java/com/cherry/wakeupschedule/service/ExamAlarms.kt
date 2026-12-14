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
import java.time.Instant
import java.time.ZoneId

internal object ExamAlarms {
    private const val CHANNEL = "exam_reminders"
    private fun prefs(c: Context) = c.getSharedPreferences("exam_alerts", Context.MODE_PRIVATE)
    private fun alarm(c: Context, key: String) = PendingIntent.getBroadcast(c, 0,
        Intent(c, ExamAlarmReceiver::class.java).setData(Uri.parse("gxu://exam/$key")),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun trigger(exam: ExamScheduleEntity, minutes: Int): Long? {
        val start = ExamScheduleStats.startAt(exam.examTime) ?: return null
        return if (minutes == -1) Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault())
            .withHour(7).withMinute(0).withSecond(0).toInstant().toEpochMilli().takeIf { it < start }
        else start - minutes * 60000L
    }

    @Synchronized fun schedule(c: Context, exam: ExamScheduleEntity, minutes: Int): Boolean {
        val key = ExamEvents.key(exam)
        val at = trigger(exam, minutes) ?: return false
        if (at <= System.currentTimeMillis()) return false
        val manager = c.getSystemService(AlarmManager::class.java)
        if (android.os.Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) {
            runCatching { manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c, key)) }
                .getOrElse { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c, key)) }
        } else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c, key))
        prefs(c).edit().putInt(key, minutes).apply()
        return true
    }

    fun minutes(c: Context, key: String) = prefs(c).getInt(key, -2)
    fun changes(c: Context) = c.getSharedPreferences("exam_changes", Context.MODE_PRIVATE)

    @Synchronized fun cancel(c: Context, key: String) {
        c.getSystemService(AlarmManager::class.java).cancel(alarm(c, key))
        c.getSystemService(NotificationManager::class.java).cancel(key, 1)
        prefs(c).edit().remove(key).apply()
    }

    @Synchronized fun clear(c: Context) {
        prefs(c).all.keys.forEach { cancel(c, it) }
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.notification.channelId == CHANNEL }.forEach {
            manager.cancel(it.tag, it.id)
        }
        changes(c).edit().clear().apply()
    }

    @Synchronized fun reconcile(c: Context, old: List<ExamScheduleEntity>, exams: List<ExamScheduleEntity>) {
        val updated = exams.groupBy(ExamEvents::key)
        val changes = changes(c).edit()
        for ((key, group) in old.groupBy(ExamEvents::key)) {
            val before = group.singleOrNull()
            val after = updated[key]?.singleOrNull()
            val offset = minutes(c, key)
            if (before == null || after == null) {
                cancel(c, key)
                changes.remove(key)
                continue
            }
            if (before.examTime != after.examTime || before.classroom != after.classroom) {
                changes.putString(key, "原安排  ${before.examTime} ${ExamScheduleStats.locationLabel(before)}\n新安排  ${after.examTime} ${ExamScheduleStats.locationLabel(after)}")
                cancel(c, key)
                if (offset >= -1) schedule(c, after, offset)
            }
        }
        changes.apply()
    }

    @SuppressLint("MissingPermission")
    @Synchronized fun receive(c: Context, key: String?, list: List<ExamScheduleEntity>) {
        val all = list.groupBy(ExamEvents::key)
        val manager = c.getSystemService(NotificationManager::class.java)
        for (id in prefs(c).all.keys) {
            if (key != null && id != key) continue
            val exam = all[id]?.singleOrNull()
            val minutes = minutes(c, id)
            val at = exam?.let { trigger(it, minutes) }
            val now = System.currentTimeMillis()
            if (exam == null || at == null || now >= (ExamScheduleStats.startAt(exam.examTime) ?: 0L)) {
                cancel(c, id)
            } else if (at > now) schedule(c, exam, minutes)
            else if (key != null) {
                cancel(c, id)
                manager.createNotificationChannel(NotificationChannel(CHANNEL, "考试提醒", NotificationManager.IMPORTANCE_HIGH))
                val content = PendingIntent.getActivity(c, 0, Intent(c, ExamScheduleActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                val notice = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_mtrl_event_note)
                    .setContentTitle(exam.courseName).setContentText("${exam.examTime} · ${ExamScheduleStats.locationLabel(exam)}")
                    .setContentIntent(content).setAutoCancel(true)
                    .setTimeoutAfter((ExamScheduleStats.endAt(exam.examTime) ?: now) - now).build()
                if (manager.areNotificationsEnabled()) manager.notify(id, 1, notice)
            } else cancel(c, id)
        }
    }
}

class ExamAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (AppInitializer.awaitReady() && JwxtAuthManager.isBound()) {
                    val list = AppDatabase.getInstance(context).examScheduleDao().getAllExams()
                    ExamAlarms.receive(context, intent.data?.lastPathSegment, list)
                }
            } finally { token.finish() }
        }
    }
}
