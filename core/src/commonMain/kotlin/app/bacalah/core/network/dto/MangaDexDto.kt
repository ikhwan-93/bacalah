package app.bacalah.core.network.dto

import app.bacalah.core.util.InstantSerializer
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/** Body of every successful MangaDex request. [data] is one entity or a list of entities. */
@Serializable
internal data class ApiEnvelope<T>(val result: String, val data: T)

/** Body of every failed MangaDex request. */
@Serializable
internal data class ApiErrorEnvelope(val result: String, val errors: List<ApiError>)

@Serializable
internal data class ApiError(val status: Int? = null, val title: String? = null, val detail: String? = null)

@Serializable
internal data class MangaDto(
    val id: String,
    val attributes: MangaAttributesDto,
    val relationships: List<RelationshipDto> = emptyList(),
)

@Serializable
internal data class MangaAttributesDto(
    val title: Map<String, String>,
    val altTitles: List<Map<String, String>> = emptyList(),
    val description: Map<String, String>? = null,
    val year: Int? = null,
    val status: String? = null,
    val contentRating: String? = null,
    val originalLanguage: String,
    val availableTranslatedLanguages: List<String> = emptyList(),
    val lastVolume: String? = null,
    val lastChapter: String? = null,
    val latestUploadedChapter: String? = null,
    val tags: List<TagDto> = emptyList(),
    @Serializable(with = InstantSerializer::class) val createdAt: Instant? = null,
    @Serializable(with = InstantSerializer::class) val updatedAt: Instant? = null,
)

@Serializable
internal data class TagDto(val id: String, val attributes: TagAttributesDto)

@Serializable
internal data class TagAttributesDto(val name: Map<String, String>, val group: String)

/**
 * An entry of a `relationships` list. Only the fields the app reads are declared:
 * `fileName` for `cover_art`, `name` for `author`, `artist` and `scanlation_group`.
 * The attributes are absent unless the response was requested with the matching `includes[]` parameter.
 */
@Serializable
internal data class RelationshipDto(val id: String, val type: String, val attributes: RelationshipAttributesDto? = null)

@Serializable
internal data class RelationshipAttributesDto(val fileName: String? = null, val name: String? = null)

@Serializable
internal data class ChapterDto(
    val id: String,
    val attributes: ChapterAttributesDto,
    val relationships: List<RelationshipDto> = emptyList(),
)

@Serializable
internal data class ChapterAttributesDto(
    val volume: String? = null,
    val chapter: String? = null,
    val title: String? = null,
    val translatedLanguage: String,
    val pages: Int,
    @Serializable(with = InstantSerializer::class) val publishAt: Instant,
    val externalUrl: String? = null,
    val isUnavailable: Boolean = false,
)

@Serializable
internal data class StatisticsEnvelope(val result: String, val statistics: Map<String, StatisticsDto>)

@Serializable
internal data class StatisticsDto(
    val rating: RatingDto? = null,
    val follows: Long,
    val comments: CommentsDto? = null,
)

@Serializable
internal data class CommentsDto(val repliesCount: Int? = null)

/** The rating distribution is only sent for single-manga requests, so it is null for batch statistics. */
@Serializable
internal data class RatingDto(
    val bayesian: Double? = null,
    val distribution: Map<String, Int>? = null,
    val average: Double? = null,
)
