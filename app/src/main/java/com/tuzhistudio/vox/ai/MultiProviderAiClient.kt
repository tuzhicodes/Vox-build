package com.tuzhistudio.vox.ai

import com.tuzhistudio.vox.data.local.ProviderFormat
import com.tuzhistudio.vox.data.repository.AiProviderConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

class MultiProviderAiClient {

    private val client = OkHttpClient.Builder()
        .connectionPool(okhttp3.ConnectionPool(8, 5, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val modelClient = client.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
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
            val rawResponse = callProvider(config, systemPrompt, userText)
            val decision = try {
                parseDecision(rawResponse)
            } catch (parseError: Exception) {
                if (parseError is CancellationException) throw parseError
                val repaired = callProvider(
                    config,
                    "$systemPrompt\n\nIMPORTANT: Your previous reply was not valid JSON. Reply again with ONLY one valid JSON object. No markdown, no extra text.",
                    "User command: $userText\nYour previous invalid reply was:\n${rawResponse.take(1200)}"
                )
                parseDecision(repaired)
            }
            Result.success(decision)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testConnection(config: AiProviderConfig): Result<String> = withContext(Dispatchers.IO) {
        try {
            validateConfig(config)
            val reply = callProvider(
                config,
                "Reply with exactly: Vox connection verified.",
                "ping"
            )
            Result.success(reply.trim().take(120))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchModels(config: AiProviderConfig): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            validateBaseUrl(config.baseUrl)
            val models = when (config.format) {
                ProviderFormat.OPENAI_COMPATIBLE -> fetchOpenAiModels(config)
                ProviderFormat.GEMINI -> fetchGeminiModels(config)
                ProviderFormat.ANTHROPIC -> fetchAnthropicModels(config)
            }
            val cleaned = models
                .map { it.trim().removePrefix("models/") }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
            if (cleaned.isEmpty()) {
                Result.failure(IllegalStateException("Provider returned no models"))
            } else {
                Result.success(cleaned)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun callProvider(
        config: AiProviderConfig,
        systemPrompt: String,
        userText: String
    ): String = when (config.format) {
        ProviderFormat.OPENAI_COMPATIBLE -> callOpenAiCompatible(config, systemPrompt, userText)
        ProviderFormat.GEMINI -> callGemini(config, systemPrompt, userText)
        ProviderFormat.ANTHROPIC -> callAnthropic(config, systemPrompt, userText)
    }

    private fun validateBaseUrl(baseUrl: String) {
        val url = baseUrl.trim()
        require(url.startsWith("https://") || url.startsWith("http://")) {
            "Base URL must start with https:// or http://"
        }
        val uri = URI(url)
        require(!uri.host.isNullOrBlank()) { "Invalid provider base URL" }
    }

    private fun validateConfig(config: AiProviderConfig) {
        validateBaseUrl(config.baseUrl)
        require(config.modelId.isNotBlank()) { "Model ID cannot be empty" }
    }

    private suspend fun callOpenAiCompatible(
        config: AiProviderConfig,
        systemPrompt: String,
        userText: String
    ): String {
        val endpoint = "${config.baseUrl.trimEnd('/')}/chat/completions"
        val payload = mapOf(
            "model" to config.modelId.trim(),
            "temperature" to 0.1,
            "max_tokens" to 1024,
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

        val body = executeWithRetry(requestBuilder.build())
        val parsed = mapAdapter.fromJson(body) ?: throw IllegalStateException("Invalid JSON response")
        val choices = parsed["choices"] as? List<*> ?: throw IllegalStateException("Missing choices")
        val firstChoice = choices.firstOrNull() as? Map<*, *> ?: throw IllegalStateException("Empty choices")
        val message = firstChoice["message"] as? Map<*, *> ?: throw IllegalStateException("Missing message")
        return message["content"]?.toString() ?: throw IllegalStateException("Empty message content")
    }

    private suspend fun callGemini(
        config: AiProviderConfig,
        systemPrompt: String,
        userText: String
    ): String {
        val cleanBase = config.baseUrl.trimEnd('/')
        val cleanModel = config.modelId.trim().removePrefix("models/")
        val endpoint = "$cleanBase/models/$cleanModel:generateContent"

        val generationConfig = mutableMapOf<String, Any?>(
            "temperature" to 0.1,
            "responseMimeType" to "application/json",
            "maxOutputTokens" to 2048
        )
        // Gemini 2.5 Flash supports disabling "thinking" which cuts latency dramatically.
        if (cleanModel.contains("2.5-flash", ignoreCase = true)) {
            generationConfig["thinkingConfig"] = mapOf("thinkingBudget" to 0)
        }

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
            "generationConfig" to generationConfig
        )

        val requestBuilder = Request.Builder()
            .url(endpoint)
            .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")

        if (config.apiKey.isNotBlank()) {
            requestBuilder.header("x-goog-api-key", config.apiKey)
        }

        val body = executeWithRetry(requestBuilder.build())
        val parsed = mapAdapter.fromJson(body) ?: throw IllegalStateException("Invalid JSON response")
        val candidates = parsed["candidates"] as? List<*> ?: throw IllegalStateException("Missing candidates")
        val first = candidates.firstOrNull() as? Map<*, *> ?: throw IllegalStateException("No candidates returned")
        val content = first["content"] as? Map<*, *> ?: throw IllegalStateException("Missing content")
        val parts = content["parts"] as? List<*> ?: throw IllegalStateException("Missing parts")
        val firstPart = parts.firstOrNull() as? Map<*, *> ?: throw IllegalStateException("Empty parts")
        return firstPart["text"]?.toString() ?: throw IllegalStateException("Empty Gemini text")
    }

    private suspend fun callAnthropic(
        config: AiProviderConfig,
        systemPrompt: String,
        userText: String
    ): String {
        val endpoint = "${config.baseUrl.trimEnd('/')}/messages"
        val payload = mapOf(
            "model" to config.modelId.trim(),
            "max_tokens" to 1500,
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

        val body = executeWithRetry(request)
        val parsed = mapAdapter.fromJson(body) ?: throw IllegalStateException("Invalid JSON response")
        val contentArray = parsed["content"] as? List<*> ?: throw IllegalStateException("Empty content")
        val firstBlock = contentArray.firstOrNull() as? Map<*, *> ?: throw IllegalStateException("Missing content block")
        return firstBlock["text"]?.toString() ?: throw IllegalStateException("Empty text block")
    }

    private suspend fun fetchOpenAiModels(config: AiProviderConfig): List<String> {
        val cleanBase = config.baseUrl.trimEnd('/')
        val primary = runCatching {
            val requestBuilder = Request.Builder()
                .url("$cleanBase/models")
                .get()
                .header("Accept", "application/json")
            if (config.apiKey.isNotBlank()) {
                requestBuilder.header("Authorization", "Bearer ${config.apiKey}")
            }
            val body = executeWithRetry(requestBuilder.build(), modelClient)
            val parsed = mapAdapter.fromJson(body) ?: emptyMap()
            val data = parsed["data"] as? List<*> ?: emptyList<Any>()
            data.mapNotNull { (it as? Map<*, *>)?.get("id")?.toString() }
        }

        val primaryModels = primary.getOrNull().orEmpty()
        if (primaryModels.isNotEmpty()) return primaryModels

        val nativeBase = cleanBase.removeSuffix("/v1")
        val ollama = runCatching {
            val request = Request.Builder()
                .url("$nativeBase/api/tags")
                .get()
                .header("Accept", "application/json")
                .build()
            val body = executeWithRetry(request, modelClient)
            val parsed = mapAdapter.fromJson(body) ?: emptyMap()
            val data = parsed["models"] as? List<*> ?: emptyList<Any>()
            data.mapNotNull { (it as? Map<*, *>)?.get("name")?.toString() }
        }
        val fallback = ollama.getOrNull().orEmpty()
        if (fallback.isNotEmpty()) return fallback

        primary.exceptionOrNull()?.let { throw it }
        ollama.exceptionOrNull()?.let { throw it }
        return emptyList()
    }

    private suspend fun fetchGeminiModels(config: AiProviderConfig): List<String> {
        val cleanBase = config.baseUrl.trimEnd('/')
        val requestBuilder = Request.Builder()
            .url("$cleanBase/models?pageSize=1000")
            .get()
            .header("Accept", "application/json")
        if (config.apiKey.isNotBlank()) {
            requestBuilder.header("x-goog-api-key", config.apiKey)
        }
        val body = executeWithRetry(requestBuilder.build(), modelClient)
        val parsed = mapAdapter.fromJson(body) ?: emptyMap()
        val data = parsed["models"] as? List<*> ?: emptyList<Any>()
        return data.mapNotNull { item ->
            val model = item as? Map<*, *> ?: return@mapNotNull null
            val methods = model["supportedGenerationMethods"] as? List<*>
            val supportsGenerate = methods == null ||
                methods.any { it?.toString() == "generateContent" }
            if (!supportsGenerate) null else model["name"]?.toString()
        }
    }

    private suspend fun fetchAnthropicModels(config: AiProviderConfig): List<String> {
        val cleanBase = config.baseUrl.trimEnd('/')
        val request = Request.Builder()
            .url("$cleanBase/models?limit=1000")
            .get()
            .header("Accept", "application/json")
            .header("x-api-key", config.apiKey)
            .header("anthropic-version", "2023-06-01")
            .build()
        val body = executeWithRetry(request, modelClient)
        val parsed = mapAdapter.fromJson(body) ?: emptyMap()
        val data = parsed["data"] as? List<*> ?: emptyList<Any>()
        return data.mapNotNull { (it as? Map<*, *>)?.get("id")?.toString() }
    }

    private suspend fun executeWithRetry(
        request: Request,
        httpClient: OkHttpClient = client
    ): String {
        var lastError: Exception? = null
        for (attempt in 1..MAX_ATTEMPTS) {
            val call = httpClient.newCall(request)
            try {
                val response = call.await()
                response.use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) return body
                    val code = resp.code
                    val retryable = code == 408 || code == 429 || code in 500..599
                    if (!retryable || attempt == MAX_ATTEMPTS) {
                        throw IllegalStateException("HTTP $code: ${extractErrorMessage(body)}")
                    }
                    val retryAfter = parseRetryAfter(resp.header("Retry-After"))
                    delay(backoffMs(attempt, retryAfter))
                }
            } catch (e: CancellationException) {
                call.cancel()
                throw e
            } catch (e: Exception) {
                lastError = e
                if (e is IllegalArgumentException || attempt == MAX_ATTEMPTS || !isRetryable(e)) {
                    throw e
                }
                delay(backoffMs(attempt, null))
            } finally {
                call.cancel()
            }
        }
        throw lastError ?: IllegalStateException("Request failed")
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) {
                    continuation.resume(response)
                } else {
                    response.close()
                }
            }

            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(e)
                }
            }
        })
        continuation.invokeOnCancellation {
            runCatching { cancel() }
        }
    }

    private fun isRetryable(error: Exception): Boolean = error is IOException

    private fun parseRetryAfter(value: String?): Long? {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return raw.toLongOrNull()?.let { (it * 1000L).coerceIn(0L, 30_000L) }
    }

    private fun backoffMs(attempt: Int, retryAfterMs: Long?): Long {
        if (retryAfterMs != null) return retryAfterMs
        val base = 600L * (1L shl (attempt - 1).coerceIn(0, 4))
        return (base + Random.nextLong(0, 350)).coerceAtMost(8_000L)
    }

    private fun extractErrorMessage(body: String): String {
        return try {
            val parsed = mapAdapter.fromJson(body)
            val err = parsed?.get("error")
            when (err) {
                is Map<*, *> -> err["message"]?.toString() ?: body.take(180)
                null -> body.take(180)
                else -> err.toString().take(180)
            }
        } catch (_: Exception) {
            body.take(180).ifBlank { "Request failed" }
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
        // If the model omits this field, only stop when there is nothing left to do.
        val isTaskComplete = (parsed["isTaskComplete"] as? Boolean) ?: actions.isEmpty()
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

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}
