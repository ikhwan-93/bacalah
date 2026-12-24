package app.bacalah.core

import app.bacalah.core.db.createDriver
import app.bacalah.core.network.platformEngine
import com.russhwolf.settings.NSUserDefaultsSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okio.Path.Companion.toPath
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSUserDefaults

/** Swift-facing entry point for building the shared [AppContainer]. */
object IosApp {
    fun createContainer(): AppContainer = AppContainer(
        driver = createDriver(),
        platformSettings = NSUserDefaultsSettings(NSUserDefaults.standardUserDefaults),
        engine = platformEngine(),
        platform = "iOS",
        appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        onlineRoot = (NSHomeDirectory() + "/Library/Caches/bacalah-online").toPath(),
        downloadRoot = (NSHomeDirectory() + "/Documents/bacalah-downloads").toPath(),
    )

    /** Wraps a container built by [createContainer] in the facade the Swift screens call. */
    fun api(container: AppContainer): IosApi = IosApi(container)
}
