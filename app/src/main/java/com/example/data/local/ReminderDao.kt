package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderDao {

    @Query(
        """
        SELECT * FROM reminders
        WHERE userId = :userId AND isActive = 1
        ORDER BY dueAtMillis ASC, localId ASC
        """
    )
    fun observeActiveReminders(userId: String): Flow<List<ReminderEntity>>

    @Query(
        """
        SELECT * FROM reminders
        WHERE userId = :userId
        ORDER BY isActive DESC, dueAtMillis ASC, localId ASC
        """
    )
    fun observeAllReminders(userId: String): Flow<List<ReminderEntity>>

    @Query(
        """
        SELECT * FROM reminders
        WHERE userId = :userId AND isActive = 1
        ORDER BY dueAtMillis ASC, localId ASC
        """
    )
    suspend fun getActiveReminders(userId: String): List<ReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReminder(reminder: ReminderEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminders(reminders: List<ReminderEntity>)

    @Query(
        """
        UPDATE reminders
        SET dueAtMillis = :newDueAtMillis, isActive = 1
        WHERE userId = :userId AND localId = :localId
        """
    )
    suspend fun updateDueTimeByLocalId(userId: String, localId: Long, newDueAtMillis: Long)

    @Query(
        """
        UPDATE reminders
        SET isActive = 0
        WHERE userId = :userId AND localId = :localId
        """
    )
    suspend fun deactivateByLocalId(userId: String, localId: Long)

    @Query("DELETE FROM reminders WHERE userId = :userId AND localId = :localId")
    suspend fun deleteByLocalId(userId: String, localId: Long)

    @Query("DELETE FROM reminders WHERE userId = :userId AND remoteId = :remoteId")
    suspend fun deleteByRemoteId(userId: String, remoteId: String)

    @Query("DELETE FROM reminders WHERE userId = :userId AND remoteId IS NOT NULL")
    suspend fun deleteSyncedReminders(userId: String)

    @Query(
        """
        DELETE FROM reminders
        WHERE userId = :userId AND remoteId IS NULL AND task = :task AND dueAtMillis = :dueAtMillis
        """
    )
    suspend fun deletePendingMatch(userId: String, task: String, dueAtMillis: Long)

    @Query("DELETE FROM reminders WHERE userId = :userId")
    suspend fun clearReminders(userId: String)

    @Transaction
    suspend fun reconcileCloudReminders(userId: String, syncedReminders: List<ReminderEntity>) {
        deleteSyncedReminders(userId)
        if (syncedReminders.isNotEmpty()) {
            syncedReminders.forEach { item ->
                deletePendingMatch(userId = userId, task = item.task, dueAtMillis = item.dueAtMillis)
            }
            upsertReminders(syncedReminders)
        }
    }
}
