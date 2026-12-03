package com.example.export

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal interface HealthHistoryDocument {
    fun find(): String?
    fun create(): String
    fun read(documentId: String): ByteArray
    fun write(documentId: String, bytes: ByteArray)
}

internal class HealthHistoryStorage(
    private val document: HealthHistoryDocument,
    journalFile: File,
    private val isCompleteHistory: (String) -> Boolean
) {
    private val journal = PendingHistoryJournal(journalFile)

    fun read(): String? = synchronized(writeLock) {
        recover().bytes?.decodeToString(throwOnInvalidSequence = true)
    }

    fun update(transform: (String?) -> String): Unit = synchronized(writeLock) {
        val current = recover()
        val next = transform(current.bytes?.decodeToString(throwOnInvalidSequence = true)).encodeToByteArray()
        if (!current.bytes.contentEquals(next)) {
            journal.save(PendingHistoryWrite(current.documentId, current.bytes, next))
            recover()
        }
    }

    private fun recover(): StoredHistory {
        val pending = journal.read()
        val current = readDocument()
        if (pending == null) return current

        if (pending.documentId == null) {
            if (current.bytes?.isNotEmpty() == true) {
                throw IOException("El archivo de historial apareció durante la exportación")
            }
            val createdId = current.documentId ?: document.create()
            val bound = pending.copy(documentId = createdId)
            journal.save(bound)
            val created = readDocument()
            if (created.documentId != createdId || created.bytes?.isNotEmpty() != false) {
                throw IOException("El archivo de historial apareció o cambió durante la exportación")
            }
            return persist(createdId, bound.next)
        }

        if (current.documentId != pending.documentId) {
            throw IOException("El archivo de historial pendiente ya no está en la carpeta elegida")
        }
        val bytes = checkNotNull(current.bytes)
        if (bytes.contentEquals(pending.next)) {
            journal.clear()
            return current
        }
        if (bytes.contentEquals(pending.previous) || isPartialWrite(bytes, pending.next)) {
            return persist(pending.documentId, pending.next)
        }
        throw IOException("El historial cambió mientras había una exportación pendiente")
    }

    private fun isPartialWrite(current: ByteArray, expected: ByteArray): Boolean {
        if (current.size >= expected.size || current.indices.any { current[it] != expected[it] }) {
            return false
        }
        val text = runCatching { current.decodeToString(throwOnInvalidSequence = true) }.getOrNull()
        return text == null || !isCompleteHistory(text)
    }

    private fun persist(documentId: String, bytes: ByteArray): StoredHistory {
        document.write(documentId, bytes)
        val persisted = readDocument()
        if (persisted.documentId != documentId || !persisted.bytes.contentEquals(bytes)) {
            throw IOException("La copia guardada del historial no coincide con la exportación")
        }
        journal.clear()
        return persisted
    }

    private fun readDocument(): StoredHistory {
        val id = document.find()
        return StoredHistory(id, id?.let(document::read))
    }

    private data class StoredHistory(val documentId: String?, val bytes: ByteArray?)

    private companion object {
        // The activity and all workers share the default app process and may have separate repositories.
        val writeLock = Any()
    }
}

private data class PendingHistoryWrite(
    val documentId: String?,
    val previous: ByteArray?,
    val next: ByteArray
)

private class PendingHistoryJournal(private val file: File) {
    fun read(): PendingHistoryWrite? {
        if (Files.notExists(file.toPath())) return null
        val record = file.readBytes()
        check(record.size > DIGEST_SIZE) { INVALID_JOURNAL }
        val payload = record.copyOfRange(0, record.size - DIGEST_SIZE)
        val digest = record.copyOfRange(payload.size, record.size)
        check(MessageDigest.isEqual(digest, hash(payload))) { INVALID_JOURNAL }

        return DataInputStream(payload.inputStream()).use { input ->
            check(input.readInt() == FORMAT_VERSION) { INVALID_JOURNAL }
            val documentId = if (input.readBoolean()) input.readUTF() else null
            val previous = if (input.readBoolean()) input.readContent() else null
            val next = input.readContent()
            check(input.read() == -1 && (documentId != null || previous == null)) { INVALID_JOURNAL }
            PendingHistoryWrite(documentId, previous, next)
        }
    }

    fun save(pending: PendingHistoryWrite) {
        val encoded = ByteArrayOutputStream()
        DataOutputStream(encoded).use { output ->
            output.writeInt(FORMAT_VERSION)
            output.writeBoolean(pending.documentId != null)
            pending.documentId?.let(output::writeUTF)
            output.writeBoolean(pending.previous != null)
            pending.previous?.let { output.writeContent(it) }
            output.writeContent(pending.next)
        }

        val payload = encoded.toByteArray()
        val staged = File(file.parentFile, "${file.name}.new")
        staged.outputStream().use { output ->
            output.write(payload)
            output.write(hash(payload))
            output.fd.sync()
        }
        Files.move(
            staged.toPath(),
            file.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING
        )
    }

    fun clear() {
        Files.deleteIfExists(file.toPath())
    }

    private fun DataInputStream.readContent(): ByteArray {
        val size = readInt()
        check(size in 0..available()) { INVALID_JOURNAL }
        return ByteArray(size).also(::readFully)
    }

    private fun DataOutputStream.writeContent(bytes: ByteArray) {
        writeInt(bytes.size)
        write(bytes)
    }

    private fun hash(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    private companion object {
        const val FORMAT_VERSION = 1
        const val DIGEST_SIZE = 32
        const val INVALID_JOURNAL = "La copia de recuperación del historial no es válida"
    }
}
