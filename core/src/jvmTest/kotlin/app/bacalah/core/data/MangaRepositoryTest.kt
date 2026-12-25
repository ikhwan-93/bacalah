package app.bacalah.core.data

import app.bacalah.core.FakeMangaDexApi
import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterPage
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.MangaStatistics
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.ReadingDirection
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.model.Tag
import app.bacalah.core.network.MangaDexException
import app.bacalah.core.network.MangaDexJson
import app.bacalah.core.testDb
import app.bacalah.core.testSettings
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

class MangaRepositoryTest {
    private val mangaId = MangaId("manga-1")
    private val groupA = ScanlationGroup(GroupId("group-a"), "Group A")
    private val groupB = ScanlationGroup(GroupId("group-b"), "Group B")

    @Test fun details_saves_the_manga_and_combines_statistics() = runTest {
        val db = testDb()
        val settings = testSettings()
        settings.setLanguage("ja")
        val fake = FakeMangaDexApi()
        val refreshed = manga(
            id = "manga-1",
            title = "Prisoner",
            coverFileName = "cover-1.png",
            contentRating = ContentRating.SUGGESTIVE,
        )
        val statistics = MangaStatistics(mangaId, rating = 8.5, votes = 6, follows = 10L)
        fake.mangaResults += listOf(refreshed)
        fake.statisticsResults += statistics
        val repository = MangaRepository(fake, db, settings)

        val details = repository.details(mangaId)

        assertEquals(MangaDetails(refreshed, statistics), details)
        assertEquals(listOf(mangaId), fake.mangaCalls.single().ids)
        assertEquals("ja", fake.mangaCalls.single().language)
        assertEquals(listOf(mangaId), fake.statisticsCalls)
        assertTrue(fake.batchStatisticsCalls.isEmpty())

        val row = assertNotNull(db.mangaQueries.selectMangaById("manga-1").executeAsOneOrNull())
        assertEquals("Prisoner", row.title)
        assertEquals("cover-1.png", row.coverFileName)
        assertEquals("suggestive", row.contentRating)
        assertNull(row.readingDirection)
        assertTrue(row.addedAt > 0L)
    }

    @Test fun details_keeps_stored_reading_direction_and_added_time() = runTest {
        val db = testDb()
        db.mangaQueries.upsertManga(
            id = "manga-1",
            title = "Old title",
            coverFileName = "old.png",
            contentRating = "safe",
            readingDirection = ReadingDirection.LEFT_TO_RIGHT.name,
            addedAt = 1234L,
        )
        val fake = FakeMangaDexApi()
        fake.mangaResults += listOf(
            manga(
                id = "manga-1",
                title = "New title",
                coverFileName = "new.png",
                contentRating = ContentRating.EROTICA,
            ),
        )
        val repository = MangaRepository(fake, db, testSettings())

        repository.details(mangaId)

        val row = assertNotNull(db.mangaQueries.selectMangaById("manga-1").executeAsOneOrNull())
        assertEquals("New title", row.title)
        assertEquals("new.png", row.coverFileName)
        assertEquals("erotica", row.contentRating)
        assertEquals("LEFT_TO_RIGHT", row.readingDirection)
        assertEquals(1234L, row.addedAt)
    }

    @Test fun details_throws_when_the_api_returns_no_manga() = runTest {
        val fake = FakeMangaDexApi()
        val repository = MangaRepository(fake, testDb(), testSettings())

        val error = failsWith<MangaDexException.Unexpected> { repository.details(mangaId) }

        assertEquals("manga not found: manga-1", error.message)
        assertEquals(1, fake.mangaCalls.size)
        assertTrue(fake.statisticsCalls.isEmpty())
    }

