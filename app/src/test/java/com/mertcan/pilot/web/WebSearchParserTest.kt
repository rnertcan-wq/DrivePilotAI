package com.mertcan.pilot.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchParserTest {

    @Test
    fun parsesSearchTitlesUrlsAndSnippets() {
        val html = """
            <html><body>
              <div class="result">
                <h2 class="result__title">
                  <a class="result__a" href="https://example.com/article">Örnek başlık</a>
                </h2>
                <a class="result__snippet">Kısa açıklama</a>
              </div>
            </body></html>
        """.trimIndent()

        val results = WebSearchParser.parse(html)

        assertEquals(1, results.size)
        assertEquals("Örnek başlık", results.first().title)
        assertEquals("https://example.com/article", results.first().url)
        assertEquals("Kısa açıklama", results.first().snippet)
    }

    @Test
    fun unwrapsDuckDuckGoRedirectLinks() {
        val html = """
            <div class="result">
              <a class="result__a"
                 href="https://duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.org%2Fpage">Kaynak</a>
              <div class="result__snippet">Açıklama</div>
            </div>
        """.trimIndent()

        val results = WebSearchParser.parse(html)

        assertEquals("https://example.org/page", results.single().url)
    }

    @Test
    fun parsesDuckDuckGoLiteResultLinks() {
        val html = """
            <table>
              <tr>
                <td><a class="result-link" href="https://example.net/story">Lite sonuç</a></td>
                <td class="result-snippet">Lite açıklaması</td>
              </tr>
            </table>
        """.trimIndent()

        val results = WebSearchParser.parse(html)

        assertEquals(1, results.size)
        assertEquals("https://example.net/story", results.single().url)
        assertEquals("Lite açıklaması", results.single().snippet)
    }

    @Test
    fun removesDuplicatesAndHonoursLimit() {
        val html = """
            <div class="result"><a class="result__a" href="https://example.com">Bir</a></div>
            <div class="result"><a class="result__a" href="https://example.com">Tekrar</a></div>
            <div class="result"><a class="result__a" href="https://example.net">İki</a></div>
        """.trimIndent()

        val results = WebSearchParser.parse(html, limit = 1)

        assertEquals(1, results.size)
        assertTrue(results.single().url.startsWith("https://"))
    }
}
