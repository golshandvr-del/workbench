package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 8 — GROUP A: Distributed AI & Multi-Agent Protocols
// MS8-01: Agent Task Lease & Lock Renewal Manager
// MS8-02: Semantic Prompt Deduplicator
// MS8-03: Streaming Token Throughput & TTFT Tracker
// MS8-04: Structured Output Schema Coercer
// MS8-05: Hierarchical Goal-to-Milestone Decomposer
// ============================================================================

/**
 * MS8-01: Agent Task Lease & Lock Renewal Manager.
 */
class TaskLeaseManagerEngine {
    data class TaskLease(val taskId: String, val workerId: String, val expiresAtMs: Long)

    private val leases = linkedMapOf<String, TaskLease>()

    @Synchronized
    fun acquire(taskId: String, workerId: String, nowMs: Long, ttlMs: Long = 180_000L): Boolean {
        val existing = leases[taskId]
        if (existing != null && existing.expiresAtMs > nowMs && existing.workerId != workerId) return false
        leases[taskId] = TaskLease(taskId, workerId, nowMs + ttlMs)
        return true
    }

    @Synchronized
    fun release(taskId: String, workerId: String) {
        if (leases[taskId]?.workerId == workerId) leases.remove(taskId)
    }

    @Synchronized
    fun expiredTaskIds(nowMs: Long): List<String> =
        leases.values.filter { it.expiresAtMs <= nowMs }.map { it.taskId }
}

/**
 * MS8-02: Semantic Prompt Deduplicator (Jaccard token similarity).
 */
object PromptDeduplicatorEngine {
    private fun tokenize(s: String): Set<String> =
        s.lowercase(Locale.US).split(Regex("""[^a-z0-9]+""")).filter { it.length >= 3 }.toSet()

    fun similarity(a: String, b: String): Double {
        val sa = tokenize(a)
        val sb = tokenize(b)
        if (sa.isEmpty() && sb.isEmpty()) return 1.0
        if (sa.isEmpty() || sb.isEmpty()) return 0.0
        val inter = (sa intersect sb).size.toDouble()
        val union = (sa union sb).size.toDouble()
        return inter / union
    }

    fun isNearDuplicate(a: String, b: String, threshold: Double = 0.75): Boolean =
        similarity(a, b) >= threshold
}

/**
 * MS8-03: Streaming Token Throughput & TTFT Tracker.
 */
object StreamingThroughputEngine {
    data class StreamMetrics(val ttftMs: Long, val totalDurationMs: Long, val tokensPerSecond: Double)

    fun compute(startedAtMs: Long, firstTokenAtMs: Long, completedAtMs: Long, outputTokens: Int): StreamMetrics {
        val ttft = (firstTokenAtMs - startedAtMs).coerceAtLeast(0L)
        val total = (completedAtMs - startedAtMs).coerceAtLeast(1L)
        val genSec = ((completedAtMs - firstTokenAtMs).coerceAtLeast(1L)).toDouble() / 1000.0
        val tps = outputTokens.coerceAtLeast(0).toDouble() / genSec
        return StreamMetrics(ttft, total, tps)
    }
}

/**
 * MS8-04: Structured Output Schema Coercer.
 */
object OutputSchemaCoercerEngine {
    fun coerce(raw: Map<String, Any?>): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        for ((k, v) in raw) {
            out[k] = when (v) {
                is String -> {
                    val t = v.trim()
                    when {
                        t.equals("true", ignoreCase = true) -> true
                        t.equals("false", ignoreCase = true) -> false
                        t.matches(Regex("""^-?\d+$""")) -> t.toLongOrNull() ?: v
                        else -> v
                    }
                }
                else -> v
            }
        }
        return out
    }
}

/**
 * MS8-05: Hierarchical Goal-to-Milestone Decomposer.
 */
object GoalDecomposerEngine {
    data class PhasePlan(val phaseIndex: Int, val name: String, val objective: String, val exitCriteria: String)

    fun decompose(goalSummary: String): List<PhasePlan> {
        val clean = goalSummary.trim().ifEmpty { "Evolve workspace safely" }
        return listOf(
            PhasePlan(1, "Audit & Baseline", "Inspect current code and tests for: $clean", "All baseline tests pass and risks documented."),
            PhasePlan(2, "Design & Architecture", "Define modular contracts and data models for: $clean", "Zero circular dependencies and clean schemas."),
            PhasePlan(3, "Implementation", "Build vertical engine + UI changes for: $clean", "Compiles cleanly with 0 compiler warnings."),
            PhasePlan(4, "Verification & Handoff", "Run JVM unit tests, Android Lint, and contract checks.", "100% tests pass and 0 Lint errors."),
        )
    }
}
