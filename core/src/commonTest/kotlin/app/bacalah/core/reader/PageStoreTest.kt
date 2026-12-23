package app.bacalah.core.reader

import app.bacalah.core.model.ChapterId
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.time.Clock
import kotlin.time.Instant

class PageStoreTest {
    private val root = "/pages".toPath()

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

        assertEquals("online/chapter-1/01.jpg", online.value)
        assertEquals("downloaded/chapter-1/01.jpg", downloaded.value)
        assertTrue(online != downloaded)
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
}
