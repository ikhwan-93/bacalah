package app.bacalah.core.data

import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.Tag
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Encodes the rich [Manga] fields that the `manga` SQL table does not persist into [SettingsRepository] strings so
 * offline [MangaRepository.storedManga] can return full details without a database migration.
 */
internal object MangaMetaCodec {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    internal data class TagMeta(val id: String, val name: String, val group: String)

    @Serializable
    internal data class Meta(
        val id: String,
        val title: String,
        val altTitles: List<String> = emptyList(),
        val description: String? = null,
        val coverFileName: String? = null,
        val authors: List<String> = emptyList(),
        val artists: List<String> = emptyList(),
        val tags: List<TagMeta> = emptyList(),
        val status: String,
        val year: Int? = null,
        val contentRatingWire: String,
        val originalLanguage: String = "",
        val availableLanguages: List<String> = emptyList(),
        val lastVolume: String? = null,
        val lastChapter: String? = null,
        val updatedAtEpochMillis: Long,
        val latestUploadedChapterId: String? = null,
    )

    fun encode(manga: Manga): String = json.encodeToString(
        Meta(
            id = manga.id.value,
            title = manga.title,
            altTitles = manga.altTitles,
            description = manga.description,
            coverFileName = manga.coverFileName,
            authors = manga.authors,
            artists = manga.artists,
            tags = manga.tags.map { TagMeta(it.id, it.name, it.group) },
            status = manga.status.name,
            year = manga.year,
            contentRatingWire = manga.contentRating.wire,
            originalLanguage = manga.originalLanguage,
            availableLanguages = manga.availableLanguages,
            lastVolume = manga.lastVolume,
            lastChapter = manga.lastChapter,
            updatedAtEpochMillis = manga.updatedAt.toEpochMilliseconds(),
            latestUploadedChapterId = manga.latestUploadedChapterId,
        ),
    )

    fun decode(json: String): Manga? = runCatching {
        this.json.decodeFromString<Meta>(json).let { meta ->
            Manga(
                id = MangaId(meta.id),
                title = meta.title,
                altTitles = meta.altTitles,
                description = meta.description,
                coverFileName = meta.coverFileName,
                authors = meta.authors,
                artists = meta.artists,
                tags = meta.tags.map { Tag(it.id, it.name, it.group) },
                status = PublicationStatus.entries.firstOrNull { it.name == meta.status } ?: PublicationStatus.UNKNOWN,
                year = meta.year,
                contentRating = ContentRating.entries.firstOrNull { it.wire == meta.contentRatingWire }
                    ?: ContentRating.UNKNOWN,
                originalLanguage = meta.originalLanguage,
                availableLanguages = meta.availableLanguages,
                lastVolume = meta.lastVolume,
                lastChapter = meta.lastChapter,
                updatedAt = Instant.fromEpochMilliseconds(meta.updatedAtEpochMillis),
                latestUploadedChapterId = meta.latestUploadedChapterId,
            )
        }
    }.getOrNull()
}
