package com.example.data.remote

import androidx.annotation.Keep
import com.example.ui.theme.AuraThemeOption
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudUserSettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userName: String = "Kes",
    val themeOption: String = AuraThemeOption.COSMIC_OBSIDIAN.name,
    val ttsEnabled: Boolean = true,
    val speechRate: Double = 1.02,
    val speechPitch: Double = 1.08,
    val forceOfflineMode: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedThemeOption(): AuraThemeOption =
        enumValues<AuraThemeOption>().firstOrNull { it.name == themeOption }
            ?: AuraThemeOption.COSMIC_OBSIDIAN
}

@Keep
@IgnoreExtraProperties
data class CloudChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val text: String = "",
    val fromAura: Boolean = false,
    val errorFlag: Boolean = false,
    val offlineFallback: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudReminder(
    @DocumentId val id: String = "",
    val userId: String = "",
    val task: String = "",
    val dueAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)
