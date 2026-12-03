package com.example.export

import java.time.LocalDate

object ExportRecoveryPolicy {
    private const val RECOVERY_DAYS = 7

    fun datesToExport(
        today: LocalDate,
        existingFinalDates: Set<LocalDate>,
        recoveryDays: Int = RECOVERY_DAYS
    ): List<LocalDate> {
        require(recoveryDays > 0) { "recoveryDays must be positive" }
        val yesterday = today.minusDays(1)
        val missing = (recoveryDays.toLong() downTo 1L)
            .map(today::minusDays)
            .filterNot(existingFinalDates::contains)
            .filterNot { it == yesterday }
        return missing + yesterday
    }
}
