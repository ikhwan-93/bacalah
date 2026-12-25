package app.bacalah.core.reader

import app.bacalah.core.model.ChapterId
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Sink
import okio.fakefilesystem.FakeFileSystem
import kotlin.time.Clock
import kotlin.time.Instant

class PageStoreTest {
    private val root = "/pages".toPath()

    /** Delegates to [delegate], refusing every sink whose path matches [failWhen]. */
    private class FailingSinkFileSystem(
        delegate: FakeFileSystem,
        private val failWhen: (Path) -> Boolean,
    ) : ForwardingFileSystem(delegate) {
        var failed = 0
            private set

        override fun sink(file: Path, mustCreate: Boolean): Sink {
            if (failWhen(file)) {
                failed++
                throw IOException("disk full: $file")
            }
            return super.sink(file, mustCreate)
        }
    }

    /** Delegates to [delegate], but its `atomicMove` refuses to replace an existing target like `File.renameTo`. */
    private class RenameOnlyFileSystem(delegate: FakeFileSystem) : ForwardingFileSystem(delegate) {
        override fun atomicMove(source: Path, target: Path) {
            if (exists(target)) throw IOException("failed to move $source to $target")
            super.atomicMove(source, target)
        }
    }

    private fun page(fileName: String): PageKey = PageKey("online/chapter-1/$fileName")

    private fun bytes(size: Int, value: Byte = 7): ByteArray = ByteArray(size) { value }

    private fun pathOf(key: PageKey): Path = root / key.value

