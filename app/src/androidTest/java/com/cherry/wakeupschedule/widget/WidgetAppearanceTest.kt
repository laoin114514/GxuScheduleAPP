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
                for (layout in listOf(R.layout.widget_minimal, R.layout.widget_today_schedule,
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
}
