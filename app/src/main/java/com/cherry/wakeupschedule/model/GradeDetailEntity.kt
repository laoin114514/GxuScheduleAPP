package com.cherry.wakeupschedule.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// 成绩刷新会删旧再插新，因此只关联稳定的学期，不引用 grades.id。
@Entity(
    tableName = "grade_details",
    foreignKeys = [ForeignKey(entity = SemesterEntity::class, parentColumns = ["id"],
        childColumns = ["semesterId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("semesterId")]
)
data class GradeDetailEntity(
    @PrimaryKey val recordKey: String,
    val semesterId: Long,
    val fingerprint: String,
    val payload: String,
    val fetchedAt: Long
)