    @Test fun chapters_emits_stored_rows_then_refreshed_rows() = runTest {
        val db = testDb()
        val settings = testSettings()
        settings.setLanguage("fr")
        settings.setShowAdultContent(true)
        val stored = chapter("c-old", number = "0", groups = listOf(groupA), unavailable = true, language = "fr")
        storeChapter(db, stored, index = 0)
        val first = chapter("c1", volume = "1", number = "1", title = "Start", groups = listOf(groupA))
        val second = chapter("c2", volume = "1", number = "2", title = "Next", groups = listOf(groupB))
        val fake = FakeMangaDexApi()
        fake.chaptersResults += ChapterPage(listOf(first, second), offset = 0, total = 2)
        val repository = MangaRepository(fake, db, settings)

        val emissions = repository.chapters(mangaId).toList()

        assertEquals(2, emissions.size)
        assertEquals(ChapterMerger.merge(listOf(stored)), emissions[0])
        assertEquals(ChapterMerger.merge(listOf(first, second)), emissions[1])
        val call = fake.chaptersCalls.single()
        assertEquals(mangaId, call.mangaId)
        assertEquals(settings.contentPolicy.first(), call.policy)
        assertEquals(0, call.offset)
        assertEquals(500, call.limit)

        val rows = db.chapterQueries.selectChaptersByManga("manga-1").executeAsList()
        assertEquals(listOf("c1", "c2"), rows.map { it.id })
        assertEquals(
            listOf(
                """[{"id":"group-a","name":"Group A"}]""",
                """[{"id":"group-b","name":"Group B"}]""",
            ),
            rows.map { it.groups },
        )
        assertEquals(listOf(0L, 1L), rows.map { it.chapterIndex })
    }

    @Test fun chapters_fetches_every_page_of_a_long_feed() = runTest {
        val db = testDb()
        val all = (1..1200).map { number -> chapter("c$number", volume = "1", number = number.toString()) }
        val fake = FakeMangaDexApi()
        fake.chaptersResults += ChapterPage(all.subList(0, 500), offset = 0, total = 1200)
        fake.chaptersResults += ChapterPage(all.subList(500, 1000), offset = 500, total = 1200)
        fake.chaptersResults += ChapterPage(all.subList(1000, 1200), offset = 1000, total = 1200)
        val repository = MangaRepository(fake, db, testSettings())

        val emissions = repository.chapters(mangaId).toList()

        assertEquals(listOf(0, 500, 1000), fake.chaptersCalls.map { it.offset })
        assertTrue(fake.chaptersCalls.all { it.limit == 500 })
        val rows = emissions.last()
        assertEquals(1200, rows.size)
        assertEquals("1", rows.first().number)
        assertEquals("1200", rows.last().number)
        assertEquals(1200, db.chapterQueries.selectChaptersByManga("manga-1").executeAsList().size)
    }

    @Test fun chapters_stores_reading_order_index() = runTest {
        val db = testDb()
        val fetched = listOf(
            chapter("c10", volume = "1", number = "10"),
            chapter("c2", volume = "1", number = "2"),
            chapter("c1-a", volume = "1", number = "1", groups = listOf(groupA)),
            chapter("c1-b", volume = "1", number = "1", groups = listOf(groupB)),
            chapter("c-extra", volume = "2", number = "Extra", publishAt = "2024-02-01T00:00:00Z"),
        )
        val fake = FakeMangaDexApi()
        fake.chaptersResults += ChapterPage(fetched, offset = 0, total = fetched.size)
        val repository = MangaRepository(fake, db, testSettings())

        val emissions = repository.chapters(mangaId).toList()
        val rows = emissions.last()

        assertEquals(listOf("1" to "1", "1" to "2", "1" to "10", "2" to "Extra"), rows.map { it.volume to it.number })
        val expectedIndex = rows.withIndex().flatMap { (index, row) ->
            row.chapters.map { it.id.value to index.toLong() }
        }.toMap()
        val stored = db.chapterQueries.selectChaptersByManga("manga-1").executeAsList()
        assertEquals(expectedIndex, stored.associate { it.id to it.chapterIndex })
        assertEquals(setOf(0L, 1L, 2L, 3L), stored.map { it.chapterIndex }.toSet())
        assertEquals(rows, repository.searchChapters(mangaId, ""))
    }

    @Test fun chapters_emits_empty_cache_then_propagates_network_error() = runTest {
        val fake = FakeMangaDexApi()
        val failure = MangaDexException.Network(null)
        fake.failure = failure
        val repository = MangaRepository(fake, testDb(), testSettings())
        val emissions = mutableListOf<List<ChapterRow>>()

        val error = failsWith<MangaDexException.Network> {
            repository.chapters(mangaId).collect { emissions += it }
        }

        // flowOn(Dispatchers.Default) crosses a coroutine context boundary (debug stacktrace recovery may copy the instance).
        assertTrue(error is MangaDexException.Network)
        assertEquals(failure.message, error.message)
        assertEquals(listOf(emptyList<ChapterRow>()), emissions)
        assertEquals(1, fake.chaptersCalls.size)
    }

