package com.cherry.wakeupschedule

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdaptiveLayoutTest {
    private fun View.fit(dp: Int) {
        measure(View.MeasureSpec.makeMeasureSpec((dp * resources.displayMetrics.density).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        layout(0, 0, measuredWidth, measuredHeight)
    }

    @Test fun narrowAndWideLayouts() {
        ActivityScenario.launch(AppearanceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val grid = activity.findViewById<ViewGroup>(R.id.ll_palette_list)
                val labels = grid.descendants.filterIsInstance<TextView>().toList()
                assertEquals(5, labels.size)
                labels.forEach { it.textSize = 22f }
                grid.fit(260)
                assertTrue(grid.children.last().top > grid.children.first().top)
                assertTrue(labels.all { it.lineCount == 1 })
                grid.fit(900)
                assertEquals(grid.children.first().top, grid.children.last().top)

                val profile = activity.layoutInflater.inflate(R.layout.fragment_profile, null)
                val date = profile.findViewById<TextView>(R.id.tv_semester_date_range)
                val weeks = profile.findViewById<TextView>(R.id.tv_total_weeks)
                date.text = "2026-09-07 ~ 2027-01-17"
                weeks.text = "第 15 / 19 周"
                val summary = date.parent as LinearLayout
                summary.fit(210)
                assertEquals(LinearLayout.VERTICAL, summary.orientation)
                summary.fit(900)
                assertEquals(LinearLayout.HORIZONTAL, summary.orientation)

                val update = activity.layoutInflater.inflate(R.layout.dialog_update, null)
                val skip = update.findViewById<TextView>(R.id.btn_skip_version)
                val row = skip.parent as LinearLayout
                row.fit(210)
                assertEquals(LinearLayout.VERTICAL, row.orientation)
                assertTrue(skip.lineCount == 1)
                row.fit(900)
                assertEquals(LinearLayout.HORIZONTAL, row.orientation)
            }
        }
    }
}
