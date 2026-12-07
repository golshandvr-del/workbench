package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 13 — GROUP D: Product Analytics & Executive Visibility
// MS13-16: Autonomous Sprint Velocity Moving-Average Forecaster
// MS13-17: Interactive Project Health Radar Chart Data Builder
// MS13-18: Smart Error-Frequency Pareto (80/20) Analyzer
// MS13-19: Multi-Language Persian/English Status Summary Formatter
// MS13-20: Workspace Readiness Score Delta Explainer
// ============================================================================

/**
 * MS13-16: Autonomous Sprint Velocity Moving-Average Forecaster.
 */
object VelocityMovingAverageEngine {
    fun movingAverage(sprintCounts: List<Int>, window: Int = 3): Double {
        if (sprintCounts.isEmpty()) return 0.0
        val w = window.coerceAtLeast(1)
        return sprintCounts.takeLast(w).average()
    }
}

/**
 * MS13-17: Interactive Project Health Radar Chart Data Builder.
 */
object HealthRadarChartEngine {
    data class RadarPayload(val axes: Map<String, Int>, val overallAverage: Double)

    fun build(testsScore: Int, securityScore: Int, qualityScore: Int, docsScore: Int, ciScore: Int): RadarPayload {
        val axes = linkedMapOf(
            "Tests" to testsScore.coerceIn(0, 100),
            "Security" to securityScore.coerceIn(0, 100),
            "Quality" to qualityScore.coerceIn(0, 100),
            "Docs" to docsScore.coerceIn(0, 100),
            "CI" to ciScore.coerceIn(0, 100),
        )
        return RadarPayload(axes, axes.values.average())
    }
}

/**
 * MS13-18: Smart Error-Frequency Pareto (80/20) Analyzer.
 */
object ErrorParetoAnalyzerEngine {
    data class ErrorBucket(val category: String, val count: Int, val sharePercent: Double)

    fun analyze(errorCategories: List<String>): List<ErrorBucket> {
        if (errorCategories.isEmpty()) return emptyList()
        val total = errorCategories.size.toDouble()
        return errorCategories
            .groupingBy { it.trim().ifEmpty { "UNKNOWN" } }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { (k, v) -> ErrorBucket(k, v, (v.toDouble() / total) * 100.0) }
    }
}

/**
 * MS13-19: Multi-Language Persian/English Status Summary Formatter.
 */
object BilingualStatusCardEngine {
    fun format(testsPassed: Int, lintErrors: Int, totalIdeas: Int, sandboxOnly: Boolean): String = buildString {
        appendLine("**EN:** $testsPassed tests OK · $lintErrors Lint errors · $totalIdeas ideas · Sandbox-Only=${if (sandboxOnly) "ON" else "OFF"}")
        appendLine("**FA:** $testsPassed تست موفق · $lintErrors خطای Lint · $totalIdeas ایده پیاده‌سازی‌شده · حالت سندباکس=${if (sandboxOnly) "فعال" else "غیرفعال"}")
    }.trim()
}

/**
 * MS13-20: Workspace Readiness Score Delta Explainer.
 */
object ScoreDeltaExplainerEngine {
    fun explain(previousCheckStatus: Map<String, Boolean>, currentCheckStatus: Map<String, Boolean>): String {
        val newlyPassed = currentCheckStatus.filter { (k, ok) -> ok && previousCheckStatus[k] == false }.keys.sorted()
        val newlyFailed = currentCheckStatus.filter { (k, ok) -> !ok && previousCheckStatus[k] == true }.keys.sorted()
        return buildString {
            if (newlyPassed.isEmpty() && newlyFailed.isEmpty()) {
                append("No readiness check state changes.")
            } else {
                if (newlyPassed.isNotEmpty()) append("Improved (now PASS): ${newlyPassed.joinToString(", ")}. ")
                if (newlyFailed.isNotEmpty()) append("Regressed (now FAIL): ${newlyFailed.joinToString(", ")}.")
            }
        }.trim()
    }
}
