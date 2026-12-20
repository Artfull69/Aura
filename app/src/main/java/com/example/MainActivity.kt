package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.AuraAiRepository
import com.example.ai.VertexAiCompanionRepository
import com.example.ai.configureAppCheck
import com.example.auth.AuthScreen
import com.example.auth.authStateFlow
import com.example.auth.signOutUser
import com.example.data.local.AuraPreferences
import com.example.data.local.ConversationHistoryRepository
import com.example.data.local.LocalReminderRepository
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.AuraFirestoreRepository
import com.example.ui.AuraScreen
import com.example.ui.AuraViewModel
import com.example.ui.theme.AuraTheme
import com.example.voice.AuraVoiceService
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            AuraAppRoot()
        }
    }
}

@Composable
private fun AuraAppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val localPrefsRepo = remember(context) { UserPreferencesRepository(context.applicationContext) }
    val localPrefs by localPrefsRepo.preferences.collectAsStateWithLifecycle(initialValue = AuraPreferences())

    val currentUser by Firebase.auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    val user = currentUser
    if (user == null) {
        AuraTheme(themeOption = localPrefs.themeOption) {
            AuthScreen(onAuthSuccess = {})
        }
    } else {
        val uid = user.uid
        key(uid) {
            val auraViewModel: AuraViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        AuraViewModel(
                            appContext = app,
                            firestoreRepo = AuraFirestoreRepository(db),
                            localHistoryRepo = ConversationHistoryRepository(app),
                            localReminderRepo = LocalReminderRepository(app),
                            prefsRepo = UserPreferencesRepository(app),
                            aiRepo = AuraAiRepository(
                                context = app,
                                vertexAiRepo = VertexAiCompanionRepository()
                            ),
                            voiceService = AuraVoiceService(app),
                            currentUserId = uid,
                            userEmail = user.email,
                            defaultDisplayName = user.displayName
                        )
                    }
                }
            )
            val state by auraViewModel.uiState.collectAsStateWithLifecycle()
            AuraTheme(themeOption = state.preferences.themeOption) {
                AuraScreen(
                    viewModel = auraViewModel,
                    onSignOut = {
                        signOutUser(
                            credentialManager = credentialManager,
                            scope = scope
                        )
                    }
                )
            }
        }
    }
}
