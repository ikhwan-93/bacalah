package app.bacalah.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data class LibraryRoute(val showDownloads: Boolean = false)

@Serializable
data object SearchRoute

@Serializable
data object SettingsRoute

@Serializable
data class DetailsRoute(val mangaId: String)

@Serializable
data class ReaderRoute(val mangaId: String, val chapterId: String, val page: Int = -1)
