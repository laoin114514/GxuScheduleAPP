package com.cherry.wakeupschedule

import android.widget.EditText
import com.cherry.wakeupschedule.ui.screen.grade.GradeDetailDialog
import com.cherry.wakeupschedule.ui.screen.grade.GradeAdapter
import com.gxu.jwxt.model.GradeDetail
import com.cherry.wakeupschedule.ui.screen.grade.GradeExport
import com.cherry.wakeupschedule.model.GradeEntity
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

    @Test fun globalReminderSurvivesScheduleChanges() = kotlinx.coroutines.runBlocking {
        val c = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val exam = ExamScheduleEntity(semesterId = 92, courseName = "测试考试", examTime = "2036-01-08(08:00-10:00)")
        val changed = exam.copy(examTime = "2036-01-09(08:00-10:00)", classroom = "新教室")
        val id = ExamEvents.key(exam)
        val prefs = c.getSharedPreferences("exam_alerts", android.content.Context.MODE_PRIVATE)
        val previous = prefs.all["all_offset"] as? Int
        try {
            prefs.edit().remove("all_offset").apply()
            assertTrue(ExamAlarms.minutes(c) == 1440)
            ExamAlarms.configure(c, 120)
            ExamAlarms.reconcile(c, listOf(exam), listOf(changed))
            assertTrue(ExamAlarms.minutes(c) == 120)
            assertTrue(ExamAlarms.changes(c).getString(id, "")!!.contains("新教室"))
            ExamAlarms.reconcile(c, listOf(changed), emptyList())
            assertTrue(ExamAlarms.minutes(c) == 120)
            assertTrue(!ExamAlarms.changes(c).contains(id))
            ExamAlarms.configure(c, -2)
            assertTrue(ExamAlarms.minutes(c) == -2)
        } finally {
            if (previous != null) ExamAlarms.configure(c, previous)
            else {
                prefs.edit().remove("all_offset").apply()
                ExamAlarms.refresh(c)
            }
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

    @Test fun exportExcludesIdentifiers() {
        val item = GradeEntity(semesterId = 8, courseName = "=测试,课程", studentId = "private-id",
            classId = "private-class", score = "80")
        val data = GradeExport.rows(List(90) { item }, mapOf(8L to "大二下"))
        val csv = GradeExport.csv(data)
        assertTrue(!csv.contains("private-") && csv.contains("'=测试"))
        val bytes = java.io.ByteArrayOutputStream()
        GradeExport.pdf(data, bytes)
        assertTrue(bytes.toByteArray().take(4).toByteArray().decodeToString() == "%PDF")
    }

    @Test fun toolLayoutsInEveryPalette() {
        ActivityScenario.launch(GpaActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val styles = listOf(R.style.ThemeOverlay_WakeupSchedule_Palette0, R.style.ThemeOverlay_WakeupSchedule_Palette1,
                    R.style.ThemeOverlay_WakeupSchedule_Palette2, R.style.ThemeOverlay_WakeupSchedule_Palette3,
                    R.style.ThemeOverlay_WakeupSchedule_Palette4)
                for (night in listOf(16, 32)) for (style in styles) for (width in listOf(320, 840)) {
                    val config = android.content.res.Configuration(activity.resources.configuration).apply {
                        uiMode = (uiMode and 48.inv()) or night
                        screenWidthDp = width
                        orientation = if (width == 320) 1 else 2
                        fontScale = 2f
                    }
                    val context = android.view.ContextThemeWrapper(activity, R.style.Theme_WakeupSchedule)
                    context.applyOverrideConfiguration(config)
                    context.theme.applyStyle(style, true)
                    for (layout in listOf(R.layout.activity_grade_query, R.layout.activity_exam_schedule,
                            R.layout.activity_classroom_query, R.layout.activity_level_exam, R.layout.activity_gpa)) {
                        val root = activity.layoutInflater.cloneInContext(context).inflate(layout, null)
                        val px = (width * context.resources.displayMetrics.density).toInt()
                        root.measure(android.view.View.MeasureSpec.makeMeasureSpec(px, android.view.View.MeasureSpec.EXACTLY),
                            android.view.View.MeasureSpec.makeMeasureSpec(1600, android.view.View.MeasureSpec.EXACTLY))
                        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                        assertTrue(root.measuredWidth == px)
                    }
                }
            }
        }
    }

    @Test fun gradePrivacyAndDetails() {
        ActivityScenario.launch(GradeQueryActivity::class.java).use { scenario ->
            scenario.onActivity { page ->
                val grade = GradeEntity(semesterId = 8, courseName = "示例", score = "55", gradePoint = "0")
                val adapter = GradeAdapter {}
                adapter.submit(listOf(grade))
                val holder = adapter.onCreateViewHolder(android.widget.FrameLayout(page), 0)
                adapter.onBindViewHolder(holder, 0)
                val score = holder.itemView.findViewById<android.widget.TextView>(R.id.tv_score)
                assertTrue(score.text == "55")
                adapter.hidden = true
                adapter.onBindViewHolder(holder, 0)
                assertTrue(score.text == "••")
                assertTrue(holder.itemView.findViewById<android.view.View>(R.id.iv_fail_icon).visibility == android.view.View.GONE)
                val dialog = GradeDetailDialog.show(page, grade)
                try {
                    dialog.bind(GradeDetail().apply {
                        usualScore = "80"
                        usualRatio = "40"
                        finalScore = "70"
                        finalRatio = "60"
                    })
                    assertTrue(dialog.findViewById<LinearLayout>(R.id.ll_content).childCount >= 6)
                } finally { dialog.dismiss() }
            }
        }
    }
}
