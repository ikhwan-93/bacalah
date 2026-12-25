package app.bacalah.core.network

import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterPage
import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.MangaPage
import app.bacalah.core.model.MangaStatistics
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.Tag
import app.bacalah.core.model.resolve
import app.bacalah.core.network.dto.ApiEnvelope
import app.bacalah.core.network.dto.ApiErrorEnvelope
import app.bacalah.core.network.dto.ChapterDto
import app.bacalah.core.network.dto.MangaDto
import app.bacalah.core.network.dto.StatisticsEnvelope
import app.bacalah.core.network.dto.TagDto
import app.bacalah.core.network.dto.toModel
import io.ktor.client.HttpClient
import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.call.body
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import io.ktor.serialization.ContentConvertException
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

class KtorMangaDexApi(
    private val client: HttpClient,
    private val scheduler: RequestScheduler,
) : MangaDexApi {
    override suspend fun popular(policy: ContentPolicy, offset: Int, limit: Int): MangaPage =
        mangaPage("/manga", policy, offset, limit) {
            add("order[followedCount]", "desc")
            add("status[]", PublicationStatus.ONGOING.wire)
        }

    override suspend fun latestUpdates(policy: ContentPolicy, offset: Int, limit: Int): MangaPage =
        mangaPage("/manga", policy, offset, limit) {
            add("order[latestUploadedChapter]", "desc")
        }

    @Suppress("UNUSED_PARAMETER")
    override suspend fun latestChapters(chapterIds: List<ChapterId>, language: String, limit: Int): List<Chapter> {
        if (chapterIds.isEmpty()) return emptyList()
        val url = ApiUrl("/chapter").apply {
            addAll("ids[]", chapterIds.map { it.value })
            addAll("contentRating[]", ALL_CONTENT_RATINGS)
            addAll("includes[]", listOf("scanlation_group"))
            add("limit", limit)
        }.build()
        val envelope = request(url) { client.get(it).body<PagedEnvelope<List<ChapterDto>>>() }
        return envelope.data.mapNotNull { dto ->
            val mangaId = dto.relationships.firstOrNull { it.type == "manga" }?.id ?: return@mapNotNull null
            dto.toModel(MangaId(mangaId))
        }
    }

    override suspend fun search(
        filters: MangaSearchFilters,
        policy: ContentPolicy,
        offset: Int,
        limit: Int,
    ): MangaPage = mangaPage("/manga", policy, offset, limit) {
        add("order[${filters.sort.orderKey}]", filters.sort.orderDir)
        if (filters.title.isNotBlank()) add("title", filters.title)
        addAll("status[]", filters.status.map { it.wire })
        addAll("includedTags[]", filters.includedTags)
        addAll("excludedTags[]", filters.excludedTags)
        filters.year?.let { add("year", it) }
        addAll("publicationDemographic[]", filters.demographics)
    }

    override suspend fun manga(ids: List<MangaId>, language: String): List<Manga> =
        ids.chunked(BATCH_SIZE).flatMap { chunk ->
            val url = ApiUrl("/manga").apply {
                addAll("ids[]", chunk.map { it.value })
                addAll("contentRating[]", ALL_CONTENT_RATINGS)
                addAll("includes[]", MANGA_INCLUDES)
                add("limit", BATCH_SIZE)
                add("offset", 0)
            }.build()
            val envelope = request(url) { client.get(it).body<ApiEnvelope<List<MangaDto>>>() }
            envelope.data.map { it.toModel(language) }
        }

    override suspend fun statistics(ids: List<MangaId>): Map<MangaId, MangaStatistics> =
        ids.chunked(BATCH_SIZE).flatMap { chunk ->
            val url = ApiUrl("/statistics/manga").apply {
                addAll("manga[]", chunk.map { it.value })
            }.build()
            val envelope = request(url) { client.get(it).body<StatisticsEnvelope>() }
            envelope.statistics.map { (id, dto) ->
                val mangaId = MangaId(id)
                mangaId to dto.toModel(mangaId)
            }
        }.toMap()

    override suspend fun statistics(mangaId: MangaId): MangaStatistics {
        val url = ApiUrl("/statistics/manga/${mangaId.value.encodeURLPathPart()}").build()
        val envelope = request(url) { client.get(it).body<StatisticsEnvelope>() }
        val dto = envelope.statistics[mangaId.value]
            ?: throw MangaDexException.Unexpected("No statistics for manga ${mangaId.value}", null)
        return dto.toModel(mangaId)
    }

    override suspend fun chapters(
        mangaId: MangaId,
        policy: ContentPolicy,
        offset: Int,
        limit: Int,
    ): ChapterPage {
        val url = ApiUrl("/manga/${mangaId.value.encodeURLPathPart()}/feed").apply {
            addAll("translatedLanguage[]", policy.languages)
            addAll("includes[]", listOf("scanlation_group"))
            add("order[volume]", "asc")
            add("order[chapter]", "asc")
            addAll("contentRating[]", policy.ratings.map { it.wire })
            add("limit", limit)
            add("offset", offset)
        }.build()
        val envelope = request(url) { client.get(it).body<PagedEnvelope<List<ChapterDto>>>() }
        return ChapterPage(envelope.data.map { it.toModel(mangaId) }, envelope.offset, envelope.total)
    }

    override suspend fun chapter(chapterId: ChapterId): Chapter? {
        val url = ApiUrl("/chapter/${chapterId.value.encodeURLPathPart()}").apply {
            addAll("includes[]", listOf("scanlation_group"))
        }.build()
        return try {
            val envelope = request(url) { client.get(it).body<ApiEnvelope<ChapterDto>>() }
            val dto = envelope.data
            val mangaId = dto.relationships.firstOrNull { it.type == "manga" }?.id
                ?: throw MangaDexException.Unexpected("Chapter ${chapterId.value} has no manga relationship", null)
            dto.toModel(MangaId(mangaId))
        } catch (e: MangaDexException.NotFound) {
            null
        }
    }

    override suspend fun atHomeServer(chapterId: ChapterId): AtHomeServer {
        val url = ApiUrl("/at-home/server/${chapterId.value.encodeURLPathPart()}").build()
        val envelope = request(url) { client.get(it).body<AtHomeServerEnvelope>() }
        return AtHomeServer(
            baseUrl = envelope.baseUrl,
            hash = envelope.chapter.hash,
            fullQuality = envelope.chapter.data,
            dataSaver = envelope.chapter.dataSaver,
        )
    }

    override suspend fun tags(): List<Tag> {
        val url = ApiUrl("/manga/tag").build()
        val envelope = request(url) { client.get(it).body<ApiEnvelope<List<TagDto>>>() }
        return envelope.data.map { Tag(it.id, it.attributes.name.resolve("en") ?: "", it.attributes.group) }
    }

    private suspend fun mangaPage(
        path: String,
        policy: ContentPolicy,
        offset: Int,
        limit: Int,
        extra: ApiUrl.() -> Unit,
    ): MangaPage {
        val url = ApiUrl(path).apply {
            addAll("contentRating[]", policy.ratings.map { it.wire })
            addAll("availableTranslatedLanguage[]", policy.languages)
            add("hasAvailableChapters", "true")
            addAll("includes[]", MANGA_INCLUDES)
            add("limit", limit)
            add("offset", offset)
            extra()
        }.build()
        val envelope = request(url) { client.get(it).body<PagedEnvelope<List<MangaDto>>>() }
        val language = policy.languages.firstOrNull() ?: "en"
        return MangaPage(envelope.data.map { it.toModel(language) }, envelope.offset, envelope.total)
    }

    private suspend fun <T> request(pathAndQuery: String, block: suspend (url: String) -> T): T =
        scheduler.run(key = pathAndQuery) {
            try {
                block("$BASE_URL$pathAndQuery")
            } catch (e: ResponseException) {
                throw e.toMangaDexException()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConnectTimeoutException) {
                throw MangaDexException.Network(e)
            } catch (e: HttpRequestTimeoutException) {
                throw MangaDexException.Network(e)
            } catch (e: IOException) {
                throw MangaDexException.Network(e)
            } catch (e: ContentConvertException) {
                throw MangaDexException.Unexpected("Could not decode MangaDex response", e)
            } catch (e: NoTransformationFoundException) {
                throw MangaDexException.Unexpected("Could not decode MangaDex response", e)
            } catch (e: SerializationException) {
                throw MangaDexException.Unexpected("Could not decode MangaDex response", e)
            }
        }

    private suspend fun ResponseException.toMangaDexException(): MangaDexException {
        val status = response.status.value
        val body = try {
            response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            ""
        }
        val detail = errorDetail(body, response.status.description)
        return when {
            status == 429 -> MangaDexException.Throttled(
                response.headers["x-ratelimit-retry-in"]?.trim()?.toLongOrNull(),
            )
            status == 404 -> MangaDexException.NotFound(detail)
            status in 500..599 -> MangaDexException.Server(status, detail)
            else -> MangaDexException.Client(status, detail)
        }
    }

    private fun errorDetail(body: String, fallback: String): String {
        val envelope = try {
            MangaDexJson.decodeFromString<ApiErrorEnvelope>(body)
        } catch (_: SerializationException) {
            null
        }
        val fromEnvelope = envelope?.errors
            ?.mapNotNull { it.detail ?: it.title }
            ?.filter { it.isNotBlank() }
            ?.joinToString("; ")
        return fromEnvelope?.takeIf { it.isNotBlank() }
            ?: body.takeIf { it.isNotBlank() }
            ?: fallback
    }

    private class ApiUrl(private val path: String) {
        private val parameters = mutableListOf<String>()

        fun add(name: String, value: String) {
            parameters += "$name=${value.encodeURLParameter(spaceToPlus = true)}"
        }

        fun add(name: String, value: Int) {
            add(name, value.toString())
        }

        fun addAll(name: String, values: Iterable<String>) {
            values.forEach { add(name, it) }
        }

        fun build(): String {
            val query = parameters.joinToString("&")
            return if (query.isEmpty()) path else "$path?$query"
        }
    }

    private companion object {
        const val BASE_URL = "https://api.mangadex.org"
        const val BATCH_SIZE = 100
        val MANGA_INCLUDES = listOf("cover_art", "author", "artist")

        /** Every rating MangaDex accepts: explicit-ID lookups must resolve adult titles too, and never [ContentRating.UNKNOWN]. */
        val ALL_CONTENT_RATINGS = listOf(
            ContentRating.SAFE,
            ContentRating.SUGGESTIVE,
            ContentRating.EROTICA,
            ContentRating.PORNOGRAPHIC,
        ).map { it.wire }
    }
}

@Serializable
internal data class PagedEnvelope<T>(
    val result: String,
    val data: T,
    val offset: Int = 0,
    val total: Int = 0,
)

@Serializable
internal data class AtHomeServerEnvelope(
    val result: String,
    val baseUrl: String,
    val chapter: AtHomeChapterDto,
)

@Serializable
internal data class AtHomeChapterDto(
    val hash: String,
    val data: List<String> = emptyList(),
    val dataSaver: List<String> = emptyList(),
)
