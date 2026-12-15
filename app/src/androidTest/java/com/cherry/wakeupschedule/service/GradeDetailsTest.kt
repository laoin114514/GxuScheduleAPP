package com.cherry.wakeupschedule.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cherry.wakeupschedule.model.GradeDetailEntity
import com.cherry.wakeupschedule.model.GradeEntity
import com.cherry.wakeupschedule.model.AppDatabase
import com.cherry.wakeupschedule.model.SemesterEntity
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import com.gxu.jwxt.model.GradeDetail
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GradeDetailsTest {
    private val grade = GradeEntity(semesterId = 4, courseName = "示例", studentId = "S", classId = "A", score = "90")
    @Test fun identityAndInvalidation() {
        val key = GradeDetails.key("first", grade)
        assertEquals(key, GradeDetails.key("first", grade.copy(id = 72, updatedAt = 99)))
        assertEquals(key, GradeDetails.key("first", grade.copy(studentId = "rotated-token")))
        assertNotEquals(key, GradeDetails.key("second", grade))
        assertNotEquals(key, GradeDetails.key("first", grade.copy(examNature = "补考")))
        assertNotEquals(key, GradeDetails.key("first", grade.copy(semesterId = 5)))
        assertEquals(GradeDetails.fingerprint(grade), GradeDetails.fingerprint(grade.copy(id = 72, updatedAt = 99)))
        assertNotEquals(GradeDetails.fingerprint(grade), GradeDetails.fingerprint(grade.copy(score = "91")))
    }

    @Test fun preservesExtraRowsAndExpires() {
        val d = GradeDetail().apply {
            totalScore = "90"
            usualScore = "95"
            usualRatio = "30"
            addRow("实验", "85")
        }
        val entry = GradeDetailEntity("a", 4, "b", GradeDetails.encode(d), 100)
        val copy = GradeDetails.decode(entry.payload)
        assertEquals("90", copy.totalScore)
        assertNull(copy.finalScore)
        assertEquals("85", copy.rows.single().value)
        assertTrue(GradeDetails.fresh(entry, copy, false, 100))
        assertFalse(GradeDetails.fresh(entry, copy, false, 86400100))
        assertTrue(GradeDetails.fresh(entry, copy, true, 86400100))
        assertFalse(GradeDetails.fresh(entry, GradeDetail().apply { totalScore = "90" }, true, 21600100))
    }

    @Test fun offlineReopenAndRaceGuards() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-grades-cache"
        fun open() = Room.databaseBuilder(ctx, AppDatabase::class.java, name).build()
        var db = open()
        var account = "alice"
        val g = grade.copy(schoolYear = "2025", term = "12")
        var requests = 0
        fun record(item: GradeEntity = g, fetch: suspend () -> GradeDetail = { error("offline") }) =
            GradeDetails.Record(db, item, { account }, fetch)
        try {
            db.semesterDao().insertSemesters(listOf(SemesterEntity(4, 1, "示例", "2025-2026", "第二学期", "12", "2024", 3)))
            db.gradeDao().insertGrades(listOf(g))
            val gate = CompletableDeferred<Unit>()
            val online = record { requests++; gate.await(); GradeDetail().apply { usualScore = "95" } }
            val a = async(start = CoroutineStart.UNDISPATCHED) { online.refresh() }
            val b = async(start = CoroutineStart.UNDISPATCHED) { online.refresh() }
            gate.complete(Unit)
            assertEquals(a.await(), b.await())
            assertEquals(1, requests)
            GradeDetails.clear()
            db.close()
            db = open()
            val offline = record()
            assertTrue(offline.valid())
            assertTrue(runCatching { offline.refresh() }.isFailure)
            assertEquals("95", GradeDetails.decode(offline.cached()!!.payload).usualScore)
            assertNull(record(g.copy(score = "91")).cached())
            assertTrue(runCatching { record { GradeDetail() }.refresh() }.isFailure)
            assertNotNull(offline.cached())
            val switching = record { account = "bob"; GradeDetail().apply { usualScore = "77" } }
            assertTrue(runCatching { switching.refresh() }.isFailure)
            assertNull(offline.cached())
            assertNull(record().cached())
            account = "alice"
            db.gradeDao().insertGrades(listOf(g.copy(examNature = "补考")))
            assertFalse(record().valid())
        } finally {
            GradeDetails.clear()
            db.close()
            ctx.deleteDatabase(name)
        }
    }
}
