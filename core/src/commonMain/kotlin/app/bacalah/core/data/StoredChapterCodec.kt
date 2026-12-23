package app.bacalah.core.data

import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.network.MangaDexJson
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * The stored form of a chapter, shared by [MangaRepository] and the reader.
 *
 * The `groups` column's JSON and the row-to-[Chapter] mapping live here alone, so the two repositories
 * cannot drift apart: whatever one writes, the other reads back the same way.
 */

/** The `groups` column value for [groups]: the `[{"id":..,"name":..}]` shape already in the database. */
internal fun encodeStoredGroups(groups: List<ScanlationGroup>): String =
    MangaDexJson.encodeToString(
        ListSerializer(StoredGroup.serializer()),
        groups.map { StoredGroup(it.id.value, it.name) },
    )

/** The groups a `groups` column value holds; a value that is not that JSON array has no groups. */
internal fun decodeStoredGroups(json: String): List<ScanlationGroup> = try {
    MangaDexJson.decodeFromString(ListSerializer(StoredGroup.serializer()), json).map {
        ScanlationGroup(GroupId(it.id), it.name)
    }
} catch (_: IllegalArgumentException) {
    emptyList()
}

/** The chapter a stored chapter row holds. */
internal fun app.bacalah.core.db.Chapter.toChapter(): Chapter = Chapter(
    id = ChapterId(id),
    mangaId = MangaId(mangaId),
    volume = volume,
    number = number,
    title = title,
    language = language,
    pages = pages.toInt(),
    publishAt = Instant.fromEpochMilliseconds(publishAt),
    externalUrl = externalUrl,
    unavailable = unavailable != 0L,
    groups = decodeStoredGroups(groups),
)

@Serializable
internal data class StoredGroup(val id: String, val name: String)