    @Test fun search_chapters_filters_stored_rows() = runTest {
        val db = testDb()
        val fake = FakeMangaDexApi()
        fake.failure = MangaDexException.Network(null)
        val repository = MangaRepository(fake, db, testSettings())
        assertEquals(emptyList(), repository.searchChapters(mangaId, "12"))
        assertTrue(fake.chaptersCalls.isEmpty())

        val c12 = chapter("c12", volume = "1", number = "12")
        val c12_5 = chapter("c12-5", volume = "1", number = "12.5")
        val cVolume3 = chapter("c3", volume = "3", number = "1")
        val cTitle = chapter("c-extra", volume = "2", number = "Extra", title = "The Extra Story")
        listOf(c12, c12_5, cVolume3, cTitle).forEachIndexed { index, chapter ->
            storeChapter(db, chapter, index.toLong())
        }

        assertEquals(
            listOf("1" to "12", "1" to "12.5"),
            repository.searchChapters(mangaId, "12").map { it.volume to it.number },
        )
        assertEquals(
            listOf("3" to "1"),
            repository.searchChapters(mangaId, "3").map { it.volume to it.number },
        )
        assertEquals(
            listOf("2" to "Extra"),
            repository.searchChapters(mangaId, "extra story").map { it.volume to it.number },
        )
        assertEquals(4, repository.searchChapters(mangaId, "").size)
        assertEquals(
            emptyList(),
            repository.searchChapters(mangaId, "not there"),
        )
        assertTrue(fake.chaptersCalls.isEmpty())
    }

    @Test fun chapter_uses_stored_chapter_without_network() = runTest {
        val db = testDb()
        val stored = chapter("c-stored", number = "1", groups = listOf(groupA), unavailable = true)
        storeChapter(db, stored, index = 0)
        val fake = FakeMangaDexApi()
        fake.failure = MangaDexException.Network(null)
        val repository = MangaRepository(fake, db, testSettings())

        assertEquals(stored, repository.chapter(ChapterId("c-stored")))
        assertTrue(fake.chapterCalls.isEmpty())
    }

    @Test fun chapter_falls_back_to_network_and_returns_null_when_missing() = runTest {
        val db = testDb()
        val fake = FakeMangaDexApi()
        val remote = chapter("c-remote", number = "7", groups = listOf(groupB))
        fake.chapterResults += remote
        fake.chapterResults += null
        val repository = MangaRepository(fake, db, testSettings())

        assertEquals(remote, repository.chapter(ChapterId("c-remote")))
        assertNull(repository.chapter(ChapterId("c-missing")))
        assertEquals(listOf(ChapterId("c-remote"), ChapterId("c-missing")), fake.chapterCalls)

        val failure = MangaDexException.Network(null)
        fake.failure = failure
        val error = failsWith<MangaDexException.Network> {
            repository.chapter(ChapterId("c-offline"))
        }
        assertSame(failure, error)
        assertEquals(
            listOf("c-remote", "c-missing", "c-offline"),
            fake.chapterCalls.map { it.value },
        )
    }

    @Test fun offline_with_empty_cache_ends_in_network_error() = runTest {
        val fake = FakeMangaDexApi()
        val failure = MangaDexException.Network(null)
        fake.failure = failure
        val repository = MangaRepository(fake, testDb(), testSettings())

        val error = failsWith<MangaDexException.Network> { repository.details(mangaId) }

        assertSame(failure, error)
        assertEquals(1, fake.mangaCalls.size)
        assertTrue(fake.mangaCalls.all { it.ids == listOf(mangaId) })
        assertTrue(fake.statisticsCalls.isEmpty())
    }

    @Test fun stored_manga_reads_the_local_row_without_network() = runTest {
        val db = testDb()
        val fake = FakeMangaDexApi()
        val repository = MangaRepository(fake, db, testSettings())
        val saved = manga(id = "manga-1", title = "Prisoner", coverFileName = "cover-1.png", contentRating = ContentRating.SUGGESTIVE)
        LibraryRepository(db).add(saved)

        val stored = assertNotNull(repository.storedManga(mangaId))

        assertEquals("Prisoner", stored.title)
        assertEquals("cover-1.png", stored.coverFileName)
        assertEquals(ContentRating.SUGGESTIVE, stored.contentRating)
        assertNull(repository.storedManga(MangaId("missing")))
        assertTrue(fake.mangaCalls.isEmpty())
    }

