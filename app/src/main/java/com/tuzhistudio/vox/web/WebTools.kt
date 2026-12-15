package com.tuzhistudio.vox.web

import android.net.Uri
import android.text.Html
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

data class WebSearchResult(
    val title: String,
    val url: String,
    val snippet: String
)

data class WebSearchBundle(
    val query: String,
    val results: List<WebSearchResult>
) {
    fun formatForModel(limit: Int = 5): String = buildString {
        appendLine("WEB SEARCH RESULTS for \"$query\":")
        if (results.isEmpty()) {
            append("No results found.")
        } else {
            results.take(limit).forEachIndexed { index, result ->
                appendLine("${index + 1}. ${result.title}")
                appendLine("   URL: ${result.url}")
                if (result.snippet.isNotBlank()) appendLine("   ${result.snippet}")
            }
        }
    }.trim()
}

class WebTools(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) {

    suspend fun search(query: String, maxResults: Int = 5): Result<WebSearchBundle> =
        withContext(Dispatchers.IO) {
            try {
                val cleanQuery = query.trim()
                if (cleanQuery.isBlank()) {
                    return@withContext Result.failure(IllegalArgumentException("Search query is empty"))
                }
                val htmlResults = runCatching { searchDuckDuckGoHtml(cleanQuery, maxResults) }
                    .getOrNull()
                    .orEmpty()
                val results = if (htmlResults.isNotEmpty()) {
                    htmlResults
                } else {
                    searchDuckDuckGoInstant(cleanQuery, maxResults)
                }
                if (results.isEmpty()) {
                    Result.failure(IllegalStateException("Web search returned no results"))
                } else {
                    Result.success(WebSearchBundle(cleanQuery, results))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchPage(url: String, maxChars: Int = 6000): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val safeUrl = validatePublicUrl(url)
                    ?: return@withContext Result.failure(IllegalArgumentException("Unsafe or invalid URL"))
                val request = Request.Builder()
                    .url(safeUrl)
                    .get()
                    .header("User-Agent", USER_AGENT)
                    .header("Accept-Language", "en-US,en;q=0.8")
                    .build()
                val response = getFollowingSafeRedirects(request)
                if (response == null) {
                    return@withContext Result.failure(IllegalStateException("Could not fetch page"))
                }
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(
                            IllegalStateException("HTTP ${resp.code} while fetching page")
                        )
                    }
                    val raw = resp.body?.string().orEmpty()
                    val title = Regex(
                        "<title[^>]*>(.*?)</title>",
                        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                    ).find(raw)?.groupValues?.getOrNull(1)?.let { stripHtml(it) }.orEmpty()
                    val text = stripHtml(raw).take(maxChars.coerceIn(500, 12_000))
                    if (text.isBlank()) {
                        Result.failure(IllegalStateException("Page had no readable text"))
                    } else {
                        Result.success(
                            buildString {
                                if (title.isNotBlank()) appendLine("TITLE: $title")
                                appendLine("URL: $safeUrl")
                                append(text)
                            }.trim()
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun verifyClaim(claim: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cleanClaim = claim.trim()
            if (cleanClaim.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Claim is empty"))
            }

            val primary = search(cleanClaim, 4).getOrElse {
                search("$cleanClaim fact check", 4).getOrElse { err ->
                    return@withContext Result.failure(err)
                }
            }
            val factCheck = runCatching { search("$cleanClaim fact check", 4).getOrThrow() }
                .getOrElse { primary }

            val sources = (primary.results + factCheck.results)
                .distinctBy { it.url }
                .take(4)

            val excerpts = sources.take(2).mapNotNull { result ->
                fetchPage(result.url, 1800).getOrNull()?.let { result to it }
            }

            val report = buildString {
                appendLine("VERIFICATION REPORT for: $cleanClaim")
                appendLine()
                appendLine("Sources found:")
                sources.forEachIndexed { index, source ->
                    appendLine("${index + 1}. ${source.title}")
                    appendLine("   URL: ${source.url}")
                    if (source.snippet.isNotBlank()) appendLine("   Snippet: ${source.snippet}")
                }
                if (excerpts.isNotEmpty()) {
                    appendLine()
                    appendLine("Page evidence:")
                    excerpts.forEach { (source, text) ->
                        appendLine("- ${source.url}")
                        appendLine(text.take(1200))
                        appendLine()
                    }
                }
                append(
                    "Instructions for the assistant: answer using only facts supported above. " +
                        "Cite the source URLs. If sources disagree or evidence is weak, say that clearly."
                )
            }.trim()
            Result.success(report)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun searchDuckDuckGoHtml(query: String, maxResults: Int): List<WebSearchResult> {
        val encoded = Uri.encode(query)
        val request = Request.Builder()
            .url("https://html.duckduckgo.com/html/?q=$encoded")
            .get()
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.8")
            .build()

        val response = getFollowingSafeRedirects(request)
        val html = response?.use { resp ->
            if (!resp.isSuccessful) return emptyList()
            resp.body?.string().orEmpty()
        }.orEmpty()
        if (html.isBlank()) return emptyList()

        val linkRegex = Regex(
            """<a[^>]*class="[^"]*result__a[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val snippetRegex = Regex(
            """<(?:a|div)[^>]*class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</(?:a|div)>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        val links = linkRegex.findAll(html).toList()
        val snippets = snippetRegex.findAll(html).map { stripHtml(it.groupValues[1]) }.toList()

        return links.mapIndexedNotNull { index, match ->
            val rawHref = match.groupValues[1].replace("&amp;", "&")
            val resolved = resolveDuckDuckGoUrl(rawHref) ?: return@mapIndexedNotNull null
            val title = stripHtml(match.groupValues[2])
            if (title.isBlank()) return@mapIndexedNotNull null
            WebSearchResult(
                title = title.take(160),
                url = resolved,
                snippet = snippets.getOrNull(index).orEmpty().take(400)
            )
        }.distinctBy { it.url }.take(maxResults.coerceIn(1, 10))
    }

    private fun searchDuckDuckGoInstant(query: String, maxResults: Int): List<WebSearchResult> {
        val encoded = Uri.encode(query)
        val request = Request.Builder()
            .url("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1")
            .get()
            .header("User-Agent", USER_AGENT)
            .build()
        val body = getFollowingSafeRedirects(request)?.use { resp ->
            if (!resp.isSuccessful) return emptyList()
            resp.body?.string().orEmpty()
        }.orEmpty()
        if (body.isBlank()) return emptyList()

        val results = mutableListOf<WebSearchResult>()
        val abstractText = jsonString(body, "AbstractText")
        val abstractUrl = jsonString(body, "AbstractURL")
        val heading = jsonString(body, "Heading")
        if (!abstractText.isNullOrBlank() && !abstractUrl.isNullOrBlank()) {
            results.add(
                WebSearchResult(
                    title = heading.orEmpty().ifBlank { abstractUrl.orEmpty() },
                    url = abstractUrl.orEmpty(),
                    snippet = abstractText.take(400)
                )
            )
        }

        val relatedRegex = Regex(
            """"Text"\s*:\s*"((?:\\.|[^"\\])*)".*?"FirstURL"\s*:\s*"((?:\\.|[^"\\])*)"""",
            RegexOption.DOT_MATCHES_ALL
        )
        relatedRegex.findAll(body).forEach { match ->
            if (results.size >= maxResults) return@forEach
            val text = unescapeJson(match.groupValues[1])
            val url = unescapeJson(match.groupValues[2])
            if (text.isNotBlank() && url.startsWith("http")) {
                results.add(WebSearchResult(text.take(160), url, ""))
            }
        }
        return results.distinctBy { it.url }.take(maxResults.coerceIn(1, 10))
    }

    private fun getFollowingSafeRedirects(request: Request): okhttp3.Response? {
        var current = request
        repeat(4) {
            val safe = validatePublicUrl(current.url.toString()) ?: return null
            if (current.url.toString() != safe) {
                current = current.newBuilder().url(safe).build()
            }
            val response = client.newCall(current).execute()
            if (response.isRedirect) {
                val location = response.header("Location")
                response.close()
                if (location.isNullOrBlank()) return null
                val next = current.url.resolve(location) ?: return null
                current = Request.Builder()
                    .url(next)
                    .get()
                    .header("User-Agent", USER_AGENT)
                    .header("Accept-Language", "en-US,en;q=0.8")
                    .build()
            } else {
                return response
            }
        }
        return null
    }

    private fun validatePublicUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.port != -1 && uri.port != 80 && uri.port != 443) return null

        val addresses = runCatching { InetAddress.getAllByName(host) }.getOrNull() ?: return null
        if (addresses.isEmpty()) return null
        for (address in addresses) {
            if (address.isAnyLocalAddress ||
                address.isLoopbackAddress ||
                address.isLinkLocalAddress ||
                address.isSiteLocalAddress ||
                isUniqueLocalIpv6(address.address)
            ) {
                return null
            }
        }
        return trimmed
    }

    private fun isUniqueLocalIpv6(bytes: ByteArray): Boolean {
        if (bytes.size != 16) return false
        val first = bytes[0].toInt() and 0xff
        return (first and 0xfe) == 0xfc
    }

    private fun resolveDuckDuckGoUrl(rawHref: String): String? {
        val normalized = when {
            rawHref.startsWith("//") -> "https:$rawHref"
            rawHref.startsWith("/") -> "https://duckduckgo.com$rawHref"
            else -> rawHref
        }
        val parsed = runCatching { URI(normalized) }.getOrNull() ?: return null
        if (parsed.host?.contains("duckduckgo.com") == true) {
            val query = parsed.rawQuery.orEmpty()
            val encoded = query.split("&").firstOrNull { it.startsWith("uddg=") }
                ?.substringAfter("uddg=")
            if (!encoded.isNullOrBlank()) {
                val decoded = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
                if (!decoded.isNullOrBlank() && decoded.startsWith("http")) return decoded
            }
        }
        return normalized.takeIf { it.startsWith("http") }
    }

    private fun stripHtml(raw: String): String {
        val withoutBlocks = raw
            .replace(Regex("(?is)<(script|style|noscript|svg)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|li|h[1-6]|tr)>"), "\n")
        val decoded = runCatching {
            Html.fromHtml(withoutBlocks, Html.FROM_HTML_MODE_LEGACY).toString()
        }.getOrElse { withoutBlocks.replace(Regex("<[^>]+>"), " ") }
        return decoded
            .replace('\u00A0', ' ')
            .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
            .replace(Regex("\\n\\s*\\n+"), "\n\n")
            .trim()
    }

    private fun jsonString(json: String, key: String): String? {
        val regex = Regex("\"$key\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        return regex.find(json)?.groupValues?.getOrNull(1)?.let { unescapeJson(it) }
    }

    private fun unescapeJson(value: String): String {
        return value
            .replace("\\\"", "\"")
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
            .replace("\\/", "/")
            .replace("\\\\", "\\")
            .replace(Regex("\\\\u([0-9a-fA-F]{4})")) { match ->
                match.groupValues[1].toIntOrNull(16)?.toChar()?.toString().orEmpty()
            }
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    }
}
