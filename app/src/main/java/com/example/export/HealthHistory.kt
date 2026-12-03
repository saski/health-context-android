package com.example.export

import com.example.data.model.DayAvailabilityReport
import com.example.review.NightlyReview
import com.example.review.NightlyReviewGenerator
import java.time.Instant
import java.time.LocalDate

object HealthHistory {
    const val FILE_NAME = HealthHistoryTable.FILE_NAME

    fun upsert(
        existing: String?, report: DayAvailabilityReport, generatedAt: Instant,
        review: NightlyReview?, stage: SnapshotStage
    ): String {
        val day = HistoryDay(report.date, generatedAt, report.zoneId, stage.serializedName, report.overallStatus.name.lowercase())
        for (domain in report.domains) {
            val section = day.domain(domain.domain.labelEs, domain.status.name.lowercase(), domain.metricSummary, domain.source)
            for (metric in domain.metrics) {
                section.add(metric.key, metric.label, metric.status.name.lowercase(), metric.coveredThrough,
                    metric.observation, metric.reason, metric.source)
            }
        }
        val coach = review ?: NightlyReviewGenerator.generate(report, generatedAt)
        day.addCoachText(coach.summary)
        day.addCoachText(coach.facts.firstOrNull())
        day.addCoachText(coach.nextActions.firstOrNull())
        return HealthHistoryTable.read(existing).apply { upsert(day) }.render()
    }

    fun finalDates(content: String): Set<LocalDate> = HealthHistoryTable.read(content).finalDates()
}
