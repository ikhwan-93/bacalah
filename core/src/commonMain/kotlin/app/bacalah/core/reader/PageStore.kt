package app.bacalah.core.reader

import app.bacalah.core.model.ChapterId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.FileMetadata
import okio.FileSystem
import okio.IOException
import okio.Path

/** Suffix of the sibling scratch file [PageStore.put] writes before moving it onto the final path. */
private const val SCRATCH_SUFFIX = ".part"

/** Identifies one stored page; [value] is its path relative to the store's root. */
inline value class PageKey(val value: String) {
    companion object {
        /**
         * A page of a chapter that is being read online; lives under `online/data/` or, when [dataSaver] is true,
         * `online/data-saver/`, so full-quality and data-saver versions of the same file name never share a cache entry.
         */
        fun online(chapterId: ChapterId, fileName: String, dataSaver: Boolean = false): PageKey =
            PageKey("online/${if (dataSaver) "data-saver" else "data"}/${chapterId.value}/$fileName")

        /** One page of a stored download; lives under `downloaded/`, which trims of the online cache never touch. */
        fun downloaded(chapterId: ChapterId, fileName: String): PageKey = PageKey("downloaded/${chapterId.value}/$fileName")

        /**
         * The directory holding every stored page of [chapterId], as a key for [PageStore.removeAll]: deleting it
         * drops the whole chapter, which is what a cancelled download needs because its page file names were
         * never written to the row.
         */
        fun downloadedChapter(chapterId: ChapterId): PageKey = PageKey("downloaded/${chapterId.value}")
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
 * no page is ever deleted.
 *
 * [put] is crash safe: it writes the bytes to a sibling `*.part` scratch file and moves that onto the
 * final path, so a killed process or a failed write leaves either the previous page or no page at the
 * final path, never a half-written one. A crash can leave a scratch file behind; [trim] deletes every
 * scratch file it finds before it evicts a page, so they cannot pile up, and [file] never serves one
 * because no page key may resolve to a `*.part` path. With `maxBytes = Long.MAX_VALUE` [trim] returns at
 * once: a store with no limit is never walked, so nothing in it is deleted or measured.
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
        val scratch = scratchPathOf(path)
        try {
            fileSystem.write(scratch) { write(bytes) }
            try {
                fileSystem.atomicMove(scratch, path)
            } catch (moveFailed: IOException) {
                // On the JVM `atomicMove` is `File.renameTo`, which refuses to overwrite on Windows.
                // So when a previous page is in the way, fall back to delete-then-move; a move that
                // failed with nothing in the way is a real failure and propagates.
                if (!fileSystem.exists(path)) throw moveFailed
                fileSystem.delete(path)
                fileSystem.atomicMove(scratch, path)
            }
            accesses[key] = ++lastAccess
        } finally {
            deleteQuietly(scratch)
        }
    }

    suspend fun remove(key: PageKey) = mutex.withLock {
        val path = pathOf(key)
        accesses.remove(key)
        if (fileSystem.exists(path)) fileSystem.delete(path)
        deleteEmptyDirectories(path.parent)
    }

    /**
     * Deletes [key]: a stored page, or, when [key] names a directory, every page under it and the directory
     * itself. It is how a cancelled download drops the pages of a chapter whose file names were never written
     * to the row. It goes through the same [pathOf] guard, so it can never touch anything outside [root], and
     * it is harmless when nothing exists. Returns nothing.
     */
    suspend fun removeAll(key: PageKey) = mutex.withLock {
        val path = pathOf(key)
        if (fileSystem.metadataOrNull(path)?.isDirectory == true) {
            fileSystem.deleteRecursively(path)
            val prefix = "${key.value}/"
            accesses.keys.removeAll { it.value.startsWith(prefix) }
        } else {
            accesses.remove(key)
            if (fileSystem.exists(path)) fileSystem.delete(path)
        }
        deleteEmptyDirectories(path.parent)
    }

    suspend fun totalBytes(): Long = mutex.withLock { storedFiles().filterNot { it.isScratch }.sumOf { it.size } }

    suspend fun trim() = mutex.withLock {
        // A store with no limit has nothing to trim; skipping the directory walk keeps the download store
        // (maxBytes = Long.MAX_VALUE) untouched and every write there cheap.
        if (maxBytes == Long.MAX_VALUE) return@withLock
        val files = storedFiles()
        for (stored in files) {
            // A crash between the scratch write and the move leaves this behind; it is never a page.
            if (stored.isScratch) deleteQuietly(stored.path)
        }
        val pages = files.filterNot { it.isScratch }
        var total = pages.sumOf { it.size }
        for (stored in pages.sortedWith(evictionOrder)) {
            if (total <= maxBytes) break
            fileSystem.delete(stored.path)
            accesses.remove(stored.key)
            total -= stored.size
        }
    }

    /**
     * Resolves [key] under [root], rejecting any key that could leave it.
     *
     * `Path.div` keeps an absolute child as it is and never normalizes, so a key such as `../escape` or
     * `/escape.jpg` would otherwise read, write or delete outside the store. A key may not end with
     * [SCRATCH_SUFFIX] either; that namespace belongs to the scratch file of [put].
     */
    private fun pathOf(key: PageKey): Path {
        val value = key.value
        val segments = value.split('/')
        require(
            value.isNotEmpty() &&
                !value.endsWith(SCRATCH_SUFFIX) &&
                value.none { it == '\\' } &&
                segments.none { it.isEmpty() || it == "." || it == ".." },
        ) { "Page key must be a relative path without empty, '.' or '..' segments: $value" }
        return root / value
    }

    private fun scratchPathOf(path: Path): Path {
        val parent = requireNotNull(path.parent) { "Page path has no parent: $path" }
        return parent / "${path.name}$SCRATCH_SUFFIX"
    }

    /** Best effort: a scratch file that a failed write or a crash left behind is not worth failing over. */
    private fun deleteQuietly(path: Path): Boolean = try {
        fileSystem.delete(path, mustExist = false)
        true
    } catch (ignored: IOException) {
        false
    }

    /** Best effort: drops the chapter's `online/data/{chapterId}` (or `data-saver`) directory once its last page is gone. */
    private fun deleteEmptyDirectories(start: Path?) {
        var directory = start
        while (directory != null && directory != root) {
            if (!deleteQuietly(directory)) return
            directory = directory.parent
        }
    }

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
        val isScratch: Boolean = path.name.endsWith(SCRATCH_SUFFIX)
    }
}
