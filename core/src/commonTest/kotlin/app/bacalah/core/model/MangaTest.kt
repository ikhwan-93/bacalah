package app.bacalah.core.model

import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Instant

class MangaTest {
    @Test fun cover_url_for_a_size_uses_the_cdn_suffix() {
        val manga = manga(coverFileName = "abc.png")
        assertEquals("https://uploads.mangadex.org/covers/manga-1/abc.png.256.jpg", manga.coverUrl)
        assertEquals("https://uploads.mangadex.org/covers/manga-1/abc.png.512.jpg", manga.coverUrl(512))
    }

    @Test fun cover_url_is_null_without_a_cover_file() {
        assertNull(manga(coverFileName = null).coverUrl)
        assertNull(manga(coverFileName = null).coverUrl(512))
    }

    @Test fun has_more_stops_at_ten_thousand_cap_even_when_total_is_larger() {
        assertEquals(true, MangaPage(List(50) { manga("a.png") }, offset = 9_900, total = 12_000).hasMore)
        assertEquals(false, MangaPage(List(100) { manga("a.png") }, offset = 9_900, total = 12_000).hasMore)
        assertEquals(false, MangaPage(List(20) { manga("a.png") }, offset = 10_000, total = 12_000).hasMore)
        assertEquals(true, ChapterPage(List(50) { chapter("c") }, offset = 9_900, total = 12_000).hasMore)
        assertEquals(false, ChapterPage(List(100) { chapter("c") }, offset = 9_900, total = 12_000).hasMore)
    }

    private fun chapter(id: String) = Chapter(
        id = ChapterId(id),
        mangaId = MangaId("manga-1"),
        volume = null,
        number = "1",
        title = null,
        language = "en",
        pages = 10,
        publishAt = Instant.parse("2025-02-16T14:35:54Z"),
        externalUrl = null,
        unavailable = false,
        groups = emptyList(),
    )

    private fun manga(coverFileName: String?) = Manga(
        id = MangaId("manga-1"), title = "Title", altTitles = emptyList(), description = null,
        coverFileName = coverFileName, authors = emptyList(), artists = emptyList(), tags = emptyList(),
        status = PublicationStatus.ONGOING, year = null, contentRating = ContentRating.SAFE,
        originalLanguage = "ja", availableLanguages = listOf("en"), lastVolume = null,
        lastChapter = null, updatedAt = Instant.parse("2025-02-16T14:35:54Z"),
    )
}
