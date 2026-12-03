package com.example

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.response.ReadRecordsResponse
import androidx.health.connect.client.units.Pressure
import com.example.data.model.HealthAvailabilityStatus
import com.example.data.model.HealthDomain
import com.example.data.repository.ComprehensiveHealthReader
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComprehensiveHealthReaderBloodPressureTest {
    @Test
    fun `preserves paired readings with local times and origins across pages`() = runTest {
        val evening = reading("evening", "com.example.cuff", "2026-08-24T18:35:00Z", 125.5, 82.0)
        val morning = reading("morning", "com.example.manual", "2026-08-23T23:10:00Z", 118.0, 76.0)
        val metrics = readBloodPressure {
            when (it.pageToken) {
                null -> ReadRecordsResponse(listOf(evening), "next")
                "next" -> ReadRecordsResponse(listOf(morning), null)
                else -> error("Unexpected page token")
            }
        }

        assertEquals(listOf("blood_pressure_1", "blood_pressure_2"), metrics.map { it.key })
        assertEquals(listOf("118/76 mmHg", "125.5/82 mmHg"), metrics.map { it.observation })
        assertEquals(listOf("01:10", "20:35"), metrics.map { it.coveredThrough })
        assertEquals(listOf("com.example.manual", "com.example.cuff"), metrics.map { it.source })
        assertEquals(listOf(setOf("com.example.manual"), setOf("com.example.cuff")), metrics.map { it.sourcePackages })
    }

    @Test
    fun `retains the legacy key for one reading`() = runTest {
        val record = reading("one", "com.example.cuff", "2026-08-24T06:00:00Z", 118.0, 76.0)
        val metric = readBloodPressure { ReadRecordsResponse(listOf(record), null) }.single()

        assertEquals("blood_pressure", metric.key)
        assertEquals(HealthAvailabilityStatus.AVAILABLE, metric.status)
        assertEquals("118/76 mmHg", metric.observation)
    }

    @Test
    fun `distinguishes no reading from missing or revoked permission`() = runTest {
        val absent = readBloodPressure { ReadRecordsResponse(emptyList(), null) }.single()
        val missing = readBloodPressure(granted = false) { error("Permission was not granted") }.single()
        val revoked = readBloodPressure { throw SecurityException("Permission revoked") }.single()
        val failed = readBloodPressure { throw IllegalStateException("Provider unavailable") }.single()

        assertEquals(HealthAvailabilityStatus.UNAVAILABLE, absent.status)
        assertTrue(absent.reason.contains("Sin registro"))
        assertEquals(HealthAvailabilityStatus.PERMISSION_NEEDED, missing.status)
        assertEquals(HealthAvailabilityStatus.PERMISSION_NEEDED, revoked.status)
        assertEquals(HealthAvailabilityStatus.UNAVAILABLE, failed.status)
        assertTrue(failed.reason.contains("No se pudo consultar"))
        listOf(absent, missing, revoked, failed).forEach { assertNull(it.observation) }
    }

    private suspend fun readBloodPressure(
        granted: Boolean = true,
        readPage: (ReadRecordsRequest<*>) -> ReadRecordsResponse<BloodPressureRecord>
    ) = ComprehensiveHealthReader(
        client = Proxy.newProxyInstance(
            HealthConnectClient::class.java.classLoader,
            arrayOf(HealthConnectClient::class.java)
        ) { _, method, args ->
            when (method.name) {
                "readRecords" -> {
                    val request = args[0] as ReadRecordsRequest<*>
                    check(request.recordType == BloodPressureRecord::class)
                    readPage(request)
                }
                "getFeatures" -> throw UnsupportedOperationException()
                else -> error("Unexpected Health Connect request: ${method.name}")
            }
        } as HealthConnectClient,
        grantedPermissions = if (granted) setOf(HealthPermission.getReadPermission(BloodPressureRecord::class)) else emptySet(),
        date = LocalDate.of(2026, 8, 24),
        zoneId = ZoneId.of("Europe/Madrid")
    ).readReport().domains.single { it.domain == HealthDomain.RESTING_HEART_RATE }
        .metrics.filter { it.key == "blood_pressure" || it.key.startsWith("blood_pressure_") }

    private fun reading(id: String, origin: String, time: String, systolic: Double, diastolic: Double): BloodPressureRecord {
        // The SDK exposes inserted record provenance but only Health Connect normally assigns it.
        val metadata = Metadata::class.java.getConstructor(
            Int::class.javaPrimitiveType,
            String::class.java,
            DataOrigin::class.java,
            Instant::class.java,
            String::class.java,
            Long::class.javaPrimitiveType,
            Device::class.java
        ).newInstance(Metadata.RECORDING_METHOD_MANUAL_ENTRY, id, DataOrigin(origin), Instant.EPOCH, null, 0L, null)
        return BloodPressureRecord(
            time = Instant.parse(time),
            zoneOffset = null,
            metadata = metadata,
            systolic = Pressure.millimetersOfMercury(systolic),
            diastolic = Pressure.millimetersOfMercury(diastolic)
        )
    }
}
