package app.bacalah.core

import app.bacalah.core.backup.ImportReport
import app.bacalah.core.data.ContinueReading
import app.bacalah.core.data.LatestUpdate
import app.bacalah.core.data.LatestUpdatePage
import app.bacalah.core.data.LibraryEntry
import app.bacalah.core.data.MangaDetails
import app.bacalah.core.data.PreferredGroup
import app.bacalah.core.data.ReadingProgress
import app.bacalah.core.download.Download
import app.bacalah.core.download.DownloadState
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaPage
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.ReadingDirection
import app.bacalah.core.model.ReadingStatus
import app.bacalah.core.model.Tag

// Swift-facing models: no Kotlin value class (MangaId, ChapterId, GroupId), Instant, Path, or Flow
// crosses the bridge. Ids and URLs are plain strings, times are epoch milliseconds.

data class IosTag(val id: String, val name: String, val group: String)

data class IosManga(
    val id: String,
    val title: String,
    val altTitles: List<String>,
    val description: String?,
    val coverUrl: String?,
    val coverUrlLarge: String?,
    val authors: List<String>,
    val artists: List<String>,
    val tags: List<IosTag>,
    val status: PublicationStatus,
    val year: Int?,
    val contentRating: ContentRating,
    val originalLanguage: String,
    val availableLanguages: List<String>,
    val lastVolume: String?,
    val lastChapter: String?,
    val updatedAtMillis: Long,
)

data class IosPage(val items: List<IosManga>, val offset: Int, val total: Int)

data class IosLatestUpdate(val manga: IosManga, val chapterNumber: String?, val chapterPublishAtMillis: Long?)

data class IosLatestPage(val items: List<IosLatestUpdate>, val offset: Int, val total: Int)

data class IosGroup(val id: String, val name: String)

/** [readable] is precomputed because [Chapter.readable] is a computed property the Swift header does not carry. */
data class IosChapter(
    val id: String,
    val mangaId: String,
    val volume: String?,
    val number: String?,
    val title: String?,
    val pages: Int,
    val publishAtMillis: Long,
    val externalUrl: String?,
    val readable: Boolean,
    val groups: List<IosGroup>,
)

data class IosChapterRow(val volume: String?, val number: String?, val title: String?, val chapters: List<IosChapter>)

data class IosBucket(val stars: Int, val count: Int)

data class IosMangaDetails(
    val manga: IosManga,
    val average: Double?,
    val rating: Double?,
    val votes: Int?,
    val follows: Long,
    val distribution: List<IosBucket>,
    val comments: Int?,
)

data class IosProgress(
    val chapterId: String,
    val mangaId: String,
    val page: Int,
    val completed: Boolean,
    val updatedAtMillis: Long,
)

data class IosProgressState(val progress: IosProgress?)

data class IosLibraryEntry(
    val manga: IosManga,
    val status: ReadingStatus,
    val updatedAtMillis: Long,
    val lastReadChapterId: String?,
)

data class IosContinue(
    val manga: IosManga,
    val chapterId: String,
    val chapterNumber: String?,
    val page: Int,
    val updatedAtMillis: Long,
)

data class IosDownload(
    val chapterId: String,
    val mangaId: String,
    val state: DownloadState,
    val pagesDone: Int,
    val pagesTotal: Int,
)

data class IosPreferredGroup(val id: String, val name: String?)

data class IosDirectionState(val direction: ReadingDirection?)

data class IosImportReport(val addedLibraryEntries: Int, val updatedRecords: Int, val settingsApplied: Boolean)

data class IosStorage(val completedDownloads: Int, val downloadBytes: Long, val onlineBytes: Long)

/** Either [value] or a user-facing [error] message; never both, never neither. */
data class IosResult<T : Any>(val value: T?, val error: String?)

data class IosNextChapter(val chapter: IosChapter?, val error: String?)

internal fun Tag.toIos(): IosTag = IosTag(id = id, name = name, group = group)

internal fun Manga.toIos(): IosManga = IosManga(
    id = id.value,
    title = title,
    altTitles = altTitles,
    description = description,
    coverUrl = coverUrl(256),
    coverUrlLarge = coverUrl(512),
    authors = authors,
    artists = artists,
    tags = tags.map { it.toIos() },
    status = status,
    year = year,
    contentRating = contentRating,
    originalLanguage = originalLanguage,
    availableLanguages = availableLanguages,
    lastVolume = lastVolume,
    lastChapter = lastChapter,
    updatedAtMillis = updatedAt.toEpochMilliseconds(),
)

internal fun MangaPage.toIos(): IosPage = IosPage(items = items.map { it.toIos() }, offset = offset, total = total)

internal fun LatestUpdate.toIos(): IosLatestUpdate = IosLatestUpdate(
    manga = manga.toIos(),
    chapterNumber = chapterNumber,
    chapterPublishAtMillis = chapterPublishAt?.toEpochMilliseconds(),
)

internal fun LatestUpdatePage.toIos(): IosLatestPage =
    IosLatestPage(items = items.map { it.toIos() }, offset = offset, total = total)

internal fun Chapter.toIos(): IosChapter = IosChapter(
    id = id.value,
    mangaId = mangaId.value,
    volume = volume,
    number = number,
    title = title,
    pages = pages,
    publishAtMillis = publishAt.toEpochMilliseconds(),
    externalUrl = externalUrl,
    readable = readable,
    groups = groups.map { IosGroup(id = it.id.value, name = it.name) },
)

internal fun ChapterRow.toIos(): IosChapterRow =
    IosChapterRow(volume = volume, number = number, title = title, chapters = chapters.map { it.toIos() })

internal fun MangaDetails.toIos(): IosMangaDetails = IosMangaDetails(
    manga = manga.toIos(),
    average = statistics.average,
    rating = statistics.rating,
    votes = statistics.votes,
    follows = statistics.follows,
    distribution = (1..10).map { stars -> IosBucket(stars = stars, count = statistics.distribution[stars] ?: 0) },
    comments = statistics.comments,
)

internal fun ReadingProgress.toIos(): IosProgress = IosProgress(
    chapterId = chapterId.value,
    mangaId = mangaId.value,
    page = page,
    completed = completed,
    updatedAtMillis = updatedAt.toEpochMilliseconds(),
)

internal fun LibraryEntry.toIos(): IosLibraryEntry = IosLibraryEntry(
    manga = manga.toIos(),
    status = status,
    updatedAtMillis = updatedAt.toEpochMilliseconds(),
    lastReadChapterId = lastReadChapterId?.value,
)

internal fun ContinueReading.toIos(): IosContinue = IosContinue(
    manga = manga.toIos(),
    chapterId = chapterId.value,
    chapterNumber = chapterNumber,
    page = page,
    updatedAtMillis = updatedAt.toEpochMilliseconds(),
)

internal fun Download.toIos(): IosDownload = IosDownload(
    chapterId = chapterId.value,
    mangaId = mangaId.value,
    state = state,
    pagesDone = pagesDone,
    pagesTotal = pagesTotal,
)

internal fun PreferredGroup.toIos(): IosPreferredGroup = IosPreferredGroup(id = id.value, name = name)

internal fun ImportReport.toIos(): IosImportReport = IosImportReport(
    addedLibraryEntries = addedLibraryEntries,
    updatedRecords = updatedRecords,
    settingsApplied = settingsApplied,
)
