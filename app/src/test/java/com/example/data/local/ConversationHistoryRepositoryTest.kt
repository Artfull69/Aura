package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.CloudChatMessage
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
class ConversationHistoryRepositoryTest {

    private lateinit var database: AuraLocalDatabase
    private lateinit var repository: ConversationHistoryRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AuraLocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ConversationHistoryRepository(database.conversationDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `saveMessage and observeConversationHistory persist chronologically per user`() = runTest {
        repository.saveMessage(
            userId = "user_a",
            text = "Hey Aura",
            fromAura = false,
            createdAtMillis = 1_000L
        )
        repository.saveMessage(
            userId = "user_a",
            text = "Hey Kes! Ready to build?",
            fromAura = true,
            createdAtMillis = 2_000L
        )
        repository.saveMessage(
            userId = "user_b",
            text = "Private message",
            fromAura = false,
            createdAtMillis = 1_500L
        )

        val userAHistory = repository.observeConversationHistory("user_a").first()
        val userBHistory = repository.observeConversationHistory("user_b").first()

        assertEquals(listOf("Hey Aura", "Hey Kes! Ready to build?"), userAHistory.map { it.text })
        assertEquals(listOf(false, true), userAHistory.map { it.fromAura })
        assertEquals(listOf("Private message"), userBHistory.map { it.text })
    }

    @Test
    fun `getResumableHistory returns latest turns in chronological order`() = runTest {
        for (i in 1..6) {
            repository.saveMessage(
                userId = "user_a",
                text = "Turn $i",
                fromAura = i % 2 == 0,
                createdAtMillis = i * 1_000L
            )
        }

        val resumed = repository.getResumableHistory(userId = "user_a", limit = 3)
        assertEquals(listOf("Turn 4", "Turn 5", "Turn 6"), resumed.map { it.text })
    }

    @Test
    fun `syncFromCloudSnapshot reconciles local pending messages without duplicating them`() = runTest {
        repository.saveMessage(
            userId = "user_a",
            text = "Morning check-in",
            fromAura = false,
            createdAtMillis = 1_000L
        )
        repository.saveMessage(
            userId = "user_a",
            text = "Offline unsynced note",
            fromAura = false,
            offlineFallback = false,
            createdAtMillis = 3_000L
        )

        val cloudSnapshot = listOf(
            CloudChatMessage(
                id = "doc_1",
                userId = "user_a",
                text = "Morning check-in",
                fromAura = false,
                createdAt = Timestamp(Date(1_000L))
            ),
            CloudChatMessage(
                id = "doc_2",
                userId = "user_a",
                text = "Good morning!",
                fromAura = true,
                createdAt = Timestamp(Date(2_000L))
            )
        )

        repository.syncFromCloudSnapshot("user_a", cloudSnapshot)

        val merged = repository.observeConversationHistory("user_a").first()
        assertEquals(
            listOf("Morning check-in", "Good morning!", "Offline unsynced note"),
            merged.map { it.text }
        )
        assertEquals(1, merged.count { it.text == "Morning check-in" })
    }

    @Test
    fun `clearConversationHistory deletes only target user history`() = runTest {
        repository.saveMessage(userId = "user_a", text = "Hello A", fromAura = false)
        repository.saveMessage(userId = "user_b", text = "Hello B", fromAura = false)

        repository.clearConversationHistory("user_a")

        assertTrue(repository.observeConversationHistory("user_a").first().isEmpty())
        assertEquals(1, repository.observeConversationHistory("user_b").first().size)
    }
}
