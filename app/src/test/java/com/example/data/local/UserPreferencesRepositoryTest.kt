package com.example.data.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ui.theme.AuraAvatarOption
import com.example.ui.theme.AuraThemeOption
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UserPreferencesRepositoryTest {

    @Test
    fun `persists and restores theme palette and avatar character in DataStore`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserPreferencesRepository(context)

        repo.setTheme(AuraThemeOption.AURORA_EMERALD)
        repo.setAvatar(AuraAvatarOption.FEMALE)

        val stored = repo.preferences.first()
        assertEquals(AuraThemeOption.AURORA_EMERALD, stored.themeOption)
        assertEquals(AuraAvatarOption.FEMALE, stored.avatarOption)

        repo.setTheme(AuraThemeOption.SUNSET_EMBER)
        repo.setAvatar(AuraAvatarOption.MALE)

        val updated = repo.preferences.first()
        assertEquals(AuraThemeOption.SUNSET_EMBER, updated.themeOption)
        assertEquals(AuraAvatarOption.MALE, updated.avatarOption)
    }
}
