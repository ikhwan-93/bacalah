package app.bacalah.core

import app.bacalah.core.db.BacalahDatabase
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.MangaId
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

@OptIn(ExperimentalCoroutinesApi::class)
class AppContainerTest {
    @Test
    fun container_wires_repositories_and_closes_clients() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        BacalahDatabase.Schema.create(driver)

        val requests = mutableListOf<HttpRequestData>()
        val factory = object : HttpClientEngineFactory<HttpClientEngineConfig> {
            override fun create(block: HttpClientEngineConfig.() -> Unit): HttpClientEngine =
                MockEngine { request ->
                    requests += request
                    respond(
                        EMPTY_MANGA_PAGE_JSON,
                        HttpStatusCode.OK,
                        Headers.build { append(HttpHeaders.ContentType, ContentType.Application.Json.toString()) },
                    )
                }
        }

        val container = AppContainer(
            driver = driver,
            platformSettings = MapSettings(),
            engine = factory,
            platform = "test",
            appScope = backgroundScope,
            onlineRoot = "/online".toPath(),
            downloadRoot = "/downloads".toPath(),
            fileSystem = FakeFileSystem(),
        )

        val page = container.home.popular()
        assertEquals(0, page.total)
        val request = requests.single()
        assertEquals("desc", request.url.parameters["order[followedCount]"])
        assertTrue(request.url.toString().contains("order%5BfollowedCount%5D=desc") || request.url.toString().contains("order[followedCount]=desc"))
        assertEquals(AppInfo.userAgent("test"), request.headers[HttpHeaders.UserAgent])

        assertEquals(0L, container.onlineCacheBytes())
        assertEquals(0L, container.downloadBytes())

        container.close()
    }

    @Test
    fun downloaded_pages_go_to_download_store_and_reader_opens_offline() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        BacalahDatabase.Schema.create(driver)

        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte(), 1, 2)
        val imageRequests = mutableListOf<HttpRequestData>()
        val factory = object : HttpClientEngineFactory<HttpClientEngineConfig> {
            override fun create(block: HttpClientEngineConfig.() -> Unit): HttpClientEngine =
                MockEngine { request ->
                    when {
                        request.url.encodedPath.startsWith("/at-home/server/") -> respond(
                            AT_HOME_JSON,
                            HttpStatusCode.OK,
                            Headers.build { append(HttpHeaders.ContentType, ContentType.Application.Json.toString()) },
                        )
                        request.url.host == "uploads.mangadex.org" -> {
                            imageRequests += request
                            respond(
                                fakeJpeg,
                                HttpStatusCode.OK,
                                Headers.build { append(HttpHeaders.ContentType, ContentType.Image.JPEG.toString()) },
                            )
                        }
                        else -> error("unexpected request: $request")
                    }
                }
        }

        val container = AppContainer(
            driver = driver,
            platformSettings = MapSettings(),
            engine = factory,
            platform = "test",
            appScope = backgroundScope,
            onlineRoot = "/online".toPath(),
            downloadRoot = "/downloads".toPath(),
            fileSystem = FakeFileSystem(),
        )

        runCurrent()
        val chapterId = ChapterId("c1")
        container.downloads.enqueue(MangaId("m1"), listOf(chapterId))
        runCurrent()

        // MockEngine resumes on Ktor's real threads, so wait on a real dispatcher with a real timeout
        // rather than advancing virtual time (which would spin without letting those threads finish).
        withContext(Dispatchers.IO) {
            withTimeout(10.seconds) {
                while (!container.downloads.isDownloaded(chapterId)) delay(10)
            }
        }
        runCurrent()
        assertEquals(fakeJpeg.size * 2L, container.downloadBytes())
        assertEquals(0L, container.onlineCacheBytes())

        // A finished download opens offline through downloadStore without any network traffic.
        val requestsBeforeOffline = imageRequests.size
        val loaded = container.reader.load(MangaId("m1"), chapterId)
        assertEquals(2, loaded.pages.size)
        val firstPath = container.reader.pagePath(loaded, 0)
        assertTrue(firstPath.startsWith("/downloads/"), firstPath)
        assertEquals(requestsBeforeOffline, imageRequests.size)

        container.close()
    }

    private companion object {
        private val EMPTY_MANGA_PAGE_JSON = """
            {
              "result": "ok",
              "response": "collection",
              "data": [],
              "limit": 20,
              "offset": 0,
              "total": 0
            }
        """.trimIndent()

        private val AT_HOME_JSON = """
            {
              "result": "ok",
              "baseUrl": "https://uploads.mangadex.org",
              "chapter": {
                "hash": "abc123",
                "data": ["1.jpg", "2.jpg"],
                "dataSaver": ["1.jpg", "2.jpg"]
              }
            }
        """.trimIndent()
    }
}
