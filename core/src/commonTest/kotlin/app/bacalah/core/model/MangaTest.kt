package app.bacalah.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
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

    private fun manga(coverFileName: String?) = Manga(
        id = MangaId("manga-1"), title = "Title", altTitles = emptyList(), description = null,
        coverFileName = coverFileName, authors = emptyList(), artists = emptyList(), tags = emptyList(),
        status = PublicationStatus.ONGOING, year = null, contentRating = ContentRating.SAFE,
        originalLanguage = "ja", availableLanguages = listOf("en"), lastVolume = null,
        lastChapter = null, updatedAt = Instant.parse("2025-02-16T14:35:54Z"),
    )
}
