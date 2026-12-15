package com.tuzhistudio.vox.ai

import com.tuzhistudio.vox.data.local.ProviderFormat

data class ProviderPreset(
    val id: String,
    val displayName: String,
    val format: ProviderFormat,
    val defaultBaseUrl: String,
    val suggestedModels: List<String>,
    val requiresApiKey: Boolean = true,
    val hint: String
)

object ProviderPresets {
    val all = listOf(
        ProviderPreset(
            id = "openai",
            displayName = "OpenAI",
            format = ProviderFormat.OPENAI_COMPATIBLE,
            defaultBaseUrl = "https://api.openai.com/v1",
            suggestedModels = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini"),
            hint = "Uses OpenAI Chat Completions API"
        ),
        ProviderPreset(
            id = "gemini",
            displayName = "Google Gemini",
            format = ProviderFormat.GEMINI,
            defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
            suggestedModels = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash"),
            hint = "Uses Google AI Studio Gemini REST API"
        ),
        ProviderPreset(
            id = "groq",
            displayName = "Groq",
            format = ProviderFormat.OPENAI_COMPATIBLE,
            defaultBaseUrl = "https://api.groq.com/openai/v1",
            suggestedModels = listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant", "qwen-qwq-32b"),
            hint = "Ultra-fast inference via OpenAI-compatible API"
        ),
        ProviderPreset(
            id = "anthropic",
            displayName = "Anthropic Claude",
            format = ProviderFormat.ANTHROPIC,
            defaultBaseUrl = "https://api.anthropic.com/v1",
            suggestedModels = listOf("claude-3-5-haiku-latest", "claude-3-7-sonnet-latest"),
            hint = "Uses Anthropic Messages API"
        ),
        ProviderPreset(
            id = "openrouter",
            displayName = "OpenRouter",
            format = ProviderFormat.OPENAI_COMPATIBLE,
            defaultBaseUrl = "https://openrouter.ai/api/v1",
            suggestedModels = listOf("openai/gpt-4o-mini", "google/gemini-2.5-flash", "meta-llama/llama-3.3-70b-instruct"),
            hint = "Access 100+ models with one API key"
        ),
        ProviderPreset(
            id = "ollama",
            displayName = "Ollama / Local",
            format = ProviderFormat.OPENAI_COMPATIBLE,
            defaultBaseUrl = "http://10.0.2.2:11434/v1",
            suggestedModels = listOf("llama3.2", "qwen2.5:7b", "mistral"),
            requiresApiKey = false,
            hint = "Local or LAN OpenAI-compatible server"
        ),
        ProviderPreset(
            id = "custom",
            displayName = "Custom Endpoint",
            format = ProviderFormat.OPENAI_COMPATIBLE,
            defaultBaseUrl = "https://",
            suggestedModels = listOf("gpt-4o-mini"),
            requiresApiKey = true,
            hint = "Any custom OpenAI, Gemini, or Anthropic endpoint"
        )
    )
}

enum class AiIntentType {
    COMMAND,
    IGNORE_CONVERSATION,
    CLARIFY
}

data class AiActionStep(
    val type: String,
    val target: String = "",
    val value: String = "",
    val strokes: List<List<Pair<Float, Float>>> = emptyList()
)

data class AiDecision(
    val intent: AiIntentType,
    val reason: String,
    val spokenReply: String,
    val isTaskComplete: Boolean = true,
    val actions: List<AiActionStep> = emptyList()
)

data class DeviceUiContext(
    val foregroundPackage: String?,
    val foregroundAppProtected: Boolean,
    val screenSummary: String,
    val allowedAppsList: List<Pair<String, String>>,
    val disabledAppNames: List<String>,
    val completedStepsSoFar: List<String> = emptyList()
)
