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
    val voiceLocale: String = "en-IN",
    val aiMemory: String = ""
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
        val AI_MEMORY = stringPreferencesKey("ai_memory")
    }

    val preferencesFlow: Flow<AssistantPreferences> = context.voxPilotPrefs.data.map { prefs ->
        AssistantPreferences(
            smartConversationFilter = prefs[Keys.SMART_FILTER] ?: true,
            requireWakeWord = prefs[Keys.REQUIRE_WAKE_WORD] ?: false,
            wakeWord = prefs[Keys.WAKE_WORD] ?: "Vox",
            confirmBeforeAction = prefs[Keys.CONFIRM_BEFORE_ACTION] ?: false,
            speakResponses = prefs[Keys.SPEAK_RESPONSES] ?: false,
            continuousHandsFree = prefs[Keys.CONTINUOUS_HANDS_FREE] ?: false,
            voiceLocale = prefs[Keys.VOICE_LOCALE] ?: "en-IN",
            aiMemory = prefs[Keys.AI_MEMORY].orEmpty()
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

    suspend fun appendAiMemory(entry: String) {
        val clean = entry.trim().replace('\n', ' ').take(500)
        if (clean.isEmpty()) return
        context.voxPilotPrefs.edit { prefs ->
            val lines = buildList {
                addAll(prefs[Keys.AI_MEMORY].orEmpty().lineSequence().filter { it.isNotBlank() }.toList())
                add(clean)
            }
            prefs[Keys.AI_MEMORY] = lines.takeLast(60).joinToString("\n").takeLast(9000)
        }
    }

    suspend fun clearAiMemory() {
        context.voxPilotPrefs.edit { it.remove(Keys.AI_MEMORY) }
    }
}
