package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "gym_companion_prefs")

data class AiPrivacyPreferences(
    val cloudAiEnabled: Boolean = true,
    val aiConsentAccepted: Boolean = false,
    val freeTierPrivacyMode: Boolean = true
)

class ThemePreferences(private val context: Context) {
    private val themeKey = stringPreferencesKey("theme_mode")
    private val cloudAiEnabledKey = booleanPreferencesKey("cloud_ai_enabled")
    private val aiConsentAcceptedKey = booleanPreferencesKey("ai_consent_accepted")
    private val freeTierPrivacyModeKey = booleanPreferencesKey("free_tier_privacy_mode")

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        when (prefs[themeKey]) {
            ThemeMode.LIGHT.name -> ThemeMode.LIGHT
            ThemeMode.SYSTEM.name -> ThemeMode.SYSTEM
            else -> ThemeMode.DARK
        }
    }

    val aiPrivacyPreferences: Flow<AiPrivacyPreferences> = context.dataStore.data.map { prefs ->
        AiPrivacyPreferences(
            cloudAiEnabled = prefs[cloudAiEnabledKey] ?: true,
            aiConsentAccepted = prefs[aiConsentAcceptedKey] ?: false,
            // Enforced true by default for free-tier Spark usage
            freeTierPrivacyMode = prefs[freeTierPrivacyModeKey] ?: true
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { prefs ->
            prefs[themeKey] = mode.name
        }
    }

    suspend fun setCloudAiEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[cloudAiEnabledKey] = enabled
        }
    }

    suspend fun setAiConsentAccepted(accepted: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[aiConsentAcceptedKey] = accepted
        }
    }
}
