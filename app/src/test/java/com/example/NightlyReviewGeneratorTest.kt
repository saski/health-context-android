package com.example

import com.example.data.model.DayAvailabilityReport
import com.example.data.model.DomainAvailability
import com.example.data.model.HealthAvailabilityStatus
import com.example.data.model.HealthDomain
import com.example.data.model.MetricAvailability
import com.example.review.NightlyReviewGenerator
import com.example.review.NightlyFeeling
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class NightlyReviewGeneratorTest {
    @Test
    fun `adds a brief factual pressure signal without replacing the main advice`() {
        val date = LocalDate.of(2026, 8, 24)
        val sleep = domain(
            HealthDomain.SLEEP,
            HealthAvailabilityStatus.AVAILABLE,
            metric("sleep_session_1", "Sueño", HealthAvailabilityStatus.AVAILABLE, "5h 45m")
        )
        val generatedAt = Instant.parse("2026-08-25T07:00:00Z")
        val withoutReadings = NightlyReviewGenerator.generate(report(date, sleep), generatedAt)
        val pressure = domain(
            HealthDomain.RESTING_HEART_RATE,
            HealthAvailabilityStatus.AVAILABLE,
            metric("blood_pressure_1", "Presión arterial", HealthAvailabilityStatus.AVAILABLE, "118/76 mmHg", "08:00"),
            metric("blood_pressure_2", "Presión arterial", HealthAvailabilityStatus.AVAILABLE, "125/82 mmHg", "20:00")
        )

        val review = NightlyReviewGenerator.generate(report(date, sleep, pressure), generatedAt)

        assertTrue(review.summary.startsWith(withoutReadings.summary))
        assertTrue(review.summary.contains("125/82 mmHg"))
        assertTrue(review.summary.contains("2 tomas"))
        assertTrue(review.summary.length <= withoutReadings.summary.length + 50)
        assertEquals(withoutReadings.nextActions, review.nextActions)
    }

    @Test
    fun `writes one concise coaching message from activity sleep and nutrition`() {
        val yesterday = report(
            LocalDate.of(2026, 8, 24),
            domain(
                HealthDomain.EXERCISE,
                HealthAvailabilityStatus.AVAILABLE,
                metric("exercise_session_1", "Entrenamiento de fuerza", HealthAvailabilityStatus.AVAILABLE, "35 min")
            ),
            domain(
                HealthDomain.SLEEP,
                HealthAvailabilityStatus.AVAILABLE,
                metric("sleep_session_1", "Sueño", HealthAvailabilityStatus.AVAILABLE, "5h 45m")
            ),
            domain(
                HealthDomain.NUTRITION,
                HealthAvailabilityStatus.AVAILABLE,
                metric("nutrition_energy_total", "Energía total", HealthAvailabilityStatus.AVAILABLE, "1950 kcal"),
                metric("nutrition_protein_total", "Proteína total", HealthAvailabilityStatus.AVAILABLE, "92 g")
            )
        )
        val history = listOf(
            sleepReport(LocalDate.of(2026, 8, 23), "7h 15m"),
            sleepReport(LocalDate.of(2026, 8, 22), "7h 30m"),
            sleepReport(LocalDate.of(2026, 8, 21), "7h 00m")
        )

        val review = NightlyReviewGenerator.generate(
            report = yesterday,
            generatedAt = Instant.parse("2026-08-25T07:00:00Z"),
            recentReports = history
        )

        assertTrue(review.summary.contains("menos sueño", ignoreCase = true))
        assertEquals(1, review.facts.size)
        assertTrue(review.facts.single().contains("35 min"))
        assertTrue(review.facts.single().contains("alimentación", ignoreCase = true))
        assertFalse(review.renderPlainText().contains("source", ignoreCase = true))
        assertFalse(review.renderPlainText().contains("com."))
        assertEquals(1, review.nextActions.size)
    }

    @Test
    fun `keeps absent nutrition as one quiet limitation instead of the main story`() {
        val yesterday = sleepReport(LocalDate.of(2026, 8, 24), "7h 10m")

        val review = NightlyReviewGenerator.generate(
            report = yesterday,
            generatedAt = Instant.parse("2026-08-25T07:00:00Z")
        )

        assertFalse(review.summary.contains("nutric", ignoreCase = true))
        assertTrue(review.gaps.single().contains("alimentación", ignoreCase = true))
        assertEquals(1, review.nextActions.size)
    }

    @Test
    fun `uses longitudinal training load and a loaded check in to recommend recovery`() {
        val date = LocalDate.of(2026, 8, 24)
        val yesterday = report(
            date,
            domain(
                HealthDomain.EXERCISE,
                HealthAvailabilityStatus.AVAILABLE,
                metric("exercise_session_1", "Fuerza", HealthAvailabilityStatus.AVAILABLE, "40 min")
            )
        )
        val recent = (1L..7L).map { day ->
            report(
                date.minusDays(day),
                domain(
                    HealthDomain.EXERCISE,
                    HealthAvailabilityStatus.AVAILABLE,
                    metric("exercise_session_1", "Entrenamiento", HealthAvailabilityStatus.AVAILABLE, "40 min")
                )
            )
        }
        val earlier = (8L..28L).map { day -> report(date.minusDays(day)) }

        val review = NightlyReviewGenerator.generate(
            report = yesterday,
            generatedAt = Instant.parse("2026-08-25T07:00:00Z"),
            recentReports = recent + earlier,
            feeling = NightlyFeeling.LOADED
        )

        assertTrue(review.summary.contains("carga", ignoreCase = true))
        assertTrue(review.facts.single().contains("Últimos 7 días"))
        assertTrue(review.nextActions.single().contains("yoga", ignoreCase = true))
        assertTrue(review.checkInPrompt.contains("recuperación", ignoreCase = true))
    }

    @Test
    fun `compares the recent seven days with the preceding twenty one when coverage is sufficient`() {
        val today = sleepReport(LocalDate.of(2026, 8, 24), "7h 25m")
        val recent = (1L..7L).map { sleepReport(today.date.minusDays(it), "7h 30m") }
        val earlier = (8L..28L).map { sleepReport(today.date.minusDays(it), "6h 30m") }

        val review = NightlyReviewGenerator.generate(
            report = today,
            generatedAt = Instant.parse("2026-08-24T20:30:00Z"),
            recentReports = recent + earlier
        )

        assertTrue(review.facts.any { it.contains("Últimos 7 días") && it.contains("1 h más") })
    }

    @Test
    fun `summarizes real training sessions as count and total duration`() {
        val today = report(
            LocalDate.of(2026, 8, 24),
            domain(
                HealthDomain.EXERCISE,
                HealthAvailabilityStatus.AVAILABLE,
                metric("exercise_session_1", "Fuerza", HealthAvailabilityStatus.AVAILABLE, "30 min"),
                metric("exercise_session_2", "Elíptica", HealthAvailabilityStatus.AVAILABLE, "20 min")
            )
        )

        val review = NightlyReviewGenerator.generate(today, Instant.parse("2026-08-24T20:30:00Z"))

        assertTrue(review.facts.any { it.contains("2 sesiones") && it.contains("50 min") })
    }

    @Test
    fun `uses Health Connect aggregated workout duration instead of summing mirrored sessions`() {
        val today = report(
            LocalDate.of(2026, 8, 24),
            domain(
                HealthDomain.EXERCISE,
                HealthAvailabilityStatus.AVAILABLE,
                metric("exercise_session_1", "Caminar", HealthAvailabilityStatus.AVAILABLE, "41 min"),
                metric("exercise_duration_total", "Duración de entrenamientos", HealthAvailabilityStatus.AVAILABLE, "41 min")
            )
        )

        val review = NightlyReviewGenerator.generate(today, Instant.parse("2026-08-24T20:30:00Z"))

        assertTrue(review.facts.any { it.contains("1 sesión") && it.contains("41 min") })
        assertFalse(review.facts.any { it.contains("82 min") })
    }

    @Test
    fun `uses a loaded feeling as context without making a diagnosis`() {
        val today = report(
            LocalDate.of(2026, 8, 24),
            domain(
                HealthDomain.EXERCISE,
                HealthAvailabilityStatus.AVAILABLE,
                metric("exercise_session_1", "Fuerza", HealthAvailabilityStatus.AVAILABLE, "30 min")
            )
        )

        val review = NightlyReviewGenerator.generate(
            today,
            Instant.parse("2026-08-25T07:00:00Z"),
            feeling = NightlyFeeling.LOADED
        )

        assertTrue(review.facts.any { it.contains("sensación", ignoreCase = true) && it.contains("cargado") })
        assertTrue(review.nextActions.any { it.contains("sesión fácil") || it.contains("descanso") })
        assertFalse(review.renderPlainText().contains("diagnóstico"))
    }

    @Test
    fun `interprets an incomplete morning without calling isolated speed a workout`() {
        val report = report(
            LocalDate.of(2026, 8, 24),
            domain(
                HealthDomain.STEPS,
                HealthAvailabilityStatus.PARTIAL,
                metric("steps", "Pasos", HealthAvailabilityStatus.AVAILABLE, "325 pasos"),
                metric("distance", "Distancia", HealthAvailabilityStatus.AVAILABLE, "15.1 m")
            ),
            domain(
                HealthDomain.EXERCISE,
                HealthAvailabilityStatus.PARTIAL,
                metric("speed_average", "Velocidad media", HealthAvailabilityStatus.AVAILABLE, "2.2 km/h"),
                metric("speed_maximum", "Velocidad maxima", HealthAvailabilityStatus.AVAILABLE, "2.2 km/h")
            ),
            domain(
                HealthDomain.SLEEP,
                HealthAvailabilityStatus.AVAILABLE,
                metric("sleep_session_1", "Sueño", HealthAvailabilityStatus.AVAILABLE, "5h 47m; 21 tramos de fases")
            )
        )

        val review = NightlyReviewGenerator.generate(report, Instant.parse("2026-08-24T08:08:00Z"))

        assertTrue(review.summary.contains("sueño corto"))
        assertTrue(review.summary.contains("jornada sigue en curso"))
        assertTrue(review.facts.any { it.contains("sueño corto") })
        assertTrue(review.gaps.any { it.contains("provisional") })
        assertTrue(review.gaps.any { it.contains("no una sesión") })
        assertFalse(review.renderPlainText().contains("Velocidad media"))
        assertFalse(review.renderPlainText().contains("Entrenamiento registrado"))
    }

    @Test
    fun `interprets sleep against at least three recent comparable days`() {
        val today = report(
            LocalDate.of(2026, 8, 24),
            domain(
                HealthDomain.SLEEP,
                HealthAvailabilityStatus.AVAILABLE,
                metric("sleep_session_1", "Sueño", HealthAvailabilityStatus.AVAILABLE, "5h 47m")
            )
        )
        val history = listOf(
            sleepReport(LocalDate.of(2026, 8, 23), "7h 15m"),
            sleepReport(LocalDate.of(2026, 8, 22), "7h 30m"),
            sleepReport(LocalDate.of(2026, 8, 21), "7h 00m")
        )

        val review = NightlyReviewGenerator.generate(
            report = today,
            generatedAt = Instant.parse("2026-08-24T20:30:00Z"),
            recentReports = history
        )

        assertTrue(review.summary.contains("por debajo de tu referencia reciente"))
        assertTrue(review.facts.any { it.contains("1 h 28 min menos") && it.contains("7 h 15 min") })
        assertTrue(review.nextActions.any { it.contains("ventana de sueño") })
        assertTrue(review.nextActions.size <= 2)
    }

    @Test
    fun `uses personal recovery baseline cautiously and keeps real workout context`() {
        val today = report(
            LocalDate.of(2026, 8, 24),
            domain(
                HealthDomain.EXERCISE,
                HealthAvailabilityStatus.AVAILABLE,
                metric(
                    "exercise_session_1",
                    "Entrenamiento de fuerza",
                    HealthAvailabilityStatus.AVAILABLE,
                    "30 min",
                    "14:45 - 15:15"
                )
            ),
            recoveryDomain("72 ppm", "23.0 ms")
        )
        val history = listOf(
            recoveryReport(LocalDate.of(2026, 8, 23), "64 ppm", "35.0 ms"),
            recoveryReport(LocalDate.of(2026, 8, 22), "65 ppm", "34.0 ms"),
            recoveryReport(LocalDate.of(2026, 8, 21), "63 ppm", "36.0 ms")
        )

        val review = NightlyReviewGenerator.generate(
            report = today,
            generatedAt = Instant.parse("2026-08-24T20:30:00Z"),
            recentReports = history
        )

        assertTrue(review.facts.any { it.contains("Entrenamiento registrado") && it.contains("Entrenamiento de fuerza") })
        assertTrue(review.facts.any { it.contains("menor recuperación") })
        assertFalse(review.renderPlainText().contains("diagnóstico"))
        assertTrue(review.nextActions.any { it.contains("baja la intensidad") })
        assertFalse(review.renderPlainText().contains("debes"))
    }

    @Test
    fun `does not claim a trend with fewer than three comparable observations`() {
        val today = sleepReport(LocalDate.of(2026, 8, 24), "7h 10m")
        val history = listOf(
            sleepReport(LocalDate.of(2026, 8, 23), "6h 55m"),
            sleepReport(LocalDate.of(2026, 8, 22), "7h 05m")
        )

        val review = NightlyReviewGenerator.generate(
            report = today,
            generatedAt = Instant.parse("2026-08-24T20:30:00Z"),
            recentReports = history
        )

        assertTrue(review.gaps.any { it.contains("al menos 3 días comparables") })
        assertFalse(review.renderPlainText().contains("tendencia"))
    }

    private fun sleepReport(date: LocalDate, duration: String) = report(
        date,
        domain(
            HealthDomain.SLEEP,
            HealthAvailabilityStatus.AVAILABLE,
            metric("sleep_session_1", "Sueño", HealthAvailabilityStatus.AVAILABLE, duration)
        )
    )

    private fun recoveryReport(date: LocalDate, restingHeartRate: String, hrv: String) = report(
        date,
        recoveryDomain(restingHeartRate, hrv)
    )

    private fun recoveryDomain(restingHeartRate: String, hrv: String) = domain(
        HealthDomain.RESTING_HEART_RATE,
        HealthAvailabilityStatus.PARTIAL,
        metric("resting_heart_rate", "Frecuencia cardíaca en reposo", HealthAvailabilityStatus.AVAILABLE, restingHeartRate),
        metric("hrv_rmssd", "Variabilidad cardíaca (RMSSD)", HealthAvailabilityStatus.AVAILABLE, hrv)
    )

    private fun report(date: LocalDate, vararg domains: DomainAvailability) = DayAvailabilityReport(
        date = date,
        zoneId = ZoneId.of("Europe/Madrid"),
        domains = domains.toList(),
        overallStatus = HealthAvailabilityStatus.PARTIAL,
        unavailableDomains = domains.filter { it.status == HealthAvailabilityStatus.UNAVAILABLE }.map { it.domain }
    )

    private fun domain(
        domain: HealthDomain,
        status: HealthAvailabilityStatus,
        vararg metrics: MetricAvailability
    ) = DomainAvailability(
        domain = domain,
        status = status,
        source = "Health Connect",
        coveredThrough = "Total del día",
        reason = when (domain) {
            HealthDomain.SLEEP -> "Sin sesión de sueño utilizable"
            else -> "Cobertura de prueba"
        },
        metrics = metrics.toList()
    )

    private fun metric(
        key: String,
        label: String,
        status: HealthAvailabilityStatus,
        observation: String? = null,
        coverage: String = "Total del día"
    ) = MetricAvailability(
        key = key,
        label = label,
        status = status,
        source = if (status == HealthAvailabilityStatus.AVAILABLE) "Health Connect" else "Fuente no disponible en esta lectura",
        coveredThrough = coverage,
        reason = if (status == HealthAvailabilityStatus.PERMISSION_NEEDED) "Permiso de lectura no concedido" else "Sin registro para este día",
        observation = observation
    )
}
