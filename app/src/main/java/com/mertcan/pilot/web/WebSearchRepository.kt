package com.mertcan.pilot.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

data class WebSearchResult(
    val title: String,
    val url: String,
    val snippet: String
)

class WebSearchRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val primaryEndpoint: String = "https://html.duckduckgo.com/html/",
    private val liteEndpoint: String = "https://lite.duckduckgo.com/lite/"
) {
    suspend fun search(query: String, limit: Int = 8): List<WebSearchResult> =
        withContext(Dispatchers.IO) {
            require(query.isNotBlank()) { "Arama metni boş olamaz." }

            val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
            fun fetch(url: String): String {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.6")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .get()
                    .build()
                return client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("Web araması HTTP ${response.code} yanıtı verdi.")
                    }
                    response.body?.string().orEmpty()
                }
            }

            val primaryResults = runCatching {
                WebSearchParser.parse(
                    fetch("${primaryEndpoint}?q=$encoded"),
                    limit
                )
            }.getOrDefault(emptyList())
            if (primaryResults.isNotEmpty()) return@withContext primaryResults

            // The lightweight endpoint is a fallback for mobile networks that challenge the main HTML endpoint.
            val liteHtml = fetch("${liteEndpoint}?q=$encoded")
            val liteResults = WebSearchParser.parse(liteHtml, limit)
            if (liteResults.isEmpty()) {
                throw IllegalStateException("Arama motoru sonuç döndürmedi. Biraz sonra tekrar dene.")
            }
            liteResults
        }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36"
    }
}

internal object WebSearchParser {
    fun parse(html: String, limit: Int = 8): List<WebSearchResult> {
        val document = Jsoup.parse(html)
        return document.select("a.result__a, a.result-link")
            .mapNotNull { anchor ->
                val result = anchor.closest("div.result")
                    ?: anchor.closest("tr")
                    ?: anchor.parent()
                    ?: document
                val title = anchor.text().trim()
                val rawUrl = anchor.absUrl("href").ifBlank { anchor.attr("href") }
                val url = resolveTarget(rawUrl)
                val snippet = result.selectFirst(
                    ".result__snippet, .result-snippet, .result-snippet__body"
                )?.text()?.trim().orEmpty()

                if (title.isBlank() || !url.startsWith("https://") && !url.startsWith("http://")) {
                    null
                } else {
                    WebSearchResult(title, url, snippet)
                }
            }
            .distinctBy { it.url }
            .take(limit.coerceIn(1, 10))
    }

    private fun resolveTarget(rawUrl: String): String {
        if (rawUrl.isBlank()) return ""
        val redirected = runCatching {
            val query = URI(rawUrl).rawQuery.orEmpty()
            query.split('&').firstNotNullOfOrNull { part ->
                val key = URLDecoder.decode(
                    part.substringBefore('='),
                    StandardCharsets.UTF_8.name()
                )
                if (key == "uddg") {
                    URLDecoder.decode(
                        part.substringAfter('=', ""),
                        StandardCharsets.UTF_8.name()
                    )
                } else {
                    null
                }
            }
        }.getOrNull()
        return (redirected ?: rawUrl).trim()
    }
}
