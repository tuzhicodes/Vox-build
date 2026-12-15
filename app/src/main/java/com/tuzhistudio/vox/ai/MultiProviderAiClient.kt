package com.tuzhistudio.vox.ai

import com.tuzhistudio.vox.data.local.ProviderFormat
import com.tuzhistudio.vox.data.repository.AiProviderConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.util.concurrent.TimeUnit

class MultiProviderAiClient {

    private val client = OkHttpClient.Builder()
        .connectionPool(okhttp3.ConnectionPool(5, 3, TimeUnit.MINUTES))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun evaluateCommand(
        config: AiProviderConfig,
        userText: String,
        systemPrompt: String
    ): Result<AiDecision> = withContext(Dispatchers.IO) {
        try {
            validateConfig(config)
            val rawResponse = when (config.format) {
                ProviderFormat.OPENAI_COMPATIBLE -> callOpenAiCompatible(config, systemPrompt, userText)
                ProviderFormat.GEMINI -> callGemini(config, systemPrompt, userText)
                ProviderFormat.ANTHROPIC -> callAnthropic(config, systemPrompt, userText)
            }
            Result.success(parseDecision(rawResponse))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testConnection(config: AiProviderConfig): Result<String> = withContext(Dispatchers.IO) {
        try {
            validateConfig(config)
            val reply = when (config.format) {
                ProviderFormat.OPENAI_COMPATIBLE -> callOpenAiCompatible(
                    config,
                    "Reply with exactly: VoxPilot connection verified.",
                    "ping"
                )
                ProviderFormat.GEMINI -> callGemini(
                    config,
                    "Reply with exactly: VoxPilot connection verified.",
                    "ping"
                )
                ProviderFormat.ANTHROPIC -> callAnthropic(
                    config,
                    "Reply with exactly: VoxPilot connection verified.",
                    "ping"
                )
            }
            Result.success(reply.trim().take(120))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun validateConfig(config: AiProviderConfig) {
        val url = config.baseUrl.trim()
        require(url.startsWith("https://") || url.startsWith("http://")) {
            "Base URL must start with https:// or http://"
        }
        val uri = URI(url)
        require(!uri.host.isNullOrBlank()) { "Invalid provider base URL" }
        require(config.modelId.isNotBlank()) { "Model ID cannot be empty" }
    }

    private fun callOpenAiCompatible(
        config: AiProviderConfig,
        systemPrompt: String,
        userText: String
    ): String {
        val endpoint = "${config.baseUrl.trimEnd('/')}/chat/completions"
        val payload = mapOf(
            "model" to config.modelId.trim(),
            "temperature" to 0.1,
            "messages" to listOf(
                mapOf("role" to "system", "content" to systemPrompt),
                mapOf("role" to "user", "content" to userText)
            )
        )

        val requestBuilder = Request.Builder()
            .url(endpoint)
            .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")

        if (config.apiKey.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer ${config.apiKey}")
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}: ${extractErrorMessage(body)}")
            }
            val parsed = mapAdapter.fromJson(body) ?: throw IllegalStateException("Invalid JSON response")
            val choices = parsed["choices"] as? List<*> ?: throw IllegalStateException("Missing choices")
            val firstChoice = choices.firstOrNull() as? Map<*, *> ?: throw IllegalStateException("Empty choices")
            val message = firstChoice["message"] as? Map<*, *> ?: throw IllegalStateException("Missing message")
            return message["content"]?.toString() ?: throw IllegalStateException("Empty message content")
        }
    }

    private fun callGemini(
        config: AiProviderConfig,
        systemPrompt: String,
        userText: String
    ): String {
        val cleanBase = config.baseUrl.trimEnd('/')
        val cleanModel = config.modelId.trim().removePrefix("models/")
        val endpoint = "$cleanBase/models/$cleanModel:generateContent"

        val payload = mapOf(
            "system_instruction" to mapOf(
                "parts" to listOf(mapOf("text" to systemPrompt))
            ),
            "contents" to listOf(
                mapOf(
                    "role" to "user",
                    "parts" to listOf(mapOf("text" to userText))
                )
            ),
            "generationConfig" to mapOf(
                "temperature" to 0.1,
                "responseMimeType" to "application/json"
            )
        )

        val requestBuilder = Request.Builder()
            .url(endpoint)
            .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")

        if (config.apiKey.isNotBlank()) {
            requestBuilder.header("x-goog-api-key", config.apiKey)
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}: ${extractErrorMessage(body)}")
            }
            val parsed = mapAdapter.fromJson(body) ?: throw IllegalStateException("Invalid JSON response")
            val candidates = parsed["candidates"] as? List<*> ?: throw IllegalStateException("Missing candidates")
            val first = candidates.firstOrNull() as? Map<*, *> ?: throw IllegalStateException("No candidates returned")
            val content = first["content"] as? Map<*, *> ?: throw IllegalStateException("Missing content")
            val parts = content["parts"] as? List<*> ?: throw IllegalStateException("Missing parts")
            val firstPart = parts.firstOrNull() as? Map<*, *> ?: throw IllegalStateException("Empty parts")
            return firstPart["text"]?.toString() ?: throw IllegalStateException("Empty Gemini text")
        }
    }

