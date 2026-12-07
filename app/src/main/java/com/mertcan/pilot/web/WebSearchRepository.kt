package com.mertcan.pilot.web

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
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
        .build()
) {
    suspend fun search(query: String, limit: Int = 8): List<WebSearchResult> =
        withContext(Dispatchers.IO) {
            require(query.isNotBlank()) { "Arama metni boş olamaz." }

            val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
            val request = Request.Builder()
                .url("https://html.duckduckgo.com/html/?q=$encoded")
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.6")
                .header("Accept", "text/html,application/xhtml+xml")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Web araması HTTP ${response.code} yanıtı verdi.")
                }
                val html = response.body?.string().orEmpty()
                if (html.isBlank()) throw IllegalStateException("Arama motorundan boş yanıt geldi.")
                WebSearchParser.parse(html, limit)
            }
        }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36"
    }
}

internal object WebSearchParser {
    fun parse(html: String, limit: Int = 8): List<WebSearchResult> {
        val document = Jsoup.parse(html)
        return document.select("div.result")
            .mapNotNull { result ->
                val anchor = result.selectFirst("a.result__a") ?: return@mapNotNull null
                val title = anchor.text().trim()
                val rawUrl = anchor.absUrl("href").ifBlank { anchor.attr("href") }
                val url = resolveTarget(rawUrl)
                val snippet = result.selectFirst(".result__snippet")?.text()?.trim().orEmpty()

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
        val parsed = Uri.parse(rawUrl)
        val redirected = parsed.getQueryParameter("uddg")
        return (redirected ?: rawUrl).trim()
    }
}
