package com.cherry.wakeupschedule

import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.action.ViewActions.typeTextIntoFocusedView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.hasFocus
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withHint
import androidx.test.espresso.matcher.ViewMatchers.withText
import com.cherry.wakeupschedule.model.GradeEntity
import com.cherry.wakeupschedule.ui.component.StyledDialog
import com.cherry.wakeupschedule.ui.screen.grade.GradeDetailDialog
import com.gxu.jwxt.model.GradeDetail
import org.hamcrest.Matchers.allOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DialogInteractionTest {
    @Test fun autoFocusNote() {
        ActivityScenario.launch(GradeQueryActivity::class.java).use { scenario ->
            var saved = ""
            scenario.onActivity { page ->
                val note = EditText(page).apply { hint = "个人备注" }
                StyledDialog.Builder(page).title("考试备注").view(note)
                    .negativeButton("取消").positiveButton("保存") { saved = note.text.toString() }.show()
                if (android.os.Build.VERSION.SDK_INT >= 33) assertFalse(note.isAutoHandwritingEnabled)
            }
            onView(withHint("个人备注")).inRoot(isDialog()).check(matches(hasFocus()))
                .perform(typeTextIntoFocusedView("abc"))
            closeSoftKeyboard()
            onView(withText("保存")).inRoot(isDialog()).perform(click())
            assertEquals("abc", saved)
        }
    }

    @Test fun heightDialogAcceptsSpacerAndFocusedInput() {
        ActivityScenario.launch(GradeQueryActivity::class.java).use { scenario ->
            var saved = ""
            scenario.onActivity { page ->
                val view = page.layoutInflater.inflate(R.layout.dialog_cell_height_input, null)
                val editor = view.findViewById<EditText>(R.id.et_cell_height)
                val dialog = StyledDialog.Builder(page).title("课程格子高度").view(view, focus = editor)
                    .neutralButton("恢复默认").negativeButton("取消")
                    .positiveButton("应用") { saved = editor.text.toString() }.show()
                dialog.findViewById<LinearLayout>(R.id.ll_buttons).addView(View(page), 1,
                    LinearLayout.LayoutParams(0, 1, 1f))
            }
            onView(withHint("输入高度")).inRoot(isDialog()).perform(typeTextIntoFocusedView("80"))
            closeSoftKeyboard()
            onView(withText("应用")).inRoot(isDialog()).perform(click())
            assertEquals("80", saved)
        }
    }

    @Test fun inputAndSaveFromLongForm() {
        ActivityScenario.launch(GradeQueryActivity::class.java).use { scenario ->
            var saved = ""
            scenario.onActivity { page ->
                val form = LinearLayout(page).apply { orientation = LinearLayout.VERTICAL }
                val first = EditText(page).apply { hint = "第一项" }
                val last = EditText(page).apply { hint = "末项" }
                form.addView(first)
                form.addView(View(page), 1, page.resources.displayMetrics.heightPixels)
                form.addView(last)
                StyledDialog.Builder(page).title("输入测试").view(form).negativeButton("取消")
                    .positiveButton("保存") { saved = "${first.text}/${last.text}" }.show()
            }
            onView(withHint("第一项")).inRoot(isDialog()).perform(click(), typeTextIntoFocusedView("abc"))
            onView(withHint("末项")).inRoot(isDialog()).perform(scrollTo(), click(), typeTextIntoFocusedView("123"))
            onView(withText("保存")).inRoot(isDialog()).check(matches(isDisplayed())).perform(click())
            assertEquals("abc/123", saved)
        }
    }

    @Test fun gradeDetailsExpandAndLaunchTargetForm() {
        ActivityScenario.launch(GradeQueryActivity::class.java).use { scenario ->
            var shares = 0
            lateinit var dialog: GradeDetailDialog
            scenario.onActivity { page ->
                val grade = GradeEntity(semesterId = 8, courseName = "高等数学（上）", score = "86",
                    credits = "4", gradePoint = "3.6", creditGradePoint = "14.4", teacherName = "示例教师")
                dialog = GradeDetailDialog.show(page, grade)
                dialog.bind(GradeDetail().apply {
                    usualScore = "95"
                    usualRatio = "40"
                    finalScore = "80"
                    finalRatio = "60"
                    addRow("平时成绩", "40% 95")
                })
                dialog.status("已缓存 · 2026-12-15 10:00") {}
                dialog.actions({}, { shares++ }, {})
            }
            try {
                onView(withText("分享")).inRoot(isDialog()).perform(click())
                assertEquals(1, shares)
                onView(withText("平时成绩（占 40%）")).inRoot(isDialog()).check(matches(isDisplayed()))
                onView(withText("展开课程信息  ＋")).inRoot(isDialog()).perform(scrollTo(), click())
                onView(withText("示例教师")).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed()))
                onView(withText("更多操作")).inRoot(isDialog()).perform(click())
                onView(withText("反推期末最低分")).inRoot(isDialog()).perform(click())
                onView(withText("目标总评")).inRoot(isDialog()).check(matches(isDisplayed()))
                onView(allOf(hasFocus(), isAssignableFrom(EditText::class.java))).inRoot(isDialog()).perform(typeTextIntoFocusedView("90"))
                onView(withText("90")).inRoot(isDialog()).check(matches(isDisplayed()))
                closeSoftKeyboard()
                onView(withText("关闭")).inRoot(isDialog()).perform(click())
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }
}
