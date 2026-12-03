package com.example.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.model.DayAvailabilityReport
import com.example.review.NightlyReview
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate

interface DailyContextWriter {
    fun export(
        report: DayAvailabilityReport,
        generatedAt: Instant,
        review: NightlyReview? = null,
        stage: SnapshotStage = SnapshotStage.FINAL
    ): Result<String>
}

class DailyContextExportRepository(private val context: Context) : DailyContextWriter {
    private val preferences = context.getSharedPreferences("daily_context_export", Context.MODE_PRIVATE)
    private val folderKey = "document_tree_uri"
    private val automaticExportKey = "automatic_export_enabled"
    private val automaticStatusKey = "automatic_export_status"

    fun isConfigured(): Boolean = configuredUri() != null

    fun saveFolder(uri: Uri, grantedFlags: Int): Result<Unit> = runCatching {
        val needed = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val granted = grantedFlags and needed
        check(granted == needed) { "Android no concedió acceso de lectura y escritura a la carpeta" }
        context.contentResolver.takePersistableUriPermission(uri, granted)
        preferences.edit().putString(folderKey, uri.toString()).apply()
    }

    fun isAutomaticExportEnabled(): Boolean = preferences.getBoolean(automaticExportKey, false)

    fun setAutomaticExportEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(automaticExportKey, enabled).apply()
    }

    fun automaticExportStatus(): String? = preferences.getString(automaticStatusKey, null)

    fun recordAutomaticExportStatus(status: String) {
        preferences.edit().putString(automaticStatusKey, status).apply()
    }

    fun existingFinalDates(): Result<Set<LocalDate>> = runCatching {
        historyStorage().read()?.let(HealthHistory::finalDates).orEmpty()
    }

    override fun export(
        report: DayAvailabilityReport,
        generatedAt: Instant,
        review: NightlyReview?,
        stage: SnapshotStage
    ): Result<String> = runCatching {
        historyStorage().update { existing ->
            HealthHistory.upsert(existing, report, generatedAt, review, stage)
        }
        HealthHistory.FILE_NAME
    }

    private fun historyStorage(): HealthHistoryStorage {
        val treeUri = configuredUri() ?: error("Elige primero la carpeta Health context")
        val document = SafHealthHistoryDocument(context.contentResolver, treeUri)
        val treeKey = MessageDigest.getInstance("SHA-256")
            .digest(document.treeIdentity.encodeToByteArray())
            .joinToString("") { "%02x".format(it) }
        val journal = File(context.noBackupFilesDir, "health-history-$treeKey.pending")
        return HealthHistoryStorage(document, journal) { content ->
            runCatching { HealthHistory.finalDates(content) }.isSuccess
        }
    }

    private fun configuredUri(): Uri? = preferences.getString(folderKey, null)?.let(Uri::parse)
}
