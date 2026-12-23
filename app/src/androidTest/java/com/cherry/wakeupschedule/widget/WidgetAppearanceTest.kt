package com.cherry.wakeupschedule.widget

import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withText
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.WidgetCenterActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetAppearanceTest {
    @Test fun previewMatchesSelectedWidgetAndSwitchesSize() {
        ActivityScenario.launch(WidgetCenterActivity::class.java).use { scenario ->
            scenario.onActivity { it.findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.view_pager).setCurrentItem(1, false) }
            onView(withText("外观")).perform(click())
            onView(withText("查看 2×2")).perform(click())
            onView(withText("查看 4×2")).perform(click())
            onView(withText("取消")).perform(click())
        }
    }

    @Test fun orientationAndCompactContent() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        val options = android.os.Bundle().apply {
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 150)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 220)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 280)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 100)
        }
        val sizes = WidgetSizes.from(options)
        assertEquals(WidgetBounds(150, 220), sizes.portrait)
        assertEquals(WidgetBounds(280, 100), sizes.landscape)
        val views = RemoteViews(context.packageName, R.layout.widget_next_course_compact)
        views.setViewVisibility(R.id.row_secondary, View.VISIBLE)
        val styled = sizes.render(context, WidgetAppearance(true, 70), views)
        for (orientation in 1..2) {
            val config = android.content.res.Configuration(context.resources.configuration)
            config.orientation = orientation
            val host = context.createConfigurationContext(config)
            val root = styled.apply(host, FrameLayout(host))
            assertEquals(if (orientation == 1) View.VISIBLE else View.GONE,
                root.findViewById<View>(R.id.row_secondary).visibility)
        }
    }

    @Test fun cancelKeepsSavedStyle() {
        ActivityScenario.launch(WidgetCenterActivity::class.java).use { scenario ->
            lateinit var saved: WidgetAppearance
            scenario.onActivity { saved = WidgetAppearance.read(it) }
            onView(withText("外观")).perform(click())
            onView(withText("跟随应用主题渐变")).perform(click())
            onView(withText("取消")).perform(click())
            scenario.onActivity { assertEquals(saved, WidgetAppearance.read(it)) }
        }
    }

    @Test fun stylesApplyAcrossAllWidgetsAndSizes() {
        ActivityScenario.launch(WidgetCenterActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val context = activity.applicationContext
                val host = FrameLayout(context)
                for (layout in listOf(R.layout.widget_exam, R.layout.widget_minimal, R.layout.widget_today_schedule,
                    R.layout.widget_today_schedule_wide, R.layout.widget_next_course,
                    R.layout.widget_next_course_compact, R.layout.widget_week_view, R.layout.widget_upcoming_days)) {
                    val small = RemoteViews(context.packageName, layout)
                    small.applyAppearance(context, WidgetAppearance(true, 40), 110, 110)
                    val root = small.apply(context, host)
                    val plate = root.findViewById<ImageView>(R.id.widget_backplate)
                    assertEquals(102, plate.imageAlpha)
                    val content = root.findViewById<View>(R.id.widget_container)
                    val padding = content.paddingLeft
                    val large = RemoteViews(context.packageName, layout)
                    large.applyAppearance(context, WidgetAppearance(false, 100), 330, 250)
                    large.reapply(context, root)
                    assertEquals(255, plate.imageAlpha)
                    assertTrue(content.paddingLeft > padding)
                    assertEquals(1f, content.alpha, 0f)
                }
            }
        }
    }

    @Test fun examStatesAndAccountSwitch() {
        val c = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val exam = com.cherry.wakeupschedule.model.ExamScheduleEntity(semesterId = 1, courseName = "示例", examTime = "2036-01-08(08:00-10:00)")
        fun label(items: List<com.cherry.wakeupschedule.model.ExamScheduleEntity>, time: Long = 1, bound: Boolean = true): String {
            val root = ExamWidgetProvider.render(c, items, time, bound).apply(c, FrameLayout(c))
            return root.findViewById<android.widget.TextView>(R.id.exam_widget_label).text.toString()
        }
        assertEquals("距开考", label(listOf(exam)))
        assertEquals("时间待定", label(listOf(exam.copy(examTime = "2036-01-08"))))
        assertEquals("暂无考试安排", label(emptyList()))
        assertEquals("考试已全部结束", label(listOf(exam), Long.MAX_VALUE))
        assertEquals("请先绑定教务账号", label(listOf(exam), bound = false))
    }
}
