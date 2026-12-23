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
        val rows = List(19) { GradeShare.Row("课程 ${it + 1}", "95", "大一上 · 期末") }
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
