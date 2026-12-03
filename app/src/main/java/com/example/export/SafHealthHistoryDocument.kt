package com.example.export

import android.content.ContentResolver
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class SafHealthHistoryDocument(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
    private val loadingTimeoutMillis: Long = 15_000,
    private val retryIntervalMillis: Long = 500
) : HealthHistoryDocument {
    private val treeId = DocumentsContract.getTreeDocumentId(treeUri)
    val treeIdentity: String = DocumentsContract.buildTreeDocumentUri(requireNotNull(treeUri.authority), treeId).toString()

    override fun find(): String? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val startedAt = System.nanoTime()
        while (true) {
            val cursor = resolver.query(children, columns, null, null, null)
                ?: throw IOException("No se pudo leer la carpeta de Health context")
            cursor.use {
                val extras = cursor.extras
                val error = extras.getString(DocumentsContract.EXTRA_ERROR)
                if (!error.isNullOrBlank()) throw IOException("El proveedor no pudo leer la carpeta: $error")
                if (!extras.getBoolean(DocumentsContract.EXTRA_LOADING)) {
                    val id = historyId(cursor)
                    val info = extras.getString(DocumentsContract.EXTRA_INFO)
                    if (id == null && !info.isNullOrBlank()) {
                        throw IOException("No se pudo confirmar el contenido de la carpeta: $info")
                    }
                    return id
                }

                val remaining = loadingTimeoutMillis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
                if (remaining <= 0) throw IOException("La carpeta sigue cargándose. Vuelve a intentar la exportación.")
                awaitListingChange(cursor, minOf(remaining, retryIntervalMillis))
            }
        }
    }

    private fun historyId(cursor: Cursor): String? {
        val idColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
        val nameColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
        val typeColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
        var historyId: String? = null
        while (cursor.moveToNext()) {
            val name = cursor.getString(nameColumn)
                ?: throw IOException("La carpeta de Health context contiene una entrada sin nombre")
            if (name != HealthHistory.FILE_NAME) continue

            val mimeType = cursor.getString(typeColumn)
            val id = cursor.getString(idColumn)
            if (historyId != null || mimeType == null || mimeType == Document.MIME_TYPE_DIR || id.isNullOrEmpty()) {
                throw IOException("La carpeta de Health context no contiene un archivo de historial único")
            }
            historyId = id
        }
        return historyId
    }

    private fun awaitListingChange(cursor: Cursor, timeoutMillis: Long) {
        val changed = CountDownLatch(1)
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) = changed.countDown()
        }
        cursor.registerContentObserver(observer)
        try {
            changed.await(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Se interrumpió la lectura de la carpeta", e)
        } finally {
            cursor.unregisterContentObserver(observer)
        }
    }

    override fun create(): String {
        val uri = DocumentsContract.createDocument(
            resolver,
            documentUri(treeId),
            "text/markdown",
            HealthHistory.FILE_NAME
        ) ?: throw IOException("No se pudo crear ${HealthHistory.FILE_NAME}")
        return DocumentsContract.getDocumentId(uri)
    }

    override fun read(documentId: String): ByteArray =
        resolver.openInputStream(documentUri(documentId))?.use { it.readBytes() }
            ?: throw IOException("No se pudo leer ${HealthHistory.FILE_NAME}")

    override fun write(documentId: String, bytes: ByteArray) {
        resolver.openOutputStream(documentUri(documentId), "wt")?.use { it.write(bytes) }
            ?: throw IOException("No se pudo escribir ${HealthHistory.FILE_NAME}")
    }

    private fun documentUri(documentId: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
}
