package app.bacalah.core.backup

import app.bacalah.core.data.PreferredGroup
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.ReadingDirection
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.first

/**
 * Writes the user's library, reading progress, reading history, stored manga summaries and settings into one backup
 * text, and merges such a text back into this device's database.
 *
 * An import never deletes anything: a record only in the backup is added, and a record present on both sides is
 * replaced only when the backup's `updatedAt` is strictly newer, so a tie keeps the local record. A `manga` row is
 * inserted when it is missing, and an existing row keeps its title, cover, rating and added time (see below for
 * `readingDirection`). A library, progress or history record is only merged when its manga row exists in the database once the
 * backup's `manga` rows are in — that is, when the backup carried the manga or this device already had it — because
 * the library and continue-reading queries join `manga` and could never show an orphan. A skipped record is not
 * counted in [ImportReport]. The only exception to an existing `manga` row staying untouched is `readingDirection`:
 * when the local row has none stored yet (a placeholder row from history/progress) and the backup record carries
 * one, that direction is filled in; an existing non-null local direction is never overwritten. The whole merge runs
 * in one transaction, so a failure part-way leaves the database as it was.
 *
 * Settings live outside SQLite and their setters are suspend functions, so they cannot join that transaction. They
 * are applied after the row transaction commits, and only when this device was a fresh install — no library
 * entries and no history — at the moment `import` was called, and only when the backup carries a settings record
 * with a non-blank language. Because they run afterwards, the rows are already merged when a settings setter is
 * called: if one throws, the merge stays committed and the exception propagates out of [import] to the caller.
 */
