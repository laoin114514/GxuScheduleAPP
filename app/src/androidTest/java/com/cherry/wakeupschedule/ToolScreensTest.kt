package com.cherry.wakeupschedule

import android.widget.EditText
import com.cherry.wakeupschedule.service.ExamAlarms
import com.cherry.wakeupschedule.model.ExamScheduleEntity
import com.cherry.wakeupschedule.ui.screen.exam.ExamEvents
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolScreensTest {
    @Test fun gpaInputs() {
        ActivityScenario.launch(GpaActivity::class.java).use { scenario ->
            scenario.onActivity { page ->
                val row = page.findViewById<LinearLayout>(R.id.ll_sim_rows).getChildAt(0)
                row.findViewById<EditText>(R.id.et_credits).setText("3")
                row.findViewById<EditText>(R.id.et_value).setText("85")
                assertTrue(page.findViewById<LinearLayout>(R.id.gpa_actions).childCount >= 5)
            }
        }
    }

    @Test fun queryScreens() {
        ActivityScenario.launch(GradeQueryActivity::class.java).use {
            it.onActivity { page -> page.findViewById<EditText>(R.id.grade_search).setText("测试") }
        }
        ActivityScenario.launch(ExamScheduleActivity::class.java).use {
            it.onActivity { page -> assertTrue(!page.isFinishing) }
        }
        ActivityScenario.launch(ClassroomQueryActivity::class.java).use {
            it.onActivity { page -> assertTrue(page.findViewById<LinearLayout>(R.id.room_shortcuts).childCount >= 4) }
        }
    }

    @Test fun reminderMovesAndCancels() {
        val c = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val exam = ExamScheduleEntity(semesterId = 92, courseName = "测试考试", examTime = "2036-01-08(08:00-10:00)")
        val changed = exam.copy(examTime = "2036-01-09(08:00-10:00)", classroom = "新教室")
        val id = ExamEvents.key(exam)
        try {
            assertTrue(ExamAlarms.schedule(c, exam, 120))
            ExamAlarms.reconcile(c, listOf(exam), listOf(changed))
            assertTrue(ExamAlarms.minutes(c, id) == 120)
            assertTrue(ExamAlarms.changes(c).getString(id, "")!!.contains("新教室"))
            ExamAlarms.reconcile(c, listOf(changed), emptyList())
            assertTrue(ExamAlarms.minutes(c, id) == -2)
            assertTrue(!ExamAlarms.schedule(c, exam.copy(examTime = "2036-01-08"), 10))
        } finally {
            ExamAlarms.cancel(c, id)
        }
    }

    @Test fun toolsSearchAliases() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { page ->
                val host = page.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as androidx.navigation.fragment.NavHostFragment
                host.navController.navigate(R.id.nav_tools)
                host.childFragmentManager.executePendingTransactions()
                val search = page.findViewById<EditText>(R.id.et_tools_search)
                val list = page.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recycler_tools)
                for (query in listOf("挂科","GPA","自习","考场","四六级","分享")) {
                    search.setText(query)
                    assertTrue(query, list.adapter!!.itemCount > 0)
                }
            }
        }
    }
}
