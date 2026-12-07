package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.StrictJson
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 11 — GROUP D: UX, Analytics & Reporting
// MS11-16: Bilingual (FA/EN) Relative Time Humanizer
// MS11-17: Adaptive Progress Bar & Phase Stepper Formatter
// MS11-18: Provider Cost-Efficiency Leaderboard Ranker
// MS11-19: Smart Search Query Tokenizer & Synonym Expander
// MS11-20: Workspace Readiness Executive JSON Exporter
// ============================================================================

/**
 * MS11-16: Bilingual (FA/EN) Relative Time Humanizer.
 */
object RelativeTimeHumanizerEngine {
    data class RelativeLabel(val en: String, val fa: String)

    fun format(elapsedSeconds: Long): RelativeLabel {
        val s = elapsedSeconds.coerceAtLeast(0L)
        return when {
            s < 60L -> RelativeLabel("just now", "هم‌اکنون")
            s < 3600L -> {
                val m = s / 60L
                RelativeLabel("${m}m ago", "$m دقیقه پیش")
            }
            s < 86_400L -> {
                val h = s / 3600L
                RelativeLabel("${h}h ago", "$h ساعت پیش")
            }
            else -> {
                val d = s / 86_400L
                RelativeLabel("${d}d ago", "$d روز پیش")
            }
        }
    }
}

/**
 * MS11-17: Adaptive Progress Bar & Phase Stepper Formatter.
 */
object ProgressStepperFormatter {
    fun renderBar(completed: Int, total: Int, width: Int = 10): String {
        val safeTotal = total.coerceAtLeast(1)
        val clamped = completed.coerceIn(0, safeTotal)
        val filled = (clamped * width) / safeTotal
        val pct = (clamped * 100) / safeTotal
        return "[" + "#".repeat(filled) + "-".repeat((width - filled).coerceAtLeast(0)) + "] $pct% ($clamped/$safeTotal)"
    }
}

/**
 * MS11-18: Provider Cost-Efficiency Leaderboard Ranker.
 */
object ProviderEfficiencyRanker {
    data class ProviderMetric(val providerName: String, val successRate: Double, val avgLatencyMs: Long, val costPer1kUsd: Double)

    data class RankedProvider(val providerName: String, val efficiencyScore: Double)

    fun rank(metrics: List<ProviderMetric>): List<RankedProvider> =
        metrics.map { m ->
            val reliabilityPts = m.successRate.coerceIn(0.0, 1.0) * 50.0
            val speedPts = (1.0 - (m.avgLatencyMs.coerceAtMost(5000L).toDouble() / 5000.0)) * 25.0
            val costPts = (1.0 - (m.costPer1kUsd.coerceAtMost(0.02) / 0.02)) * 25.0
            RankedProvider(m.providerName, reliabilityPts + speedPts + costPts)
        }.sortedByDescending { it.efficiencyScore }
}

/**
 * MS11-19: Smart Search Query Tokenizer & Synonym Expander.
 */
object SearchSynonymExpanderEngine {
    private val SYNONYMS = mapOf(
        "auth" to listOf("oauth", "login", "token", "keystore"),
        "perf" to listOf("latency", "memory", "speed", "startup"),
        "sec" to listOf("security", "crypto", "ssrf", "secret"),
        "ci" to listOf("workflow", "gradle", "actions", "build"),
    )

    fun expand(query: String): Set<String> {
        val base = query.lowercase(Locale.US).split(Regex("""\s+""")).filter { it.isNotBlank() }
        val out = linkedSetOf<String>()
        for (tok in base) {
            out.add(tok)
            SYNONYMS[tok]?.let { out.addAll(it) }
        }
        return out
    }
}

/**
 * MS11-20: Workspace Readiness Executive JSON Exporter.
 */
object ExecutiveReadinessJsonExporter {
    fun exportJson(projectId: String, testsPassed: Int, lintErrors: Int, securityClean: Boolean, totalIdeas: Int): String =
        StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "project_id" to projectId,
                "tests_passed" to testsPassed.toLong(),
                "lint_errors" to lintErrors.toLong(),
                "security_clean" to securityClean,
                "total_ideas" to totalIdeas.toLong(),
            ),
        )
}