    @Test fun put_then_file_returns_the_path() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 1000)

        store.put(page("01.jpg"), bytes(10))

        assertEquals(pathOf(page("01.jpg")), store.file(page("01.jpg")))
        assertTrue(fileSystem.exists(pathOf(page("01.jpg"))))
        assertContentEquals(bytes(10), fileSystem.read(pathOf(page("01.jpg"))) { readByteArray() })
    }

    @Test fun file_returns_null_for_a_missing_page() = runTest {
        val store = PageStore(FakeFileSystem(), root, maxBytes = 1000)

        assertNull(store.file(page("missing.jpg")))
    }

    @Test fun trim_removes_the_least_recently_used_page_first() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 100)
        val a = page("a.jpg")
        val b = page("b.jpg")
        val c = page("c.jpg")

        store.put(a, bytes(40))
        store.put(b, bytes(40))
        store.put(c, bytes(40))
        assertEquals(120L, store.totalBytes())

        store.trim()

        assertFalse(fileSystem.exists(pathOf(a)))
        assertTrue(fileSystem.exists(pathOf(b)))
        assertTrue(fileSystem.exists(pathOf(c)))
        assertEquals(80L, store.totalBytes())
        assertNull(store.file(a))
    }

    @Test fun getting_a_file_protects_it_from_the_next_trim() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 100)
        val a = page("a.jpg")
        val b = page("b.jpg")
        val c = page("c.jpg")
        store.put(a, bytes(40))
        store.put(b, bytes(40))
        store.put(c, bytes(40))

        assertEquals(pathOf(a), store.file(a))
        store.trim()

        assertTrue(fileSystem.exists(pathOf(a)))
        assertFalse(fileSystem.exists(pathOf(b)))
        assertTrue(fileSystem.exists(pathOf(c)))
        assertEquals(80L, store.totalBytes())
    }

    @Test fun remove_deletes_the_file() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 1000)
        val a = page("a.jpg")
        store.put(a, bytes(30))

        store.remove(a)

        assertFalse(fileSystem.exists(pathOf(a)))
        assertNull(store.file(a))
        assertEquals(0L, store.totalBytes())
        store.remove(a)
    }

    @Test fun keys_for_online_and_downloaded_pages_do_not_collide() {
        val online = PageKey.online(ChapterId("chapter-1"), "01.jpg")
        val downloaded = PageKey.downloaded(ChapterId("chapter-1"), "01.jpg")

        assertEquals("online/data/chapter-1/01.jpg", online.value)
        assertEquals("online/data-saver/chapter-1/01.jpg", PageKey.online(ChapterId("chapter-1"), "01.jpg", dataSaver = true).value)
        assertNotEquals(
            PageKey.online(ChapterId("chapter-1"), "01.jpg", dataSaver = true).value,
            online.value,
        )
        assertEquals("downloaded/chapter-1/01.jpg", downloaded.value)
        assertTrue(online != downloaded)
    }

    @Test fun the_downloaded_chapter_key_is_the_directory_of_its_pages() {
        val chapter = ChapterId("chapter-1")

        assertEquals("downloaded/chapter-1", PageKey.downloadedChapter(chapter).value)
        assertEquals(
            "downloaded/chapter-1",
            PageKey.downloaded(chapter, "01.jpg").value.substringBeforeLast('/'),
            "the chapter key and the page keys disagree on the directory cancel deletes",
        )
    }

    @Test fun total_bytes_of_an_empty_store_is_zero() = runTest {
        val store = PageStore(FakeFileSystem(), root, maxBytes = 1000)

        assertEquals(0L, store.totalBytes())
        store.trim()
        assertEquals(0L, store.totalBytes())
    }

    @Test fun trim_with_a_huge_cap_deletes_nothing() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = Long.MAX_VALUE)
        val a = page("a.jpg")
        store.put(a, bytes(100))
        store.put(page("b.jpg"), bytes(100))

        store.trim()

        assertTrue(fileSystem.exists(pathOf(a)))
        assertTrue(fileSystem.exists(pathOf(page("b.jpg"))))
        assertEquals(200L, store.totalBytes())
    }

    @Test fun put_overwrites_an_existing_page() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 1000)
        val a = page("a.jpg")
        store.put(a, bytes(10, value = 1))

        store.put(a, bytes(50, value = 2))

        assertEquals(50L, store.totalBytes())
        assertContentEquals(bytes(50, value = 2), fileSystem.read(pathOf(a)) { readByteArray() })
        assertEquals(listOf(pathOf(a)), fileSystem.listRecursively(root).filter { fileSystem.metadata(it).isRegularFile }.toList())
    }

    @Test fun a_new_store_over_the_same_root_still_serves_a_stored_page() = runTest {
        val fileSystem = FakeFileSystem()
        val key = page("a.jpg")
        PageStore(fileSystem, root, maxBytes = 1000).put(key, bytes(20))
        val trimmed = PageStore(fileSystem, root, maxBytes = 1000)

        assertEquals(pathOf(key), trimmed.file(key))
        assertContentEquals(bytes(20), fileSystem.read(pathOf(key)) { readByteArray() })
    }

    @Test fun trim_leaves_files_outside_the_root_and_directories_alone() = runTest {
        val fileSystem = FakeFileSystem()
        val outside = "/outside.bin".toPath()
        fileSystem.write(outside) { write(bytes(500)) }
        val store = PageStore(fileSystem, root, maxBytes = 20)
        store.put(page("a.jpg"), bytes(40))
        val emptyDirectory = root / "empty"
        fileSystem.createDirectories(emptyDirectory)

        store.trim()

        assertTrue(fileSystem.exists(outside))
        assertEquals(500L, fileSystem.metadata(outside).size)
        assertTrue(fileSystem.metadata(emptyDirectory).isDirectory)
        assertEquals(0L, store.totalBytes())
    }

    @Test fun keys_for_online_and_downloaded_pages_store_separate_files() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 1000)
        val chapter = ChapterId("chapter-1")
        val online = PageKey.online(chapter, "01.jpg")
        val downloaded = PageKey.downloaded(chapter, "01.jpg")

        store.put(online, bytes(10, value = 1))
        store.put(downloaded, bytes(20, value = 2))

        assertEquals(30L, store.totalBytes())
        assertContentEquals(bytes(10, value = 1), fileSystem.read(store.file(online)!!) { readByteArray() })
        assertContentEquals(bytes(20, value = 2), fileSystem.read(store.file(downloaded)!!) { readByteArray() })
    }

    @Test fun trim_of_pages_from_an_earlier_run_evicts_the_oldest_file_first() = runTest {
        var nowMillis = 1_000L
        val clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(nowMillis)
        }
        val fileSystem = FakeFileSystem(clock)
        val older = page("older.jpg")
        val newer = page("newer.jpg")
        fileSystem.createDirectories(pathOf(older).parent!!)
        fileSystem.write(pathOf(older)) { write(bytes(40)) }
        nowMillis = 2_000L
        fileSystem.write(pathOf(newer)) { write(bytes(40)) }
        val store = PageStore(fileSystem, root, maxBytes = 50)

        assertEquals(80L, store.totalBytes())
        store.trim()

        assertFalse(fileSystem.exists(pathOf(older)))
        assertTrue(fileSystem.exists(pathOf(newer)))
        assertEquals(40L, store.totalBytes())
    }

    @Test fun file_on_a_missing_key_creates_nothing() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 1000)

        assertNull(store.file(page("missing.jpg")))

        assertTrue(fileSystem.allPaths.isEmpty())
    }

    @Test fun trim_of_equal_mtime_leftovers_evicts_the_smaller_key_first() = runTest {
        val fixedClock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(1_000L)
        }
        val fileSystem = FakeFileSystem(fixedClock)
        val keyA = page("a.jpg")
        val keyB = page("b.jpg")
        fileSystem.createDirectories(pathOf(keyA).parent!!)
        fileSystem.write(pathOf(keyA)) { write(bytes(40)) }
        fileSystem.write(pathOf(keyB)) { write(bytes(40)) }
        assertEquals(
            fileSystem.metadata(pathOf(keyA)).lastModifiedAtMillis,
            fileSystem.metadata(pathOf(keyB)).lastModifiedAtMillis,
        )
        val store = PageStore(fileSystem, root, maxBytes = 40)

        store.trim()

        assertFalse(fileSystem.exists(pathOf(keyA)))
        assertTrue(fileSystem.exists(pathOf(keyB)))
        assertEquals(40L, store.totalBytes())
    }

    @Test fun put_and_file_handle_a_zero_length_page() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 1000)
        val a = page("empty.jpg")

        store.put(a, ByteArray(0))

        assertEquals(pathOf(a), store.file(a))
        assertEquals(0L, fileSystem.metadata(pathOf(a)).size)
        assertEquals(0L, store.totalBytes())
    }

    @Test fun online_cache_is_trimmed_after_writes_and_never_evicts_a_downloaded_page() = runTest {
        val online = PageStore(FakeFileSystem(), root, maxBytes = 100)
        val fetcher = app.bacalah.core.FakeImageFetcher(bytes = ByteArray(40))
        val downloader = ImageDownloader(fetcher, online, scope = this)
        val chapter = ChapterId("c1")
        val keys = (1..4).map { PageKey.online(chapter, "p$it.png") }

        for (key in keys) {
            downloader.page("https://uploads.example/${key.value}", key)
        }

        assertNull(online.file(keys[0]), "the oldest online page was never evicted")
        assertNull(online.file(keys[1]))
        assertNotNull(online.file(keys[2]))
        assertNotNull(online.file(keys[3]))
        assertEquals(2L * fetcher.bytes.size, online.totalBytes())

        val downloads = PageStore(FakeFileSystem(), "/downloads".toPath(), maxBytes = Long.MAX_VALUE)
        val downloadFetcher = app.bacalah.core.FakeImageFetcher(bytes = ByteArray(40))
        val downloadDownloader = ImageDownloader(downloadFetcher, downloads, scope = this)
        val downloaded = (1..10).map { PageKey.downloaded(chapter, "p$it.png") }

        for (key in downloaded) {
            downloadDownloader.page("https://uploads.example/${key.value}", key)
        }

        downloaded.forEach { assertNotNull(downloads.file(it), "a downloaded page was evicted: ${it.value}") }
        assertEquals(10L * downloadFetcher.bytes.size, downloads.totalBytes())
    }

    @Test fun trim_of_a_store_with_no_limit_leaves_every_page() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = Long.MAX_VALUE)
        val keys = (1..5).map { page("p$it.jpg") }
        keys.forEach { store.put(it, bytes(40)) }

        store.trim()

        keys.forEach { assertNotNull(store.file(it)) }
        assertEquals(200L, store.totalBytes())
    }

    @Test fun a_successful_put_leaves_no_scratch_file_behind() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 1000)
        val a = page("a.jpg")
        store.put(a, bytes(10, value = 1))

        store.put(a, bytes(50, value = 2))

        assertContentEquals(bytes(50, value = 2), fileSystem.read(pathOf(a)) { readByteArray() })
        assertTrue(fileSystem.allPaths.none { it.name.endsWith(".part") })
    }

    @Test fun a_failed_put_keeps_the_previous_page_and_propagates() = runTest {
        val fake = FakeFileSystem()
        val a = page("a.jpg")
        PageStore(fake, root, maxBytes = 1000).put(a, bytes(10, value = 1))
        val fileSystem = FailingSinkFileSystem(fake) { it.name.endsWith(".part") }
        val store = PageStore(fileSystem, root, maxBytes = 1000)

        val failure = runCatching { store.put(a, bytes(50, value = 2)) }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(fileSystem.failed > 0)
        assertContentEquals(bytes(10, value = 1), fake.read(pathOf(a)) { readByteArray() })
        assertEquals(10L, store.totalBytes())
        assertTrue(fake.allPaths.none { it.name.endsWith(".part") })
    }

    @Test fun a_failed_put_of_a_new_page_leaves_no_file() = runTest {
        val fake = FakeFileSystem()
        val a = page("a.jpg")
        val fileSystem = FailingSinkFileSystem(fake) { it.name.endsWith(".part") }
        val store = PageStore(fileSystem, root, maxBytes = 1000)

        val failure = runCatching { store.put(a, bytes(50)) }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertFalse(fake.exists(pathOf(a)))
        assertNull(store.file(a))
        assertEquals(0L, store.totalBytes())
        assertTrue(fake.allPaths.none { it.name.endsWith(".part") })
    }

    @Test fun trim_deletes_a_leftover_scratch_file_before_any_page() = runTest {
        val fileSystem = FakeFileSystem()
        val a = page("a.jpg")
        val pagePath = pathOf(a)
        val scratch = pagePath.parent!! / "${pagePath.name}.part"
        fileSystem.createDirectories(scratch.parent!!)
        fileSystem.write(pagePath) { write(bytes(40)) }
        fileSystem.write(scratch) { write(bytes(40)) }
        val store = PageStore(fileSystem, root, maxBytes = 40)

        assertEquals(40L, store.totalBytes())

        store.trim()

        assertFalse(fileSystem.exists(scratch))
        assertTrue(fileSystem.exists(pagePath))
        assertEquals(40L, store.totalBytes())
        assertFailsWith<IllegalArgumentException> { store.file(PageKey("online/chapter-1/a.jpg.part")) }
    }

    @Test fun put_file_and_remove_reject_a_key_that_escapes_the_root() = runTest {
        val fileSystem = FakeFileSystem()
        val outside = "/escape".toPath()
        val outsideFile = "/escape.jpg".toPath()
        val store = PageStore(fileSystem, root, maxBytes = 1000)
        val escaping = PageKey("../escape")
        val absolute = PageKey("/escape.jpg")

        assertFailsWith<IllegalArgumentException> { store.put(escaping, bytes(10)) }
        assertFailsWith<IllegalArgumentException> { store.file(escaping) }
        assertFailsWith<IllegalArgumentException> { store.remove(escaping) }
        assertFailsWith<IllegalArgumentException> { store.put(absolute, bytes(10)) }
        assertFailsWith<IllegalArgumentException> { store.file(absolute) }
        assertFailsWith<IllegalArgumentException> { store.remove(absolute) }
        assertFailsWith<IllegalArgumentException> { store.file(PageKey("online/./chapter-1/a.jpg")) }
        assertFailsWith<IllegalArgumentException> { store.file(PageKey("online//a.jpg")) }
        assertFailsWith<IllegalArgumentException> { store.file(PageKey("online/chapter-1/a.jpg.part")) }

        assertFalse(fileSystem.exists(outside))
        assertFalse(fileSystem.exists(outsideFile))
        assertTrue(fileSystem.allPaths.isEmpty())
    }

    @Test fun put_over_an_existing_page_survives_a_rename_that_refuses_to_overwrite() = runTest {
        val fake = FakeFileSystem()
        val a = page("a.jpg")
        PageStore(fake, root, maxBytes = 1000).put(a, bytes(10, value = 1))
        val store = PageStore(RenameOnlyFileSystem(fake), root, maxBytes = 1000)

        store.put(a, bytes(50, value = 2))

        assertContentEquals(bytes(50, value = 2), fake.read(pathOf(a)) { readByteArray() })
        assertTrue(fake.allPaths.none { it.name.endsWith(".part") })
        assertEquals(pathOf(a), store.file(a))
    }

    @Test fun remove_drops_the_emptied_chapter_directory() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 1000)
        val chapter = ChapterId("chapter-1")
        val first = PageKey.online(chapter, "01.jpg")
        val second = PageKey.online(chapter, "02.jpg")
        store.put(first, bytes(10))
        store.put(second, bytes(10))

        store.remove(first)
        assertTrue(fileSystem.metadataOrNull(root / "online" / "data" / "chapter-1")?.isDirectory == true)

        store.remove(second)
        assertNull(fileSystem.metadataOrNull(root / "online" / "data" / "chapter-1"))
        assertTrue(fileSystem.exists(root))
        assertEquals(0L, store.totalBytes())
    }

    @Test fun remove_all_deletes_every_page_of_a_chapter_and_its_directory() = runTest {
        val fileSystem = FakeFileSystem()
        val store = PageStore(fileSystem, root, maxBytes = 1000)
        val chapter = ChapterId("chapter-1")
        val keys = listOf("01.jpg", "02.jpg", "03.jpg").map { PageKey.downloaded(chapter, it) }
        keys.forEach { store.put(it, bytes(10)) }
        val neighbour = PageKey.downloaded(ChapterId("chapter-2"), "01.jpg")
        store.put(neighbour, bytes(10))
        val outside = "/outside.bin".toPath()
        fileSystem.write(outside) { write(bytes(500)) }

        store.removeAll(PageKey("downloaded/chapter-1"))

        keys.forEach { assertNull(store.file(it)) }
        assertNull(fileSystem.metadataOrNull(root / "downloaded" / "chapter-1"))
        assertTrue(fileSystem.exists(root / "downloaded" / "chapter-2" / "01.jpg"))
        assertNotNull(store.file(neighbour))
        assertTrue(fileSystem.exists(outside))
        assertEquals(10L, store.totalBytes())
        store.removeAll(PageKey("downloaded/chapter-1"))
        store.removeAll(PageKey("downloaded/missing"))
        assertEquals(10L, store.totalBytes())
    }

    @Test fun remove_all_rejects_a_key_that_escapes_the_root() = runTest {
        val fileSystem = FakeFileSystem()
        val outside = "/escape.bin".toPath()
        fileSystem.write(outside) { write(bytes(10)) }
        val outsideDirectory = "/escape-dir/page.jpg".toPath()
        fileSystem.createDirectories(outsideDirectory.parent!!)
        fileSystem.write(outsideDirectory) { write(bytes(10)) }
        val store = PageStore(fileSystem, root, maxBytes = 1000)

        assertFailsWith<IllegalArgumentException> { store.removeAll(PageKey("../escape-dir")) }
        assertFailsWith<IllegalArgumentException> { store.removeAll(PageKey("../escape.bin")) }
        assertFailsWith<IllegalArgumentException> { store.removeAll(PageKey("/escape.bin")) }
        assertFailsWith<IllegalArgumentException> { store.removeAll(PageKey("downloaded/./chapter-1")) }
        assertFailsWith<IllegalArgumentException> { store.removeAll(PageKey("downloaded//chapter-1")) }
        assertFailsWith<IllegalArgumentException> { store.removeAll(PageKey("downloaded/chapter-1/a.jpg.part")) }

        assertTrue(fileSystem.exists(outside))
        assertTrue(fileSystem.exists(outsideDirectory))
        assertNull(fileSystem.metadataOrNull(root))
        assertEquals(0L, store.totalBytes())
    }
}
