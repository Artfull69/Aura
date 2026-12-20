package com.example.data.local

import android.content.Context
import com.example.data.remote.CloudReminder
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Date

/**
 * Room-backed repository for storing and managing active user reminders locally on device.
 */
class LocalReminderRepository(private val dao: ReminderDao) {

    constructor(context: Context) : this(
        AuraLocalDatabase.getInstance(context).reminderDao()
    )

    fun observeActiveReminders(userId: String): Flow<List<CloudReminder>> =
        dao.observeActiveReminders(userId).map { entities ->
            entities.map { it.toDomainReminder() }
        }

    suspend fun getActiveReminders(userId: String): List<CloudReminder> =
        dao.getActiveReminders(userId).map { it.toDomainReminder() }

    suspend fun saveReminder(
        userId: String,
        task: String,
        dueAtMillis: Long,
        remoteId: String? = null,
        createdAtMillis: Long = System.currentTimeMillis()
    ): Long {
        val cleanTask = task.trim().take(300).ifEmpty { "Check in with Aura" }
        require(dueAtMillis > 0L) { "Reminder due time must be positive." }

        return dao.insertReminder(
            ReminderEntity(
                remoteId = remoteId?.takeIf { it.isNotBlank() },
                userId = userId,
                task = cleanTask,
                dueAtMillis = dueAtMillis,
                isActive = true,
                createdAtMillis = createdAtMillis
            )
        )
    }

    suspend fun snoozeReminder(userId: String, reminderId: String, newDueAtMillis: Long) {
        val localId = parseLocalId(reminderId)
        if (localId != null) {
            dao.updateDueTimeByLocalId(userId, localId, newDueAtMillis)
        } else {
            // Re-insert or delete remote row; when cloud recreates, reconciliation syncs the new remoteId
            dao.deleteByRemoteId(userId, reminderId)
        }
    }

    suspend fun deleteReminder(userId: String, reminderId: String) {
        val localId = parseLocalId(reminderId)
        if (localId != null) {
            dao.deleteByLocalId(userId, localId)
        } else {
            dao.deleteByRemoteId(userId, reminderId)
        }
    }

    suspend fun syncFromCloudSnapshot(userId: String, cloudReminders: List<CloudReminder>) {
        val entities = cloudReminders
            .filter { it.id.isNotBlank() && it.task.isNotBlank() && it.dueAtMillis > 0L }
            .map { reminder ->
                val createdMs = reminder.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                ReminderEntity(
                    remoteId = reminder.id,
                    userId = userId,
                    task = reminder.task.trim(),
                    dueAtMillis = reminder.dueAtMillis,
                    isActive = true,
                    createdAtMillis = createdMs
                )
            }
        dao.reconcileCloudReminders(userId = userId, syncedReminders = entities)
    }

    private fun parseLocalId(reminderId: String): Long? {
        if (!reminderId.startsWith(LOCAL_ID_PREFIX)) return null
        return reminderId.removePrefix(LOCAL_ID_PREFIX).toLongOrNull()
    }

    private fun ReminderEntity.toDomainReminder(): CloudReminder {
        val stableId = remoteId ?: "$LOCAL_ID_PREFIX$localId"
        return CloudReminder(
            id = stableId,
            userId = userId,
            task = task,
            dueAtMillis = dueAtMillis,
            createdAt = Timestamp(Date(createdAtMillis))
        )
    }

    companion object {
        const val LOCAL_ID_PREFIX = "local_"
    }
}
