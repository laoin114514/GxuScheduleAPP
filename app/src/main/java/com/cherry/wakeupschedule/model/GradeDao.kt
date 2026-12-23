package com.cherry.wakeupschedule.model

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface GradeDao {
    @Query("SELECT * FROM grade_sync")
    suspend fun syncs(): List<GradeSync>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSync(sync: GradeSync)

    @Query("DELETE FROM grade_sync")
    suspend fun clearSyncs()

    @Query("UPDATE grades SET unread_change='' WHERE id=:id AND updated_at=:updatedAt")
    suspend fun markRead(id: Long, updatedAt: Long)


    @Query("SELECT * FROM grade_details WHERE recordKey = :key")
    suspend fun detail(key: String): GradeDetailEntity?

    @Query("SELECT * FROM grade_details WHERE semesterId IN (:semesterIds)")
    suspend fun detailsForTerms(semesterIds: List<Long>): List<GradeDetailEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveDetail(detail: GradeDetailEntity)

    @Query("DELETE FROM grade_details")
    suspend fun clearDetails()


    @Query("SELECT * FROM grades ORDER BY id")
    fun getAllGradesFlow(): Flow<List<GradeEntity>>

    @Query("SELECT * FROM grades ORDER BY id")
    suspend fun getAllGrades(): List<GradeEntity>

    @Query("SELECT * FROM grades WHERE semester_id = :semesterId ORDER BY id")
    suspend fun getGradesBySemesterId(semesterId: Long): List<GradeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGrades(grades: List<GradeEntity>)

    @Query("DELETE FROM grades WHERE semester_id = :semesterId")
    suspend fun deleteGradesBySemesterId(semesterId: Long)

    @Query("DELETE FROM grades")
    suspend fun deleteAllGrades()

    @Query("SELECT COUNT(*) FROM grades")
    suspend fun getGradeCount(): Int
}
