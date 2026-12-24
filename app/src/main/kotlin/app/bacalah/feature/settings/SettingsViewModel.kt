package app.bacalah.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.bacalah.core.AppContainer
import app.bacalah.core.backup.BackupManager
import app.bacalah.core.backup.ImportReport
import app.bacalah.core.data.PreferredGroup
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.download.DownloadRepository
import app.bacalah.core.download.DownloadState
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.ReadingDirection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val language: String = "en",
    val showAdultContent: Boolean = false,
    val dataSaver: Boolean = false,
    val readingDirection: ReadingDirection = ReadingDirection.RIGHT_TO_LEFT,
    val preferredGroups: List<PreferredGroup> = emptyList(),
    val completedDownloads: Int = 0,
    val downloadBytes: Long = 0L,
    val onlineBytes: Long = 0L,
    val importReport: ImportReport? = null,
    val busy: Boolean = false,
)

internal fun movePreferredGroup(
    groups: List<PreferredGroup>,
    id: GroupId,
    up: Boolean,
): List<PreferredGroup> {
    val index = groups.indexOfFirst { it.id == id }
    if (index < 0) return groups
    val target = if (up) index - 1 else index + 1
    if (target !in groups.indices) return groups
    return groups.toMutableList().apply {
        val moved = removeAt(index)
        add(target, moved)
    }
}

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val backup: BackupManager,
    private val downloads: DownloadRepository,
    private val container: AppContainer,
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settings.language.collect { value -> _state.update { it.copy(language = value) } }
        }
        viewModelScope.launch {
            settings.showAdultContent.collect { value -> _state.update { it.copy(showAdultContent = value) } }
        }
        viewModelScope.launch {
            settings.dataSaver.collect { value -> _state.update { it.copy(dataSaver = value) } }
        }
        viewModelScope.launch {
            settings.readingDirection.collect { value -> _state.update { it.copy(readingDirection = value) } }
        }
        viewModelScope.launch {
            settings.preferredGroupsWithNames.collect { value ->
                _state.update { it.copy(preferredGroups = value) }
            }
        }
        viewModelScope.launch {
            downloads.downloads().collect { list ->
                val completed = list.count { it.state == DownloadState.COMPLETED }
                _state.update { it.copy(completedDownloads = completed) }
            }
        }
    }

    fun setLanguage(code: String) {
        viewModelScope.launch { settings.setLanguage(code) }
    }

    fun setDataSaver(value: Boolean) {
        viewModelScope.launch { settings.setDataSaver(value) }
    }

    fun setReadingDirection(value: ReadingDirection) {
        viewModelScope.launch { settings.setReadingDirection(value) }
    }

    fun setShowAdultContent(value: Boolean) {
        viewModelScope.launch { settings.setShowAdultContent(value) }
    }

    suspend fun exportBackup(label: String): String {
        _state.update { it.copy(busy = true) }
        return try {
            backup.export()
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    suspend fun importBackup(text: String): ImportReport {
        _state.update { it.copy(busy = true) }
        return try {
            val report = backup.import(text)
            _state.update { it.copy(importReport = report) }
            try {
                refreshStorageValues()
            } catch (_: Exception) {
                // Import already succeeded; storage captions will refresh on next appear.
            }
            report
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    fun moveGroup(id: GroupId, up: Boolean) {
        val reordered = movePreferredGroup(_state.value.preferredGroups, id, up)
        if (reordered === _state.value.preferredGroups) return
        _state.update { it.copy(preferredGroups = reordered) }
        viewModelScope.launch { settings.setPreferredGroupOrder(reordered) }
    }

    fun removeGroup(id: GroupId) {
        val remaining = _state.value.preferredGroups.filterNot { it.id == id }
        if (remaining.size == _state.value.preferredGroups.size) return
        _state.update { it.copy(preferredGroups = remaining) }
        viewModelScope.launch { settings.setPreferredGroupOrder(remaining) }
    }

    fun refreshStorage() {
        viewModelScope.launch {
            try {
                refreshStorageValues()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Storage sizes are best-effort; never crash Settings on a failed scan.
            }
        }
    }

    private suspend fun refreshStorageValues() {
        val online = container.onlineCacheBytes()
        val download = container.downloadBytes()
        val completed = downloads.downloads().first().count { it.state == DownloadState.COMPLETED }
        _state.update {
            it.copy(
                completedDownloads = completed,
                downloadBytes = download,
                onlineBytes = online,
            )
        }
    }

    fun clearImportReport() {
        _state.update { it.copy(importReport = null) }
    }
}
