package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.CloudReminder
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Date

@RunWith(RobolectricTestRunner::class)
class LocalReminderRepositoryTest {

    private lateinit var database: AuraLocalDatabase
    private lateinit var repository: LocalReminderRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AuraLocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = LocalReminderRepository(database.reminderDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `saveReminder and observeActiveReminders sort by due time and isolate users`() = runTest {
        repository.saveReminder(userId = "u1", task = "Later task", dueAtMillis = 5_000L)
        repository.saveReminder(userId = "u1", task = "Sooner task", dueAtMillis = 2_000L)
        repository.saveReminder(userId = "u2", task = "Other user task", dueAtMillis = 1_000L)

        val u1Reminders = repository.observeActiveReminders("u1").first()
        val u2Reminders = repository.observeActiveReminders("u2").first()

        assertEquals(listOf("Sooner task", "Later task"), u1Reminders.map { it.task })
        assertEquals(listOf("Other user task"), u2Reminders.map { it.task })
    }

    @Test
    fun `snoozeReminder updates due time and deleteReminder removes reminder`() = runTest {
        val rowId = repository.saveReminder(userId = "u1", task = "Stretch", dueAtMillis = 10_000L)
        val reminderId = "${LocalReminderRepository.LOCAL_ID_PREFIX}$rowId"

        repository.snoozeReminder(userId = "u1", reminderId = reminderId, newDueAtMillis = 25_000L)
        val afterSnooze = repository.getActiveReminders("u1")
        assertEquals(1, afterSnooze.size)
        assertEquals(25_000L, afterSnooze.first().dueAtMillis)

        repository.deleteReminder(userId = "u1", reminderId = reminderId)
        assertTrue(repository.getActiveReminders("u1").isEmpty())
    }

    @Test
    fun `syncFromCloudSnapshot reconciles pending local reminders without duplicating`() = runTest {
        repository.saveReminder(userId = "u1", task = "Call Alex", dueAtMillis = 2_000L)
        repository.saveReminder(userId = "u1", task = "Offline task", dueAtMillis = 4_000L)

        val cloud = listOf(
            CloudReminder(
                id = "rem_cloud_1",
                userId = "u1",
                task = "Call Alex",
                dueAtMillis = 2_000L,
                createdAt = Timestamp(Date(1_000L))
            ),
            CloudReminder(
                id = "rem_cloud_2",
                userId = "u1",
                task = "Check emails",
                dueAtMillis = 3_000L,
                createdAt = Timestamp(Date(1_500L))
            )
        )

        repository.syncFromCloudSnapshot("u1", cloud)

        val merged = repository.observeActiveReminders("u1").first()
        assertEquals(listOf("Call Alex", "Check emails", "Offline task"), merged.map { it.task })
        assertEquals(1, merged.count { it.task == "Call Alex" })
    }
}
