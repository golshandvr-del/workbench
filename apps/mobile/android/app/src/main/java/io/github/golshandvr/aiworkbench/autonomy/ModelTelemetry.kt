package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

/**
 * Live Model Performance & Reliability Telemetry Aggregator (v5.5.0).
 *
 * Aggregates real persisted [UsageRecord]s across projects together with
 * [ModelTestReport] probes so users can compare real success rate, average latency,
 * token volume, and estimated cost across all configured AI models.
 */
data class ModelTelemetrySummary(
    val profileId: String,
    val displayName: String,
    val modelId: String,
    val providerName: String,
    val totalCalls: Int,
    val successCount: Int,
    val successRatePct: Int,
    val avgLatencyMs: Long,
    val totalTokens: Long,
    val totalCostUsd: Double,
    val lastTestStatus: String,
)

object ModelTelemetryAggregator {
    fun aggregate(
        config: GlobalAutonomyConfig,
        usageRecords: List<UsageRecord>,
        testReports: List<ModelTestReport>,
    ): List<ModelTelemetrySummary> {
        val provNames = config.providers.associate { it.id to it.name }
        val usageByProfile = usageRecords.groupBy { it.modelProfileId }
        val latestTestByProfile = testReports.groupBy { it.modelProfileId }.mapValues { (_, list) -> list.lastOrNull() }

        return config.modelProfiles.map { prof ->
            val recs = usageByProfile[prof.id].orEmpty()
            val total = recs.size
            val ok = recs.count { it.success }
            val pct = if (total > 0) ((ok * 100) / total) else -1
            val avgMs = if (total > 0) recs.sumOf { it.latencyMs } / total else 0L
            val tokens = recs.sumOf { it.inputTokens.toLong() + it.outputTokens.toLong() }
            val cost = recs.sumOf { it.estimatedCostUsd }
            val lastTest = latestTestByProfile[prof.id]?.status?.wire?.uppercase(Locale.US) ?: "UNTESTED"
            ModelTelemetrySummary(
                profileId = prof.id,
                displayName = prof.displayName,
                modelId = prof.modelId,
                providerName = provNames[prof.providerId] ?: prof.providerId,
                totalCalls = total,
                successCount = ok,
                successRatePct = pct,
                avgLatencyMs = avgMs,
                totalTokens = tokens,
                totalCostUsd = cost,
                lastTestStatus = lastTest,
            )
        }.sortedWith(
            compareByDescending<ModelTelemetrySummary> { it.totalCalls > 0 }
                .thenByDescending { it.successRatePct }
                .thenBy { if (it.avgLatencyMs > 0L) it.avgLatencyMs else Long.MAX_VALUE },
        )
    }
}
