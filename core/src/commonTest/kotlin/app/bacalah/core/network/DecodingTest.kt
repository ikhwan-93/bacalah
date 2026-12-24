package app.bacalah.core.network

import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.model.resolve
import app.bacalah.core.network.dto.ApiEnvelope
import app.bacalah.core.network.dto.ApiErrorEnvelope
import app.bacalah.core.network.dto.ChapterDto
import app.bacalah.core.network.dto.MangaDto
import app.bacalah.core.network.dto.StatisticsEnvelope
import app.bacalah.core.network.dto.toModel
import kotlin.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.SerializationException

class DecodingTest {
    private val mangaId = MangaId("dc07afaa-643a-4bf4-a9d0-b21ecc101736")

    @Test fun manga_maps_title_cover_authors_status_and_rating() {
        val manga = MangaDexJson.decodeFromString<ApiEnvelope<MangaDto>>(MANGA_JSON).data.toModel("en")
        assertEquals("I Met the Male Lead in Prison", manga.title)
        assertEquals(PublicationStatus.ONGOING, manga.status)
        assertEquals(ContentRating.SAFE, manga.contentRating)
        assertEquals(listOf("Some Author"), manga.authors)
        assertEquals("https://uploads.mangadex.org/covers/dc07afaa-643a-4bf4-a9d0-b21ecc101736/cover.png.256.jpg", manga.coverUrl)
        assertEquals(Instant.parse("2025-02-16T14:35:54+00:00"), manga.updatedAt)

        assertEquals(mangaId, manga.id)
        assertEquals(listOf("監獄で主人公に出会いました", "Gambangeseo", "I Met the Male Lead in Prison (2023)"), manga.altTitles)
        assertEquals("I met the male lead in the prison.", manga.description)
        assertEquals(listOf("Some Artist"), manga.artists)
        assertEquals(listOf("Romance"), manga.tags.map { it.name })
        assertEquals(2023, manga.year)
        assertEquals("ko", manga.originalLanguage)
        assertEquals(listOf("es-la", "fr", "en", "pl"), manga.availableLanguages)
        assertEquals("1", manga.lastVolume)
        assertEquals("54", manga.lastChapter)
        assertEquals("ec66e8e0-c7fd-4d91-af1f-359a868589c1", manga.latestUploadedChapterId)
    }

    @Test fun manga_without_latest_uploaded_chapter_maps_id_to_null() {
        val json = MANGA_JSON.replace(Regex(",\\s*\"latestUploadedChapter\": \"ec66e8e0-c7fd-4d91-af1f-359a868589c1\""), "")
        val manga = MangaDexJson.decodeFromString<ApiEnvelope<MangaDto>>(json).data.toModel("en")
        assertNull(manga.latestUploadedChapterId)
    }

    @Test fun manga_with_blank_latest_uploaded_chapter_maps_id_to_null() {
        val json = MANGA_JSON.replace("ec66e8e0-c7fd-4d91-af1f-359a868589c1", "")
        val manga = MangaDexJson.decodeFromString<ApiEnvelope<MangaDto>>(json).data.toModel("en")
        assertNull(manga.latestUploadedChapterId)
    }

    @Test fun legacy_status_words_map_to_their_current_meaning() {
        fun status(word: String): PublicationStatus =
            MangaDexJson.decodeFromString<ApiEnvelope<MangaDto>>(MANGA_JSON.replace("\"ongoing\"", "\"$word\"")).data.toModel("en").status

        assertEquals(PublicationStatus.ONGOING, status("releasing"))
        assertEquals(PublicationStatus.HIATUS, status("on_hiatus"))
        assertEquals(PublicationStatus.CANCELLED, status("discontinued"))
        assertEquals(PublicationStatus.UNKNOWN, status("something_new"))
    }

    @Test fun title_falls_back_to_english_then_any_title() {
        assertEquals("English Title", mapOf("ja" to "A", "en" to "English Title").resolve("id"))
        assertEquals("A", mapOf("ja" to "A").resolve("en"))
        assertNull(emptyMap<String, String>().resolve("en"))
    }