class BackupManager(
    private val db: BacalahDb,
    private val settings: SettingsRepository,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    /**
     * Reads every stored manga, library, progress and history row and the five settings into one backup text.
     * The rows are read in one transaction, so they come from a single consistent snapshot of the database.
     */
    suspend fun export(): String {
        val preferred = settings.preferredGroupsWithNames.first()
        val stored = SettingsRecord(
            language = settings.language.first(),
            showAdultContent = settings.showAdultContent.first(),
            dataSaver = settings.dataSaver.first(),
            readingDirection = settings.readingDirection.first().name,
            preferredGroups = preferred.map { it.id.value },
            preferredGroupNames = preferred.mapNotNull { group -> group.name?.let { group.id.value to it } }.toMap(),
        )
        val data = db.transaction {
            BackupData(
                exportedAt = Instant.fromEpochMilliseconds(now()),
                manga = db.mangaQueries.selectAllManga().executeAsList().map { row ->
                    MangaRecord(
                        id = row.id,
                        title = row.title,
                        coverFileName = row.coverFileName,
                        contentRating = row.contentRating,
                        readingDirection = row.readingDirection,
                        addedAt = row.addedAt,
                    )
                },
                library = db.libraryQueries.selectAllLibraryEntries().executeAsList().map { row ->
                    LibraryRecord(mangaId = row.mangaId, status = row.status, updatedAt = row.updatedAt)
                },
                progress = db.progressQueries.selectAllProgress().executeAsList().map { row ->
                    ProgressRecord(
                        chapterId = row.chapterId,
                        mangaId = row.mangaId,
                        page = row.page.toInt(),
                        completed = row.completed != 0L,
                        updatedAt = row.updatedAt,
                    )
                },
                history = db.historyQueries.selectHistory().executeAsList().map { row ->
                    HistoryRecord(
                        mangaId = row.mangaId,
                        chapterId = row.chapterId,
                        page = row.page.toInt(),
                        updatedAt = row.updatedAt,
                    )
                },
                settings = stored,
            )
        }
        return BackupCodec.encode(data)
    }

    /** True when this device has nothing worth keeping: no library entries and no reading history. */
    suspend fun isFreshInstall(): Boolean = db.transaction {
        db.libraryQueries.countLibraryEntries().executeAsOne() == 0L &&
            db.historyQueries.countHistory().executeAsOne() == 0L
    }

    /**
     * Merges [text] into this device's database and reports what changed. Malformed text throws
     * `SerializationException` and a version this build does not know throws [IllegalArgumentException]; both are
     * thrown by [BackupCodec.decode] before anything is written.
     */
    suspend fun import(text: String): ImportReport {
        val data = BackupCodec.decode(text)
        val freshInstall = isFreshInstall()
        val merged = db.transaction {
            data.manga.forEach { record ->
                db.mangaQueries.insertMangaIfAbsent(
                    id = record.id,
                    title = record.title,
                    coverFileName = record.coverFileName,
                    contentRating = record.contentRating,
                    readingDirection = record.readingDirection,
                    addedAt = record.addedAt,
                )
                if (record.readingDirection != null) {
                    val local = db.mangaQueries.selectMangaById(record.id).executeAsOneOrNull()
                    if (local?.readingDirection == null) {
                        db.mangaQueries.setReadingDirection(
                            readingDirection = record.readingDirection,
                            id = record.id,
                        )
                    }
                }
            }
            var added = 0
            var updated = 0
            data.library.forEach { record ->
                if (db.mangaQueries.selectMangaById(record.mangaId).executeAsOneOrNull() == null) return@forEach
                val local = db.libraryQueries.selectLibraryEntry(record.mangaId).executeAsOneOrNull()
                when {
                    local == null -> {
                        db.libraryQueries.upsertLibraryEntry(
                            mangaId = record.mangaId,
                            status = record.status,
                            updatedAt = record.updatedAt,
                        )
                        added++
                    }
                    record.updatedAt > local.updatedAt -> {
                        db.libraryQueries.upsertLibraryEntry(
                            mangaId = record.mangaId,
                            status = record.status,
                            updatedAt = record.updatedAt,
                        )
                        updated++
                    }
                }
            }
            data.progress.forEach { record ->
                if (db.mangaQueries.selectMangaById(record.mangaId).executeAsOneOrNull() == null) return@forEach
                val local = db.progressQueries.selectProgress(record.chapterId).executeAsOneOrNull()
                when {
                    local == null -> db.progressQueries.upsertProgress(
                        chapterId = record.chapterId,
                        mangaId = record.mangaId,
                        page = record.page.toLong(),
                        completed = if (record.completed) 1L else 0L,
                        updatedAt = record.updatedAt,
                    )
                    record.updatedAt > local.updatedAt -> {
                        db.progressQueries.upsertProgress(
                            chapterId = record.chapterId,
                            mangaId = record.mangaId,
                            page = record.page.toLong(),
                            completed = if (record.completed) 1L else 0L,
                            updatedAt = record.updatedAt,
                        )
                        updated++
                    }
                }
            }
            data.history.forEach { record ->
                if (db.mangaQueries.selectMangaById(record.mangaId).executeAsOneOrNull() == null) return@forEach
                val local = db.historyQueries.selectHistoryForManga(record.mangaId).executeAsOneOrNull()
                when {
                    local == null -> db.historyQueries.upsertHistory(
                        mangaId = record.mangaId,
                        chapterId = record.chapterId,
                        page = record.page.toLong(),
                        updatedAt = record.updatedAt,
                    )
                    record.updatedAt > local.updatedAt -> {
                        db.historyQueries.upsertHistory(
                            mangaId = record.mangaId,
                            chapterId = record.chapterId,
                            page = record.page.toLong(),
                            updatedAt = record.updatedAt,
                        )
                        updated++
                    }
                }
            }
            ImportCounts(added = added, updated = updated)
        }
        val settingsRecord = data.settings?.takeIf { it.language.isNotBlank() }
        if (freshInstall && settingsRecord != null) apply(settingsRecord)
        return ImportReport(
            addedLibraryEntries = merged.added,
            updatedRecords = merged.updated,
            settingsApplied = freshInstall && settingsRecord != null,
        )
    }

    /**
     * Writes every setting of [record] over the local ones. [record] always carries a non-blank language; its group
     * ids are trimmed and blank ones dropped, so a file with `["", "  ", "g1"]` stores only `g1`. An unknown or
     * null reading direction is left out, which leaves the local direction untouched.
     */
    private suspend fun apply(record: SettingsRecord) {
        settings.setLanguage(record.language.trim())
        settings.setShowAdultContent(record.showAdultContent)
        settings.setDataSaver(record.dataSaver)
        ReadingDirection.entries.firstOrNull { it.name == record.readingDirection }
            ?.let { settings.setReadingDirection(it) }
        val ids = record.preferredGroups.map { it.trim() }.filter { it.isNotEmpty() }.map(::GroupId)
        val names = record.preferredGroupNames.mapKeys { it.key.trim() }.mapValues { it.value.trim() }
        settings.setPreferredGroupOrder(
            ids.map { id -> PreferredGroup(id, names[id.value]?.takeIf { it.isNotEmpty() }) },
        )
    }

    private data class ImportCounts(val added: Int, val updated: Int)
}
