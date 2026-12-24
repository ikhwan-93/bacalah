package app.bacalah.core

import app.bacalah.core.backup.BackupManager
import app.bacalah.core.data.HistoryRepository
import app.bacalah.core.data.HomeRepository
import app.bacalah.core.data.LibraryRepository
import app.bacalah.core.data.MangaRepository
import app.bacalah.core.data.ProgressRepository
import app.bacalah.core.data.SearchRepository
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.db.BacalahDb
import app.bacalah.core.download.DownloadRepository
import app.bacalah.core.network.HttpClientFactory
import app.bacalah.core.network.KtorMangaDexApi
import app.bacalah.core.network.RequestScheduler
import app.bacalah.core.reader.HttpImageFetcher
import app.bacalah.core.reader.ImageDownloader
import app.bacalah.core.reader.PageStore
import app.bacalah.core.reader.ReaderRepository
import app.cash.sqldelight.db.SqlDriver
import com.russhwolf.settings.Settings
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineFactory
import kotlinx.coroutines.CoroutineScope
import okio.FileSystem
import okio.Path

/**
 * Wires the shared repositories and caches for one app process. Built by the platform factories
 * (`createAndroidContainer` on Android, `IosApp.createContainer()` on iOS). The caller owns [appScope];
 * [close] closes the HTTP clients and never cancels it.
 */
class AppContainer internal constructor(
    driver: SqlDriver,
    platformSettings: Settings,
    engine: HttpClientEngineFactory<*>,
    platform: String,
    appScope: CoroutineScope,
    onlineRoot: Path,
    downloadRoot: Path,
    fileSystem: FileSystem = FileSystem.SYSTEM,
    onlineCacheBytes: Long = 500L * 1024 * 1024,
) {
    val database: BacalahDb = BacalahDb(driver)
    val settings: SettingsRepository = SettingsRepository(platformSettings)

    private val jsonClient: HttpClient = HttpClientFactory.create(engine, platform)
    private val imageClient: HttpClient = HttpClientFactory.createImage(engine, platform)
    private val api = KtorMangaDexApi(jsonClient, RequestScheduler())
    private val onlineStore = PageStore(fileSystem, onlineRoot, onlineCacheBytes)
    private val downloadStore = PageStore(fileSystem, downloadRoot, Long.MAX_VALUE)
    private val fetcher = HttpImageFetcher(imageClient)
    private val downloader = ImageDownloader(fetcher, onlineStore, concurrency = 3, scope = appScope)
    private val downloadDownloader = ImageDownloader(fetcher, downloadStore, concurrency = 3, scope = appScope)

    val home: HomeRepository = HomeRepository(api, settings)
    val search: SearchRepository = SearchRepository(api, settings)
    val manga: MangaRepository = MangaRepository(api, database, settings)
    val library: LibraryRepository = LibraryRepository(database)
    val progress: ProgressRepository = ProgressRepository(database)
    val history: HistoryRepository = HistoryRepository(database)
    val reader: ReaderRepository = ReaderRepository(
        api = api,
        downloader = downloader,
        onlineStore = onlineStore,
        downloadStore = downloadStore,
        db = database,
        settings = settings,
        progress = progress,
        history = history,
    )
    val downloads: DownloadRepository = DownloadRepository(api, downloadDownloader, downloadStore, database, appScope)
    val backup: BackupManager = BackupManager(database, settings)

    suspend fun onlineCacheBytes(): Long = onlineStore.totalBytes()

    suspend fun downloadBytes(): Long = downloadStore.totalBytes()

    fun close() {
        jsonClient.close()
        imageClient.close()
    }
}
