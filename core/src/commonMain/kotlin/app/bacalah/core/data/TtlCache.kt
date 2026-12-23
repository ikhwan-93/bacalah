package app.bacalah.core.data

import kotlin.time.TimeSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps loaded values for [ttlMillis] milliseconds per key.
 *
 * Time is read through [clock] so tests can supply virtual time; the default clock measures real elapsed
 * monotonic milliseconds since this cache was created. Calls are serialized, so only one load runs at a time.
 * A load that throws is not cached and the next call tries again.
 */
class TtlCache<K, V>(
    private val ttlMillis: Long = 15_000,
    private val clock: suspend () -> Long = monotonicClock(),
) {
    private val mutex = Mutex()
    private val entries = mutableMapOf<K, Entry<V>>()

    suspend fun getOrLoad(key: K, load: suspend () -> V): V = mutex.withLock {
        val now = clock()
        val entry = entries[key]
        if (entry != null && now - entry.storedAt < ttlMillis) {
            entry.value
        } else {
            val value = load()
            entries[key] = Entry(value, now)
            value
        }
    }

    private class Entry<V>(val value: V, val storedAt: Long)
}

/** A clock that counts real milliseconds from the moment this function is called. */
internal fun monotonicClock(): suspend () -> Long {
    val origin = TimeSource.Monotonic.markNow()
    return { origin.elapsedNow().inWholeMilliseconds }
}
