package app.bacalah.core.reader

import app.bacalah.core.network.MangaDexException
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okio.Path

/** Fetches the bytes of one page image. */
fun interface ImageFetcher {
    suspend fun fetch(url: String): ByteArray
}

/**
 * Downloads page images over HTTP with [client].
 *
 * [client] must not install `ContentNegotiation`: a page is raw image bytes, not a JSON document, and is
 * built by [HttpClientFactory.createImage].
 */
class HttpImageFetcher(private val client: HttpClient) : ImageFetcher {
    override suspend fun fetch(url: String): ByteArray = client.get(url).body<ByteArray>()
}

/**
 * Downloads pages into [store] and hands back the stored file, at most [concurrency] fetches at a time.
 *
 * [page] serves a page that is already stored without asking [fetcher] again. After [store] accepts a
 * written page it is trimmed, so a store with a `maxBytes` limit never grows past it; a store with no
 * limit (`Long.MAX_VALUE`) returns from the trim at once and never loses a page, which is what the
 * download store relies on. Store reads, writes and trims run on [Dispatchers.Default], never on the
 * [ioDispatcher] (defaulting to [Dispatchers.Default], never the caller's main thread). A transport
 * failure of [fetcher] is thrown as [MangaDexException.Network], while
 * an HTTP `ResponseException` keeps its status as [MangaDexException.Client] / [MangaDexException.NotFound] /
 * [MangaDexException.Server] / [MangaDexException.Throttled] (and an existing [MangaDexException] passes
 * through unchanged), so HTTP 403/404 responses never masquerade as "No connection". A failure to write
 * [store] propagates as it is; either way the page stays out of the store and the permit is released.
 *
 * [prefetch] starts the same work in [scope] and returns at once. Its failures are dropped: a prefetched
 * page is only a head start, and the reader downloads it again when the page is opened.
 */
class ImageDownloader(
    private val fetcher: ImageFetcher,
    private val store: PageStore,
    concurrency: Int = 3,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val permits = Semaphore(concurrency)

    init {
        require(concurrency > 0) { "concurrency must be positive: $concurrency" }
    }

    suspend fun page(url: String, key: PageKey): Path {
        store.file(key)?.let { return it }
        return permits.withPermit {
            // A prefetch may have stored this page while this call waited for a permit.
            store.file(key)?.let { return@withPermit it }
            val bytes = fetch(url)
            withContext(ioDispatcher) {
                store.put(key, bytes)
                // Writes, not reads, enforce the bound: a store with a real maxBytes evicts its oldest pages
                // here; the download store has no limit and its trim returns at once without touching anything.
                store.trim()
                store.file(key) ?: throw MangaDexException.Unexpected("page not stored: ${key.value}", null)
            }
        }
    }

    suspend fun prefetch(url: String, key: PageKey) {
        scope.launch {
            try {
                page(url, key)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // A page that was not prefetched is downloaded again when the reader opens it.
            }
        }
    }

    private suspend fun fetch(url: String): ByteArray = try {
        fetcher.fetch(url)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (response: ResponseException) {
        throw response.toImageException()
    } catch (known: MangaDexException) {
        throw known
    } catch (failed: Exception) {
        throw MangaDexException.Network(failed)
    }

    private fun ResponseException.toImageException(): MangaDexException {
        val status = response.status.value
        val detail = response.status.description
        return when {
            status == 404 -> MangaDexException.NotFound(detail)
            status == 429 -> MangaDexException.Throttled(null)
            status in 500..599 -> MangaDexException.Server(status, detail)
            else -> MangaDexException.Client(status, detail)
        }
    }
}
