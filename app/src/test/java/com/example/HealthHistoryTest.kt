package com.example

import com.example.data.model.DayAvailabilityReport
import com.example.data.model.DomainAvailability
import com.example.data.model.HealthAvailabilityStatus
import com.example.data.model.HealthDomain
import com.example.data.model.MetricAvailability
import com.example.export.HealthHistory
import com.example.export.SnapshotStage
import com.example.review.NightlyReview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class HealthHistoryTest {
    private val date = LocalDate.of(2026, 1, 15)
    private val generated = Instant.parse("2026-01-16T08:00:00Z")
    private val available = HealthAvailabilityStatus.AVAILABLE

    private fun report(day: LocalDate = date) = DayAvailabilityReport(
        day, ZoneId.of("Europe/Madrid"), listOf(
            DomainAvailability(HealthDomain.RESTING_HEART_RATE, available, "Test", "día", "mediciones",
                metrics = listOf(
                    MetricAvailability("blood_pressure_1", "Tensión arterial", available, "Test", "08:05", "", "118/77 mmHg"),
                    MetricAvailability("blood_pressure_2", "Tensión arterial", available, "Test", "19:10", "", "122/80 mmHg")
                ))
        ), available, emptyList()
    )

    @Test
    fun `one row retains the two timed pressure pairs and coaching without breaking Markdown`() {
        val review = NightlyReview(date, generated, "Un día tranquilo.", listOf("Contexto | con salto\nde línea."),
            emptyList(), listOf("Pasea al aire libre."))
        val history = HealthHistory.upsert(null, report(), generated, review, SnapshotStage.FINAL)
        val row = history.lineSequence().single { it.startsWith("| 2026-01-15 |") }
        assertTrue(row.contains("08:05") && row.contains("118/77 mmHg"))
        assertTrue(row.contains("19:10") && row.contains("122/80 mmHg"))
        assertTrue(row.contains("Un día tranquilo.") && row.contains("Pasea al aire libre."))
        assertTrue(row.contains("con salto de línea."))
        assertEquals(setOf(date), HealthHistory.finalDates(history))
    }

    @Test
    fun `new dates sort first and a retry or stale provisional cannot replace a final day`() {
        val yesterday = HealthHistory.upsert(null, report(), generated, null, SnapshotStage.FINAL)
        val both = HealthHistory.upsert(yesterday, report(date.plusDays(1)), generated.plusSeconds(5), null, SnapshotStage.PROVISIONAL)
        assertTrue(both.indexOf("| 2026-01-16 |") < both.indexOf("| 2026-01-15 |"))
        assertEquals(setOf(date), HealthHistory.finalDates(both))
        assertEquals(both, HealthHistory.upsert(both, report(), generated, null, SnapshotStage.FINAL))
        assertEquals(both, HealthHistory.upsert(both, report(), generated.plusSeconds(20), null, SnapshotStage.PROVISIONAL))
        assertThrows(IllegalArgumentException::class.java) { HealthHistory.finalDates(both.trimEnd().dropLast(15)) }
    }

    @Test
    fun `pressure gaps preserve the difference between an empty day a denied permission and a failed query`() {
        val cases = listOf(
            Triple(HealthAvailabilityStatus.UNAVAILABLE, "Sin registro para este día", "Sin registro"),
            Triple(HealthAvailabilityStatus.PERMISSION_NEEDED, "Permiso de lectura no concedido", "Sin permiso"),
            Triple(HealthAvailabilityStatus.UNAVAILABLE, "No se pudo consultar esta métrica", "Error de lectura")
        )
        for ((status, reason, expected) in cases) {
            val vitals = report().domains.single().copy(status = status, metrics = listOf(
                MetricAvailability("blood_pressure", "Presión arterial", status, "", "", reason)
            ))
            val history = HealthHistory.upsert(null, report().copy(domains = listOf(vitals)), generated, null, SnapshotStage.FINAL)
            val cells = history.lineSequence().single { it.startsWith("| 2026-01-15 |") }.removePrefix("| ").split(" | ")
            assertEquals(expected, cells[7])
        }
    }

    @Test
    fun `daily nutrition keeps the food names and groups repeated sources`() {
        val source = "com.huami.watch.hmwatchmanager"
        val meals = listOf("Pera", "Pera", "Yogur").mapIndexed { index, name ->
            MetricAvailability("nutrition_entry_${index + 1}", name, available, source, "12:00", "", "1 registro")
        }
        val total = MetricAvailability("nutrition_energy_total", "Energía", available, source, "día", "", "160 kcal")
        val nutrition = DomainAvailability(HealthDomain.NUTRITION, available, "$source, $source", "día", "", metrics = meals + total)
        val history = HealthHistory.upsert(null, report().copy(domains = listOf(nutrition)), generated, null, SnapshotStage.FINAL)
        assertTrue(history.contains("Pera ×2, Yogur · Energía 160 kcal (Zepp / Amazfit)"))
    }
}
