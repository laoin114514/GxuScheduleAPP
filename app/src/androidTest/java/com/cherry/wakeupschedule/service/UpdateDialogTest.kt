package com.cherry.wakeupschedule.service

import android.webkit.WebView
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cherry.wakeupschedule.AppearanceActivity
import com.cherry.wakeupschedule.R
import com.cherry.wakeupschedule.ui.theme.M3ColorPalette
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class UpdateDialogTest {
    @Test fun themeColorsAndLongContent() {
        ActivityScenario.launch(AppearanceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val service = UpdateService(activity)
                for (palette in M3ColorPalette.LIGHT_PALETTES + M3ColorPalette.DARK_PALETTES) {
                    fun css(value: Int) = "#%06X".format(Locale.ROOT, value and 0xFFFFFF)
                    val html = service.markdownToHtml("说明 `示例`", palette)
                    assertTrue(html.contains("<code>示例</code>"))
                    assertTrue(html.contains("background: ${css(palette.surfaceContainerHigh)}"))
                    assertTrue(html.contains("color: ${css(palette.onSurface)}"))
                    assertTrue(ColorUtils.calculateContrast(palette.onSurface, palette.surfaceContainerHigh) >= 4.5)
                    assertTrue(service.markdownToHtml("", palette).contains("暂无更新说明"))
                }
                val notes = (1..40).joinToString("\n") { "- 第 `$it` 项改进" }
                service.showUpdateDialog(UpdateService.UpdateInfo(true, 42, "测试", notes, "", "", 0, false))
            }
            val web = onView(withId(R.id.webview_notes)).inRoot(isDialog())
            var loaded = false
            for (attempt in 1..50) {
                web.check { view, error ->
                    if (error != null) throw error
                    val notes = view as WebView
                    loaded = notes.height > notes.resources.displayMetrics.heightPixels && !notes.canScrollVertically(1)
                }
                if (loaded) break
                Thread.sleep(100)
            }
            assertTrue("更新说明应随内容展开，并由外层滚动", loaded)
            onView(withId(R.id.btn_later)).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed())).perform(click())
        }
    }
}
