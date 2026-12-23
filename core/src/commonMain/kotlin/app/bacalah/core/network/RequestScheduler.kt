package app.bacalah.core.network

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Keeps requests to MangaDex under its limit of 40 a minute, and repeats the requests it makes sense to repeat.
 *
 * The first [burst] calls start at once. After that one call starts every `60_000 / permitsPerMinute` milliseconds.
 * A call that is throttled waits for the time MangaDex gives and is repeated up to [maxThrottleRetries] times.
 * A call that fails on the network or with a server error waits `1000 * 2^retries` milliseconds and is repeated
 * up to [maxRetries] times. Every other failure is thrown to the caller at once.
 *
 * Time passes only through [delay], so there is no clock to read and tests can use virtual time.
 */
class RequestScheduler(
    permitsPerMinute: Int = 30,
    burst: Int = 4,
    private val maxRetries: Int = 2,
    private val maxThrottleRetries: Int = 3,
) {
    private val intervalMillis = 60_000L / permitsPerMinute

    /** Held while a caller takes a permit, and for the whole wait when no permit is left. */
    private val permits = Mutex()
    private var available = burst

    /** Guards [inFlight]. */
    private val keys = Mutex()
    private val inFlight = mutableMapOf<String, CompletableDeferred<Any?>>()

    init {
        require(permitsPerMinute > 0) { "permitsPerMinute must be positive: $permitsPerMinute" }
        require(burst > 0) { "burst must be positive: $burst" }
        require(maxRetries >= 0) { "maxRetries must not be negative: $maxRetries" }
        require(maxThrottleRetries >= 0) { "maxThrottleRetries must not be negative: $maxThrottleRetries" }
    }

    /**
     * Runs [block] once a permit is free, repeating it as described in the class docs. [attempt] counts from 0.
     *
     * When [key] is not null and a call with the same key is still running, this does not start another one:
     * the caller waits for that call's result, or its failure.
     */
    suspend fun <T> run(key: String? = null, block: suspend (attempt: Int) -> T): T {
        if (key == null) return scheduled(block)
        while (true) {
            val mine = CompletableDeferred<Any?>()
            val running = keys.withLock { inFlight.getOrPut(key) { mine } }
            if (running === mine) return ownCall(key, mine, block)
            try {
                @Suppress("UNCHECKED_CAST")
                return running.await() as T
            } catch (e: CancellationException) {
                // The caller we waited for was cancelled. Unless we were cancelled too, run the call ourselves.
                currentCoroutineContext().ensureActive()
            }
        }
    }

    /** Runs [block] as the one call for [key] and hands its outcome to everyone waiting on [result]. */
    private suspend fun <T> ownCall(key: String, result: CompletableDeferred<Any?>, block: suspend (attempt: Int) -> T): T {
        try {
            val value = scheduled(block)
            release(key)
            result.complete(value)
            return value
        } catch (e: Throwable) {
            release(key)
            result.completeExceptionally(e)
            throw e
        }
    }

    private suspend fun release(key: String) {
        withContext(NonCancellable) { keys.withLock { inFlight.remove(key) } }
    }

    private suspend fun <T> scheduled(block: suspend (attempt: Int) -> T): T {
        var attempt = 0
        var networkFailures = 0
        var throttles = 0
        while (true) {
            acquire()
            try {
                return block(attempt)
            } catch (e: MangaDexException) {
                when (e) {
                    is MangaDexException.Throttled -> {
                        if (throttles >= maxThrottleRetries) throw e
                        throttles++
                        delay(e.retryInSeconds?.let { it * 1000 } ?: intervalMillis)
                    }
                    is MangaDexException.Network, is MangaDexException.Server -> {
                        if (networkFailures >= maxRetries) throw e
                        delay(1000L shl networkFailures)
                        networkFailures++
                    }
                    else -> throw e
                }
            }
            attempt++
        }
    }

    /**
     * Takes one permit, waiting one interval for it when none is left.
     *
     * [permits] stays locked during that wait, so only the first caller in line waits and each caller after it
     * waits one further interval. Callers queue in order of arrival.
     */
    private suspend fun acquire() {
        permits.lock()
        try {
            if (available > 0) available-- else delay(intervalMillis)
        } finally {
            permits.unlock()
        }
    }
}
