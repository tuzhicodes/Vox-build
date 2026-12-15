package com.tuzhistudio.vox.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.voxPilotPrefs: DataStore<Preferences> by preferencesDataStore(name = "voxpilot_settings")

@Immutable
data class AssistantPreferences(
    val smartConversationFilter: Boolean = true,
    val requireWakeWord: Boolean = false,
    val wakeWord: String = "Vox",
    val confirmBeforeAction: Boolean = false,
    val speakResponses: Boolean = false,
    val continuousHandsFree: Boolean = false,
    val voiceLocale: String = "en-IN"
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val SMART_FILTER = booleanPreferencesKey("smart_conversation_filter")
        val REQUIRE_WAKE_WORD = booleanPreferencesKey("require_wake_word")
        val WAKE_WORD = stringPreferencesKey("wake_word")
        val CONFIRM_BEFORE_ACTION = booleanPreferencesKey("confirm_before_action")
        val SPEAK_RESPONSES = booleanPreferencesKey("speak_responses")
        val CONTINUOUS_HANDS_FREE = booleanPreferencesKey("continuous_hands_free")
        val VOICE_LOCALE = stringPreferencesKey("voice_locale")
    }

    val preferencesFlow: Flow<AssistantPreferences> = context.voxPilotPrefs.data.map { prefs ->
        AssistantPreferences(
            smartConversationFilter = prefs[Keys.SMART_FILTER] ?: true,
            requireWakeWord = prefs[Keys.REQUIRE_WAKE_WORD] ?: false,
            wakeWord = prefs[Keys.WAKE_WORD] ?: "Vox",
            confirmBeforeAction = prefs[Keys.CONFIRM_BEFORE_ACTION] ?: false,
            speakResponses = prefs[Keys.SPEAK_RESPONSES] ?: false,
            continuousHandsFree = prefs[Keys.CONTINUOUS_HANDS_FREE] ?: false,
            voiceLocale = prefs[Keys.VOICE_LOCALE] ?: "en-IN"
        )
    }

    suspend fun setSmartConversationFilter(enabled: Boolean) {
        context.voxPilotPrefs.edit { it[Keys.SMART_FILTER] = enabled }
    }

    suspend fun setRequireWakeWord(enabled: Boolean) {
        context.voxPilotPrefs.edit { it[Keys.REQUIRE_WAKE_WORD] = enabled }
    }

    suspend fun setWakeWord(word: String) {
        val cleaned = word.trim().ifEmpty { "Vox" }
        context.voxPilotPrefs.edit { it[Keys.WAKE_WORD] = cleaned }
    }

    suspend fun setConfirmBeforeAction(enabled: Boolean) {
        context.voxPilotPrefs.edit { it[Keys.CONFIRM_BEFORE_ACTION] = enabled }
    }

    suspend fun setSpeakResponses(enabled: Boolean) {
        context.voxPilotPrefs.edit { it[Keys.SPEAK_RESPONSES] = enabled }
    }

    suspend fun setContinuousHandsFree(enabled: Boolean) {
        context.voxPilotPrefs.edit { it[Keys.CONTINUOUS_HANDS_FREE] = enabled }
    }

    suspend fun setVoiceLocale(locale: String) {
        context.voxPilotPrefs.edit { it[Keys.VOICE_LOCALE] = locale }
    }
}