    @Test fun details_caches_rich_metadata_for_offline_stored_manga_across_restart() = runTest {
        val db = testDb()
        val mapSettings = MapSettings()
        val settings = SettingsRepository(mapSettings)
        val fake = FakeMangaDexApi()
        val rich = manga(id = "manga-1", title = "Prisoner", contentRating = ContentRating.SUGGESTIVE).copy(
            altTitles = listOf("Alternative Title"),
            description = "A long description for offline details.",
            tags = listOf(Tag("tag-1", "Drama", "genre"), Tag("tag-2", "Seinen", "demographic")),
            status = PublicationStatus.HIATUS,
            year = 2023,
            originalLanguage = "ko",
            availableLanguages = listOf("en", "fr"),
            lastVolume = "12",
            lastChapter = "108",
            latestUploadedChapterId = "chapter-108",
        )
        fake.mangaResults += listOf(rich)
        val repository = MangaRepository(fake, db, settings)

        repository.details(mangaId)

        // Simulate a cold offline restart: fresh repository and fresh settings wrapper over the same store.
        val offlineFake = FakeMangaDexApi().apply { failure = MangaDexException.Network(null) }
        val offlineRepository = MangaRepository(offlineFake, db, SettingsRepository(mapSettings))
        val stored = offlineRepository.storedManga(mangaId)

        assertEquals(rich, stored)
        assertEquals(offlineRepository.storedManga(MangaId("missing")), null)
        assertTrue(offlineFake.mangaCalls.isEmpty())
    }

    @Test fun stored_manga_falls_back_to_stub_row_when_metadata_cache_is_corrupt() = runTest {
        val db = testDb()
        val mapSettings = MapSettings()
        val settings = SettingsRepository(mapSettings)
        val fake = FakeMangaDexApi()
        val repository = MangaRepository(fake, db, settings)
        fake.mangaResults += listOf(manga(id = "manga-1", title = "Prisoner", contentRating = ContentRating.SUGGESTIVE))
        repository.details(mangaId)

        mapSettings.putString("manga_meta_manga-1", "{not valid json")

        val stored = assertNotNull(repository.storedManga(mangaId))
        assertEquals("Prisoner", stored.title)
        assertEquals(PublicationStatus.UNKNOWN, stored.status)
        assertEquals(emptyList(), stored.tags)
        assertEquals(null, stored.description)
    }

    @Test fun details_returns_manga_with_fallback_statistics_when_statistics_fail() = runTest {
        val db = testDb()
        val fake = FakeMangaDexApi()
        val refreshed = manga(id = "manga-1", title = "Prisoner", coverFileName = "cover-1.png")
        fake.mangaResults += listOf(refreshed)
        fake.statisticsFailure = MangaDexException.Server(503, "stats down")
        val repository = MangaRepository(fake, db, testSettings())

        val details = repository.details(mangaId)

        assertEquals(refreshed, details.manga)
        assertEquals(MangaStatistics(mangaId, rating = null, votes = null, follows = 0L), details.statistics)
        assertEquals("Prisoner", db.mangaQueries.selectMangaById("manga-1").executeAsOneOrNull()?.title)
    }

    @Test fun stored_chapters_reads_only_database_without_network() = runTest {
        val db = testDb()
        val fake = FakeMangaDexApi()
        val repository = MangaRepository(fake, db, testSettings())
        assertEquals(emptyList(), repository.storedChapters(mangaId))

        val stored = chapter("c-local", number = "1")
        storeChapter(db, stored, index = 0)
        fake.failure = MangaDexException.Network(null)

        assertEquals(ChapterMerger.merge(listOf(stored)), repository.storedChapters(mangaId))
        assertTrue(fake.chaptersCalls.isEmpty())
    }

