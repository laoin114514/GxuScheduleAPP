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
        assertFalse(GradeDetails.fresh(entry, 99))
        assertTrue(GradeDetails.fresh(entry, 100))
        assertTrue(GradeDetails.fresh(entry, 86400099))
        assertFalse(GradeDetails.fresh(entry, 86400100))
        assertFalse(GradeDetails.fresh(entry, 86400101))
    }

    @Test fun batchShareRejectsOtherAccountsStaleAndAmbiguousDetails() {
        val entry = GradeDetailEntity(GradeDetails.key("alice", grade), 4, GradeDetails.fingerprint(grade),
            GradeDetails.encode(GradeDetail().apply { usualScore = "95" }), 100)
        fun match(vararg grades: GradeEntity) = GradeDetails.matchCached("alice", grades.toList(), listOf(entry))
        assertEquals("95", match(grade)[grade]?.usualScore)
        assertTrue(match(grade.copy(score = "70")).isEmpty())
        assertTrue(match(grade, grade.copy(examNature = "补考")).isEmpty())
        assertTrue(GradeDetails.matchCached("bob", listOf(grade), listOf(entry)).isEmpty())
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
