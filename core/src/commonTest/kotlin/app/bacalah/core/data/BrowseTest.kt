package app.bacalah.core.data

import app.bacalah.core.FakeMangaDexApi
import app.bacalah.core.LatestChaptersCall
import app.bacalah.core.PageCall
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.MangaPage
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.Tag
import app.bacalah.core.network.MangaDexException
import app.bacalah.core.network.MangaSearchFilters
import app.bacalah.core.testSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class BrowseTest {
    @Test fun popular_passes_default_content_policy() = runTest {
        val fake = FakeMangaDexApi()
        val repository = HomeRepository(fake, testSettings())

        repository.popular()

        val call = fake.popularCalls.single()
        assertEquals(listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE), call.policy.ratings)
        assertEquals(listOf("en"), call.policy.languages)
        assertEquals(0, call.offset)
        assertEquals(PAGE_SIZE, call.limit)
        assertTrue(fake.latestUpdatesCalls.isEmpty())
    }

    @Test fun popular_uses_cached_result_within_ttl() = runTest {
        val fake = FakeMangaDexApi()
        val cached = page("cached")
        fake.popularResults += cached
        val repository = HomeRepository(fake, testSettings(), clock = { currentTime })

        val first = repository.popular()
        advanceTimeBy(14_999)
        val second = repository.popular()

        assertEquals(1, fake.popularCalls.size)
        assertEquals(cached, first)
        assertEquals(cached, second)
        assertSame(first, second)
    }

    @Test fun popular_refetches_after_ttl() = runTest {
        val fake = FakeMangaDexApi()
        val first = page("first")
        val second = page("second")
        fake.popularResults += first
        fake.popularResults += second
        val repository = HomeRepository(fake, testSettings(), clock = { currentTime })

        assertEquals(first, repository.popular())
        advanceTimeBy(15_001)
        assertEquals(second, repository.popular())

        assertEquals(2, fake.popularCalls.size)
    }

    @Test fun failed_load_is_not_cached() = runTest {
        val fake = FakeMangaDexApi()
        val failure = MangaDexException.Network(null)
        fake.failure = failure
        val repository = HomeRepository(fake, testSettings(), clock = { currentTime })

        val error = failsWith<MangaDexException.Network> { repository.popular() }

        assertSame(failure, error)
        assertEquals(1, fake.popularCalls.size)

        val recovered = page("recovered")
        fake.failure = null
        fake.popularResults += recovered

        assertEquals(recovered, repository.popular())
        assertEquals(2, fake.popularCalls.size)
        assertEquals(recovered, repository.popular())
        assertEquals(2, fake.popularCalls.size)
    }

    @Test fun latest_updates_and_popular_are_cached_separately() = runTest {
        val fake = FakeMangaDexApi()
        val popularPage = page("popular")
        val latestPage = page("latest")
        fake.popularResults += popularPage
        fake.latestUpdatesResults += latestPage
        val repository = HomeRepository(fake, testSettings(), clock = { currentTime })

        val expectedLatest = LatestUpdatePage(
            listOf(LatestUpdate(manga("latest"), null, null)),
            latestPage.offset,
            latestPage.total,
        )
        assertEquals(popularPage, repository.popular())
        assertEquals(expectedLatest, repository.latestUpdates())
        assertEquals(popularPage, repository.popular())
        assertEquals(expectedLatest, repository.latestUpdates())

        assertEquals(listOf(PageCall(ContentPolicy.DEFAULT, 0, PAGE_SIZE)), fake.popularCalls)
        assertEquals(listOf(PageCall(ContentPolicy.DEFAULT, 0, PAGE_SIZE)), fake.latestUpdatesCalls)
        assertEquals(1, fake.latestChaptersCalls.size)
    }

    @Test fun latest_updates_passes_its_own_policy_offset_and_limit() = runTest {
        val settings = testSettings()
        settings.setLanguage("es")
        val fake = FakeMangaDexApi()
        val expected = page("latest")
        fake.latestUpdatesResults += expected
        val repository = HomeRepository(fake, settings)

        val result = repository.latestUpdates(offset = 40)

        assertEquals(
            LatestUpdatePage(listOf(LatestUpdate(manga("latest"), null, null)), expected.offset, expected.total),
            result,
        )
        assertEquals(
            PageCall(ContentPolicy(ContentPolicy.DEFAULT.ratings, listOf("es")), 40, PAGE_SIZE),
            fake.latestUpdatesCalls.single(),
        )
        assertEquals(
            listOf(LatestChaptersCall(listOf(ChapterId("latest-latest")), "es", 100)),
            fake.latestChaptersCalls,
        )
        assertTrue(fake.popularCalls.isEmpty())
    }

    @Test fun latest_updates_pick_each_mangas_latest_uploaded_chapter_by_id() = runTest {
        val fake = FakeMangaDexApi()
        fake.latestUpdatesResults += MangaPage(listOf(manga("a"), manga("b")), 0, 2)
        fake.latestChaptersResults += listOf(
            chapter("a-old", "a", "4", "2025-01-01T00:00:00Z"),
            chapter("a-other-newer", "a", "6", "2025-03-01T00:00:00Z"),
            chapter("latest-a", "a", "5", "2025-02-01T00:00:00Z"),
            chapter("latest-b", "b", "9", "2025-01-15T00:00:00Z"),
        )
        val page = HomeRepository(fake, testSettings()).latestUpdates()
        assertEquals("5", page.items[0].chapterNumber)
        assertEquals(Instant.parse("2025-02-01T00:00:00Z"), page.items[0].chapterPublishAt)
        assertEquals("9", page.items[1].chapterNumber)
        assertEquals(
            LatestChaptersCall(listOf(ChapterId("latest-a"), ChapterId("latest-b")), "en", 100),
            fake.latestChaptersCalls.single(),
        )
    }

    @Test fun latest_updates_uses_chapters_returned_in_another_language() = runTest {
        val fake = FakeMangaDexApi()
        fake.latestUpdatesResults += MangaPage(listOf(manga("a"), manga("b")), 0, 2)
        fake.latestChaptersResults += listOf(
            chapter("latest-a", "a", "12", "2025-02-10T00:00:00Z").copy(language = "ko"),
            chapter("latest-b", "b", null, "2025-02-11T00:00:00Z").copy(language = "ja"),
        )

        val page = HomeRepository(fake, testSettings()).latestUpdates()

        assertEquals("12", page.items[0].chapterNumber)
        assertEquals(Instant.parse("2025-02-10T00:00:00Z"), page.items[0].chapterPublishAt)
        assertNull(page.items[1].chapterNumber)
        assertEquals(Instant.parse("2025-02-11T00:00:00Z"), page.items[1].chapterPublishAt)
    }

    @Test fun latest_update_lookup_failure_falls_back_without_failing_the_page() = runTest {
        val fake = FakeMangaDexApi()
        fake.latestUpdatesResults += MangaPage(listOf(manga("a")), 0, 1)
        fake.latestChaptersFailure = MangaDexException.Throttled(5)
        val page = HomeRepository(fake, testSettings()).latestUpdates()
        assertNull(page.items.single().chapterNumber)
        assertNull(page.items.single().chapterPublishAt)
    }

    @Test fun latest_update_with_no_matching_chapter_has_null_chapter_fields() = runTest {
        val fake = FakeMangaDexApi()
        fake.latestUpdatesResults += MangaPage(listOf(manga("a")), 0, 1)
        val page = HomeRepository(fake, testSettings()).latestUpdates()
        assertEquals(LatestUpdate(manga("a"), null, null), page.items.single())
        assertEquals(LatestChaptersCall(listOf(ChapterId("latest-a")), "en", 100), fake.latestChaptersCalls.single())
    }

    @Test fun manga_without_latest_uploaded_chapter_id_has_null_fields_and_is_not_requested() = runTest {
        val fake = FakeMangaDexApi()
        fake.latestUpdatesResults += MangaPage(
            listOf(manga("a", latestUploadedChapterId = null), manga("b")),
            0,
            2,
        )
        fake.latestChaptersResults += listOf(chapter("latest-b", "b", "9", "2025-01-15T00:00:00Z"))

        val page = HomeRepository(fake, testSettings()).latestUpdates()

        assertEquals(LatestUpdate(manga("a", latestUploadedChapterId = null), null, null), page.items[0])
        assertEquals("9", page.items[1].chapterNumber)
        assertEquals(LatestChaptersCall(listOf(ChapterId("latest-b")), "en", 100), fake.latestChaptersCalls.single())
    }

    @Test fun latest_updates_with_only_null_latest_chapter_ids_skip_chapter_lookup() = runTest {
        val fake = FakeMangaDexApi()
        val manga = manga("a", latestUploadedChapterId = null)
        fake.latestUpdatesResults += MangaPage(listOf(manga), 0, 1)

        val page = HomeRepository(fake, testSettings()).latestUpdates()

        assertEquals(LatestUpdate(manga, null, null), page.items.single())
        assertTrue(fake.latestChaptersCalls.isEmpty())
    }

    @Test fun empty_latest_updates_page_skips_chapter_lookup() = runTest {
        val fake = FakeMangaDexApi()
        fake.latestUpdatesResults += MangaPage(emptyList(), 0, 0)
        val page = HomeRepository(fake, testSettings()).latestUpdates()
        assertTrue(page.items.isEmpty())
        assertTrue(fake.latestChaptersCalls.isEmpty())
    }

    @Test fun latest_updates_page_failure_propagates() = runTest {
        val fake = FakeMangaDexApi()
        val failure = MangaDexException.Network(null)
        fake.failure = failure
        val repository = HomeRepository(fake, testSettings())

        assertSame(failure, failsWith<MangaDexException.Network> { repository.latestUpdates() })
        assertTrue(fake.latestChaptersCalls.isEmpty())
    }

    @Test fun search_passes_query_filters_and_policy() = runTest {
        val settings = testSettings()
        settings.setLanguage("ja")
        settings.setShowAdultContent(true)
        val fake = FakeMangaDexApi()
        val expected = page("found")
        fake.searchResults += expected
        val repository = SearchRepository(fake, settings)
        val filters = SearchFilters(
            status = listOf(PublicationStatus.ONGOING, PublicationStatus.HIATUS),
            genres = listOf("action", "comedy"),
            excludedGenres = listOf("horror"),
            year = 2021,
            demographics = listOf("shounen", "seinen"),
        )

        val result = repository.search("dragon", filters, offset = 20)

        assertEquals(expected, result)
        val call = fake.searchCalls.single()
        assertEquals(
            MangaSearchFilters(
                title = "dragon",
                status = listOf(PublicationStatus.ONGOING, PublicationStatus.HIATUS),
                includedTags = listOf("action", "comedy"),
                excludedTags = listOf("horror"),
                year = 2021,
                demographics = listOf("shounen", "seinen"),
            ),
            call.filters,
        )
        assertEquals(
            ContentPolicy(
                listOf(
                    ContentRating.SAFE,
                    ContentRating.SUGGESTIVE,
                    ContentRating.EROTICA,
                    ContentRating.PORNOGRAPHIC,
                ),
                listOf("ja"),
            ),
            call.policy,
        )
        assertEquals(20, call.offset)
        assertEquals(PAGE_SIZE, call.limit)
        assertTrue(fake.popularCalls.isEmpty())
        assertTrue(fake.latestUpdatesCalls.isEmpty())
    }

    @Test fun adult_content_setting_reaches_the_api() = runTest {
        val settings = testSettings()
        val fake = FakeMangaDexApi()
        val before = page("before")
        val after = page("after")
        fake.popularResults += before
        fake.popularResults += after
        val repository = HomeRepository(fake, settings, clock = { currentTime })

        assertEquals(before, repository.popular())
        assertEquals(
            listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE),
            fake.popularCalls.single().policy.ratings,
        )

        settings.setShowAdultContent(true)

        assertEquals(after, repository.popular())
        assertEquals(2, fake.popularCalls.size)
        assertEquals(
            listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE, ContentRating.EROTICA, ContentRating.PORNOGRAPHIC),
            fake.popularCalls.last().policy.ratings,
        )
        assertEquals(listOf("en"), fake.popularCalls.last().policy.languages)
    }

    @Test fun changing_language_is_not_served_from_a_stale_cache() = runTest {
        val settings = testSettings()
        val fake = FakeMangaDexApi()
        val english = page("english")
        val french = page("french")
        fake.popularResults += english
        fake.popularResults += french
        val repository = HomeRepository(fake, settings, clock = { currentTime })

        assertEquals(english, repository.popular())
        settings.setLanguage("fr")
        assertEquals(french, repository.popular())

        assertEquals(listOf(listOf("en"), listOf("fr")), fake.popularCalls.map { it.policy.languages })
    }

    @Test fun pages_at_different_offsets_are_cached_separately() = runTest {
        val fake = FakeMangaDexApi()
        val first = page("first", offset = 0)
        val second = page("second", offset = 20)
        fake.popularResults += first
        fake.popularResults += second
        val repository = HomeRepository(fake, testSettings(), clock = { currentTime })

        assertEquals(first, repository.popular())
        assertEquals(second, repository.popular(offset = 20))
        assertEquals(first, repository.popular())
        assertEquals(second, repository.popular(offset = 20))

        assertEquals(listOf(0, 20), fake.popularCalls.map { it.offset })
    }

    @Test fun tags_are_cached() = runTest {
        val fake = FakeMangaDexApi()
        val tags = listOf(Tag("tag-1", "Action", "genre"), Tag("tag-2", "Romance", "genre"))
        fake.tagsResults += tags
        val repository = SearchRepository(fake, testSettings(), clock = { currentTime })

        val first = repository.tags()
        advanceTimeBy(HOUR_MILLIS - 1)
        val second = repository.tags()

        assertEquals(tags, first)
        assertEquals(tags, second)
        assertSame(first, second)
        assertEquals(1, fake.tagsCalls.size)
    }

    @Test fun tags_refetch_after_one_hour() = runTest {
        val fake = FakeMangaDexApi()
        val first = listOf(Tag("tag-1", "Action", "genre"))
        val second = listOf(Tag("tag-2", "Drama", "genre"))
        fake.tagsResults += first
        fake.tagsResults += second
        val repository = SearchRepository(fake, testSettings(), clock = { currentTime })

        assertEquals(first, repository.tags())
        advanceTimeBy(HOUR_MILLIS)
        assertEquals(second, repository.tags())

        assertEquals(2, fake.tagsCalls.size)
    }

    @Test fun ttl_cache_serves_within_ttl_and_expires_at_exact_ttl() = runTest {
        val cache = TtlCache<String, String>(ttlMillis = 100, clock = { currentTime })
        var loads = 0

        assertEquals("a", cache.getOrLoad("key") { loads++; "a" })
        advanceTimeBy(99)
        assertEquals("a", cache.getOrLoad("key") { loads++; "b" })
        assertEquals(1, loads)

        advanceTimeBy(1)
        assertEquals("b", cache.getOrLoad("key") { loads++; "b" })
        assertEquals(2, loads)
    }

    @Test fun ttl_cache_keeps_keys_separate() = runTest {
        val cache = TtlCache<String, Int>(ttlMillis = 100, clock = { currentTime })
        var loads = 0

        assertEquals(1, cache.getOrLoad("a") { loads++; 1 })
        advanceTimeBy(50)
        assertEquals(2, cache.getOrLoad("b") { loads++; 2 })
        advanceTimeBy(50)
        assertEquals(3, cache.getOrLoad("a") { loads++; 3 })
        assertEquals(2, cache.getOrLoad("b") { loads++; 4 })
        assertEquals(3, loads)
    }

    @Test fun ttl_cache_shares_one_load_between_concurrent_callers() = runTest {
        val cache = TtlCache<String, Int>(ttlMillis = 15_000, clock = { currentTime })
        val gate = CompletableDeferred<Unit>()
        var loads = 0
        val results = mutableListOf<Int>()

        launch { results += cache.getOrLoad("key") { loads++; gate.await(); 7 } }
        launch { results += cache.getOrLoad("key") { loads++; 8 } }
        runCurrent()
        assertEquals(1, loads)

        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf(7, 7), results)
        assertEquals(1, loads)
    }

    private fun page(id: String, offset: Int = 0) = MangaPage(
        items = listOf(manga(id)),
        offset = offset,
        total = 100,
    )

    private fun manga(id: String, latestUploadedChapterId: String? = "latest-$id") = Manga(
        id = MangaId(id),
        title = "Title $id",
        altTitles = emptyList(),
        description = null,
        coverFileName = null,
        authors = emptyList(),
        artists = emptyList(),
        tags = emptyList(),
        status = PublicationStatus.ONGOING,
        year = 2020,
        contentRating = ContentRating.SAFE,
        originalLanguage = "ja",
        availableLanguages = listOf("en"),
        lastVolume = null,
        lastChapter = null,
        updatedAt = Instant.parse("2025-02-16T14:35:54Z"),
        latestUploadedChapterId = latestUploadedChapterId,
    )

    private fun chapter(id: String, mangaId: String, number: String?, publishAt: String) = Chapter(
        id = ChapterId(id),
        mangaId = MangaId(mangaId),
        volume = null,
        number = number,
        title = null,
        language = "en",
        pages = 20,
        publishAt = Instant.parse(publishAt),
        externalUrl = null,
        unavailable = false,
        groups = emptyList(),
    )

    private suspend inline fun <reified T : Throwable> failsWith(block: suspend () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.simpleName} but got $e", e)
        }
        fail("Expected ${T::class.simpleName} but the call succeeded")
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val HOUR_MILLIS = 3_600_000L
    }
}
