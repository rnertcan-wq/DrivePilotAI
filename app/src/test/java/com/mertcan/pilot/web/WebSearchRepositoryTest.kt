package com.mertcan.pilot.web

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class WebSearchRepositoryTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun primaryEndpointReturnsSearchResults() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """
                <div class="result">
                  <a class="result__a" href="https://example.com/result">Primary result</a>
                  <div class="result__snippet">Primary snippet</div>
                </div>
                """.trimIndent()
            )
        )

        val repository = repository()
        val results = repository.search("pilot local ai")

        assertEquals(1, results.size)
        assertEquals("Primary result", results.single().title)
        assertEquals("https://example.com/result", results.single().url)
        assertEquals("/html/?q=pilot+local+ai", server.takeRequest().path)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun liteEndpointIsUsedWhenPrimaryReturnsNoResults() = runBlocking {
        server.enqueue(MockResponse().setBody("<html><body>challenge</body></html>"))
        server.enqueue(
            MockResponse().setBody(
                """
                <table>
                  <tr>
                    <td><a class="result-link" href="https://example.org/lite">Lite result</a></td>
                    <td class="result-snippet">Lite snippet</td>
                  </tr>
                </table>
                """.trimIndent()
            )
        )

        val results = repository().search("pilot web search")

        assertEquals("Lite result", results.single().title)
        assertEquals("https://example.org/lite", results.single().url)
        assertEquals("/html/?q=pilot+web+search", server.takeRequest().path)
        assertEquals("/lite/?q=pilot+web+search", server.takeRequest().path)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun liteEndpointIsUsedWhenPrimaryReturnsHttpError() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(
            MockResponse().setBody(
                """
                <div class="result">
                  <a class="result__a" href="https://example.net/fallback">Fallback result</a>
                </div>
                """.trimIndent()
            )
        )

        val results = repository().search("test fallback")

        assertTrue(results.isNotEmpty())
        assertEquals("Fallback result", results.single().title)
        assertEquals(2, server.requestCount)
    }

    private fun repository() = WebSearchRepository(
        client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build(),
        primaryEndpoint = server.url("/html/").toString(),
        liteEndpoint = server.url("/lite/").toString()
    )
}
