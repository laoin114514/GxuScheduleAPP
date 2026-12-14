package com.cherry.wakeupschedule

import android.widget.EditText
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
}
