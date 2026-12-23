package app.bacalah.core.reader

import app.bacalah.core.model.ChapterId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.FileMetadata
import okio.FileSystem
import okio.Path

/** Identifies one stored page; [value] is its path relative to the store's root. */
inline value class PageKey(val value: String) {
    companion object {
        fun online(chapterId: ChapterId, fileName: String): PageKey = PageKey("online/${chapterId.value}/$fileName")

        fun downloaded(chapterId: ChapterId, fileName: String): PageKey = PageKey("downloaded/${chapterId.value}/$fileName")
    }
}

/**
 * Keeps page image bytes on disk under [root], at most [maxBytes] in total.
 *
 * [file] returns the stored path and records the access; [trim] deletes the least recently used pages
 * until the total is at or under [maxBytes]. Recency is a counter kept in memory, so pages written or read
 * in the same millisecond still have a stable order. A page with no counter entry, left under [root] by an
 * earlier run, ranks by its last-modified time, after every page this store has touched. Each call holds
 * the one [Mutex], so concurrent readers cannot corrupt the index. With `maxBytes = Long.MAX_VALUE`
 * nothing is ever deleted.
 */
class PageStore(
    private val fileSystem: FileSystem,
    private val root: Path,
    private val maxBytes: Long,
) {
    private val mutex = Mutex()
    private val accesses = mutableMapOf<PageKey, Long>()
    private var lastAccess = 0L

    suspend fun file(key: PageKey): Path? = mutex.withLock {
        val path = pathOf(key)
        val metadata = fileSystem.metadataOrNull(path)
        if (metadata != null && metadata.isRegularFile) {
            accesses[key] = ++lastAccess
            path
        } else {
            accesses.remove(key)
            null
        }
    }

    suspend fun put(key: PageKey, bytes: ByteArray) = mutex.withLock {
        val path = pathOf(key)
        path.parent?.let { fileSystem.createDirectories(it) }
        fileSystem.write(path) { write(bytes) }
        accesses[key] = ++lastAccess
    }

    suspend fun remove(key: PageKey) = mutex.withLock {
        accesses.remove(key)
        val path = pathOf(key)
        if (fileSystem.exists(path)) fileSystem.delete(path)
    }

    suspend fun totalBytes(): Long = mutex.withLock { storedFiles().sumOf { it.size } }

    suspend fun trim() = mutex.withLock {
        if (maxBytes == Long.MAX_VALUE) return@withLock
        val files = storedFiles()
        var total = files.sumOf { it.size }
        for (stored in files.sortedWith(evictionOrder)) {
            if (total <= maxBytes) break
            fileSystem.delete(stored.path)
            accesses.remove(stored.key)
            total -= stored.size
        }
    }

    private fun pathOf(key: PageKey): Path = root / key.value

    private fun storedFiles(): List<StoredFile> {
        if (!fileSystem.exists(root)) return emptyList()
        val files = mutableListOf<StoredFile>()
        for (path in fileSystem.listRecursively(root)) {
            val metadata = fileSystem.metadataOrNull(path) ?: continue
            if (metadata.isDirectory) continue
            val segments = path.relativeTo(root).segments
            if (segments.isEmpty() || segments.any { it == ".." }) continue
            files += StoredFile(PageKey(segments.joinToString("/")), path, metadata)
        }
        return files
    }

    private val evictionOrder: Comparator<StoredFile> = compareBy(
        { accesses[it.key] ?: Long.MIN_VALUE },
        { it.lastModifiedAtMillis ?: Long.MIN_VALUE },
        { it.key.value },
    )

    private class StoredFile(val key: PageKey, val path: Path, metadata: FileMetadata) {
        val size: Long = metadata.size ?: 0
        val lastModifiedAtMillis: Long? = metadata.lastModifiedAtMillis
    }
}
