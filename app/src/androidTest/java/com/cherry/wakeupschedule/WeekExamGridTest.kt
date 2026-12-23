package com.cherry.wakeupschedule

import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cherry.wakeupschedule.model.Course
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.ui.adapter.WeekPagerAdapter
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class WeekExamGridTest {
    @Test fun opensExamSheetInWeekWithoutClasses() {
        ActivityScenario.launch(GpaActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val course = Course(name = "高等数学", teacher = "", classroom = "",
                    startTime = 1, endTime = 2, dayOfWeek = 1, semesterId = 1, color = 3)
                val exam = ExamScheduleEntity(semesterId = 1, courseName = course.name,
                    classroom = "东区 301", examTime = "2026-07-16(08:00-10:00)")
                val adapter = WeekPagerAdapter(2, 68)
                adapter.setWeekContext(LocalDate.of(2026, 7, 13).atStartOfDay(ZoneId.systemDefault())
                    .toInstant().toEpochMilli(), 1)
                adapter.updateData(listOf(course))
                adapter.updateExams(listOf(exam))
                val holder = WeekPagerAdapter.WeekViewHolder(activity)
                adapter.onBindViewHolder(holder, 0)
                val page = holder.itemView as ViewGroup
                activity.addContentView(page, page.layoutParams)
                val tag = page.descendants.filterIsInstance<TextView>().single { it.text == "考试" }
                check((tag.parent as ViewGroup).performClick())
            }
            onView(withText("东区 301")).check(matches(isDisplayed()))
            onView(withText("2026年7月16日 周四  08:00–10:00")).check(matches(isDisplayed()))
        }
    }
}
