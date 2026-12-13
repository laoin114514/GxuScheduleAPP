package com.cherry.wakeupschedule

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cherry.wakeupschedule.model.Course
import com.cherry.wakeupschedule.ui.adapter.WeekPagerAdapter
import com.cherry.wakeupschedule.ui.theme.M3ColorPalette
import com.cherry.wakeupschedule.ui.theme.PageBackground
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

@RunWith(AndroidJUnit4::class)
class SchedulePresentationTest {
    @Test
    fun weeklyScheduleUsesTranslucentColorsAndDiagonalGradient() {
        for (palette in M3ColorPalette.LIGHT_PALETTES + M3ColorPalette.DARK_PALETTES) {
            val gradient = PageBackground.scheduleGradient(palette)
            assertEquals(GradientDrawable.Orientation.TL_BR, gradient.orientation)
            val colors = requireNotNull(gradient.colors)
            val top = palette.pageTop ?: ColorUtils.blendARGB(
                palette.surface, palette.primary, if (palette.isDark) 0.10f else 0.26f
            )
            val bottom = palette.pageBottom ?: if (palette.isDark) {
                ColorUtils.blendARGB(palette.surface, Color.BLACK, 0.20f)
            } else {
                ColorUtils.blendARGB(palette.surface, palette.primary, 0.14f)
            }
            assertEquals(listOf(top, bottom), colors.toList())
            for (color in ThemeManager.getCourseColors()) {
                val expected = ColorUtils.setAlphaComponent(color, if (palette.isDark) 191 else 128)
                assertEquals(expected, palette.scheduleBlock(color))
            }
        }
    }

    @Test
    fun courseBadgeTextHasContrastInEveryPalette() {
        for (palette in M3ColorPalette.LIGHT_PALETTES + M3ColorPalette.DARK_PALETTES) {
            for (color in ThemeManager.getCourseColors()) {
                val ratio = ColorUtils.calculateContrast(palette.courseText(color), palette.courseSurface(color))
                assertTrue("${palette.name} night=${palette.isDark}, color=$color, contrast=$ratio", ratio >= 4.5)
            }
        }
    }

    @Test
    fun recycledWeekClearsDatesAndShowsImportOnlyWhenThereAreNoCourses() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                var imports = 0
                val adapter = WeekPagerAdapter(2, 68) { imports++ }
                val holder = adapter.onCreateViewHolder(FrameLayout(activity), 0)
                val page = holder.itemView
                adapter.onBindViewHolder(holder, 0)
                val button = page.findViewById<View>(R.id.import_schedule)
                assertEquals(View.VISIBLE, button.visibility)
                button.performClick()
                assertEquals(1, imports)

                val monday = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 30) }
                adapter.setWeekContext(monday.timeInMillis, 1)
                adapter.updateData(listOf(Course(
                    name = "示例课", teacher = "王老师", classroom = "101",
                    dayOfWeek = 2, startTime = 1, endTime = 2, weekBitmap = 1L
                )))
                adapter.onBindViewHolder(holder, 0)
                val tuesday = page.findViewById<TextView>(R.id.tv_date_2)
                assertEquals("二\n12/1", tuesday.text.toString())
                val content = WeekPagerAdapter.pageContentView(page) as android.view.ViewGroup
                assertEquals(View.VISIBLE, content.visibility)
                val course = content.descendants.filterIsInstance<TextView>()
                    .first { it.text.startsWith("示例课") }
                assertEquals(Color.WHITE, course.currentTextColor)
                assertEquals(1f, (course.parent as View).alpha, 0f)
                adapter.setWeekContext(0, 1)
                adapter.onBindViewHolder(holder, 1)
                assertEquals("二", tuesday.text.toString())
                assertEquals(View.GONE, button.visibility)
                assertEquals(View.GONE, content.visibility)
            }
        }
    }
}
