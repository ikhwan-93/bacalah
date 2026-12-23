package app.bacalah.core.network

import app.bacalah.core.model.MangaId
import app.bacalah.core.network.dto.ApiEnvelope
import app.bacalah.core.network.dto.ChapterDto
import app.bacalah.core.network.dto.MangaDto
import app.bacalah.core.network.dto.StatisticsEnvelope
import app.bacalah.core.network.dto.toModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Decodes the live MangaDex responses saved under `commonTest/resources/mangadex/`.
 *
 * This test lives in `jvmTest`, not `commonTest`, because it reads the files through the JVM class loader.
 * Their contents change over time, so the assertions only check that each response still decodes into the shape the app reads.
 */
class LiveFixtureDecodingTest {
    @Test fun live_manga_has_a_cover_and_authors() {
        val envelope = MangaDexJson.decodeFromString<ApiEnvelope<MangaDto>>(liveResponse("manga.json"))
        assertEquals("ok", envelope.result)

        val manga = envelope.data.toModel("en")
        val coverUrl = manga.coverUrl
        assertNotNull(coverUrl, "The live manga.json has no cover file name; re-download it with one includes[] parameter per relationship type")
        assertTrue(coverUrl.startsWith("https://uploads.mangadex.org/covers/${manga.id.value}/"))
        assertTrue(manga.authors.isNotEmpty(), "The live manga.json has no author names; re-download it with one includes[] parameter per relationship type")
    }

    @Test fun live_feed_decodes_chapters() {
        val envelope = MangaDexJson.decodeFromString<ApiEnvelope<List<ChapterDto>>>(liveResponse("feed.json"))
        assertEquals("ok", envelope.result)

        val chapters = envelope.data.map { it.toModel(mangaId) }
        assertTrue(chapters.isNotEmpty())
    }

    @Test fun live_statistics_decodes() {
        val envelope = MangaDexJson.decodeFromString<StatisticsEnvelope>(liveResponse("statistics.json"))
        assertEquals("ok", envelope.result)

        assertTrue(envelope.statistics.isNotEmpty())
    }

    private fun liveResponse(name: String): String =
        checkNotNull(javaClass.classLoader.getResourceAsStream("mangadex/$name")) { "Missing test resource mangadex/$name" }
            .bufferedReader().use { it.readText() }

    private companion object {
        private val mangaId = MangaId("dc07afaa-643a-4bf4-a9d0-b21ecc101736")
    }
}
