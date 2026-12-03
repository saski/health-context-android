package com.example.data.model

/** Human-readable source names while retaining package IDs separately for provenance. */
object HealthSourceNames {
    private val packagePattern = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")

    fun display(rawSources: String): String = rawSources
        .split(',')
        .map(String::trim)
        .filter(String::isNotBlank)
        .map(HealthSourceLabels::displaySingle)
        .distinct()
        .joinToString(", ")
        .ifBlank { rawSources }

    fun packageIds(rawSources: String): List<String> = rawSources
        .split(',')
        .map(String::trim)
        .filter { it.matches(packagePattern) }
        .distinct()

    fun packageIdsInText(text: String): List<String> = packagePattern
        .findAll(text)
        .map { it.value }
        .distinct()
        .toList()

    fun replacePackageIds(text: String): String = HealthSourceLabels.replacePackages(text)
}
