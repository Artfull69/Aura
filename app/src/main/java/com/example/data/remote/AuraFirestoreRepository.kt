package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.local.AuraPreferences
import com.example.ui.theme.AuraThemeOption
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class AuraFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun validateOwnership(expectedUserId: String): String {
        val uid = requireUserId()
        check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user access." }
        return uid
    }

    fun observeUserSettings(userId: String): Flow<CloudUserSettings?> = flow {
        val uid = validateOwnership(userId)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            CloudUserSettings::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    logStreamError(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    fun observeMessages(userId: String): Flow<List<CloudChatMessage>> = flow {
        val uid = validateOwnership(userId)
        val path = "users/$uid/messages"
        emitAll(
            db.collection("users").document(uid).collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeReminders(userId: String): Flow<List<CloudReminder>> = flow {
        val uid = validateOwnership(userId)
        val path = "users/$uid/reminders"
        emitAll(
            db.collection("users").document(uid).collection("reminders")
                .orderBy("dueAtMillis", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudReminder::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun ensureUserSettings(userId: String, defaults: AuraPreferences): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = validateOwnership(userId)
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                val safeName = defaults.userName.trim().take(40).ifEmpty { "Kes" }
                val payload = mapOf(
                    "userId" to uid,
                    "userName" to safeName,
                    "themeOption" to defaults.themeOption.name,
                    "ttsEnabled" to defaults.ttsEnabled,
                    "speechRate" to defaults.speechRate.toDouble().coerceIn(0.6, 1.6),
                    "speechPitch" to defaults.speechPitch.toDouble().coerceIn(0.6, 1.5),
                    "forceOfflineMode" to defaults.forceOfflineMode,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateUserSettings(
        userId: String,
        userName: String,
        themeOption: AuraThemeOption,
        ttsEnabled: Boolean,
        speechRate: Float,
        speechPitch: Float,
        forceOfflineMode: Boolean
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = validateOwnership(userId)
            val safeName = userName.trim().take(40).ifEmpty { "Kes" }
            val safeRate = speechRate.toDouble().coerceIn(0.6, 1.6)
            val safePitch = speechPitch.toDouble().coerceIn(0.6, 1.5)
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "userName" to safeName,
                        "themeOption" to themeOption.name,
                        "ttsEnabled" to ttsEnabled,
                        "speechRate" to safeRate,
                        "speechPitch" to safePitch,
                        "forceOfflineMode" to forceOfflineMode,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "userName" to safeName,
                        "themeOption" to themeOption.name,
                        "ttsEnabled" to ttsEnabled,
                        "speechRate" to safeRate,
                        "speechPitch" to safePitch,
                        "forceOfflineMode" to forceOfflineMode,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addMessage(
        userId: String,
        text: String,
        fromAura: Boolean,
        errorFlag: Boolean = false,
        offlineFallback: Boolean = false
    ): Result<Unit> {
        var docPath = "users/$userId/messages"
        return try {
            val uid = validateOwnership(userId)
            val cleanText = text.trim().take(8000)
            require(cleanText.isNotEmpty()) { "Message text cannot be empty." }

            val docRef = db.collection("users").document(uid).collection("messages").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "text" to cleanText,
                "fromAura" to fromAura,
                "errorFlag" to errorFlag,
                "offlineFallback" to offlineFallback,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearMessages(userId: String): Result<Unit> {
        val path = "users/$userId/messages"
        return try {
            val uid = validateOwnership(userId)
            val snapshot = db.collection("users").document(uid).collection("messages").get().await()
            val docs = snapshot.documents
            for (chunk in docs.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addReminder(
        userId: String,
        task: String,
        dueAtMillis: Long
    ): Result<String> {
        var docPath = "users/$userId/reminders"
        return try {
            val uid = validateOwnership(userId)
            val cleanTask = task.trim().take(300).ifEmpty { "Check in with Aura" }
            require(dueAtMillis > 0L) { "Reminder due timestamp must be positive." }

            val docRef = db.collection("users").document(uid).collection("reminders").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "task" to cleanTask,
                "dueAtMillis" to dueAtMillis,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteReminder(userId: String, reminderId: String): Result<Unit> {
        val path = "users/$userId/reminders/$reminderId"
        return try {
            val uid = validateOwnership(userId)
            require(reminderId.isNotBlank()) { "Reminder ID must not be blank." }
            db.collection("users").document(uid).collection("reminders")
                .document(reminderId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun logStreamError(
        error: Throwable,
        operationType: OperationType,
        path: String,
        uid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }
}
