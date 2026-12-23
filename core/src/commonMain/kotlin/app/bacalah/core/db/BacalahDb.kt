package app.bacalah.core.db

import app.cash.sqldelight.db.SqlDriver

class BacalahDb(val driver: SqlDriver) {
    private val database = BacalahDatabase(driver)

    val mangaQueries: MangaQueries get() = database.mangaQueries
    val libraryQueries: LibraryQueries get() = database.libraryQueries
    val chapterQueries: ChapterQueries get() = database.chapterQueries
    val progressQueries: ProgressQueries get() = database.progressQueries
    val historyQueries: HistoryQueries get() = database.historyQueries
    val downloadQueries: DownloadQueries get() = database.downloadQueries

    fun <T> transaction(block: () -> T): T = database.transactionWithResult { block() }
}
