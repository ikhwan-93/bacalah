package app.bacalah.core.data

import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.ReadingDirection
import app.bacalah.core.model.ReadingStatus
import app.bacalah.core.testDb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class LibraryTest {
    private var time = 1_000L
    private val now: () -> Long = { time }
    private val m1 = MangaId("m1")
    private val m2 = MangaId("m2")
    private val m3 = MangaId("m3")

    @Test fun add_then_entries_emits_the_manga_with_status_reading() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)

        assertFalse(library.contains(m1).first())
        time = 1_000L
        library.add(manga("m1", title = "One", coverFileName = "one.png", contentRating = ContentRating.SUGGESTIVE))
        time = 2_000L
        library.add(manga("m2", title = "Two"))

        assertTrue(library.contains(m1).first())
        assertFalse(library.contains(m3).first())
        val entries = library.entries().first()
        assertEquals(listOf("m2", "m1"), entries.map { it.manga.id.value })
        assertEquals(listOf(ReadingStatus.READING, ReadingStatus.READING), entries.map { it.status })
        assertEquals(listOf(2_000L, 1_000L), entries.map { it.updatedAt.toEpochMilliseconds() })
        assertTrue(entries.all { it.lastReadChapterId == null })
        val first = entries[1].manga
        assertEquals("One", first.title)
        assertEquals("one.png", first.coverFileName)
        assertEquals(ContentRating.SUGGESTIVE, first.contentRating)
        assertEquals("https://uploads.mangadex.org/covers/m1/one.png.256.jpg", first.coverUrl)
        val row = assertNotNull(db.mangaQueries.selectMangaById("m1").executeAsOneOrNull())
        assertEquals("one.png", row.coverFileName)
        assertEquals("suggestive", row.contentRating)
        assertEquals(1_000L, row.addedAt)
    }

    @Test fun add_refreshes_details_and_keeps_reading_direction_and_added_time() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        val progress = ProgressRepository(db, now)
        time = 500L
        progress.setReadingDirection(m1, ReadingDirection.VERTICAL)
        assertEquals("", db.mangaQueries.selectMangaById("m1").executeAsOne().title)

        time = 1_000L
        library.add(manga("m1", title = "New title", coverFileName = "new.png", contentRating = ContentRating.EROTICA))

        val row = assertNotNull(db.mangaQueries.selectMangaById("m1").executeAsOneOrNull())
        assertEquals("New title", row.title)
        assertEquals("new.png", row.coverFileName)
        assertEquals("erotica", row.contentRating)
        assertEquals("VERTICAL", row.readingDirection)
        assertEquals(500L, row.addedAt)
    }

    @Test fun add_keeps_an_existing_library_entry_status() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        time = 1_000L
        library.add(manga("m1"))
        time = 2_000L
        library.setStatus(m1, ReadingStatus.COMPLETED)

        time = 3_000L
        library.add(manga("m1", title = "Renamed"))

        val entry = library.entries().first().single()
        assertEquals(ReadingStatus.COMPLETED, entry.status)
        assertEquals(2_000L, entry.updatedAt.toEpochMilliseconds())
        assertEquals("Renamed", entry.manga.title)
    }

    @Test fun remove_takes_the_manga_out_of_the_library() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        val progress = ProgressRepository(db, now)
        val history = HistoryRepository(db, now)
        library.add(manga("m1"))
        library.add(manga("m2"))
        progress.setChapterRead(ChapterId("c1"), m1, false)
        history.record(m1, ChapterId("c1"), 2)

        library.remove(m1)

        assertFalse(library.contains(m1).first())
        assertEquals(listOf("m2"), library.entries().first().map { it.manga.id.value })
        assertNotNull(db.mangaQueries.selectMangaById("m1").executeAsOneOrNull())
        assertNotNull(progress.progress(ChapterId("c1")).first())
        assertEquals(listOf("m1"), history.continueReading().first().map { it.manga.id.value })
    }

    @Test fun set_status_changes_status_and_timestamp() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        time = 1_000L
        library.add(manga("m1"))
        time = 2_000L
        library.add(manga("m2"))
        assertEquals(listOf("m2", "m1"), library.entries().first().map { it.manga.id.value })

        time = 3_000L
        library.setStatus(m1, ReadingStatus.COMPLETED)

        val entries = library.entries().first()
        assertEquals(listOf("m1", "m2"), entries.map { it.manga.id.value })
        assertEquals(ReadingStatus.COMPLETED, entries[0].status)
        assertEquals(3_000L, entries[0].updatedAt.toEpochMilliseconds())
        assertEquals(ReadingStatus.READING, entries[1].status)
        assertEquals(2_000L, entries[1].updatedAt.toEpochMilliseconds())
        val row = assertNotNull(db.libraryQueries.selectLibraryEntry("m1").executeAsOneOrNull())
        assertEquals("COMPLETED", row.status)
        assertEquals(3_000L, row.updatedAt)
    }

    @Test fun set_status_does_nothing_when_the_manga_is_not_in_the_library() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        library.add(manga("m1"))

        time = 5_000L
        library.setStatus(m2, ReadingStatus.DROPPED)

        assertFalse(library.contains(m2).first())
        assertNull(db.libraryQueries.selectLibraryEntry("m2").executeAsOneOrNull())
        assertEquals(listOf("m1"), library.entries().first().map { it.manga.id.value })
    }

    @Test fun set_chapters_read_marks_progress_completed_or_not() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        val progress = ProgressRepository(db, now)
        library.add(manga("m1"))
        val c1 = ChapterId("c1")
        val c2 = ChapterId("c2")
        val c3 = ChapterId("c3")
        time = 1_000L
        progress.setChapterRead(c1, m1, true)
        progress.save(ReadingProgress(c2, m1, page = 4, completed = false, updatedAt = Instant.fromEpochMilliseconds(1_500L)))

        time = 2_000L
        library.setChaptersRead(m1, listOf(c1, c2, c3), read = true)

        val read = listOf(c1, c2, c3).map { assertNotNull(progress.progress(it).first()) }
        assertEquals(listOf(0, 4, 0), read.map { it.page })
        assertTrue(read.all { it.completed })
        assertTrue(read.all { it.mangaId == m1 })
        assertEquals(listOf(2_000L, 2_000L, 2_000L), read.map { it.updatedAt.toEpochMilliseconds() })

        time = 3_000L
        library.setChaptersRead(m1, listOf(c1, c2), read = false)

        val first = assertNotNull(progress.progress(c1).first())
        val second = assertNotNull(progress.progress(c2).first())
        assertFalse(first.completed)
        assertFalse(second.completed)
        assertEquals(0, first.page)
        assertEquals(4, second.page)
        assertEquals(3_000L, first.updatedAt.toEpochMilliseconds())
        assertEquals(3_000L, second.updatedAt.toEpochMilliseconds())
        assertTrue(assertNotNull(progress.progress(c3).first()).completed)
        val stored = db.progressQueries.selectProgress("c1").executeAsOne()
        assertEquals(0L, stored.completed)
        assertEquals("m1", stored.mangaId)
        assertTrue(
            db.progressQueries.selectProgressByManga("m1").executeAsList()
                .all { it.completed == 0L || it.chapterId == "c3" },
        )
    }

    @Test fun progress_saves_and_last_read_returns_the_most_recent_chapter() = runTest {
        val db = testDb()
        val progress = ProgressRepository(db, now)
        val c1 = ChapterId("c1")
        val c2 = ChapterId("c2")
        assertNull(progress.lastRead(m1))
        val saved = ReadingProgress(c1, m1, page = 3, completed = false, updatedAt = Instant.fromEpochMilliseconds(1_000L))
        progress.save(saved)
        assertEquals(saved, progress.progress(c1).first())
        assertNull(progress.progress(c2).first())
        assertEquals(saved, progress.lastRead(m1))

        val later = ReadingProgress(c2, m1, page = 7, completed = true, updatedAt = Instant.fromEpochMilliseconds(2_000L))
        progress.save(later)
        assertEquals(later, progress.lastRead(m1))
        progress.save(saved.copy(page = 8, updatedAt = Instant.fromEpochMilliseconds(1_500L)))
        assertEquals(later, progress.lastRead(m1))
        assertEquals(8, assertNotNull(progress.progress(c1).first()).page)
        assertNull(progress.lastRead(m2))
        val updated = saved.copy(page = 9, completed = true, updatedAt = Instant.fromEpochMilliseconds(3_000L))
        progress.save(updated)
        assertEquals(updated, progress.lastRead(m1))
        assertEquals(updated, progress.progress(c1).first())
    }

    @Test fun library_entries_show_the_last_read_chapter() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        val progress = ProgressRepository(db, now)
        val history = HistoryRepository(db, now)
        library.add(manga("m1"))
        library.add(manga("m2"))
        val c1 = ChapterId("c1")
        val c2 = ChapterId("c2")
        val c3 = ChapterId("c3")
        val c4 = ChapterId("c4")
        assertTrue(library.entries().first().all { it.lastReadChapterId == null })

        time = 1_100L
        progress.setChapterRead(c1, m1, false)
        assertEquals(
            mapOf<MangaId, ChapterId?>(m1 to c1, m2 to null),
            library.entries().first().associate { it.manga.id to it.lastReadChapterId },
        )

        time = 1_200L
        history.record(m1, c2, 3)
        assertEquals(c2, library.entries().first().first { it.manga.id == m1 }.lastReadChapterId)

        time = 1_300L
        progress.save(ReadingProgress(c3, m1, 2, false, Instant.fromEpochMilliseconds(1_300L)))
        assertEquals(c3, library.entries().first().first { it.manga.id == m1 }.lastReadChapterId)

        time = 1_400L
        history.record(m2, c4, 0)
        assertEquals(
            mapOf<MangaId, ChapterId?>(m1 to c3, m2 to c4),
            library.entries().first().associate { it.manga.id to it.lastReadChapterId },
        )

        time = 1_500L
        history.record(m1, c2, 4)
        assertEquals(c2, library.entries().first().first { it.manga.id == m1 }.lastReadChapterId)
    }

    @Test fun continue_reading_is_ordered_by_most_recent_and_limited() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        val history = HistoryRepository(db, now)
        val c1 = ChapterId("c1")
        val c1b = ChapterId("c1b")
        val c2 = ChapterId("c2")
        val c3 = ChapterId("c-missing")
        storeChapter(db, "m1", "c1", "1")
        db.chapterQueries.upsertChapter("c1b", "m1", null, "1.5", null, "en", 20L, 0L, null, 0L, "[]", 0L)
        storeChapter(db, "m2", "c2", "2.5")
        time = 1_000L
        library.add(manga("m1", title = "One"))
        history.record(m1, c1, 5)
        time = 2_000L
        library.add(manga("m2", title = "Two"))
        history.record(m2, c2, 7)
        time = 3_000L
        library.add(manga("m3", title = "Three"))
        history.record(m3, c3, 1)

        val all = history.continueReading().first()

        assertEquals(listOf("m3", "m2", "m1"), all.map { it.manga.id.value })
        assertEquals(listOf("Three", "Two", "One"), all.map { it.manga.title })
        assertEquals(listOf(c3, c2, c1), all.map { it.chapterId })
        assertEquals(listOf(null, "2.5", "1"), all.map { it.chapterNumber })
        assertEquals(listOf(1, 7, 5), all.map { it.page })
        assertEquals(listOf(3_000L, 2_000L, 1_000L), all.map { it.updatedAt.toEpochMilliseconds() })
        assertEquals(listOf("m3", "m2"), history.continueReading(limit = 2).first().map { it.manga.id.value })
        assertEquals(1, db.historyQueries.selectHistoryForManga("m1").executeAsList().size)

        time = 4_000L
        history.record(m1, c1b, 9)

        val afterRerecord = history.continueReading().first()
        assertEquals(listOf("m1", "m3", "m2"), afterRerecord.map { it.manga.id.value })
        assertEquals(c1b, afterRerecord[0].chapterId)
        assertEquals("1.5", afterRerecord[0].chapterNumber)
        assertEquals(9, afterRerecord[0].page)
        assertEquals(4_000L, afterRerecord[0].updatedAt.toEpochMilliseconds())
        assertEquals(1, db.historyQueries.selectHistoryForManga("m1").executeAsList().size)
    }

    @Test fun reading_direction_is_remembered_for_one_series_only() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        val progress = ProgressRepository(db, now)
        assertNull(progress.readingDirection(m1).first())
        assertNull(progress.readingDirection(m2).first())

        time = 1_000L
        progress.setReadingDirection(m1, ReadingDirection.LEFT_TO_RIGHT)

        assertEquals(ReadingDirection.LEFT_TO_RIGHT, progress.readingDirection(m1).first())
        assertNull(progress.readingDirection(m2).first())
        assertFalse(library.contains(m1).first())
        assertTrue(library.entries().first().isEmpty())
        val placeholder = assertNotNull(db.mangaQueries.selectMangaById("m1").executeAsOneOrNull())
        assertEquals("", placeholder.title)
        assertEquals("safe", placeholder.contentRating)
        assertEquals("LEFT_TO_RIGHT", placeholder.readingDirection)
        assertEquals(1_000L, placeholder.addedAt)

        time = 1_500L
        progress.setReadingDirection(m1, ReadingDirection.VERTICAL)
        progress.setReadingDirection(m2, ReadingDirection.RIGHT_TO_LEFT)

        assertEquals(ReadingDirection.VERTICAL, progress.readingDirection(m1).first())
        assertEquals(ReadingDirection.RIGHT_TO_LEFT, progress.readingDirection(m2).first())
        assertEquals(
            "RIGHT_TO_LEFT",
            assertNotNull(db.mangaQueries.selectMangaById("m2").executeAsOneOrNull()).readingDirection,
        )
        assertFalse(library.contains(m2).first())

        time = 2_000L
        library.add(manga("m1", title = "One"))

        assertEquals(ReadingDirection.VERTICAL, progress.readingDirection(m1).first())
        val row = assertNotNull(db.mangaQueries.selectMangaById("m1").executeAsOneOrNull())
        assertEquals("VERTICAL", row.readingDirection)
        assertEquals(1_000L, row.addedAt)
        assertEquals("One", row.title)
        assertEquals(2_000L, library.entries().first().single().updatedAt.toEpochMilliseconds())
    }

    @Test fun manga_removed_from_history_disappears_from_continue_reading() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        val history = HistoryRepository(db, now)
        time = 1_000L
        library.add(manga("m1"))
        history.record(m1, ChapterId("c1"), 2)
        time = 2_000L
        library.add(manga("m2"))
        history.record(m2, ChapterId("c2"), 3)
        assertEquals(listOf("m2", "m1"), history.continueReading().first().map { it.manga.id.value })

        history.remove(m1)

        assertEquals(listOf("m2"), history.continueReading().first().map { it.manga.id.value })
        assertTrue(db.historyQueries.selectHistoryForManga("m1").executeAsList().isEmpty())
        assertEquals(1, db.historyQueries.selectHistory().executeAsList().size)
        assertEquals(listOf("m2", "m1"), library.entries().first().map { it.manga.id.value })
        history.remove(m3)
        assertEquals(listOf("m2"), history.continueReading().first().map { it.manga.id.value })
    }

    @Test fun history_record_creates_a_placeholder_manga_row_when_none_exists() = runTest {
        val db = testDb()
        val history = HistoryRepository(db, now)
        time = 1_000L

        history.record(m3, ChapterId("c3"), 4)

        val row = assertNotNull(db.mangaQueries.selectMangaById("m3").executeAsOneOrNull())
        assertEquals("", row.title)
        assertNull(row.coverFileName)
        assertEquals("safe", row.contentRating)
        assertNull(row.readingDirection)
        assertEquals(1_000L, row.addedAt)
        val shown = history.continueReading().first().single()
        assertEquals("m3", shown.manga.id.value)
        assertEquals("", shown.manga.title)
        assertEquals(ChapterId("c3"), shown.chapterId)
        assertEquals(4, shown.page)
        assertEquals(1_000L, shown.updatedAt.toEpochMilliseconds())
    }

    @Test fun history_record_keeps_an_existing_manga_row_untouched() = runTest {
        val db = testDb()
        val library = LibraryRepository(db, now)
        val progress = ProgressRepository(db, now)
        val history = HistoryRepository(db, now)
        time = 1_000L
        library.add(manga("m1", title = "One"))
        progress.setReadingDirection(m1, ReadingDirection.VERTICAL)
        val before = assertNotNull(db.mangaQueries.selectMangaById("m1").executeAsOneOrNull())

        time = 5_000L
        history.record(m1, ChapterId("c9"), 3)

        assertEquals(before, assertNotNull(db.mangaQueries.selectMangaById("m1").executeAsOneOrNull()))
        val shown = history.continueReading().first().single()
        assertEquals("One", shown.manga.title)
        assertEquals(ReadingDirection.VERTICAL, progress.readingDirection(m1).first())
        assertEquals(ChapterId("c9"), shown.chapterId)
        assertEquals(3, shown.page)
    }

    private fun manga(
        id: String,
        title: String = "Title $id",
        coverFileName: String? = "$id.jpg",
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

    private fun storeChapter(db: BacalahDb, mangaId: String, chapterId: String, number: String?) {
        db.chapterQueries.upsertChapter(
            id = chapterId,
            mangaId = mangaId,
            volume = null,
            number = number,
            title = null,
            language = "en",
            pages = 20L,
            publishAt = 0L,
            externalUrl = null,
            unavailable = 0L,
            groups = "[]",
            chapterIndex = 0L,
        )
    }
}
