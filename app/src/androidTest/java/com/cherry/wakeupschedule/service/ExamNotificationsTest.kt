package com.cherry.wakeupschedule.service

import android.app.Notification
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class ExamNotificationsTest {
    @Test fun recognizesOriginOsBrands() {
        assertTrue(ExamNotifications.isVivo("vivo", "vivo"))
        assertTrue(ExamNotifications.isVivo("iQOO", "other"))
        assertTrue(ExamNotifications.isVivo("other", "VIVO"))
        assertFalse(ExamNotifications.isVivo("google", "Google"))
    }

    @Test fun countdownAndOrdinaryMode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun build(ordinary: Boolean, live: Boolean) = ExamNotifications.build(
            context, "考试提醒", "考场 301", 1, System.currentTimeMillis() + 60000,
            90000, live, ordinary
        )
        val ongoing = build(false, true)
        assertEquals(Notification.VISIBILITY_PUBLIC, ongoing.visibility)
        assertEquals(Notification.CATEGORY_REMINDER, ongoing.category)
        assertEquals(90000L, ongoing.timeoutAfter)
        assertTrue(ongoing.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(ongoing.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(ongoing.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertTrue(ongoing.extras.getBoolean("android.requestPromotedOngoing"))
        val ordinary = build(true, true)
        assertEquals(0, ordinary.flags and Notification.FLAG_ONGOING_EVENT)
        assertFalse(ordinary.extras.getBoolean("android.requestPromotedOngoing"))
        val early = build(false, false)
        assertFalse(early.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertFalse(early.extras.getBoolean("android.requestPromotedOngoing"))
    }
}