    @Test fun refresh_chapters_replaces_only_policy_languages_and_preserves_downloaded_chapters() = runTest {
        val db = testDb()
        val settings = testSettings()
        settings.setLanguage("en")
        val oldEn = chapter("c-en-old", number = "1", language = "en")
        val downloadedEn = chapter("c-en-dl", number = "2", language = "en")
        val otherId = chapter("c-id", number = "1", language = "id")
        val otherFr = chapter("c-fr", number = "1", language = "fr")
        listOf(oldEn, downloadedEn, otherId, otherFr).forEachIndexed { i, c -> storeChapter(db, c, index = i.toLong()) }
        db.downloadQueries.insertDownloadIfAbsent(
            chapterId = "c-en-dl",
            mangaId = "manga-1",
            state = "COMPLETED",
            pagesTotal = 20L,
            pagesDone = 20L,
            pageFiles = null,
            updatedAt = 1L,
        )
        val freshEn = chapter("c-en-new", number = "3", language = "en")
        val fake = FakeMangaDexApi()
        fake.chaptersResults += ChapterPage(listOf(freshEn), offset = 0, total = 1)
        val repository = MangaRepository(fake, db, settings)

        val rows = repository.refreshChapters(mangaId)

        assertEquals(listOf("c-en-new"), rows.flatMap { r -> r.chapters.map { it.id.value } })
        val storedIds = db.chapterQueries.selectChaptersByManga("manga-1").executeAsList().map { it.id }.toSet()
        assertEquals(setOf("c-en-dl", "c-id", "c-fr", "c-en-new"), storedIds)
    }

    @Test fun refresh_chapters_mid_pagination_failure_never_deletes_stored_rows() = runTest {
        val db = testDb()
        val stored = chapter("c-stored", number = "1", language = "en")
        storeChapter(db, stored, index = 0)
        val pageOne = (1..500).map { chapter("c-p1-$it", number = it.toString(), language = "en") }
        val failure = MangaDexException.Network(null)
        val fake = FakeMangaDexApi()
        fake.chaptersResults += ChapterPage(pageOne, offset = 0, total = 600)
        fake.chaptersFailuresByOffset[500] = failure
        val repository = MangaRepository(fake, db, testSettings())

        val thrown = failsWith<MangaDexException.Network> { repository.refreshChapters(mangaId) }

        assertSame(failure, thrown)
        assertEquals(listOf(0, 500), fake.chaptersCalls.map { it.offset })
        assertEquals(listOf("c-stored"), db.chapterQueries.selectChaptersByManga("manga-1").executeAsList().map { it.id })
    }

    private fun manga(
        id: String,
        title: String = "Prison",
        coverFileName: String? = "cover.png",
        contentRating: ContentRating = ContentRating.SAFE,
    ) = Manga(
        id = MangaId(id),
        title = title,
        altTitles = emptyList(),
        description = null,
        coverFileName = coverFileName,
        authors = listOf("Author"),
        artists = listOf("Artist"),
        tags = emptyList(),
        status = PublicationStatus.ONGOING,
        year = 2020,
        contentRating = contentRating,
        originalLanguage = "ja",
        availableLanguages = listOf("en"),
        lastVolume = null,
        lastChapter = null,
        updatedAt = Instant.parse("2025-02-16T14:35:54Z"),
    )

    private fun chapter(
        id: String,
        volume: String? = null,
        number: String? = null,
        title: String? = null,
        groups: List<ScanlationGroup> = listOf(groupA),
        mangaId: String = "manga-1",
        language: String = "en",
        pages: Int = 20,
        publishAt: String = "2024-01-01T00:00:00Z",
        externalUrl: String? = null,
        unavailable: Boolean = false,
    ) = Chapter(
        id = ChapterId(id),
        mangaId = MangaId(mangaId),
        volume = volume,
        number = number,
        title = title,
        language = language,
        pages = pages,
        publishAt = Instant.parse(publishAt),
        externalUrl = externalUrl,
        unavailable = unavailable,
        groups = groups,
    )

    private fun storeChapter(db: BacalahDb, chapter: Chapter, index: Long) {
        db.chapterQueries.upsertChapter(
            id = chapter.id.value,
            mangaId = chapter.mangaId.value,
            volume = chapter.volume,
            number = chapter.number,
            title = chapter.title,
            language = chapter.language,
            pages = chapter.pages.toLong(),
            publishAt = chapter.publishAt.toEpochMilliseconds(),
            externalUrl = chapter.externalUrl,
            unavailable = if (chapter.unavailable) 1L else 0L,
            groups = MangaDexJson.encodeToString(
                ListSerializer(StoredGroup.serializer()),
                chapter.groups.map { StoredGroup(it.id.value, it.name) },
            ),
            chapterIndex = index,
        )
    }

    private suspend inline fun <reified T : Throwable> failsWith(block: suspend () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.simpleName} but got $e", e)
        }
        fail("Expected ${T::class.simpleName} but the call succeeded")
    }

    @Serializable
    private data class StoredGroup(val id: String, val name: String)
}
