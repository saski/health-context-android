package com.example.export

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ContentProviderController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.io.IOException
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SafHealthHistoryDocumentTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `export reuses an existing history omitted from the initial loading listing`() {
        val provider = HistoryProvider(
            history = temporaryFolder.newFile().apply { writeText("first day\n") },
            loadingQueries = 1,
        )

        storage(provider).update { existing -> existing + "second day\n" }

        assertEquals("first day\nsecond day\n", provider.history.readText())
        assertEquals(listOf(HISTORY_ID), provider.writtenIds)
        assertEquals(0, provider.creations)
    }

    @Test
    fun `export leaves the history untouched when the complete listing has duplicate names`() {
        val provider = HistoryProvider(
            history = temporaryFolder.newFile(),
            historyIds = listOf(HISTORY_ID, "another-history"),
        )

        assertExportBlocked(provider)
    }

    @Test
    fun `export surfaces the provider error and leaves the history untouched`() {
        val message = "Provider is offline"
        val provider = HistoryProvider(
            history = temporaryFolder.newFile(),
            historyIds = emptyList(),
            settledExtras = Bundle().apply { putString(DocumentsContract.EXTRA_ERROR, message) },
        )

        assertTrue(assertExportBlocked(provider).message.orEmpty().contains(message))
    }

    @Test
    fun `export surfaces provider information without creating from an uncertain empty listing`() {
        val message = "Some files are unavailable"
        val provider = HistoryProvider(
            history = temporaryFolder.newFile(),
            historyIds = emptyList(),
            settledExtras = Bundle().apply { putString(DocumentsContract.EXTRA_INFO, message) },
        )

        assertTrue(assertExportBlocked(provider).message.orEmpty().contains(message))
    }

    @Test
    fun `export gives up without creating when the listing stays incomplete`() {
        val provider = HistoryProvider(
            history = temporaryFolder.newFile(),
            loadingQueries = 20,
            loadingTimePerQuery = Duration.ofMillis(10),
        )

        assertExportBlocked(provider, loadingTimeoutMillis = 50)
    }

    private fun assertExportBlocked(provider: HistoryProvider, loadingTimeoutMillis: Long = 1_000): IOException {
        val storage = storage(provider, loadingTimeoutMillis)
        val error = assertThrows(IOException::class.java) { storage.update { "new day\n" } }
        assertEquals(emptyList<String>(), provider.writtenIds)
        assertEquals(0, provider.creations)
        return error
    }

    private fun storage(provider: HistoryProvider, loadingTimeoutMillis: Long = 1_000): HealthHistoryStorage {
        ContentProviderController.of(provider).create(AUTHORITY)
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        val document = SafHealthHistoryDocument(
            resolver,
            DocumentsContract.buildTreeDocumentUri(AUTHORITY, TREE_ID),
            loadingTimeoutMillis = loadingTimeoutMillis,
            retryIntervalMillis = 10,
        )
        return HealthHistoryStorage(document, temporaryFolder.root.resolve("pending")) { true }
    }

    private class HistoryProvider(
        val history: File,
        private val loadingQueries: Int = 0,
        private val historyIds: List<String> = listOf(HISTORY_ID),
        private val settledExtras: Bundle = Bundle.EMPTY,
        private val loadingTimePerQuery: Duration = Duration.ZERO,
    ) : ContentProvider() {
        private var listingCount = 0
        var creations = 0
            private set
        val writtenIds = mutableListOf<String>()

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            require(uri == DocumentsContract.buildChildDocumentsUriUsingTree(uri, TREE_ID))
            val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
            return MatrixCursor(columns).apply {
                if (listingCount++ < loadingQueries) {
                    ShadowSystemClock.advanceBy(loadingTimePerQuery)
                    extras = Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, true) }
                } else {
                    extras = settledExtras
                    for (id in historyIds) addRow(arrayOf(id, HealthHistory.FILE_NAME, "text/markdown"))
                }
            }
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            check(method == "android:createDocument")
            creations++
            error("Export should reuse the existing history")
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val id = DocumentsContract.getDocumentId(uri)
            if ('w' in mode) writtenIds.add(id)
            require(id == HISTORY_ID)
            return ParcelFileDescriptor.open(history, ParcelFileDescriptor.parseMode(mode))
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = error("Unexpected insert")
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = error("Unexpected delete")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
            error("Unexpected update")
    }

    private companion object {
        const val AUTHORITY = "test.health-context.documents"
        const val TREE_ID = "folder"
        const val HISTORY_ID = "existing-history"
    }
}
