package app.bacalah.core.data

import app.bacalah.core.FakeMangaDexApi
import app.bacalah.core.PageCall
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

        assertEquals(popularPage, repository.popular())
        assertEquals(latestPage, repository.latestUpdates())
        assertEquals(popularPage, repository.popular())
        assertEquals(latestPage, repository.latestUpdates())

        assertEquals(listOf(PageCall(ContentPolicy.DEFAULT, 0, PAGE_SIZE)), fake.popularCalls)
        assertEquals(listOf(PageCall(ContentPolicy.DEFAULT, 0, PAGE_SIZE)), fake.latestUpdatesCalls)
    }

    @Test fun latest_updates_passes_its_own_policy_offset_and_limit() = runTest {
        val settings = testSettings()
        settings.setLanguage("es")
        val fake = FakeMangaDexApi()
        val expected = page("latest")
        fake.latestUpdatesResults += expected
        val repository = HomeRepository(fake, settings)

        val result = repository.latestUpdates(offset = 40)

        assertEquals(expected, result)
        assertEquals(
            PageCall(ContentPolicy(ContentPolicy.DEFAULT.ratings, listOf("es")), 40, PAGE_SIZE),
            fake.latestUpdatesCalls.single(),
        )
        assertTrue(fake.popularCalls.isEmpty())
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
        items = listOf(
            Manga(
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
            ),
        ),
        offset = offset,
        total = 100,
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
