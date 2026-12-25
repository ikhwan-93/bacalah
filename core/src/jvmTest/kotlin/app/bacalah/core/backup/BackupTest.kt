package app.bacalah.core.backup

import app.bacalah.core.data.HistoryRepository
import app.bacalah.core.data.LibraryRepository
import app.bacalah.core.data.ProgressRepository
import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.ReadingDirection
import app.bacalah.core.model.ReadingStatus
import app.bacalah.core.testDb
import app.bacalah.core.testSettings
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class BackupTest {
    private var time = 1_000L
    private val now: () -> Long = { time }

    @Test fun export_then_import_round_trips() = runTest {
        val source = testDb()
        seed(source)
        val sourceSettings = testSettings()
        sourceSettings.setLanguage("id")
        sourceSettings.setShowAdultContent(true)
        sourceSettings.setDataSaver(true)
        sourceSettings.setReadingDirection(ReadingDirection.LEFT_TO_RIGHT)
        sourceSettings.setPreferredGroups(listOf(GroupId("g1"), GroupId("g2")))
        val text = BackupManager(source, sourceSettings).export()

        val target = testDb()
        val targetSettings = testSettings()
        val report = BackupManager(target, targetSettings).import(text)

        assertEquals(source.mangaQueries.selectAllManga().executeAsList(), target.mangaQueries.selectAllManga().executeAsList())
        assertEquals(
            source.libraryQueries.selectAllLibraryEntries().executeAsList(),
            target.libraryQueries.selectAllLibraryEntries().executeAsList(),
        )
        assertEquals(
            source.progressQueries.selectAllProgress().executeAsList(),
            target.progressQueries.selectAllProgress().executeAsList(),
        )
        assertEquals(source.historyQueries.selectHistory().executeAsList(), target.historyQueries.selectHistory().executeAsList())
        assertEquals(2, report.addedLibraryEntries)
        assertEquals(0, report.updatedRecords)
        assertTrue(report.settingsApplied)
        assertEquals("id", targetSettings.language.first())
        assertTrue(targetSettings.showAdultContent.first())
        assertTrue(targetSettings.dataSaver.first())
        assertEquals(ReadingDirection.LEFT_TO_RIGHT, targetSettings.readingDirection.first())
        assertEquals(listOf(GroupId("g1"), GroupId("g2")), targetSettings.preferredGroups.first())
        val restored = assertNotNull(target.mangaQueries.selectMangaById("m1").executeAsOneOrNull())
        assertEquals("m1.jpg", restored.coverFileName)
        assertEquals("VERTICAL", restored.readingDirection)
        assertEquals(10L, restored.addedAt)
        val withoutOptionalColumns = assertNotNull(target.mangaQueries.selectMangaById("m2").executeAsOneOrNull())
        assertNull(withoutOptionalColumns.coverFileName)
        assertNull(withoutOptionalColumns.readingDirection)
        assertEquals(20L, withoutOptionalColumns.addedAt)
        val progress = assertNotNull(target.progressQueries.selectProgress("c1").executeAsOneOrNull())
        assertEquals(1L, progress.completed)
        assertEquals(3L, progress.page)
        assertEquals(300L, progress.updatedAt)
        val unfinishedProgress = assertNotNull(target.progressQueries.selectProgress("c2").executeAsOneOrNull())
        assertEquals(0L, unfinishedProgress.completed)
        assertEquals(0L, unfinishedProgress.page)
        assertEquals(400L, unfinishedProgress.updatedAt)
    }

    @Test fun import_adds_records_missing_locally() = runTest {
        val source = testDb()
        seed(source)
        val text = BackupManager(source, testSettings()).export()

        val target = testDb()
        seedManga(target, "m1")
        target.libraryQueries.upsertLibraryEntry("m1", "READING", 5_000L)

        val report = BackupManager(target, testSettings()).import(text)

        assertEquals(1, report.addedLibraryEntries)
        assertEquals(0, report.updatedRecords)
        assertEquals(
            listOf("m1", "m2"),
            target.libraryQueries.selectAllLibraryEntries().executeAsList().map { it.mangaId }.sorted(),
        )
        assertEquals("READING", assertNotNull(target.libraryQueries.selectLibraryEntry("m1").executeAsOneOrNull()).status)
        assertEquals("PLAN_TO_READ", assertNotNull(target.libraryQueries.selectLibraryEntry("m2").executeAsOneOrNull()).status)
        val addedProgress = assertNotNull(target.progressQueries.selectProgress("c2").executeAsOneOrNull())
        assertEquals("m2", addedProgress.mangaId)
        assertEquals(0L, addedProgress.page)
        assertEquals(400L, addedProgress.updatedAt)
        assertEquals("c1", assertNotNull(target.progressQueries.selectProgress("c1").executeAsOneOrNull()).chapterId)
        val addedHistory = assertNotNull(target.historyQueries.selectHistoryForManga("m2").executeAsOneOrNull())
        assertEquals("c2", addedHistory.chapterId)
        assertEquals(1L, addedHistory.page)
        assertEquals(600L, addedHistory.updatedAt)
        assertEquals("Title m2", assertNotNull(target.mangaQueries.selectMangaById("m2").executeAsOneOrNull()).title)
    }

    @Test fun import_keeps_the_newer_local_record() = runTest {
        val source = testDb()
        seedManga(source, "m1")
        source.libraryQueries.upsertLibraryEntry("m1", "READING", 1_000L)
        source.progressQueries.upsertProgress("c1", "m1", 2L, 0L, 1_000L)
        source.historyQueries.upsertHistory("m1", "c1", 2L, 1_000L)
        val text = BackupManager(source, testSettings()).export()

        val target = testDb()
        seedManga(target, "m1")
        target.libraryQueries.upsertLibraryEntry("m1", "COMPLETED", 5_000L)
        target.progressQueries.upsertProgress("c1", "m1", 9L, 1L, 5_000L)
        target.historyQueries.upsertHistory("m1", "c9", 9L, 5_000L)

        val report = BackupManager(target, testSettings()).import(text)

        assertEquals(0, report.addedLibraryEntries)
        assertEquals(0, report.updatedRecords)
        assertEquals("COMPLETED", assertNotNull(target.libraryQueries.selectLibraryEntry("m1").executeAsOneOrNull()).status)
        assertEquals(5_000L, assertNotNull(target.libraryQueries.selectLibraryEntry("m1").executeAsOneOrNull()).updatedAt)
        val progress = assertNotNull(target.progressQueries.selectProgress("c1").executeAsOneOrNull())
        assertEquals(9L, progress.page)
        assertEquals(1L, progress.completed)
        assertEquals(5_000L, progress.updatedAt)
        val history = assertNotNull(target.historyQueries.selectHistoryForManga("m1").executeAsOneOrNull())
        assertEquals("c9", history.chapterId)
        assertEquals(9L, history.page)
        assertEquals(5_000L, history.updatedAt)
    }

    @Test fun import_lets_an_older_backup_overwrite_a_newer_backup_only_when_it_is_newer() = runTest {
        val source = testDb()
        seedManga(source, "m1")
        seedManga(source, "m2")
        source.libraryQueries.upsertLibraryEntry("m1", "COMPLETED", 2_000L)
        source.libraryQueries.upsertLibraryEntry("m2", "DROPPED", 2_500L)
        source.progressQueries.upsertProgress("c1", "m1", 8L, 1L, 2_000L)
        source.historyQueries.upsertHistory("m1", "c1", 8L, 2_000L)
        val text = BackupManager(source, testSettings()).export()

        val target = testDb()
        seedManga(target, "m1")
        seedManga(target, "m2")
        target.libraryQueries.upsertLibraryEntry("m1", "READING", 1_000L)
        target.libraryQueries.upsertLibraryEntry("m2", "READING", 3_000L)
        target.progressQueries.upsertProgress("c1", "m1", 1L, 0L, 1_000L)
        target.historyQueries.upsertHistory("m1", "c0", 1L, 1_000L)

        val report = BackupManager(target, testSettings()).import(text)

        assertEquals(0, report.addedLibraryEntries)
        assertEquals(3, report.updatedRecords)
        assertEquals("COMPLETED", assertNotNull(target.libraryQueries.selectLibraryEntry("m1").executeAsOneOrNull()).status)
        assertEquals("READING", assertNotNull(target.libraryQueries.selectLibraryEntry("m2").executeAsOneOrNull()).status)
        assertEquals(3_000L, assertNotNull(target.libraryQueries.selectLibraryEntry("m2").executeAsOneOrNull()).updatedAt)
        val progress = assertNotNull(target.progressQueries.selectProgress("c1").executeAsOneOrNull())
        assertEquals(8L, progress.page)
        assertEquals(1L, progress.completed)
        assertEquals(2_000L, progress.updatedAt)
        val history = assertNotNull(target.historyQueries.selectHistoryForManga("m1").executeAsOneOrNull())
        assertEquals("c1", history.chapterId)
        assertEquals(8L, history.page)
    }

    @Test fun settings_are_applied_on_a_fresh_install() = runTest {
        val source = testDb()
        seed(source)
        val sourceSettings = testSettings()
        sourceSettings.setLanguage("id")
        sourceSettings.setShowAdultContent(true)
        sourceSettings.setDataSaver(true)
        sourceSettings.setReadingDirection(ReadingDirection.VERTICAL)
        sourceSettings.setPreferredGroups(listOf(GroupId("g9")))
        val text = BackupManager(source, sourceSettings).export()

        val target = testDb()
        val targetSettings = testSettings()
        assertTrue(BackupManager(target, targetSettings).isFreshInstall())
        val report = BackupManager(target, targetSettings).import(text)

        assertTrue(report.settingsApplied)
        assertEquals("id", targetSettings.language.first())
        assertTrue(targetSettings.showAdultContent.first())
        assertTrue(targetSettings.dataSaver.first())
        assertEquals(ReadingDirection.VERTICAL, targetSettings.readingDirection.first())
        assertEquals(listOf(GroupId("g9")), targetSettings.preferredGroups.first())
        assertFalse(BackupManager(target, testSettings()).isFreshInstall())
    }

    @Test fun settings_are_not_applied_when_the_device_already_has_data() = runTest {
        val source = testDb()
        seed(source)
        val sourceSettings = testSettings()
        sourceSettings.setLanguage("id")
        sourceSettings.setShowAdultContent(true)
        val text = BackupManager(source, sourceSettings).export()

        val target = testDb()
        seedManga(target, "m1")
        target.libraryQueries.upsertLibraryEntry("m1", "READING", 1_000L)
        val targetSettings = testSettings()
        targetSettings.setLanguage("en")
        targetSettings.setShowAdultContent(false)
        targetSettings.setReadingDirection(ReadingDirection.RIGHT_TO_LEFT)

        val report = BackupManager(target, targetSettings).import(text)

        assertFalse(report.settingsApplied)
        assertEquals("en", targetSettings.language.first())
        assertFalse(targetSettings.showAdultContent.first())
        assertEquals(ReadingDirection.RIGHT_TO_LEFT, targetSettings.readingDirection.first())
        assertEquals(1, report.addedLibraryEntries)
    }

    @Test fun nothing_local_is_deleted_by_an_import() = runTest {
        val source = testDb()
        seed(source)
        val text = BackupManager(source, testSettings()).export()

        val target = testDb()
        seedManga(target, "m9")
        target.libraryQueries.upsertLibraryEntry("m9", "ON_HOLD", 50L)
        target.progressQueries.upsertProgress("c9", "m9", 4L, 1L, 60L)
        target.historyQueries.upsertHistory("m9", "c9", 4L, 70L)

        BackupManager(target, testSettings()).import(text)

        assertEquals("ON_HOLD", assertNotNull(target.libraryQueries.selectLibraryEntry("m9").executeAsOneOrNull()).status)
        assertEquals(50L, assertNotNull(target.libraryQueries.selectLibraryEntry("m9").executeAsOneOrNull()).updatedAt)
        assertEquals(4L, assertNotNull(target.progressQueries.selectProgress("c9").executeAsOneOrNull()).page)
        assertEquals("c9", assertNotNull(target.historyQueries.selectHistoryForManga("m9").executeAsOneOrNull()).chapterId)
        assertEquals(listOf("m1", "m2", "m9"), target.libraryQueries.selectAllLibraryEntries().executeAsList().map { it.mangaId }.sorted())
        assertEquals(3, target.progressQueries.selectAllProgress().executeAsList().size)
        assertEquals(3, target.historyQueries.selectHistory().executeAsList().size)
        val localManga = assertNotNull(target.mangaQueries.selectMangaById("m9").executeAsOneOrNull())
        assertEquals("Title m9", localManga.title)
        assertEquals(listOf("m1", "m2", "m9"), target.mangaQueries.selectAllManga().executeAsList().map { it.id })
    }

    @Test fun a_newer_backup_version_is_rejected() = runTest {
        val source = testDb()
        seed(source)
        val data = BackupCodec.decode(BackupManager(source, testSettings()).export())
        val newerText = BackupCodec.encode(data.copy(version = 2))
        assertNotEquals(BackupCodec.encode(data), newerText)

        val target = testDb()
        val error = assertFailsWith<IllegalArgumentException> { BackupManager(target, testSettings()).import(newerText) }

        assertContains(error.message!!, "newer")
        assertContains(error.message!!, "2")
        assertContains(error.message!!, "1")
        assertEquals(0, target.libraryQueries.countLibraryEntries().executeAsOne())
        assertEquals(0, target.historyQueries.countHistory().executeAsOne())
        assertEquals(0, target.progressQueries.selectAllProgress().executeAsList().size)
        assertTrue(target.mangaQueries.selectAllManga().executeAsList().isEmpty())
    }

    @Test fun malformed_text_is_rejected_and_changes_nothing() = runTest {
        val target = testDb()
        seedManga(target, "m1")
        target.libraryQueries.upsertLibraryEntry("m1", "READING", 1_000L)
        target.progressQueries.upsertProgress("c1", "m1", 3L, 0L, 1_000L)
        val before = target.libraryQueries.selectAllLibraryEntries().executeAsList()

        assertFailsWith<SerializationException> { BackupManager(target, testSettings()).import("this is not a backup") }

        assertEquals(before, target.libraryQueries.selectAllLibraryEntries().executeAsList())
        assertEquals(1, target.progressQueries.selectAllProgress().executeAsList().size)
        assertEquals(1, target.mangaQueries.selectAllManga().executeAsList().size)
    }

    @Test fun a_tie_keeps_the_local_record() = runTest {
        val source = testDb()
        seedManga(source, "m1")
        source.libraryQueries.upsertLibraryEntry("m1", "COMPLETED", 1_000L)
        source.progressQueries.upsertProgress("c1", "m1", 7L, 1L, 1_000L)
        source.historyQueries.upsertHistory("m1", "c1", 7L, 1_000L)
        val text = BackupManager(source, testSettings()).export()

        val target = testDb()
        seedManga(target, "m1")
        target.libraryQueries.upsertLibraryEntry("m1", "READING", 1_000L)
        target.progressQueries.upsertProgress("c1", "m1", 2L, 0L, 1_000L)
        target.historyQueries.upsertHistory("m1", "c2", 2L, 1_000L)

        val report = BackupManager(target, testSettings()).import(text)

        assertEquals(0, report.addedLibraryEntries)
        assertEquals(0, report.updatedRecords)
        assertEquals("READING", assertNotNull(target.libraryQueries.selectLibraryEntry("m1").executeAsOneOrNull()).status)
        assertEquals(2L, assertNotNull(target.progressQueries.selectProgress("c1").executeAsOneOrNull()).page)
        assertEquals(0L, assertNotNull(target.progressQueries.selectProgress("c1").executeAsOneOrNull()).completed)
        assertEquals("c2", assertNotNull(target.historyQueries.selectHistoryForManga("m1").executeAsOneOrNull()).chapterId)
    }

    @Test fun restored_library_and_continue_reading_show_their_manga() = runTest {
        val source = testDb()
        seedManga(source, "m1", title = "Restored Title")
        source.libraryQueries.upsertLibraryEntry("m1", "READING", 1_000L)
        source.progressQueries.upsertProgress("c1", "m1", 4L, 1L, 1_500L)
        source.historyQueries.upsertHistory("m1", "c1", 5L, 2_000L)
        val text = BackupManager(source, testSettings()).export()

        val target = testDb()
        assertTrue(BackupManager(target, testSettings()).isFreshInstall())
        BackupManager(target, testSettings()).import(text)

        val entry = LibraryRepository(target, now).entries().first().single()
        assertEquals("m1", entry.manga.id.value)
        assertEquals("Restored Title", entry.manga.title)
        assertEquals(ReadingStatus.READING, entry.status)
        assertEquals(1_000L, entry.updatedAt.toEpochMilliseconds())
        assertEquals("c1", assertNotNull(entry.lastReadChapterId).value)

        val continueReading = HistoryRepository(target, now).continueReading().first().single()
        assertEquals("Restored Title", continueReading.manga.title)
        assertEquals("c1", continueReading.chapterId.value)
        assertEquals(5, continueReading.page)
        assertEquals(2_000L, continueReading.updatedAt.toEpochMilliseconds())

        val progress = assertNotNull(ProgressRepository(target, now).progress(ChapterId("c1")).first())
        assertEquals("m1", progress.mangaId.value)
        assertEquals(4, progress.page)
        assertTrue(progress.completed)
        assertEquals(1_500L, progress.updatedAt.toEpochMilliseconds())
    }

    @Test fun an_existing_manga_row_is_never_modified() = runTest {
        val source = testDb()
        source.mangaQueries.insertMangaIfAbsent("m1", "Title from backup", "backup.jpg", "erotica", "LEFT_TO_RIGHT", 999L)
        source.libraryQueries.upsertLibraryEntry("m1", "COMPLETED", 2_000L)
        val text = BackupManager(source, testSettings()).export()

        val target = testDb()
        target.mangaQueries.insertMangaIfAbsent("m1", "Local title", "local.jpg", "safe", "VERTICAL", 111L)
        target.libraryQueries.upsertLibraryEntry("m1", "READING", 1_000L)

        val report = BackupManager(target, testSettings()).import(text)

        val local = assertNotNull(target.mangaQueries.selectMangaById("m1").executeAsOneOrNull())
        assertEquals("Local title", local.title)
        assertEquals("local.jpg", local.coverFileName)
        assertEquals("safe", local.contentRating)
        assertEquals("VERTICAL", local.readingDirection)
        assertEquals(111L, local.addedAt)
        assertEquals("COMPLETED", assertNotNull(target.libraryQueries.selectLibraryEntry("m1").executeAsOneOrNull()).status)
        assertEquals(1, report.updatedRecords)
    }

    @Test fun an_unknown_reading_direction_leaves_the_local_direction_alone() = runTest {
        val source = testDb()
        seed(source)
        val data = BackupCodec.decode(BackupManager(source, testSettings()).export())
        val backupSettings = assertNotNull(data.settings)
        val text = BackupCodec.encode(data.copy(settings = backupSettings.copy(readingDirection = "DIAGONAL")))

        val target = testDb()
        val targetSettings = testSettings()
        targetSettings.setReadingDirection(ReadingDirection.LEFT_TO_RIGHT)
        val report = BackupManager(target, targetSettings).import(text)

        assertTrue(report.settingsApplied)
        assertEquals(ReadingDirection.LEFT_TO_RIGHT, targetSettings.readingDirection.first())
        assertEquals(backupSettings.language, targetSettings.language.first())
        assertEquals(backupSettings.preferredGroups, targetSettings.preferredGroups.first().map { it.value })
    }

    @Test fun a_backup_without_settings_leaves_the_settings_alone() = runTest {
        val source = testDb()
        seedManga(source, "m1")
        val data = BackupCodec.decode(BackupManager(source, testSettings()).export())
        val text = BackupCodec.encode(data.copy(settings = null))

        val target = testDb()
        val targetSettings = testSettings()
        val report = BackupManager(target, targetSettings).import(text)

        assertFalse(report.settingsApplied)
        assertEquals("en", targetSettings.language.first())
        assertFalse(targetSettings.showAdultContent.first())
        assertEquals(ReadingDirection.RIGHT_TO_LEFT, targetSettings.readingDirection.first())
        assertEquals(1, target.mangaQueries.selectAllManga().executeAsList().size)
    }

    @Test fun a_version_below_one_is_rejected() = runTest {
        val source = testDb()
        seed(source)
        val data = BackupCodec.decode(BackupManager(source, testSettings()).export())
        val text = BackupCodec.encode(data.copy(version = 0))

        val target = testDb()
        val error = assertFailsWith<IllegalArgumentException> { BackupManager(target, testSettings()).import(text) }

        assertContains(error.message!!, "0")
        assertEquals(0, target.libraryQueries.countLibraryEntries().executeAsOne())
    }

    @Test fun the_exported_file_names_its_version_and_tolerates_missing_sections() = runTest {
        val source = testDb()
        seed(source)
        val text = BackupManager(source, testSettings()).export()

        val root = Json.parseToJsonElement(text).jsonObject
        assertEquals(1, root.getValue("version").jsonPrimitive.int)
        val exportedAt = Instant.parse(root.getValue("exportedAt").jsonPrimitive.content)
        assertTrue(exportedAt.toEpochMilliseconds() > 0)
        assertEquals(2, root.getValue("manga").jsonArray.size)
        assertEquals(2, root.getValue("library").jsonArray.size)
        assertEquals(2, root.getValue("progress").jsonArray.size)
        assertEquals(2, root.getValue("history").jsonArray.size)
        assertTrue(root.getValue("settings").jsonObject.isNotEmpty())

        val minimal = """{"version": 1, "exportedAt": "2026-12-24T00:00:00Z", "extra": true}"""
        val decoded = BackupCodec.decode(minimal)
        assertTrue(decoded.manga.isEmpty())
        assertTrue(decoded.library.isEmpty())
        assertTrue(decoded.progress.isEmpty())
        assertTrue(decoded.history.isEmpty())
        assertNull(decoded.settings)

        val target = testDb()
        val report = BackupManager(target, testSettings()).import(minimal)
        assertEquals(0, report.addedLibraryEntries)
        assertEquals(0, report.updatedRecords)
        assertFalse(report.settingsApplied)

        // exportedAt has no default on purpose: a file that does not say when it was written is not a backup.
        assertFailsWith<SerializationException> { BackupCodec.decode("""{"version": 1}""") }
        assertEquals(1, BackupCodec.decode("""{"exportedAt": "2026-12-24T00:00:00Z"}""").version)
    }

    @Test fun a_newer_version_is_reported_before_the_shape_is_decoded() = runTest {
        val newer = """
            {
              "version": 2,
              "exportedAt": "2026-12-24T00:00:00Z",
              "manga": "the shape changed in version 2",
              "somethingNew": {"nested": true}
            }
        """.trimIndent()

        val error = assertFailsWith<IllegalArgumentException> { BackupCodec.decode(newer) }

        assertFalse(error is SerializationException, "the version must be reported, not a decode failure")
        assertContains(error.message!!, "newer")
        assertContains(error.message!!, "2")
        assertContains(error.message!!, "1")

        val target = testDb()
        seedManga(target, "m1")
        val importError = assertFailsWith<IllegalArgumentException> { BackupManager(target, testSettings()).import(newer) }
        assertFalse(importError is SerializationException, "the version must be reported, not a decode failure")
        assertContains(importError.message!!, "2")
        assertEquals(listOf("m1"), target.mangaQueries.selectAllManga().executeAsList().map { it.id })
        assertEquals(0, target.libraryQueries.countLibraryEntries().executeAsOne())
    }

    @Test fun records_whose_manga_is_absent_are_skipped() = runTest {
        val backup = BackupData(
            version = 1,
            exportedAt = Instant.parse("2026-12-24T00:00:00Z"),
            manga = listOf(MangaRecord("m3", "Title m3", null, "safe", null, 30L)),
            library = listOf(
                LibraryRecord("m3", "READING", 100L),
                LibraryRecord("m4", "PLAN_TO_READ", 100L),
                LibraryRecord("ghost", "COMPLETED", 100L),
            ),
            progress = listOf(
                ProgressRecord("c3", "m3", 2, false, 100L),
                ProgressRecord("c8", "ghost", 4, true, 100L),
            ),
            history = listOf(
                HistoryRecord("m3", "c3", 2, 100L),
                HistoryRecord("ghost", "c8", 4, 100L),
            ),
            settings = null,
        )

        val target = testDb()
        seedManga(target, "m4")
        val report = BackupManager(target, testSettings()).import(BackupCodec.encode(backup))

        assertEquals(2, report.addedLibraryEntries)
        assertEquals(0, report.updatedRecords)
        assertEquals(
            listOf("m3", "m4"),
            target.libraryQueries.selectAllLibraryEntries().executeAsList().map { it.mangaId }.sorted(),
        )
        assertNull(target.libraryQueries.selectLibraryEntry("ghost").executeAsOneOrNull())
        assertNull(target.progressQueries.selectProgress("c8").executeAsOneOrNull())
        assertNull(target.historyQueries.selectHistoryForManga("ghost").executeAsOneOrNull())
        assertEquals("READING", assertNotNull(target.libraryQueries.selectLibraryEntry("m3").executeAsOneOrNull()).status)
        assertEquals("m3", assertNotNull(target.progressQueries.selectProgress("c3").executeAsOneOrNull()).mangaId)
        assertEquals("c3", assertNotNull(target.historyQueries.selectHistoryForManga("m3").executeAsOneOrNull()).chapterId)
        assertNull(target.mangaQueries.selectMangaById("ghost").executeAsOneOrNull())
        assertEquals(listOf("m3", "m4"), target.mangaQueries.selectAllManga().executeAsList().map { it.id })
    }

    @Test fun a_blank_language_leaves_the_local_settings_alone() = runTest {
        val source = testDb()
        seedManga(source, "m1")
        val data = BackupCodec.decode(BackupManager(source, testSettings()).export())
        val backupSettings = assertNotNull(data.settings)
        val text = BackupCodec.encode(
            data.copy(
                settings = backupSettings.copy(
                    language = "   ",
                    showAdultContent = true,
                    dataSaver = true,
                    readingDirection = "VERTICAL",
                    preferredGroups = listOf("g1"),
                ),
            ),
        )

        val target = testDb()
        val targetSettings = testSettings()
        targetSettings.setLanguage("en")
        targetSettings.setShowAdultContent(false)
        targetSettings.setDataSaver(false)
        val report = BackupManager(target, targetSettings).import(text)

        assertFalse(report.settingsApplied)
        assertEquals("en", targetSettings.language.first())
        assertFalse(targetSettings.showAdultContent.first())
        assertFalse(targetSettings.dataSaver.first())
        assertEquals(ReadingDirection.RIGHT_TO_LEFT, targetSettings.readingDirection.first())
        assertTrue(targetSettings.preferredGroups.first().isEmpty())
        assertEquals(1, target.mangaQueries.selectAllManga().executeAsList().size)
    }

    @Test fun a_valid_language_applies_and_blank_group_ids_are_dropped() = runTest {
        val source = testDb()
        seedManga(source, "m1")
        val data = BackupCodec.decode(BackupManager(source, testSettings()).export())
        val backupSettings = assertNotNull(data.settings)
        val text = BackupCodec.encode(
            data.copy(
                settings = backupSettings.copy(
                    language = " id ",
                    preferredGroups = listOf("", "  ", "g1", " g2 "),
                ),
            ),
        )

        val target = testDb()
        val targetSettings = testSettings()
        val report = BackupManager(target, targetSettings).import(text)

        assertTrue(report.settingsApplied)
        assertEquals("id", targetSettings.language.first())
        assertEquals(listOf(GroupId("g1"), GroupId("g2")), targetSettings.preferredGroups.first())
    }

    @Test fun the_encoded_text_is_pretty_printed() = runTest {
        val source = testDb()
        seedManga(source, "m1")
        val text = BackupManager(source, testSettings()).export()

        assertContains(text, "\n    \"version\"")
        assertContains(text, "\n    \"manga\"")
        assertContains(text, "\n            \"title\"")
        assertTrue(text.endsWith("}"), "the file ends with a closing brace")
    }

    @Test fun export_stamps_the_backup_with_the_injected_clock() = runTest {
        val source = testDb()
        seedManga(source, "m1")
        val epochMs = 1_700_000_000_000L

        val text = BackupManager(source, testSettings(), now = { epochMs }).export()

        val root = Json.parseToJsonElement(text).jsonObject
        assertEquals(
            Instant.fromEpochMilliseconds(epochMs),
            Instant.parse(root.getValue("exportedAt").jsonPrimitive.content),
        )
    }

    @Test fun preferred_group_names_and_order_survive_export_import_round_trip() = runTest {
        val source = testDb()
        seed(source)
        val sourceSettings = testSettings()
        sourceSettings.preferGroup(app.bacalah.core.model.ScanlationGroup(GroupId("g-b"), "Group B"))
        sourceSettings.preferGroup(app.bacalah.core.model.ScanlationGroup(GroupId("g-a"), "Group A"))
        val text = BackupManager(source, sourceSettings).export()

        val target = testDb()
        val targetSettings = testSettings()
        val report = BackupManager(target, targetSettings).import(text)

        assertTrue(report.settingsApplied)
        assertEquals(
            listOf(
                app.bacalah.core.data.PreferredGroup(GroupId("g-a"), "Group A"),
                app.bacalah.core.data.PreferredGroup(GroupId("g-b"), "Group B"),
            ),
            targetSettings.preferredGroupsWithNames.first(),
        )
    }

    @Test fun settings_record_without_preferred_group_names_still_decodes() = runTest {
        val legacy = """
            {"version":1,"exportedAt":"2026-12-24T00:00:00Z",
             "settings":{"language":"en","showAdultContent":false,"dataSaver":false,"readingDirection":null,"preferredGroups":["g1"]}}
        """.trimIndent()
        val decoded = BackupCodec.decode(legacy)
        assertEquals(emptyMap(), decoded.settings?.preferredGroupNames)

        val target = testDb()
        val targetSettings = testSettings()
        BackupManager(target, targetSettings).import(legacy)
        assertEquals(listOf(GroupId("g1")), targetSettings.preferredGroups.first())
    }

    @Test fun import_fills_reading_direction_on_placeholder_manga_rows_without_overwriting_existing_direction() = runTest {
        val source = testDb()
        source.mangaQueries.insertMangaIfAbsent("m1", "Manga One", null, "safe", "LEFT_TO_RIGHT", 10L)
        source.mangaQueries.insertMangaIfAbsent("m2", "Manga Two", null, "safe", "VERTICAL", 20L)
        val text = BackupManager(source, testSettings()).export()

        val target = testDb()
        // Placeholder row from history/progress has no reading direction yet.
        target.mangaQueries.insertMangaIfAbsent("m1", "", null, "safe", null, 99L)
        target.mangaQueries.insertMangaIfAbsent("m2", "Local Two", null, "safe", "RIGHT_TO_LEFT", 88L)
        BackupManager(target, testSettings()).import(text)

        val m1 = assertNotNull(target.mangaQueries.selectMangaById("m1").executeAsOneOrNull())
        assertEquals("LEFT_TO_RIGHT", m1.readingDirection)
        assertEquals("", m1.title)
        assertEquals(99L, m1.addedAt)
        assertEquals("RIGHT_TO_LEFT", target.mangaQueries.selectMangaById("m2").executeAsOneOrNull()?.readingDirection)
    }

    private fun seed(db: BacalahDb) {
        db.mangaQueries.insertMangaIfAbsent("m1", "Title m1", "m1.jpg", "erotica", "VERTICAL", 10L)
        db.mangaQueries.insertMangaIfAbsent("m2", "Title m2", null, "safe", null, 20L)
        db.libraryQueries.upsertLibraryEntry("m1", "COMPLETED", 100L)
        db.libraryQueries.upsertLibraryEntry("m2", "PLAN_TO_READ", 200L)
        db.progressQueries.upsertProgress("c1", "m1", 3L, 1L, 300L)
        db.progressQueries.upsertProgress("c2", "m2", 0L, 0L, 400L)
        db.historyQueries.upsertHistory("m1", "c1", 3L, 500L)
        db.historyQueries.upsertHistory("m2", "c2", 1L, 600L)
    }

    private fun seedManga(db: BacalahDb, id: String, title: String = "Title $id") {
        db.mangaQueries.insertMangaIfAbsent(id, title, "$id.jpg", "safe", null, 10L)
    }
}
