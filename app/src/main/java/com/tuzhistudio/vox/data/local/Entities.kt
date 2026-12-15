package com.tuzhistudio.vox.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class ProviderFormat(val label: String) {
    OPENAI_COMPATIBLE("OpenAI-Compatible"),
    GEMINI("Google Gemini API"),
    ANTHROPIC("Anthropic Claude API");

    companion object {
        fun fromString(value: String): ProviderFormat {
            return entries.firstOrNull { it.name == value } ?: OPENAI_COMPATIBLE
        }
    }
}

enum class CommandOutcome {
    EXECUTED,
    IGNORED_CONVERSATION,
    BLOCKED_APP,
    CLARIFICATION,
    CANCELLED,
    ERROR;

    companion object {
        fun fromString(value: String): CommandOutcome {
            return entries.firstOrNull { it.name == value } ?: EXECUTED
        }
    }
}

@Entity(tableName = "ai_providers")
data class AiProviderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val format: String,
    val baseUrl: String,
    val encryptedApiKey: String,
    val modelId: String,
    val isActive: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "disabled_apps")
data class DisabledAppEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val disabledAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "command_logs")
data class CommandLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val transcript: String,
    val outcome: String,
    val summary: String,
    val actionsDetail: String,
    val providerLabel: String
)
