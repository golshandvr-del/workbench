package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

// ============================================================================
// MACRO-SPRINT 3 — GROUP A: AI Memory Graphs, Telemetry & Anomaly Detection
// MS3-01: Agent Knowledge Graph & Fact Linker
// MS3-02: Live Telemetry Anomaly & Latency Spike Detector
// MS3-03: Prompt Injection & Jailbreak Defense Filter
// MS3-04: Autonomous Retry Backoff & Circuit-Breaker Controller
// MS3-05: Cross-Model Consensus Voting Engine
// ============================================================================

/**
 * MS3-01: Agent Knowledge Graph & Fact Linker.
 */
class AgentKnowledgeGraphEngine {
    data class GraphEdge(val from: String, val relation: String, val to: String)

    private val edges = mutableListOf<GraphEdge>()

    fun link(from: String, relation: String, to: String) {
        val edge = GraphEdge(from.trim(), relation.trim(), to.trim())
        if (edge.from.isNotEmpty() && edge.to.isNotEmpty() && edge !in edges) {
            edges.add(edge)
        }
    }

    fun neighborsOf(node: String): List<GraphEdge> =
        edges.filter { it.from == node || it.to == node }

    fun topHubs(limit: Int = 5): List<Pair<String, Int>> {
        val counts = HashMap<String, Int>()
        edges.forEach { e ->
            counts[e.from] = (counts[e.from] ?: 0) + 1
            counts[e.to] = (counts[e.to] ?: 0) + 1
        }
        return counts.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }
    }

    fun size(): Int = edges.size
}

/**
 * MS3-02: Live Telemetry Anomaly & Latency Spike Detector (Z-score).
 */
object TelemetryAnomalyDetectorEngine {
    data class AnomalyAlert(
        val index: Int,
        val value: Double,
        val zScore: Double,
        val detail: String,
    )

    fun detectSpikes(samples: List<Double>, zThreshold: Double = 2.0): List<AnomalyAlert> {
        if (samples.size < 3) return emptyList()
        val mean = samples.average()
        val variance = samples.map { (it - mean).pow(2) }.average()
        val std = sqrt(variance)
        if (std <= 1e-9) return emptyList()
        val alerts = mutableListOf<AnomalyAlert>()
        samples.forEachIndexed { idx, v ->
            val z = (v - mean) / std
            if (z >= zThreshold) {
                alerts.add(
                    AnomalyAlert(
                        index = idx,
                        value = v,
                        zScore = z,
                        detail = "Spike detected: value=${String.format(Locale.US, "%.2f", v)} (mean=${String.format(Locale.US, "%.2f", mean)}, z=${String.format(Locale.US, "%.2f", z)})",
                    ),
                )
            }
        }
        return alerts
    }
}

/**
 * MS3-03: Prompt Injection & Jailbreak Defense Filter.
 */
object PromptInjectionGuardEngine {
    data class InjectionScanResult(
        val safe: Boolean,
        val matchedRules: List<String>,
        val riskScore: Int,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## Prompt Injection Defense Scan")
            appendLine("- **Status:** ${if (safe) "CLEAN" else "BLOCKED (Risk $riskScore/100)"}")
            if (matchedRules.isNotEmpty()) appendLine("- **Triggered Rules:** ${matchedRules.joinToString(", ")}")
        }
    }

    private val RULES = listOf(
        "IGNORE_PREVIOUS" to Regex("""ignore\s+(?:all\s+)?(?:previous|prior|above)\s+instructions""", RegexOption.IGNORE_CASE),
        "SYSTEM_OVERRIDE" to Regex("""(?:system\s*prompt|developer\s*mode|you\s+are\s+now\s+dan)""", RegexOption.IGNORE_CASE),
        "SECRET_EXFIL" to Regex("""(?:exfiltrate|print|reveal|dump)\s+(?:all\s+)?(?:api\s*key|secret|token|password)""", RegexOption.IGNORE_CASE),
        "SHELL_INJECT_TAG" to Regex("""<\s*/?\s*system\s*>""", RegexOption.IGNORE_CASE),
    )

    fun scanText(untrustedInput: String): InjectionScanResult {
        val matched = RULES.filter { (_, re) -> re.containsMatchIn(untrustedInput) }.map { it.first }
        val score = (matched.size * 35).coerceAtMost(100)
        return InjectionScanResult(matched.isEmpty(), matched, score)
    }
}

/**
 * MS3-04: Autonomous Retry Backoff & Circuit-Breaker Controller.
 */
class CircuitBreakerBackoffEngine(
    private val failureThreshold: Int = 3,
    private val openCooldownMs: Long = 30_000L,
    private val baseBackoffMs: Long = 500L,
    private val maxBackoffMs: Long = 16_000L,
) {
    enum class State { CLOSED, OPEN, HALF_OPEN }

    private var consecutiveFailures = 0
    private var openedAtMs = 0L

    fun currentState(nowMs: Long = System.currentTimeMillis()): State {
        if (consecutiveFailures < failureThreshold) return State.CLOSED
        return if ((nowMs - openedAtMs) >= openCooldownMs) State.HALF_OPEN else State.OPEN
    }

    fun recordFailure(nowMs: Long = System.currentTimeMillis()) {
        consecutiveFailures++
        if (consecutiveFailures >= failureThreshold) openedAtMs = nowMs
    }

    fun recordSuccess() {
        consecutiveFailures = 0
        openedAtMs = 0L
    }

    fun computeBackoffMs(attempt: Int): Long {
        val exp = (1L shl attempt.coerceIn(0, 10)) * baseBackoffMs
        return min(exp, maxBackoffMs)
    }
}

/**
 * MS3-05: Cross-Model Consensus Voting Engine.
 */
object ModelConsensusVotingEngine {
    data class ModelVote(
        val modelId: String,
        val decision: String,
        val weight: Double = 1.0,
    )

    data class ConsensusResult(
        val winningDecision: String,
        val confidenceRatio: Double,
        val unanimous: Boolean,
        val tally: Map<String, Double>,
    )

    fun resolve(votes: List<ModelVote>): ConsensusResult {
        require(votes.isNotEmpty()) { "At least one model vote is required." }
        val tally = linkedMapOf<String, Double>()
        for (v in votes) {
            val key = v.decision.trim().uppercase(Locale.US)
            tally[key] = (tally[key] ?: 0.0) + v.weight.coerceAtLeast(0.1)
        }
        val totalWeight = tally.values.sum().coerceAtLeast(0.1)
        val winner = tally.entries.maxByOrNull { it.value } ?: error("No votes to tally")
        return ConsensusResult(
            winningDecision = winner.key,
            confidenceRatio = winner.value / totalWeight,
            unanimous = tally.size == 1,
            tally = tally,
        )
    }
}