    @Test fun chapter_takes_groups_from_relationships_and_marks_external_as_unreadable() {
        val chapters = MangaDexJson.decodeFromString<ApiEnvelope<List<ChapterDto>>>(FEED_JSON).data.map { it.toModel(mangaId) }

        val first = chapters[0]
        assertEquals(ChapterId("5a9d1282-9b6b-4853-b18e-396d54f0fc52"), first.id)
        assertEquals(mangaId, first.mangaId)
        assertEquals("1", first.volume)
        assertEquals("1", first.number)
        assertEquals("The Beast", first.title)
        assertEquals("en", first.language)
        assertEquals(17, first.pages)
        assertEquals(Instant.parse("2023-10-31T16:26:57+00:00"), first.publishAt)
        assertNull(first.externalUrl)
        assertEquals(
            listOf(
                ScanlationGroup(GroupId("a4ae587f-9958-4250-a50f-45f9025dd8e0"), "Princess Alliance"),
                ScanlationGroup(GroupId("b4ae587f-9958-4250-a50f-45f9025dd8e0"), "Second Group"),
            ),
            first.groups,
        )
        assertTrue(first.readable)

        val external = chapters[1]
        assertEquals("https://example.com/read/2", external.externalUrl)
        assertFalse(external.readable)

        val unavailable = chapters[2]
        assertNull(unavailable.volume)
        assertNull(unavailable.number)
        assertNull(unavailable.title)
        assertTrue(unavailable.unavailable)
        assertFalse(unavailable.readable)
    }

    @Test fun statistics_decode_rating_votes_and_follows() {
        val statistics = MangaDexJson.decodeFromString<StatisticsEnvelope>(STATISTICS_JSON).statistics
            .entries.associate { MangaId(it.key) to it.value.toModel(MangaId(it.key)) }

        val full = checkNotNull(statistics[mangaId])
        assertEquals(8.091424943907189, full.rating)
        assertEquals(117, full.votes)
        assertEquals(2318L, full.follows)

        val withoutDistribution = checkNotNull(statistics[MangaId("32d76d19-8a05-4db0-9fc2-e0b0648fe9d0")])
        assertEquals(9.323092285225288, withoutDistribution.rating)
        assertNull(withoutDistribution.votes)
    }

    @Test fun error_envelope_decodes() {
        val envelope = MangaDexJson.decodeFromString<ApiErrorEnvelope>(ERROR_JSON)
        assertEquals("error", envelope.result)
        val error = envelope.errors.single()
        assertEquals(400, error.status)
        assertEquals("validation_exception", error.title)
        assertFalse(error.detail.isNullOrBlank())
    }

    @Test fun unknown_fields_are_ignored() {
        val manga = MangaDexJson.decodeFromString<ApiEnvelope<MangaDto>>(UNKNOWN_FIELDS_JSON).data.toModel("en")
        assertEquals("Known Title", manga.title)
        assertEquals(listOf("Known Author"), manga.authors)
        assertEquals("https://uploads.mangadex.org/covers/dc07afaa-643a-4bf4-a9d0-b21ecc101736/cover.jpg.256.jpg", manga.coverUrl)
    }

    @Test fun bad_timestamp_throws_serialization_exception() {
        val badDate = MANGA_JSON.replace("2025-02-16T14:35:54+00:00", "16 February 2025")
        assertFailsWith<SerializationException> { MangaDexJson.decodeFromString<ApiEnvelope<MangaDto>>(badDate) }
    }

