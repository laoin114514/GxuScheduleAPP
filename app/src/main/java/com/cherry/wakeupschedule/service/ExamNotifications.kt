package com.cherry.wakeupschedule.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.cherry.wakeupschedule.ExamScheduleActivity
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.screen.exam.ExamScheduleStats

internal object ExamNotifications {
    const val CHANNEL = "exam_reminders"
    const val TEST = "exam_display_test"
    private const val COMPAT = "ordinary_notification"
    // Android 16 的公开常量，项目仍用 compileSdk 35。
    private const val FLAG_PROMOTED_ONGOING = 0x00040000
    private const val REQUEST_PROMOTION = "android.requestPromotedOngoing"

    private fun settings(c: Context) = c.getSharedPreferences("exam_display", Context.MODE_PRIVATE)

    internal fun isVivo(brand: String = Build.BRAND, manufacturer: String = Build.MANUFACTURER) =
        listOf(brand, manufacturer).any { it.equals("vivo", true) || it.equals("iQOO", true) }

    // OriginOS 6 会将常驻提醒排除在锁屏列表外。仅调整默认值，尊重用户已保存的选择。
    fun ordinary(c: Context) = settings(c).getBoolean(COMPAT, isVivo())

    fun setOrdinary(c: Context, enabled: Boolean) {
        settings(c).edit().putBoolean(COMPAT, enabled).apply()
    }

    fun channel(c: Context): NotificationChannel {
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.getNotificationChannel(CHANNEL)?.let { return it }
        val channel = NotificationChannel(CHANNEL, "考试提醒", NotificationManager.IMPORTANCE_HIGH)
        manager.createNotificationChannel(channel)
        return manager.getNotificationChannel(CHANNEL) ?: channel
    }

    fun status(c: Context): String {
        val manager = c.getSystemService(NotificationManager::class.java)
        val channel = channel(c)
        if (!manager.areNotificationsEnabled()) return "应用通知已关闭，请先允许通知。"
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) return "「考试提醒」通知类别已关闭。"
        val lock = when (channel.lockscreenVisibility) {
            Notification.VISIBILITY_SECRET -> "通知类别禁止锁屏显示"
            Notification.VISIBILITY_PRIVATE -> "锁屏可能隐藏内容"
            else -> "锁屏显示由系统和应用通知设置决定"
        }
        val active = manager.activeNotifications.filter { it.notification.channelId == CHANNEL }
        val mode = if (ordinary(c)) "普通通知（可划掉）" else "常驻通知"
        val result = when {
            active.isEmpty() -> "当前没有显示中的提醒"
            Build.VERSION.SDK_INT >= 36 && active.any { it.notification.flags and FLAG_PROMOTED_ONGOING != 0 } ->
                "系统已提升为 Android 实时通知"
            else -> "通知栏已收到提醒"
        }
        return "$mode · $result\n$lock"
    }

    internal fun build(
        c: Context, title: String, body: String, semesterId: Long?, target: Long,
        timeout: Long, countdown: Boolean, ordinary: Boolean
    ): Notification {
        val intent = Intent(c, ExamScheduleActivity::class.java)
        if (semesterId != null) intent.putExtra("exam_term", semesterId)
        val content = PendingIntent.getActivity(c, if (semesterId == null) 1 else 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_mtrl_event_note)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(content).setOngoing(!ordinary).setAutoCancel(ordinary)
            .setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(target).setShowWhen(true).setTimeoutAfter(timeout)
        if (countdown) {
            builder.setUsesChronometer(true).setChronometerCountDown(true)
            if (!ordinary) builder.addExtras(Bundle().apply { putBoolean(REQUEST_PROMOTION, true) })
        }
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun post(c: Context, tag: String, plan: ExamReminderPlan, now: Long) {
        val manager = c.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled() || channel(c).importance == NotificationManager.IMPORTANCE_NONE) return
        val exam = plan.exam
        val started = now >= plan.start
        val countdown = now >= plan.countdownAt
        val phase = when {
            started -> "距结束"
            countdown -> "距开考"
            else -> "考试提醒"
        }
        val body = "${ExamScheduleStats.locationLabel(exam)} · ${ExamScheduleStats.timeLabel(exam.examTime)}"
        val notice = build(c, "$phase · ${exam.courseName}", body, exam.semesterId,
            if (started) plan.end else plan.start, plan.end - now, countdown, ordinary(c))
        // 切换到下一场才重新响铃。开始倒计时和开考只更新原通知。
        notice.extras.putLong("exam_start", plan.start)
        val previous = manager.activeNotifications.firstOrNull { it.tag == tag }?.notification
        if (previous != null && previous.extras.getLong("exam_start", previous.`when`) != plan.start) {
            manager.cancel(tag, 1)
        }
        manager.notify(tag, 1, notice)
    }

    @SuppressLint("MissingPermission")
    fun postTest(c: Context) {
        val manager = c.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled() || channel(c).importance == NotificationManager.IMPORTANCE_NONE) return
        val duration = 90_000L
        val notification = build(c, "考试提醒测试 · 距结束", "示例考场 301 · 仅用于检查通知显示",
            null, System.currentTimeMillis() + duration, duration, true, ordinary(c))
        manager.notify(TEST, 1, notification)
    }
}
