package com.example

import com.example.export.HealthHistoryDocument
import com.example.export.HealthHistoryStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class HealthHistoryStorageTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `a new storage instance recovers a partial rewrite before applying the next export`() {
        val document = InMemoryDocument("first day\n")
        val journal = temporaryFolder.root.resolve("pending")
        val firstWriter = storage(document, journal)
        document.partialWrite = { bytes -> bytes.copyOf(11) }

        assertThrows(IOException::class.java) {
            firstWriter.update { content -> content + "second day\n" }
        }

        val nextWriter = storage(document, journal)
        nextWriter.update { content -> content + "third day\n" }

        assertEquals("first day\nsecond day\nthird day\n", nextWriter.read())
    }

    @Test
    fun `a failed read leaves the existing document untouched`() {
        val document = InMemoryDocument("first day\n")
        val storage = storage(document)
        document.failRead = true

        assertThrows(IOException::class.java) {
            storage.update { "replacement" }
        }

        document.failRead = false
        assertEquals("first day\n", storage.read())
    }

    @Test
    fun `a recovery preserves a valid external change that is a prefix of the pending content`() {
        val document = InMemoryDocument("first day\n")
        val journal = temporaryFolder.root.resolve("pending")
        val storage = storage(document, journal)
        document.partialWrite = { bytes -> bytes.copyOf(11) }

        assertThrows(IOException::class.java) {
            storage.update { content -> content + "second day\nthird day\n" }
        }
        document.write("history", "first day\nsecond day\n".encodeToByteArray())

        assertThrows(IOException::class.java) { storage.read() }
        assertEquals("first day\nsecond day\n", document.read("history").decodeToString())
        assertTrue(journal.isFile)
    }

    @Test
    fun `an interrupted first export recovers the same document without creating another one`() {
        val document = InMemoryDocument(null)
        val journal = temporaryFolder.root.resolve("pending")
        val storage = storage(document, journal)
        document.partialWrite = { bytes -> bytes.copyOf(1) }

        assertThrows(IOException::class.java) {
            storage.update { "día uno\n" }
        }

        assertEquals("día uno\n", storage(document, journal).read())
        assertEquals(1, document.creations)
    }

    @Test
    fun `two storage instances keep both concurrent exports in the same document`() {
        val document = InMemoryDocument("first day\n")
        val firstWriter = storage(document)
        val secondWriter = storage(document)
        val readingFirst = CountDownLatch(1)
        val allowFirstToFinish = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit {
                firstWriter.update { content ->
                    readingFirst.countDown()
                    check(allowFirstToFinish.await(5, TimeUnit.SECONDS))
                    content + "second day\n"
                }
            }
            assertTrue(readingFirst.await(5, TimeUnit.SECONDS))
            val second = executor.submit {
                secondStarted.countDown()
                secondWriter.update { content -> content + "third day\n" }
            }
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS))
            assertThrows(TimeoutException::class.java) { second.get(200, TimeUnit.MILLISECONDS) }

            allowFirstToFinish.countDown()
            first.get(5, TimeUnit.SECONDS)
            second.get(5, TimeUnit.SECONDS)
            assertEquals("first day\nsecond day\nthird day\n", secondWriter.read())
        } finally {
            allowFirstToFinish.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun `an unreadable pending journal blocks a new write`() {
        val document = InMemoryDocument("first day\n")
        val journal = temporaryFolder.root.resolve("pending")
        journal.writeText("broken journal")

        assertThrows(IllegalStateException::class.java) {
            storage(document, journal).update { "replacement" }
        }

        assertEquals("first day\n", document.read("history").decodeToString())
        assertEquals("broken journal", journal.readText())
    }

    private fun storage(
        document: InMemoryDocument,
        journal: File = temporaryFolder.root.resolve("pending")
    ): HealthHistoryStorage = HealthHistoryStorage(document, journal) { it.endsWith("\n") }

    private class InMemoryDocument(initialContent: String?) : HealthHistoryDocument {
        private var content = initialContent?.encodeToByteArray()
        var partialWrite: ((ByteArray) -> ByteArray)? = null
        var failRead = false
        var creations = 0
            private set

        override fun find(): String? = "history".takeIf { content != null }

        override fun create(): String {
            check(content == null)
            content = byteArrayOf()
            creations++
            return "history"
        }

        override fun read(documentId: String): ByteArray {
            if (failRead) throw IOException("The provider could not read the file")
            return checkNotNull(content).copyOf()
        }

        override fun write(documentId: String, bytes: ByteArray) {
            val interrupt = partialWrite
            partialWrite = null
            content = interrupt?.invoke(bytes) ?: bytes.copyOf()
        }
    }
}
