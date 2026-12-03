package com.example.export

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException

internal class SafHealthHistoryDocument(
    private val resolver: ContentResolver,
    private val treeUri: Uri
) : HealthHistoryDocument {
    private val treeId = DocumentsContract.getTreeDocumentId(treeUri)
    val treeIdentity: String = DocumentsContract.buildTreeDocumentUri(requireNotNull(treeUri.authority), treeId).toString()

    override fun find(): String? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val cursor = resolver.query(children, columns, null, null, null)
            ?: throw IOException("No se pudo leer la carpeta de Health context")

        return cursor.use {
            val idColumn = it.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
            val nameColumn = it.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
            val typeColumn = it.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
            var historyId: String? = null
            while (it.moveToNext()) {
                val name = it.getString(nameColumn)
                    ?: throw IOException("La carpeta de Health context contiene una entrada sin nombre")
                if (name != HealthHistory.FILE_NAME) continue

                val mimeType = it.getString(typeColumn)
                val id = it.getString(idColumn)
                if (historyId != null || mimeType == null || mimeType == Document.MIME_TYPE_DIR || id.isNullOrEmpty()) {
                    throw IOException("La carpeta de Health context no contiene un archivo de historial único")
                }
                historyId = id
            }
            val extras = it.extras
            if (extras.getBoolean(DocumentsContract.EXTRA_LOADING) ||
                extras.getString(DocumentsContract.EXTRA_ERROR) != null ||
                (historyId == null && extras.getString(DocumentsContract.EXTRA_INFO) != null)
            ) {
                throw IOException("El proveedor no devolvió un listado completo de la carpeta de Health context")
            }
            historyId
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