    private fun callAnthropic(
        config: AiProviderConfig,
        systemPrompt: String,
        userText: String
    ): String {
        val endpoint = "${config.baseUrl.trimEnd('/')}/messages"
        val payload = mapOf(
            "model" to config.modelId.trim(),
            "max_tokens" to 2048,
            "temperature" to 0.1,
            "system" to systemPrompt,
            "messages" to listOf(
                mapOf("role" to "user", "content" to userText)
            )
        )

        val request = Request.Builder()
            .url(endpoint)
            .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .header("x-api-key", config.apiKey)
            .header("anthropic-version", "2023-06-01")
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}: ${extractErrorMessage(body)}")
            }
            val parsed = mapAdapter.fromJson(body) ?: throw IllegalStateException("Invalid JSON response")
            val contentArray = parsed["content"] as? List<*> ?: throw IllegalStateException("Empty content")
            val firstBlock = contentArray.firstOrNull() as? Map<*, *> ?: throw IllegalStateException("Missing content block")
            return firstBlock["text"]?.toString() ?: throw IllegalStateException("Empty text block")
        }
    }

    private fun extractErrorMessage(body: String): String {
        return try {
            val parsed = mapAdapter.fromJson(body)
            val err = parsed?.get("error")
            when (err) {
                is Map<*, *> -> err["message"]?.toString() ?: body.take(140)
                null -> body.take(140)
                else -> err.toString().take(140)
            }
        } catch (_: Exception) {
            body.take(140).ifBlank { "Request failed" }
        }
    }

    internal fun parseDecision(rawText: String): AiDecision {
        val cleaned = extractJsonObject(rawText)
        val parsed = mapAdapter.fromJson(cleaned)
            ?: throw IllegalArgumentException("Model did not return valid JSON")

        val intentStr = parsed["intent"]?.toString()?.uppercase() ?: "CLARIFY"
        val intent = when (intentStr) {
            "COMMAND" -> AiIntentType.COMMAND
            "IGNORE_CONVERSATION" -> AiIntentType.IGNORE_CONVERSATION
            else -> AiIntentType.CLARIFY
        }
        val reason = parsed["reason"]?.toString().orEmpty()
        val spokenReply = parsed["spokenReply"]?.toString().orEmpty()
        val isTaskComplete = (parsed["isTaskComplete"] as? Boolean) ?: true
        val rawActions = parsed["actions"] as? List<*> ?: emptyList<Any>()
        val actions = rawActions.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val type = obj["type"]?.toString()?.trim()?.uppercase().orEmpty()
            if (type.isEmpty()) return@mapNotNull null
            val strokes = parseStrokes(obj["strokes"])
            AiActionStep(
                type = type,
                target = obj["target"]?.toString().orEmpty(),
                value = obj["value"]?.toString().orEmpty(),
                strokes = strokes
            )
        }
        return AiDecision(
            intent = intent,
            reason = reason,
            spokenReply = spokenReply,
            isTaskComplete = isTaskComplete,
            actions = actions
        )
    }

    private fun parseStrokes(rawStrokes: Any?): List<List<Pair<Float, Float>>> {
        val list = rawStrokes as? List<*> ?: return emptyList()
        return list.mapNotNull { strokeObj ->
            val pts = strokeObj as? List<*> ?: return@mapNotNull null
            val parsedPts = pts.mapNotNull { ptObj ->
                val pair = ptObj as? List<*> ?: return@mapNotNull null
                val x = (pair.getOrNull(0) as? Number)?.toFloat() ?: return@mapNotNull null
                val y = (pair.getOrNull(1) as? Number)?.toFloat() ?: return@mapNotNull null
                x.coerceIn(0f, 1000f) to y.coerceIn(0f, 1000f)
            }
            if (parsedPts.size >= 2) parsedPts else null
        }
    }

    private fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
        val unfenced = if (trimmed.startsWith("```")) {
            trimmed
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        } else {
            trimmed
        }
        val start = unfenced.indexOf('{')
        val end = unfenced.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return unfenced.substring(start, end + 1)
        }
        throw IllegalArgumentException("Model did not return valid JSON")
    }
}
