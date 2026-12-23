package com.cherry.wakeupschedule.service

import com.cherry.wakeupschedule.model.GradeEntity
import org.junit.Assert.*
import org.junit.Test

class GradeChangesTest {
    private val a = GradeEntity(semesterId = 2, courseName = "数学", classId = "a", score = "80")
    private val b = a.copy(examNature = "补考")
    @Test fun baselineAndChanges() {
        assertEquals("", GradeChanges.merge(emptyList(), listOf(a), false).single().change)
        assertEquals("新增", GradeChanges.merge(emptyList(), listOf(a), true).single().change)
        val updated = listOf(a.copy(score = "85"), b)
        val changes = GradeChanges.merge(listOf(a), updated, true)
        assertEquals(listOf("已变更", "新增"), changes.map { it.change })
        assertEquals(changes, GradeChanges.merge(changes, updated, true))
        assertEquals(updated, GradeChanges.merge(updated, updated, true))
        val invalid = listOf(a.copy(scoreVoided = "是"))
        assertEquals("已作废", GradeChanges.merge(listOf(a), invalid, true).single().change)
        assertEquals("已恢复", GradeChanges.merge(invalid, listOf(a), true).single().change)
    }

    @Test(expected = IllegalStateException::class)
    fun partialResponse() {
        GradeChanges.merge(listOf(a,b), listOf(a), true)
    }

    @Test fun studentIdChangesEverySyncIsNotIdentity() {
        val old = listOf(a.copy(studentId = "old-token"))
        val incoming = listOf(a.copy(studentId = "new-token"))
        assertEquals(listOf(""), GradeChanges.merge(old, incoming, true).map { it.change })
        val added = GradeChanges.merge(old, incoming + b.copy(studentId = "new-token"), true)
        assertEquals(listOf("", "新增"), added.map { it.change })
    }
}
