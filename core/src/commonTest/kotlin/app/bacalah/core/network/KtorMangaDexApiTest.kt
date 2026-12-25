package app.bacalah.core.network

import app.bacalah.core.AppInfo
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.model.SearchSort
import app.bacalah.core.model.Tag
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class KtorMangaDexApiTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): KtorMangaDexApi {
        val engine = MockEngine { request ->
            requests += request
            handler(request)
        }
        val factory = object : HttpClientEngineFactory<HttpClientEngineConfig> {
            override fun create(block: HttpClientEngineConfig.() -> Unit): HttpClientEngine = engine
        }
        return KtorMangaDexApi(HttpClientFactory.create(factory, "test"), RequestScheduler())
    }

    private fun MockRequestHandleScope.respondJson(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        headers: Headers = jsonHeaders(),
    ): HttpResponseData = respond(body, status, headers)

    private fun jsonHeaders(vararg extra: Pair<String, String>): Headers = Headers.build {
        append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        extra.forEach { (name, value) -> append(name, value) }
    }

    @Test fun array_parameters_are_repeated_not_comma_joined() = runTest {
        val api = api { respondJson(MANGA_PAGE_JSON) }
        val page = api.popular(ContentPolicy.DEFAULT, offset = 0, limit = 20)

        val query = requests.single().url.toString()
        assertTrue(query.contains("contentRating[]=safe&contentRating[]=suggestive"), query)
        assertTrue(query.contains("availableTranslatedLanguage[]=en"), query)
        assertTrue(query.contains("includes[]=cover_art&includes[]=author"), query)
        assertTrue(query.contains("includes[]=artist"), query)
        assertTrue(query.contains("status[]=ongoing"), query)
        assertFalse(query.contains("contentRating[]=safe,suggestive"), query)
        assertFalse(query.contains("includes[]=cover_art,author,artist"), query)
        assertEquals(1, page.items.size)
        assertEquals(0, page.offset)
        assertEquals(1, page.total)
        assertFalse(page.hasMore)
    }

    @Test fun every_request_sends_user_agent_and_json_accept() = runTest {
        val api = api { request ->
            if (request.url.encodedPath.endsWith("/manga/tag")) respondJson(TAGS_JSON) else respondJson(MANGA_PAGE_JSON)
        }
        api.tags()
        api.popular(ContentPolicy.DEFAULT, 0, 20)

        assertEquals(2, requests.size)
        requests.forEach { request ->
            assertEquals(AppInfo.userAgent("test"), request.headers[HttpHeaders.UserAgent])
            assertTrue(request.headers[HttpHeaders.Accept].orEmpty().contains("application/json"))
            assertTrue(request.url.toString().startsWith("https://api.mangadex.org/"), request.url.toString())
        }
    }

    @Test fun popular_is_ordered_by_followed_count_desc() = runTest {
        val api = api { respondJson(MANGA_PAGE_JSON) }
        api.popular(ContentPolicy.DEFAULT, 0, 20)

        val query = requests.single().url.toString()
        assertTrue(query.contains("order[followedCount]=desc"), query)
        assertTrue(query.contains("status[]=ongoing"), query)
    }

    @Test fun latest_updates_is_ordered_by_latest_uploaded_chapter_desc() = runTest {
        val api = api { respondJson(MANGA_PAGE_JSON) }
        api.latestUpdates(ContentPolicy.DEFAULT, 0, 20)

        val query = requests.single().url.toString()
        assertTrue(query.contains("order[latestUploadedChapter]=desc"), query)
        assertFalse(query.contains("order[followedCount]"), query)
        assertFalse(query.contains("status[]=ongoing"), query)
    }

    @Test fun search_sends_title_and_filters() = runTest {
        val api = api { respondJson(MANGA_PAGE_JSON) }
        api.search(
            MangaSearchFilters(
                title = "prison",
                status = listOf(PublicationStatus.ONGOING, PublicationStatus.COMPLETED),
                includedTags = listOf("tag-a", "tag-b"),
                excludedTags = listOf("tag-c"),
                year = 2023,
                demographics = listOf("josei", "shounen"),
            ),
            ContentPolicy.DEFAULT,
            offset = 0,
            limit = 20,
        )

        val query = requests.single().url.toString()
        assertTrue(query.contains("order[followedCount]=desc"), query)
        assertTrue(query.contains("title=prison"), query)
        assertTrue(query.contains("status[]=ongoing"), query)
        assertTrue(query.contains("status[]=completed"), query)
        assertTrue(query.contains("includedTags[]=tag-a"), query)
        assertTrue(query.contains("includedTags[]=tag-b"), query)
        assertTrue(query.contains("excludedTags[]=tag-c"), query)
        assertTrue(query.contains("year=2023"), query)
        assertTrue(query.contains("publicationDemographic[]=josei"), query)
        assertTrue(query.contains("publicationDemographic[]=shounen"), query)
    }

    @Test fun search_orders_by_requested_sort() = runTest {
        val api = api { respondJson(MANGA_PAGE_JSON) }

        api.search(MangaSearchFilters(sort = SearchSort.LATEST_UPLOAD), ContentPolicy.DEFAULT, offset = 0, limit = 20)
        val latestQuery = requests.removeAt(0).url.toString()
        assertTrue(latestQuery.contains("order[latestUploadedChapter]=desc"), latestQuery)
        assertFalse(latestQuery.contains("order[followedCount]"), latestQuery)

        api.search(MangaSearchFilters(sort = SearchSort.RATING), ContentPolicy.DEFAULT, offset = 0, limit = 20)
        val ratingQuery = requests.removeAt(0).url.toString()
        assertTrue(ratingQuery.contains("order[rating]=desc"), ratingQuery)
        assertFalse(ratingQuery.contains("order[followedCount]"), ratingQuery)

        api.search(MangaSearchFilters(title = "prison"), ContentPolicy.DEFAULT, offset = 0, limit = 20)
        val defaultQuery = requests.removeAt(0).url.toString()
        assertTrue(defaultQuery.contains("order[followedCount]=desc"), defaultQuery)
        assertTrue(defaultQuery.contains("title=prison"), defaultQuery)
    }

    @Test fun search_omits_title_when_blank() = runTest {
        val api = api { respondJson(MANGA_PAGE_JSON) }
        api.search(MangaSearchFilters(title = "   "), ContentPolicy.DEFAULT, 0, 20)

        val query = requests.single().url.toString()
        assertFalse(query.contains("title="), query)
        assertTrue(query.contains("order[followedCount]=desc"), query)
    }

    @Test fun manga_ids_are_sent_in_batches_of_100() = runTest {
        val api = api { request ->
            val ids = request.url.parameters.getAll("ids[]").orEmpty()
            val data = ids.joinToString(",") { id ->
                """{"id":"$id","type":"manga","attributes":{"title":{"en":"Title $id"},"originalLanguage":"en"}}"""
            }
            respondJson(
                """{"result":"ok","response":"collection","data":[$data],"limit":100,"offset":0,"total":${ids.size}}""",
            )
        }
        val ids = (1..250).map { MangaId("manga-$it") }
        val manga = api.manga(ids, "en")

        assertEquals(3, requests.size)
        assertEquals(listOf(100, 100, 50), requests.map { it.url.parameters.getAll("ids[]").orEmpty().size })
        requests.forEach { request ->
            val query = request.url.toString()
            assertTrue(query.contains("includes[]=cover_art&includes[]=author"), query)
            assertTrue(query.contains("includes[]=artist"), query)
            assertTrue(query.contains("limit=100"), query)
            assertEquals(ALL_RATING_PARAMS, request.url.parameters.getAll("contentRating[]"))
        }
        assertEquals(ids, manga.map { it.id })
        assertEquals("Title manga-1", manga.first().title)
    }

    @Test fun chapter_feed_filters_language_and_includes_groups() = runTest {
        val api = api { respondJson(FEED_JSON) }
        val policy = ContentPolicy.DEFAULT.copy(languages = listOf("en", "id"))
        val page = api.chapters(MangaId("manga-1"), policy, offset = 0, limit = 20)

        val request = requests.single()
        assertTrue(request.url.encodedPath.endsWith("/manga/manga-1/feed"), request.url.toString())
        val query = request.url.toString()
        assertTrue(query.contains("translatedLanguage[]=en&translatedLanguage[]=id"), query)
        assertTrue(query.contains("includes[]=scanlation_group"), query)
        assertTrue(query.contains("order[volume]=asc"), query)
        assertTrue(query.contains("order[chapter]=asc"), query)
        assertTrue(query.contains("contentRating[]=safe&contentRating[]=suggestive"), query)
        assertTrue(query.contains("limit=20"), query)
        assertTrue(query.contains("offset=0"), query)
        assertEquals(1, page.items.size)
        assertEquals(listOf(ScanlationGroup(GroupId("group-1"), "Group")), page.items.single().groups)
        assertEquals(1, page.total)
        assertFalse(page.hasMore)
    }

    @Test fun chapter_by_id_includes_its_group() = runTest {
        val api = api { respondJson(CHAPTER_JSON) }
        val chapter = assertNotNull(api.chapter(ChapterId("chapter-1")))

        val request = requests.single()
        assertTrue(request.url.encodedPath.endsWith("/chapter/chapter-1"), request.url.toString())
        assertTrue(request.url.toString().contains("includes[]=scanlation_group"), request.url.toString())
        assertEquals(ChapterId("chapter-1"), chapter.id)
        assertEquals(MangaId("manga-1"), chapter.mangaId)
        assertEquals(listOf(ScanlationGroup(GroupId("group-1"), "Group")), chapter.groups)
    }

    @Test fun latest_chapters_queries_by_ids_without_language_filter_and_with_all_ratings() = runTest {
        val api = api { respondJson(LATEST_CHAPTERS_JSON) }
        val chapters = api.latestChapters(listOf(ChapterId("ch-1"), ChapterId("ch-2")), "en", 100)

        val request = requests.single()
        assertTrue(request.url.encodedPath.endsWith("/chapter"), request.url.toString())
        val query = request.url.toString()
        assertFalse(query.contains("translatedLanguage[]"), query)
        assertTrue(query.contains("limit=100"), query)
        assertFalse(query.contains("order[publishAt]"), query)
        assertTrue(request.url.parameters.getAll("manga").orEmpty().isEmpty(), query)
        assertTrue(request.url.parameters.getAll("manga[]").orEmpty().isEmpty(), query)
        assertEquals(listOf("ch-1", "ch-2"), request.url.parameters.getAll("ids[]"))
        assertNull(request.url.parameters["translatedLanguage[]"])
        assertEquals(ALL_RATING_PARAMS, request.url.parameters.getAll("contentRating[]"))
        assertEquals("100", request.url.parameters["limit"])

        assertEquals(listOf(MangaId("manga-1"), MangaId("manga-2")), chapters.map { it.mangaId })
        assertEquals(listOf("ch-1", "ch-2"), chapters.map { it.id.value })
        assertEquals(listOf("162", "3"), chapters.map { it.number })
    }

    @Test fun latest_chapters_maps_a_chapter_uploaded_in_another_language() = runTest {
        val koreanChapter = """
            {
              "result": "ok",
              "response": "collection",
              "data": [
                {
                  "id": "ch-ko",
                  "type": "chapter",
                  "attributes": {
                    "volume": null,
                    "chapter": "42",
                    "title": null,
                    "translatedLanguage": "ko",
                    "pages": 14,
                    "publishAt": "2026-12-20T10:00:00+00:00",
                    "externalUrl": null,
                    "isUnavailable": false
                  },
                  "relationships": [ { "id": "manga-9", "type": "manga" } ]
                }
              ],
              "limit": 100,
              "offset": 0,
              "total": 1
            }
        """.trimIndent()
        val api = api { respondJson(koreanChapter) }
        val chapters = api.latestChapters(listOf(ChapterId("ch-ko")), "en", 100)

        assertEquals(listOf("ch-ko"), chapters.map { it.id.value })
        assertEquals(listOf("42"), chapters.map { it.number })
        assertEquals("ko", chapters.single().language)
        assertNull(requests.single().url.parameters["translatedLanguage[]"])
    }

    @Test fun latest_chapters_with_no_manga_ids_skips_request() = runTest {
        val api = api { respondJson(LATEST_CHAPTERS_JSON) }
        assertEquals(emptyList(), api.latestChapters(emptyList(), "en", 100))
        assertTrue(requests.isEmpty())
    }

    @Test fun chapter_not_found_returns_null() = runTest {
        val api = api { respondJson(NOT_FOUND_JSON, HttpStatusCode.NotFound) }
        assertNull(api.chapter(ChapterId("missing")))
        assertEquals(1, requests.size)
    }

    @Test fun response_429_maps_to_throttled_with_retry_in() = runTest {
        val api = api {
            respondJson(ERROR_JSON, HttpStatusCode.TooManyRequests, jsonHeaders("x-ratelimit-retry-in" to "7"))
        }
        val error = failsWith<MangaDexException.Throttled> { api.tags() }
        assertEquals(7L, error.retryInSeconds)
        assertEquals(4, requests.size)
        assertEquals(21_000L, currentTime)
    }

    @Test fun response_404_maps_to_not_found() = runTest {
        val api = api { respondJson(NOT_FOUND_JSON, HttpStatusCode.NotFound) }
        val error = failsWith<MangaDexException.NotFound> { api.popular(ContentPolicy.DEFAULT, 0, 20) }
        assertTrue(error.detail.contains("Manga not found"), error.detail)
        assertEquals(1, requests.size)
    }

    @Test fun response_500_maps_to_server_error() = runTest {
        val api = api { respondJson(SERVER_ERROR_JSON, HttpStatusCode.InternalServerError) }
        val error = failsWith<MangaDexException.Server> { api.tags() }
        assertEquals(500, error.status)
        assertTrue(error.detail.contains("Internal server error"), error.detail)
        assertEquals(3, requests.size)
        assertEquals(3_000L, currentTime)
    }

    @Test fun response_400_maps_to_client_error_with_detail() = runTest {
        val api = api { respondJson(BAD_REQUEST_JSON, HttpStatusCode.BadRequest) }
        val error = failsWith<MangaDexException.Client> { api.tags() }
        assertEquals(400, error.status)
        assertTrue(error.detail.contains("The property ids is not defined"), error.detail)
        assertEquals(1, requests.size)
    }

    @Test fun connection_failure_maps_to_network_error() = runTest {
        val api = api { throw ConnectTimeoutException("connect timed out") }
        val error = failsWith<MangaDexException.Network> { api.tags() }
        assertNotNull(error.cause)
        assertEquals(3, requests.size)
        assertEquals(3_000L, currentTime)
    }

    @Test fun io_failure_maps_to_network_error() = runTest {
        val api = api { throw IOException("connection reset") }
        val error = failsWith<MangaDexException.Network> { api.tags() }
        assertNotNull(error.cause)
        assertEquals(3, requests.size)
    }

    @Test fun batch_statistics_sends_manga_ids_in_batches_of_100_and_reads_follows() = runTest {
        val api = api { request ->
            val ids = request.url.parameters.getAll("manga[]").orEmpty()
            val stats = ids.joinToString(",") { id ->
                val n = id.removePrefix("manga-").toInt()
                """"$id":{"follows":$n,"rating":{"bayesian":8.0}}"""
            }
            respondJson("""{"result":"ok","statistics":{$stats}}""")
        }
        val ids = (1..250).map { MangaId("manga-$it") }
        val stats = api.statistics(ids)

        assertEquals(3, requests.size)
        assertEquals(listOf(100, 100, 50), requests.map { it.url.parameters.getAll("manga[]").orEmpty().size })
        assertEquals("manga-1", requests[0].url.parameters.getAll("manga[]")?.first())
        requests.forEach { request ->
            val query = request.url.toString()
            assertTrue(query.contains("manga[]="), query)
            assertFalse(query.contains("ids[]"), query)
        }
        assertEquals(250, stats.size)
        val first = assertNotNull(stats[MangaId("manga-1")])
        assertEquals(1L, first.follows)
        assertEquals(8.0, first.rating)
        assertNull(first.votes)
    }

    @Test fun single_statistics_includes_votes() = runTest {
        val api = api { respondJson(SINGLE_STATISTICS_JSON) }
        val stats = api.statistics(MangaId("manga-1"))

        val request = requests.single()
        assertTrue(request.url.encodedPath.endsWith("/statistics/manga/manga-1"), request.url.toString())
        assertEquals(MangaId("manga-1"), stats.mangaId)
        assertEquals(8.5, stats.rating)
        assertEquals(6, stats.votes)
        assertEquals(10L, stats.follows)
        assertEquals(8.2, stats.average)
        assertEquals(mapOf(1 to 1, 2 to 2, 10 to 3), stats.distribution)
        assertEquals(4, stats.comments)
    }

    @Test fun statistics_without_distribution_or_comments_leave_them_null_and_empty() = runTest {
        val api = api { respondJson("""{"result":"ok","statistics":{"manga-1":{"follows":1,"rating":{"bayesian":7.0}}}}""") }
        val stats = api.statistics(listOf(MangaId("manga-1"))).getValue(MangaId("manga-1"))
        assertNull(stats.average)
        assertEquals(emptyMap(), stats.distribution)
        assertNull(stats.comments)
        assertNull(stats.votes)
    }

    @Test fun at_home_server_maps_base_url_hash_and_pages() = runTest {
        val api = api { respondJson(AT_HOME_JSON) }
        val server = api.atHomeServer(ChapterId("chapter-1"))

        val request = requests.single()
        assertTrue(request.url.encodedPath.endsWith("/at-home/server/chapter-1"), request.url.toString())
        assertEquals("https://uploads.mangadex.org", server.baseUrl)
        assertEquals("abc123", server.hash)
        assertEquals(listOf("1.png", "2.png"), server.fullQuality)
        assertEquals(listOf("1.jpg", "2.jpg"), server.dataSaver)
    }

    @Test fun tags_maps_names_and_groups() = runTest {
        val api = api { respondJson(TAGS_JSON) }
        val tags = api.tags()

        val request = requests.single()
        assertTrue(request.url.encodedPath.endsWith("/manga/tag"), request.url.toString())
        assertEquals(listOf(Tag("tag-1", "Romance", "genre")), tags)
    }

    @Test fun identical_requests_in_flight_are_shared() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val api = api {
            firstStarted.complete(Unit)
            gate.await()
            respondJson(TAGS_JSON)
        }
        val first = async { api.tags() }
        firstStarted.await()

        val second = async { api.tags() }
        runCurrent()
        assertEquals(1, requests.size)

        gate.complete(Unit)
        assertEquals(listOf(Tag("tag-1", "Romance", "genre")), first.await())
        assertEquals(listOf(Tag("tag-1", "Romance", "genre")), second.await())
        assertEquals(1, requests.size)
    }

    private suspend inline fun <reified T : Throwable> failsWith(block: suspend () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.simpleName} but got $e", e)
        }
        throw AssertionError("Expected ${T::class.simpleName} but the call succeeded")
    }

    private companion object {
        private val ALL_RATING_PARAMS = listOf("safe", "suggestive", "erotica", "pornographic")
        private val MANGA_PAGE_JSON = """
            {
              "result": "ok",
              "response": "collection",
              "data": [
                {
                  "id": "manga-1",
                  "type": "manga",
                  "attributes": {
                    "title": { "en": "Prison" },
                    "originalLanguage": "ko",
                    "status": "ongoing",
                    "contentRating": "safe",
                    "updatedAt": "2025-02-16T14:35:54+00:00"
                  },
                  "relationships": [
                    { "id": "cover-1", "type": "cover_art", "attributes": { "fileName": "cover.png" } },
                    { "id": "author-1", "type": "author", "attributes": { "name": "Author" } },
                    { "id": "artist-1", "type": "artist", "attributes": { "name": "Artist" } }
                  ]
                }
              ],
              "limit": 20,
              "offset": 0,
              "total": 1
            }
        """.trimIndent()

        private val FEED_JSON = """
            {
              "result": "ok",
              "response": "collection",
              "data": [
                {
                  "id": "chapter-1",
                  "type": "chapter",
                  "attributes": {
                    "volume": "1",
                    "chapter": "1",
                    "title": "Start",
                    "translatedLanguage": "en",
                    "pages": 10,
                    "publishAt": "2023-10-31T16:26:57+00:00",
                    "externalUrl": null,
                    "isUnavailable": false
                  },
                  "relationships": [
                    { "id": "group-1", "type": "scanlation_group", "attributes": { "name": "Group" } },
                    { "id": "manga-1", "type": "manga" }
                  ]
                }
              ],
              "limit": 20,
              "offset": 0,
              "total": 1
            }
        """.trimIndent()

        private val CHAPTER_JSON = """
            {
              "result": "ok",
              "response": "entity",
              "data": {
                "id": "chapter-1",
                "type": "chapter",
                "attributes": {
                  "volume": "1",
                  "chapter": "1",
                  "title": "Start",
                  "translatedLanguage": "en",
                  "pages": 10,
                  "publishAt": "2023-10-31T16:26:57+00:00",
                  "externalUrl": null,
                  "isUnavailable": false
                },
                "relationships": [
                  { "id": "group-1", "type": "scanlation_group", "attributes": { "name": "Group" } },
                  { "id": "manga-1", "type": "manga" }
                ]
              }
            }
        """.trimIndent()

        private val LATEST_CHAPTERS_JSON = """
            {
              "result": "ok",
              "response": "collection",
              "data": [
                {
                  "id": "ch-1",
                  "type": "chapter",
                  "attributes": {
                    "volume": "15",
                    "chapter": "162",
                    "title": null,
                    "translatedLanguage": "en",
                    "pages": 18,
                    "publishAt": "2025-02-16T14:35:54+00:00",
                    "externalUrl": null,
                    "isUnavailable": false
                  },
                  "relationships": [
                    { "id": "group-1", "type": "scanlation_group", "attributes": { "name": "Group" } },
                    { "id": "manga-1", "type": "manga" }
                  ]
                },
                {
                  "id": "ch-2",
                  "type": "chapter",
                  "attributes": {
                    "volume": null,
                    "chapter": "3",
                    "title": null,
                    "translatedLanguage": "en",
                    "pages": 12,
                    "publishAt": "2025-02-15T10:00:00+00:00",
                    "externalUrl": null,
                    "isUnavailable": false
                  },
                  "relationships": [
                    { "id": "manga-2", "type": "manga" }
                  ]
                },
                {
                  "id": "chapter-c",
                  "type": "chapter",
                  "attributes": {
                    "volume": null,
                    "chapter": "4",
                    "title": null,
                    "translatedLanguage": "en",
                    "pages": 10,
                    "publishAt": "2025-02-14T10:00:00+00:00",
                    "externalUrl": null,
                    "isUnavailable": false
                  },
                  "relationships": [
                    { "id": "group-2", "type": "scanlation_group", "attributes": { "name": "Other Group" } }
                  ]
                }
              ],
              "limit": 100,
              "offset": 0,
              "total": 3
            }
        """.trimIndent()

        private val ERROR_JSON = """
            {
              "result": "error",
              "errors": [
                { "id": "err-429", "status": 429, "title": "too_many_requests", "detail": "Slow down" }
              ]
            }
        """.trimIndent()

        private val NOT_FOUND_JSON = """
            {
              "result": "error",
              "errors": [
                { "id": "err-404", "status": 404, "title": "not_found", "detail": "Manga not found" }
              ]
            }
        """.trimIndent()

        private val SERVER_ERROR_JSON = """
            {
              "result": "error",
              "errors": [
                { "id": "err-500", "status": 500, "title": "internal_server_error", "detail": "Internal server error" }
              ]
            }
        """.trimIndent()

        private val BAD_REQUEST_JSON = """
            {
              "result": "error",
              "errors": [
                {
                  "id": "err-400",
                  "status": 400,
                  "title": "validation_exception",
                  "detail": "Error validating : The property ids is not defined and the definition does not allow additional properties"
                }
              ]
            }
        """.trimIndent()

        private val TAGS_JSON = """
            {
              "result": "ok",
              "response": "collection",
              "data": [
                {
                  "id": "tag-1",
                  "type": "tag",
                  "attributes": { "name": { "en": "Romance" }, "group": "genre" }
                }
              ]
            }
        """.trimIndent()

        private val AT_HOME_JSON = """
            {
              "result": "ok",
              "baseUrl": "https://uploads.mangadex.org",
              "chapter": {
                "hash": "abc123",
                "data": ["1.png", "2.png"],
                "dataSaver": ["1.jpg", "2.jpg"]
              }
            }
        """.trimIndent()

        private val SINGLE_STATISTICS_JSON = """
            {
              "result": "ok",
              "statistics": {
                "manga-1": {
                  "follows": 10,
                  "comments": { "repliesCount": 4 },
                  "rating": {
                    "average": 8.2,
                    "bayesian": 8.5,
                    "distribution": { "1": 1, "2": 2, "10": 3 }
                  }
                }
              }
            }
        """.trimIndent()
    }
}
