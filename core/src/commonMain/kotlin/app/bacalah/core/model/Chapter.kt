package app.bacalah.core.model

import kotlin.time.Instant

data class ScanlationGroup(val id: GroupId, val name: String)

data class Chapter(
    val id: ChapterId,
    val mangaId: MangaId,
    val volume: String?,
    val number: String?,
    val title: String?,
    val language: String,
    val pages: Int,
    val publishAt: Instant,
    val externalUrl: String?,
    val unavailable: Boolean,
    val groups: List<ScanlationGroup>,
) {
    /** True when the chapter's pages can be read in the app. */
    val readable: Boolean
        get() = externalUrl == null && !unavailable
}

data class ChapterRow(val volume: String?, val number: String?, val title: String?, val chapters: List<Chapter>)
