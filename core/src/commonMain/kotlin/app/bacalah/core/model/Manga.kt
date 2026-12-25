package app.bacalah.core.model

import kotlin.time.Instant

enum class PublicationStatus {
    ONGOING,
    HIATUS,
    COMPLETED,
    CANCELLED,
    UNKNOWN,
    ;

    val wire: String = name.lowercase()
}

data class Tag(val id: String, val name: String, val group: String)

data class Manga(
    val id: MangaId,
    val title: String,
    val altTitles: List<String>,
    val description: String?,
    val coverFileName: String?,
    val authors: List<String>,
    val artists: List<String>,
    val tags: List<Tag>,
    val status: PublicationStatus,
    val year: Int?,
    val contentRating: ContentRating,
    val originalLanguage: String,
    val availableLanguages: List<String>,
    val lastVolume: String?,
    val lastChapter: String?,
    val updatedAt: Instant,
    val latestUploadedChapterId: String? = null,
) {
    val coverUrl: String?
        get() = coverUrl(256)

    fun coverUrl(size: Int): String? = coverFileName?.let { "https://uploads.mangadex.org/covers/${id.value}/$it.$size.jpg" }
}

/** MangaDex rejects offsets at or above 10,000, so `hasMore` stops there even when [MangaPage.total] is larger. */
private const val MAX_PAGE_OFFSET = 10_000

data class MangaPage(val items: List<Manga>, val offset: Int, val total: Int) {
    val hasMore: Boolean
        get() = offset + items.size < total && offset + items.size < MAX_PAGE_OFFSET
}

data class ChapterPage(val items: List<Chapter>, val offset: Int, val total: Int) {
    val hasMore: Boolean
        get() = offset + items.size < total && offset + items.size < MAX_PAGE_OFFSET
}

/** [votes] is the sum of the rating distribution; it is null when MangaDex did not send a distribution. */
data class MangaStatistics(
    val mangaId: MangaId,
    val rating: Double?,
    val votes: Int?,
    val follows: Long,
    val average: Double? = null,
    val distribution: Map<Int, Int> = emptyMap(),
    val comments: Int? = null,
)

/**
 * Picks a localized value: the one for [language], else the English one, else any one that is present.
 */
fun Map<String, String>.resolve(language: String): String? = this[language] ?: this["en"] ?: values.firstOrNull()
