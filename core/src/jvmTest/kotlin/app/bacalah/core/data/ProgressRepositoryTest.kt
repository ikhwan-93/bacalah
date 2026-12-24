package app.bacalah.core.data

import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.MangaId
import app.bacalah.core.testDb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class ProgressRepositoryTest {
    @Test fun progress_for_manga_lists_only_that_manga_newest_first() = runTest {
        val db = testDb()
        var now = 1_000L
        val repository = ProgressRepository(db, now = { now })
        repository.setChapterRead(ChapterId("c1"), MangaId("m1"), read = true)
        now = 2_000L
        repository.setChapterRead(ChapterId("c2"), MangaId("m1"), read = false)
        now = 3_000L
        repository.setChapterRead(ChapterId("c3"), MangaId("m2"), read = true)

        val rows = repository.progressForManga(MangaId("m1")).first()

        assertEquals(listOf(ChapterId("c2"), ChapterId("c1")), rows.map { it.chapterId })
    }
}
