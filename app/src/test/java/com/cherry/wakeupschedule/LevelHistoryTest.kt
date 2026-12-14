package com.cherry.wakeupschedule

import com.cherry.wakeupschedule.ui.screen.levelexam.LevelHistory
import com.google.gson.Gson
import com.gxu.jwxt.model.ExamEntry
import org.junit.Assert.*
import org.junit.Test

class LevelHistoryTest {
    @Test fun masksAndCompares() {
        val json = """{"xmmc":"CET4","cj":"500","xnm":"2025","zkzh":"123456789","zsbh":"999999","xm":"测试姓名"}"""
        val a = Gson().fromJson(json, ExamEntry::class.java)
        val b = Gson().fromJson(json.replace("500","450").replace("2025","2024"), ExamEntry::class.java)
        val entries = LevelHistory.sorted(listOf(b,a))
        assertTrue(LevelHistory.comparison(a, entries).contains("+50.0"))
        assertFalse(LevelHistory.mask(a.ticketNumber).contains("12345"))
        assertFalse(LevelHistory.shareLines(a).any { it.contains("姓名") || it.contains("12345") || it.contains("999999") })
    }
}
