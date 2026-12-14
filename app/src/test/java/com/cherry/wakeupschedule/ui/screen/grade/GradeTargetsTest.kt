package com.cherry.wakeupschedule.ui.screen.grade

import org.junit.Assert.assertTrue
import org.junit.Test

class GradeTargetsTest {
    @Test fun reverseGpa() {
        val summary = GradeSummary(3.5, 100.0, gpaCredits = 100.0, points = 350.0)
        assertTrue(GradeTargets.average(summary, 40.0, 3.7).contains("4.20"))
        assertTrue(GradeTargets.average(summary, 0.0, 3.7).contains("大于"))
        assertTrue(GradeTargets.average(summary, 1.0, 4.0).contains("不可达"))
        assertTrue(GradeTargets.average(summary, 40.0, 3.4).contains("已达标"))
    }

    @Test fun reverseFinal() {
        val scores = listOf("88" to "40")
        assertTrue(GradeTargets.finalScore(scores, "60", "80", "").contains("75"))
        assertTrue(GradeTargets.finalScore(scores, "60", "80", "80.1").contains("81"))
        assertTrue(GradeTargets.finalScore(scores, "60", "100", "").contains("无法"))
        assertTrue(GradeTargets.finalScore(scores, "50", "80", "").contains("合计"))
        assertTrue(GradeTargets.finalScore(scores, "0", "80", "").contains("零"))
        assertTrue(GradeTargets.finalScore(scores, "", "80", "").contains("填写"))
    }
}
