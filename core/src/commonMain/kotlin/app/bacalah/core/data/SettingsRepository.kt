package app.bacalah.core.data

import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.ReadingDirection
import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

class SettingsRepository(private val settings: Settings) {
    private val languageState = MutableStateFlow(settings.getStringOrNull(KEY_LANGUAGE) ?: DEFAULT_LANGUAGE)
    private val showAdultContentState = MutableStateFlow(settings.getBoolean(KEY_SHOW_ADULT_CONTENT, false))
    private val dataSaverState = MutableStateFlow(settings.getBoolean(KEY_DATA_SAVER, false))
    private val readingDirectionState = MutableStateFlow(readReadingDirection())
    private val preferredGroupsState = MutableStateFlow(readPreferredGroups())

    val language: Flow<String> = languageState
    val showAdultContent: Flow<Boolean> = showAdultContentState
    val dataSaver: Flow<Boolean> = dataSaverState
    val readingDirection: Flow<ReadingDirection> = readingDirectionState
    val preferredGroups: Flow<List<GroupId>> = preferredGroupsState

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

    suspend fun setReadingDirection(value: ReadingDirection) {
        settings.putString(KEY_READING_DIRECTION, value.name)
        readingDirectionState.value = value
    }

    suspend fun setPreferredGroups(value: List<GroupId>) {
        settings.putString(KEY_PREFERRED_GROUPS, value.joinToString(",") { it.value })
        preferredGroupsState.value = value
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
        const val KEY_READING_DIRECTION = "reading_direction"
        const val KEY_PREFERRED_GROUPS = "preferred_groups"
    }
}
