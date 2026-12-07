package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale
import kotlin.math.exp

// ============================================================================
// MACRO-SPRINT 11 — GROUP A: Agent Autonomy & Self-Healing
// MS11-01: Worker Execution Time-Slice Fairness Scheduler
// MS11-02: Self-Healing Strategy Selector
// MS11-03: Agent Memory Decay & Freshness Scorer
// MS11-04: Autonomous Checkpoint & Resume Marker Engine
// MS11-05: Multi-Agent Write-Conflict Arbitrator Engine
// ============================================================================

/**
 * MS11-01: Worker Execution Time-Slice Fairness Scheduler (interleaves across owners).
 */
object RoundRobinFairScheduler {
    fun scheduleBatch(readyTasks: List<AutonomousTask>, maxBatch: Int): List<AutonomousTask> {
        if (readyTasks.isEmpty() || maxBatch <= 0) return emptyList()
        val buckets = readyTasks
            .sortedByDescending { it.priority }
            .groupBy { it.ownerAgentId.ifBlank { "default" } }
            .mapValues { ArrayDeque(it.value) }
            .toMutableMap()
        val picked = mutableListOf<AutonomousTask>()
        val keys = buckets.keys.sorted()
        while (picked.size < maxBatch) {
            var progressed = false
            for (k in keys) {
                if (picked.size >= maxBatch) break
                val q = buckets[k] ?: continue
                if (q.isNotEmpty()) {
                    picked.add(q.removeFirst())
                    progressed = true
                }
            }
            if (!progressed) break
        }
        return picked
    }
}

/**
 * MS11-02: Self-Healing Strategy Selector.
 */
object HealStrategySelectorEngine {
    data class HealPlaybook(val errorClass: String, val action: String, val autoRecoverable: Boolean)

    fun select(errorText: String): HealPlaybook {
        val low = errorText.lowercase(Locale.US)
        return when {
            low.contains("429") || low.contains("rate limit") ->
                HealPlaybook("RATE_LIMIT", "Switch to next healthy provider via Auto-Failover and apply exponential backoff.", true)
            low.contains("newapi") || low.contains("api level 26") ->
                HealPlaybook("LINT_NEWAPI", "Replace API-26+ call with pure-Kotlin minSdk-24 helper and re-run Lint.", true)
            low.contains("unresolved reference") || low.contains("compilation error") ->
                HealPlaybook("COMPILE_ERROR", "Inspect compiler line, fix import/signature mismatch, and re-run JVM tests.", true)
            low.contains("merge conflict") ->
                HealPlaybook("MERGE_CONFLICT", "Capture snapshot rollback and serialize conflicting tasks.", false)
            else ->
                HealPlaybook("UNKNOWN", "Capture diagnostic log and escalate to Project Manager.", false)
        }
    }
}

/**
 * MS11-03: Agent Memory Decay & Freshness Scorer.
 */
object MemoryFreshnessScorerEngine {
    fun score(ageDays: Double, reuseCount: Int, halfLifeDays: Double = 30.0): Double {
        val decay = exp(-0.693147 * (ageDays.coerceAtLeast(0.0) / halfLifeDays.coerceAtLeast(1.0)))
        val boost = 1.0 + (reuseCount.coerceAtLeast(0) * 0.15)
        return (decay * boost).coerceIn(0.0, 2.0)
    }
}

/**
 * MS11-04: Autonomous Checkpoint & Resume Marker Engine.
 */
object CheckpointResumeEngine {
    data class SprintCheckpoint(val sprintId: String, val completedTaskIds: Set<String>, val remainingTaskIds: List<String>)

    fun createCheckpoint(sprintId: String, tasks: List<AutonomousTask>): SprintCheckpoint {
        val done = tasks.filter { it.status == WorkerTaskStatus.ACCEPTED }.map { it.id }.toSet()
        val rem = tasks.filterNot { it.id in done || it.status == WorkerTaskStatus.CANCELLED }.map { it.id }
        return SprintCheckpoint(sprintId, done, rem)
    }
}

/**
 * MS11-05: Multi-Agent Write-Conflict Arbitrator Engine.
 */
object WriteConflictArbitratorEngine {
    data class ConflictPair(val taskA: String, val taskB: String, val overlappingFiles: List<String>)

    fun detectOverlaps(tasks: List<AutonomousTask>): List<ConflictPair> {
        val pairs = mutableListOf<ConflictPair>()
        for (i in tasks.indices) {
            val aFiles = tasks[i].requiredFiles.toSet()
            if (aFiles.isEmpty()) continue
            for (j in (i + 1) until tasks.size) {
                val overlap = (aFiles intersect tasks[j].requiredFiles.toSet()).sorted()
                if (overlap.isNotEmpty()) {
                    pairs.add(ConflictPair(tasks[i].id, tasks[j].id, overlap))
                }
            }
        }
        return pairs
    }
}
