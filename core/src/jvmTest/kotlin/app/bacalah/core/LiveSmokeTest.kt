package app.bacalah.core

import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.MangaId
import app.bacalah.core.network.HttpClientFactory
import app.bacalah.core.network.KtorMangaDexApi
import app.bacalah.core.network.MangaSearchFilters
import app.bacalah.core.network.RequestScheduler
import app.bacalah.core.network.platformEngine
import app.bacalah.core.reader.HttpImageFetcher
import io.ktor.client.HttpClient
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Calls the real MangaDex API over the real network.
 *
 * Runs only when the `bacalah.smoke` system property is `true`, which `core/build.gradle.kts` sets from the
 * `smoke` Gradle property: `.\gradlew.bat :core:jvmTest --tests "*LiveSmokeTest*" -Psmoke=true`. A plain
 * `:core:jvmTest` skips this class, so the unit suite needs no network.
 *
 * Each check is its own test, so a failure names the link that broke. Nothing here asserts the `User-Agent`
 * header: the live API never echoes request headers, and `KtorMangaDexApiTest` already pins it against a mock.
 * Coroutines run on [runBlocking] with real time, so the [withTimeout] guards fail a dead network instead of
 * stalling the build, and [RequestScheduler] waits (and repeats) as it does in the app.
 */
@EnabledIfSystemProperty(named = "bacalah.smoke", matches = "true")
class LiveSmokeTest {
    private lateinit var client: HttpClient
    private lateinit var api: KtorMangaDexApi

    @BeforeEach fun setUp() {
        client = HttpClientFactory.create(platformEngine(), "smoke-test")
        api = KtorMangaDexApi(client, RequestScheduler())
    }

    @AfterEach fun tearDown() {
        client.close()
    }

    @Test fun popular_returns_manga() = runBlocking {
        val page = withTimeout(API_TIMEOUT_MILLIS) {
            api.popular(ContentPolicy.DEFAULT, offset = 0, limit = 20)
        }
        assertTrue(page.items.isNotEmpty(), "MangaDex returned no popular manga")
    }

    @Test fun search_finds_a_manga_titled_prison() = runBlocking {
        val page = withTimeout(API_TIMEOUT_MILLIS) {
            api.search(MangaSearchFilters(title = "prison"), ContentPolicy.DEFAULT, offset = 0, limit = 20)
        }
        assertTrue(page.items.isNotEmpty(), "MangaDex returned no manga for the title \"prison\"")
    }

    @Test fun chapters_returns_the_test_manga_feed() = runBlocking {
        val page = withTimeout(API_TIMEOUT_MILLIS) {
            api.chapters(MangaId("dc07afaa-643a-4bf4-a9d0-b21ecc101736"), ContentPolicy.DEFAULT, offset = 0, limit = 20)
        }
        assertTrue(page.items.isNotEmpty(), "MangaDex returned no chapters for the test manga")
    }

    @Test fun page_image_downloads_bytes() = runBlocking {
        val imageClient = HttpClientFactory.createImage(platformEngine(), "smoke-test")
        try {
            val fetcher = HttpImageFetcher(imageClient)
            val feed = withTimeout(API_TIMEOUT_MILLIS) {
                api.chapters(TEST_MANGA, ContentPolicy.DEFAULT, offset = 0, limit = 20)
            }
            val chapter = feed.items.firstOrNull()
                ?: error("MangaDex returned no chapters for the test manga")
            val server = withTimeout(API_TIMEOUT_MILLIS) { api.atHomeServer(chapter.id) }
            val file = server.fullQuality.firstOrNull()
                ?: error("MangaDex returned no page for chapter ${chapter.id.value}")
            val bytes = withTimeout(IMAGE_TIMEOUT_MILLIS) {
                fetcher.fetch("${server.baseUrl}/data/${server.hash}/$file")
            }
            assertTrue(bytes.size > 1000, "Page image of chapter ${chapter.id.value} was only ${bytes.size} bytes")
        } finally {
            imageClient.close()
        }
    }

    private companion object {
        val TEST_MANGA = MangaId("dc07afaa-643a-4bf4-a9d0-b21ecc101736")
        const val API_TIMEOUT_MILLIS = 60_000L
        const val IMAGE_TIMEOUT_MILLIS = 120_000L
    }
}
