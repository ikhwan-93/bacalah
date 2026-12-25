package app.bacalah.core.data

import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.ReadingDirection
import app.bacalah.core.model.ScanlationGroup
import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class PreferredGroup(val id: GroupId, val name: String?)

class SettingsRepository(private val settings: Settings) {
    private val json = Json { ignoreUnknownKeys = true }
    private val languageState = MutableStateFlow(settings.getStringOrNull(KEY_LANGUAGE) ?: DEFAULT_LANGUAGE)
    private val showAdultContentState = MutableStateFlow(settings.getBoolean(KEY_SHOW_ADULT_CONTENT, false))
    private val dataSaverState = MutableStateFlow(settings.getBoolean(KEY_DATA_SAVER, false))
    private val chapterNewestFirstState = MutableStateFlow(settings.getBoolean(KEY_CHAPTER_NEWEST_FIRST, false))
    private val mangaMetaMutex = Mutex()
    private val readingDirectionState = MutableStateFlow(readReadingDirection())
    private val preferredGroupsState = MutableStateFlow(readPreferredGroups())
    private val preferredGroupNamesState = MutableStateFlow(readPreferredGroupNames())

    val language: Flow<String> = languageState
    val showAdultContent: Flow<Boolean> = showAdultContentState
    val dataSaver: Flow<Boolean> = dataSaverState
    val chapterNewestFirst: Flow<Boolean> = chapterNewestFirstState
    val readingDirection: Flow<ReadingDirection> = readingDirectionState
    val preferredGroups: Flow<List<GroupId>> = preferredGroupsState
    val preferredGroupsWithNames: Flow<List<PreferredGroup>> =
        combine(preferredGroupsState, preferredGroupNamesState) { ids, names ->
            ids.map { PreferredGroup(it, names[it.value]) }
        }

    val contentPolicy: Flow<ContentPolicy> =
        combine(languageState, showAdultContentState) { language, showAdultContent ->
            ContentPolicy.DEFAULT.copy(languages = listOf(language)).withAdultContent(showAdultContent)
        }

    suspend fun setLanguage(value: String) {
        settings.putString(KEY_LANGUAGE, value)
        languageState.value = value
    }

    suspend fun setShowAdultContent(value: Boolean) {
        settings.putBoolean(KEY_SHOW_ADULT_CONTENT, value)
        showAdultContentState.value = value
    }

    suspend fun setDataSaver(value: Boolean) {
        settings.putBoolean(KEY_DATA_SAVER, value)
        dataSaverState.value = value
    }

    suspend fun setChapterNewestFirst(value: Boolean) {
        settings.putBoolean(KEY_CHAPTER_NEWEST_FIRST, value)
        chapterNewestFirstState.value = value
    }

    fun cachedMangaMetaJson(id: String): String? = settings.getStringOrNull("manga_meta_" + id)

    suspend fun putCachedMangaMetaJson(id: String, json: String) {
        mangaMetaMutex.withLock {
            settings.putString("manga_meta_" + id, json)
            val current = (settings.getStringOrNull(KEY_MANGA_META_IDS) ?: "")
                .split(',')
                .filter { it.isNotEmpty() && it != id }
            val updated = (listOf(id) + current).take(MAX_CACHED_MANGA_META)
            settings.putString(KEY_MANGA_META_IDS, updated.joinToString(","))
            current.drop(MAX_CACHED_MANGA_META - 1).forEach { evictedId ->
                settings.remove("manga_meta_" + evictedId)
            }
        }
    }

    suspend fun setReadingDirection(value: ReadingDirection) {
        settings.putString(KEY_READING_DIRECTION, value.name)
        readingDirectionState.value = value
    }

    suspend fun setPreferredGroups(value: List<GroupId>) {
        settings.putString(KEY_PREFERRED_GROUPS, value.joinToString(",") { it.value })
        preferredGroupsState.value = value
    }

    suspend fun preferGroup(group: ScanlationGroup) {
        val ids = listOf(group.id) + preferredGroupsState.value.filterNot { it == group.id }
        val names = preferredGroupNamesState.value + (group.id.value to group.name)
        persistPreferredGroups(ids, names)
    }

    suspend fun setPreferredGroupOrder(groups: List<PreferredGroup>) {
        val currentNames = preferredGroupNamesState.value
        val names = mutableMapOf<String, String>()
        for (group in groups) {
            val name = group.name ?: currentNames[group.id.value]
            if (name != null) names[group.id.value] = name
        }
        persistPreferredGroups(groups.map { it.id }, names)
    }

    private fun persistPreferredGroups(ids: List<GroupId>, names: Map<String, String>) {
        settings.putString(KEY_PREFERRED_GROUPS, ids.joinToString(",") { it.value })
        settings.putString(KEY_PREFERRED_GROUP_NAMES, json.encodeToString(names))
        preferredGroupsState.value = ids
        preferredGroupNamesState.value = names
    }

    private fun readPreferredGroupNames(): Map<String, String> {
        val stored = settings.getStringOrNull(KEY_PREFERRED_GROUP_NAMES) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(stored) }.getOrDefault(emptyMap())
    }

    private fun readReadingDirection(): ReadingDirection {
        val stored = settings.getStringOrNull(KEY_READING_DIRECTION) ?: return DEFAULT_READING_DIRECTION
        return ReadingDirection.entries.firstOrNull { it.name == stored } ?: DEFAULT_READING_DIRECTION
    }

    private fun readPreferredGroups(): List<GroupId> {
        val stored = settings.getStringOrNull(KEY_PREFERRED_GROUPS) ?: return emptyList()
        if (stored.isEmpty()) return emptyList()
        return stored.split(',').map(::GroupId)
    }

    private companion object {
        const val DEFAULT_LANGUAGE = "en"
        val DEFAULT_READING_DIRECTION = ReadingDirection.RIGHT_TO_LEFT
        const val KEY_LANGUAGE = "language"
        const val KEY_SHOW_ADULT_CONTENT = "show_adult_content"
        const val KEY_DATA_SAVER = "data_saver"
        const val KEY_CHAPTER_NEWEST_FIRST = "chapter_newest_first"
        const val KEY_MANGA_META_IDS = "manga_meta_ids"
        const val MAX_CACHED_MANGA_META = 100
        const val KEY_READING_DIRECTION = "reading_direction"
        const val KEY_PREFERRED_GROUPS = "preferred_groups"
        const val KEY_PREFERRED_GROUP_NAMES = "preferred_group_names"
    }
}
