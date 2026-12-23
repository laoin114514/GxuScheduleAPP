package com.cherry.wakeupschedule

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.matcher.RootMatchers.withDecorView
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cherry.wakeupschedule.model.Course
import com.cherry.wakeupschedule.ui.adapter.WeekPagerAdapter
import com.cherry.wakeupschedule.ui.screen.schedule.CourseOverviewAdapter
import com.cherry.wakeupschedule.ui.screen.schedule.CourseOverviewGroup
import com.cherry.wakeupschedule.ui.screen.schedule.SchedulePageDetailDialog
import com.cherry.wakeupschedule.ui.theme.M3ColorPalette
import com.cherry.wakeupschedule.ui.theme.PageBackground
import com.cherry.wakeupschedule.ui.theme.ThemeManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

@RunWith(AndroidJUnit4::class)
class SchedulePresentationTest {
    @Test
    fun semesterSwitchResizesWeekPagerInBothDirections() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val adapter = WeekPagerAdapter(20, 68)
                val pager = androidx.viewpager2.widget.ViewPager2(activity)
                pager.adapter = adapter
                for (weeks in listOf(20, 19, 20, 19)) {
                    adapter.updateTotalWeeks(weeks)
                    pager.setCurrentItem(20, false)
                    assertEquals(weeks, adapter.itemCount)
                    assertEquals(weeks - 1, pager.currentItem)
                }
            }
        }
    }

    @Test
    fun detailLabelContrastAcrossAllThemes() {
        for (palette in M3ColorPalette.LIGHT_PALETTES + M3ColorPalette.DARK_PALETTES) {
            for (color in ThemeManager.getCourseColors()) {
                val surface = ColorUtils.compositeColors(
                    ColorUtils.setAlphaComponent(color, 38), palette.surfaceContainer
                )
                val ink = palette.labelInk(color, surface)
                org.junit.Assert.assertTrue(ColorUtils.calculateContrast(ink, surface) >= 4.5)
                if (ColorUtils.calculateContrast(color, surface) >= 4.5) assertEquals(color, ink)
            }
        }
    }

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
    fun recycledOverviewAndDetailsUseOriginalCourseColors() {
        val colors = ThemeManager.getCourseColors()
        val course = Course(
            name = "示例课", teacher = "王老师", classroom = "101",
            dayOfWeek = 2, startTime = 1, endTime = 2, weekBitmap = 1L,
            courseCategory = "专业核心", color = 3
        )
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val adapter = CourseOverviewAdapter()
                val holder = adapter.onCreateViewHolder(FrameLayout(activity), 0)
                val avatar = holder.itemView.findViewById<TextView>(R.id.iv_course_avatar)
                for (index in colors.indices) {
                    val groups = CourseOverviewGroup.build(listOf(course.copy(color = index + 1)))
                    holder.bind(groups.single(), colors)
                    assertCourseColors(avatar, Color.WHITE, colors[index])
                }
                holder.itemView.performClick()
            }
            checkDetailColors(colors.last())
            pressBack()
            scenario.onActivity { activity ->
                SchedulePageDetailDialog.show(
                    activity, listOf(course), colors, SchedulePageDetailDialog.Source.WEEK, 1
                )
            }
            checkDetailColors(colors[course.color - 1])
            pressBack()
        }
    }

    private fun checkDetailColors(color: Int) {
        val detail = withDecorView(hasDescendant(withId(R.id.iv_detail_avatar)))
        onView(withId(R.id.iv_detail_avatar)).inRoot(detail).check { view, error ->
            if (error != null) throw error
            assertCourseColors(view as TextView, Color.WHITE, color)
        }
        onView(withId(R.id.tv_detail_category)).inRoot(detail).check { view, error ->
            if (error != null) throw error
            val label = view as TextView
            val palette = ThemeManager.currentPalette(label.context)
            val tint = ColorUtils.setAlphaComponent(color, 38)
            val surface = ColorUtils.compositeColors(tint, palette.surfaceContainer)
            assertCourseColors(label, palette.labelInk(color, surface), tint)
        }
    }

    private fun assertCourseColors(view: TextView, foreground: Int, background: Int) {
        assertEquals(foreground, view.currentTextColor)
        assertEquals(background, (view.background as GradientDrawable).color?.defaultColor)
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
