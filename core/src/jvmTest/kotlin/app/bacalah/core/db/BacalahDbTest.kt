package app.bacalah.core.db

import app.bacalah.core.network.MangaDexJson
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

class BacalahDbTest {
    @Test fun library_entries_join_manga_and_order_by_most_recently_changed() {
        val db = testDb()
        db.mangaQueries.upsertManga("m1", "Older", "cover-1.jpg", "safe", null, 10L)
        db.mangaQueries.upsertManga("m2", "Newer", "cover-2.jpg", "suggestive", "LEFT_TO_RIGHT", 20L)
        db.mangaQueries.upsertManga("m3", "Not in library", null, "safe", null, 30L)
        db.libraryQueries.upsertLibraryEntry("m1", "READING", 100L)
        db.libraryQueries.upsertLibraryEntry("m2", "COMPLETED", 200L)

        val entries = db.libraryQueries.selectLibraryEntries().executeAsList()

        assertEquals(listOf("m2", "m1"), entries.map { it.id })
        val first = entries[0]
        assertEquals("Newer", first.title)
        assertEquals("cover-2.jpg", first.coverFileName)
        assertEquals("suggestive", first.contentRating)
        assertEquals("LEFT_TO_RIGHT", first.readingDirection)
        assertEquals(20L, first.addedAt)
        assertEquals("COMPLETED", first.status)
        assertEquals(200L, first.updatedAt)
        assertEquals("READING", entries[1].status)
    }

    @Test fun library_status_change_updates_timestamp() {
        val db = testDb()
        db.mangaQueries.upsertManga("m1", "One", null, "safe", null, 10L)
        db.mangaQueries.upsertManga("m2", "Two", null, "safe", null, 20L)
        db.libraryQueries.upsertLibraryEntry("m1", "READING", 100L)
        db.libraryQueries.upsertLibraryEntry("m2", "PLAN_TO_READ", 200L)

        db.libraryQueries.updateLibraryStatus("COMPLETED", 300L, "m1")

        val entries = db.libraryQueries.selectLibraryEntries().executeAsList()
        assertEquals(listOf("m1", "m2"), entries.map { it.id })
        assertEquals("COMPLETED", entries[0].status)
        assertEquals(300L, entries[0].updatedAt)

        val row = db.libraryQueries.selectLibraryEntry("m1").executeAsOne()
        assertEquals("COMPLETED", row.status)
        assertEquals(300L, row.updatedAt)
    }

    @Test fun progress_upsert_overwrites_page_and_completion() {
        val db = testDb()
        db.progressQueries.upsertProgress("c1", "m1", 3L, 0L, 100L)

        db.progressQueries.upsertProgress("c1", "m1", 7L, 1L, 200L)

        val row = db.progressQueries.selectProgress("c1").executeAsOne()
        assertEquals("m1", row.mangaId)
        assertEquals(7L, row.page)
        assertEquals(1L, row.completed)
        assertEquals(200L, row.updatedAt)
        assertEquals(1, db.progressQueries.selectProgressByManga("m1").executeAsList().size)
    }

    @Test fun history_keeps_one_row_per_manga() {
        val db = testDb()
        db.historyQueries.upsertHistory("m1", "c1", 2L, 100L)
        db.historyQueries.upsertHistory("m1", "c2", 5L, 200L)
        db.historyQueries.upsertHistory("m2", "c3", 1L, 150L)

        val rows = db.historyQueries.selectHistory().executeAsList()

        assertEquals(listOf("m1", "m2"), rows.map { it.mangaId })
        assertEquals("c2", rows[0].chapterId)
        assertEquals(5L, rows[0].page)
        assertEquals(200L, rows[0].updatedAt)
        assertEquals(2, rows.size)
    }

    @Test fun transaction_rolls_back_when_block_throws() {
        val db = testDb()
        val failure = assertFailsWith<IllegalStateException> {
            db.transaction {
                db.mangaQueries.upsertManga("m1", "Rolled back", null, "safe", null, 10L)
                error("abort")
            }
        }
        assertEquals("abort", failure.message)
        assertNull(db.mangaQueries.selectMangaById("m1").executeAsOneOrNull())
    }

    @Test fun download_row_stores_its_page_file_names() {
        val db = testDb()
        db.downloadQueries.upsertDownload("c1", "m1", "DOWNLOADING", 2L, 1L, null, 100L)

        val started = db.downloadQueries.selectDownload("c1").executeAsOne()
        assertNull(started.pageFiles)

        val stringList = ListSerializer(String.serializer())
        val pageFiles = MangaDexJson.encodeToString(stringList, listOf("page-1.png", "page-2.png"))
        db.downloadQueries.upsertDownload("c1", "m1", "COMPLETED", 2L, 2L, pageFiles, 200L)

        val finished = db.downloadQueries.selectDownload("c1").executeAsOne()
        assertEquals("COMPLETED", finished.state)
        assertEquals(2L, finished.pagesTotal)
        assertEquals(2L, finished.pagesDone)
        assertEquals(listOf("page-1.png", "page-2.png"), MangaDexJson.decodeFromString(stringList, finished.pageFiles!!))
        assertEquals(1, db.downloadQueries.selectDownloads().executeAsList().size)
    }

    private fun testDb(): BacalahDb {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        BacalahDatabase.Schema.create(driver)
        return BacalahDb(driver)
    }
}
