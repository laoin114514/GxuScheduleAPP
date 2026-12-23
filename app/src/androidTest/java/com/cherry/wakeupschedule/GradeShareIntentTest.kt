package com.cherry.wakeupschedule

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.cherry.wakeupschedule.ui.screen.grade.GradeShare
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeShareIntentTest {
    @Suppress("DEPRECATION")
    @Test fun shareOneAndMultiplePages() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val samples = listOf(
            GradeShare.Row("高等数学（上）", "86", "大一上 · 期末",
                GradeShare.Part("95", "40%"), GradeShare.Part("80", "60%")),
            GradeShare.Row("大学英语", "92", "大一上 · 期末",
                GradeShare.Part("98", "25%"), GradeShare.Part("90", "75%")),
            GradeShare.Row("计算机科学与技术专业导论", "90", "大一上 · 期末",
                GradeShare.Part("88", "50%"), GradeShare.Part("92", "50%")),
            GradeShare.Row("大学物理实验", "良好", "大一上 · 考查", GradeShare.Part("良好")),
            GradeShare.Row("线性代数", "83", "大一上 · 期末")
        )
        val rows = List(12) { samples[it % samples.size] } + samples
        for (pages in 1..2) {
            val chooser = GradeShare.prepare(context, if (pages == 1) rows.take(1) else rows)
            val send = requireNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
            assertEquals(if (pages == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE, send.action)
            assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            val clip = requireNotNull(send.clipData)
            assertEquals(pages, clip.itemCount)
            for (i in 0 until pages) {
                val uri = clip.getItemAt(i).uri
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
                assertEquals(1080, bounds.outWidth)
                assertEquals("image/png", bounds.outMimeType)
            }
        }
    }
}