    @Test fun default_policy_hides_adult_content() {
        assertEquals(listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE), ContentPolicy.DEFAULT.ratings)
        assertTrue(ContentPolicy.DEFAULT.withAdultContent(true).ratings.contains(ContentRating.PORNOGRAPHIC))
    }

    @Test fun unrecognised_content_rating_is_not_treated_as_safe() {
        fun rating(json: String): ContentRating =
            MangaDexJson.decodeFromString<ApiEnvelope<MangaDto>>(json).data.toModel("en").contentRating

        val line = "\"contentRating\": \"safe\","
        assertEquals(ContentRating.UNKNOWN, rating(MANGA_JSON.replace(line, "\"contentRating\": \"something_new\",")))
        assertEquals(ContentRating.UNKNOWN, rating(MANGA_JSON.replace(line, "")))
        assertEquals(ContentRating.EROTICA, rating(MANGA_JSON.replace(line, "\"contentRating\": \"erotica\",")))
    }

    @Test fun adult_policy_has_the_four_ratings_mangadex_accepts_and_never_unknown() {
        val adult = listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE, ContentRating.EROTICA, ContentRating.PORNOGRAPHIC)
        assertEquals(adult, ContentPolicy.DEFAULT.withAdultContent(true).ratings)
        assertFalse(ContentPolicy.DEFAULT.withAdultContent(true).ratings.contains(ContentRating.UNKNOWN))
        assertEquals(ContentPolicy.DEFAULT.ratings, ContentPolicy.DEFAULT.withAdultContent(false).ratings)
        assertFalse(ContentPolicy.DEFAULT.ratings.contains(ContentRating.UNKNOWN))
    }

    private companion object {
        private val MANGA_JSON = """
            {
              "result": "ok",
              "response": "entity",
              "data": {
                "id": "dc07afaa-643a-4bf4-a9d0-b21ecc101736",
                "type": "manga",
                "attributes": {
                  "title": { "ko": "감방에서 남자주인공을 만났습니다", "en": "I Met the Male Lead in Prison" },
                  "altTitles": [
                    { "ja": "監獄で主人公に出会いました" },
                    { "ko-ro": "Gambangeseo", "en": "I Met the Male Lead in Prison (2023)" }
                  ],
                  "description": { "en": "I met the male lead in the prison." },
                  "isLocked": false,
                  "links": { "mal": "164385" },
                  "originalLanguage": "ko",
                  "lastVolume": "1",
                  "lastChapter": "54",
                  "publicationDemographic": "josei",
                  "status": "ongoing",
                  "year": 2023,
                  "contentRating": "safe",
                  "tags": [
                    {
                      "id": "423e2eae-7a2-4a8b-ac03-a8351462d71d",
                      "type": "tag",
                      "attributes": { "name": { "en": "Romance" }, "group": "genre", "version": 1 },
                      "relationships": []
                    }
                  ],
                  "state": "published",
                  "createdAt": "2023-10-31T16:22:45+00:00",
                  "updatedAt": "2025-02-16T14:35:54+00:00",
                  "version": 14,
                  "availableTranslatedLanguages": ["es-la", "fr", "en", "pl"],
                  "latestUploadedChapter": "ec66e8e0-c7fd-4d91-af1f-359a868589c1"
                },
                "relationships": [
                  {
                    "id": "714cd71e-85ad-497b-94f9-3c5c375f2bd4",
                    "type": "author",
                    "attributes": { "name": "Some Author", "imageUrl": null, "twitter": "", "biography": {} }
                  },
                  {
                    "id": "ee9b6a35-c679-4c04-8182-3a135808f0e9",
                    "type": "artist",
                    "attributes": { "name": "Some Artist", "imageUrl": null, "twitter": "", "biography": {} }
                  },
                  {
                    "id": "314de0a1-0783-4e86-a3b3-37b5afe21485",
                    "type": "cover_art",
                    "attributes": { "fileName": "cover.png", "description": "", "locale": "en", "volume": "1", "version": 1 }
                  },
                  { "id": "98dedab4-ab4e-4979-8662-5ca5820d2d4e", "type": "manga", "related": "preserialization" }
                ]
              }
            }
        """.trimIndent()

        private val FEED_JSON = """
            {
              "result": "ok",
              "response": "collection",
              "data": [
                {
                  "id": "5a9d1282-9b6b-4853-b18e-396d54f0fc52",
                  "type": "chapter",
                  "attributes": {
                    "volume": "1", "chapter": "1", "title": "The Beast", "translatedLanguage": "en",
                    "externalUrl": null, "isUnavailable": false, "pages": 17,
                    "publishAt": "2023-10-31T16:26:57+00:00", "readableAt": "2023-10-31T16:26:57+00:00",
                    "createdAt": "2023-10-31T16:26:57+00:00", "updatedAt": "2023-11-04T16:45:04+00:00", "version": 5
                  },
                  "relationships": [
                    {
                      "id": "a4ae587f-9958-4250-a50f-45f9025dd8e0",
                      "type": "scanlation_group",
                      "attributes": { "name": "Princess Alliance", "altNames": [], "locked": true, "website": null, "version": 23 }
                    },
                    { "id": "b4ae587f-9958-4250-a50f-45f9025dd8e0", "type": "scanlation_group", "attributes": { "name": "Second Group" } },
                    { "id": "dc07afaa-643a-4bf4-a9d0-b21ecc101736", "type": "manga" },
                    { "id": "a1641d05-782b-4d9b-aa1e-ff70d6fadca9", "type": "user", "attributes": { "username": "uploader" } }
                  ]
                },
                {
                  "id": "09fd595b-4846-4c34-8557-a24b9877c2a0",
                  "type": "chapter",
                  "attributes": {
                    "volume": "1", "chapter": "2", "title": null, "translatedLanguage": "en",
                    "externalUrl": "https://example.com/read/2", "isUnavailable": false, "pages": 15,
                    "publishAt": "2023-10-31T19:08:53+00:00"
                  },
                  "relationships": []
                },
                {
                  "id": "1c5a9d6e-4b0e-4c9d-9c6f-2f2f5e1c0a11",
                  "type": "chapter",
                  "attributes": {
                    "volume": "", "chapter": null, "title": null, "translatedLanguage": "en",
                    "externalUrl": null, "isUnavailable": true, "pages": 0,
                    "publishAt": "2023-11-05T10:00:00+00:00"
                  },
                  "relationships": []
                }
              ],
              "limit": 500,
              "offset": 0,
              "total": 3
            }
        """.trimIndent()

        private val STATISTICS_JSON = """
            {
              "result": "ok",
              "statistics": {
                "dc07afaa-643a-4bf4-a9d0-b21ecc101736": {
                  "comments": { "threadId": 1512809, "repliesCount": 0 },
                  "follows": 2318,
                  "rating": {
                    "average": 8.0684,
                    "bayesian": 8.091424943907189,
                    "distribution": { "1": 8, "2": 1, "3": 1, "4": 2, "5": 5, "6": 5, "7": 10, "8": 14, "9": 24, "10": 47 }
                  },
                  "unavailableChaptersCount": 3
                },
                "32d76d19-8a05-4db0-9fc2-e0b0648fe9d0": {
                  "comments": { "threadId": 73989, "repliesCount": 5046 },
                  "follows": 321353,
                  "rating": { "average": 9.3256, "bayesian": 9.323092285225288 },
                  "unavailableChaptersCount": 2410
                }
              }
            }
        """.trimIndent()

        private val ERROR_JSON = """
            {
              "result": "error",
              "errors": [
                {
                  "id": "9c346772-7b14-5982-b4b6-7a98d0757b9e",
                  "status": 400,
                  "title": "validation_exception",
                  "detail": "Error validating : The property ids is not defined and the definition does not allow additional properties",
                  "context": null
                }
              ]
            }
        """.trimIndent()

        private val UNKNOWN_FIELDS_JSON = """
            {
              "result": "ok",
              "response": "entity",
              "extraTopLevel": [1, 2, 3],
              "data": {
                "id": "dc07afaa-643a-4bf4-a9d0-b21ecc101736",
                "type": "manga",
                "extraOnData": { "nested": true },
                "attributes": {
                  "title": { "en": "Known Title" },
                  "altTitles": [],
                  "description": {},
                  "originalLanguage": "en",
                  "status": "releasing",
                  "contentRating": "suggestive",
                  "tags": [],
                  "updatedAt": "2025-02-16T14:35:54+00:00",
                  "extraOnAttributes": "ignored"
                },
                "relationships": [
                  { "id": "author-id", "type": "author", "attributes": { "name": "Known Author", "extra": 1 }, "extraOnRelationship": "ignored" },
                  { "id": "cover-id", "type": "cover_art", "attributes": { "fileName": "cover.jpg", "extra": 1 } }
                ]
              }
            }
        """.trimIndent()
    }
}
