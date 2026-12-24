package app.bacalah.core

import android.content.Context
import app.bacalah.core.db.createDriver
import app.bacalah.core.network.platformEngine
import com.russhwolf.settings.SharedPreferencesSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okio.Path.Companion.toPath

/** Builds the process-wide [AppContainer] for Android, backed by SharedPreferences and SQLite on disk. */
fun createAndroidContainer(context: Context): AppContainer = AppContainer(
    driver = createDriver(context),
    platformSettings = SharedPreferencesSettings(context.getSharedPreferences("bacalah", Context.MODE_PRIVATE)),
    engine = platformEngine(),
    platform = "Android",
    appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    onlineRoot = (context.cacheDir.absolutePath + "/pages-online").toPath(),
    downloadRoot = (context.filesDir.absolutePath + "/pages-download").toPath(),
)
