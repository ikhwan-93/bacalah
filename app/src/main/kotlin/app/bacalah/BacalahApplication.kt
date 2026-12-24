package app.bacalah

import android.app.Application
import android.content.Context
import app.bacalah.core.AppContainer
import app.bacalah.core.createAndroidContainer
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.crossfade

class BacalahApplication : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = createAndroidContainer(this)
    }

    /** Default OkHttp fetcher comes from coil-network-okhttp on the classpath; cover requests add User-Agent. */
    override fun newImageLoader(context: Context): ImageLoader =
        ImageLoader.Builder(context)
            .crossfade(150)
            .build()
}
