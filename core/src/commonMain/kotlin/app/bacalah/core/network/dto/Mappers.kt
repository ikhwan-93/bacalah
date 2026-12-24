package app.bacalah.core.network.dto

import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.MangaStatistics
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.model.Tag
import app.bacalah.core.model.resolve
import kotlin.time.Instant

internal fun MangaDto.toModel(language: String): Manga {
    val id = MangaId(id)
    return Manga(
        id = id,
        title = attributes.title.resolve(language) ?: "",
        altTitles = attributes.altTitles.flatMap { it.values },
        description = attributes.description?.resolve(language),
        coverFileName = relationships.firstOrNull { it.type == "cover_art" }?.attributes?.fileName,
        authors = relationships.namesOf("author"),
        artists = relationships.namesOf("artist"),
        tags = attributes.tags.map { Tag(it.id, it.attributes.name.resolve(language) ?: "", it.attributes.group) },
        status = attributes.status.toPublicationStatus(),
        year = attributes.year,
        contentRating = attributes.contentRating.toContentRating(),
        originalLanguage = attributes.originalLanguage,
        availableLanguages = attributes.availableTranslatedLanguages,
        lastVolume = attributes.lastVolume?.takeIf { it.isNotBlank() },
        lastChapter = attributes.lastChapter?.takeIf { it.isNotBlank() },
        updatedAt = attributes.updatedAt ?: attributes.createdAt ?: Instant.fromEpochSeconds(0),
        latestUploadedChapterId = attributes.latestUploadedChapter?.takeIf { it.isNotBlank() },
    )
}

/** MangaDex sends the current status word and, for older entries, a legacy one. Anything else is [PublicationStatus.UNKNOWN]. */
private fun String?.toPublicationStatus(): PublicationStatus =
    PublicationStatus.entries.firstOrNull { it.wire == this }
        ?: when (this) {
            "releasing" -> PublicationStatus.ONGOING
            "on_hiatus" -> PublicationStatus.HIATUS
            "discontinued" -> PublicationStatus.CANCELLED
            else -> PublicationStatus.UNKNOWN
        }

/** A rating word the app does not know is [ContentRating.UNKNOWN], never [ContentRating.SAFE]. */
private fun String?.toContentRating(): ContentRating =
    ContentRating.entries.firstOrNull { it.wire == this } ?: ContentRating.UNKNOWN

private fun List<RelationshipDto>.namesOf(type: String): List<String> =
    filter { it.type == type }.mapNotNull { it.attributes?.name }

internal fun ChapterDto.toModel(mangaId: MangaId): Chapter = Chapter(
    id = ChapterId(id),
    mangaId = mangaId,
    volume = attributes.volume?.takeIf { it.isNotBlank() },
    number = attributes.chapter?.takeIf { it.isNotBlank() },
    title = attributes.title?.takeIf { it.isNotBlank() },
    language = attributes.translatedLanguage,
    pages = attributes.pages,
    publishAt = attributes.publishAt,
    externalUrl = attributes.externalUrl,
    unavailable = attributes.isUnavailable,
    groups = relationships
        .filter { it.type == "scanlation_group" }
        .mapNotNull { group -> group.attributes?.name?.let { ScanlationGroup(GroupId(group.id), it) } },
)

internal fun StatisticsDto.toModel(mangaId: MangaId): MangaStatistics = MangaStatistics(
    mangaId = mangaId,
    rating = rating?.bayesian,
    votes = rating?.distribution?.values?.sum(),
    follows = follows,
    average = rating?.average,
    distribution = rating?.distribution.orEmpty().mapNotNull { (k, v) -> k.toIntOrNull()?.let { it to v } }.toMap(),
    comments = comments?.repliesCount,
)
