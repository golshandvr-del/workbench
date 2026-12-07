package io.github.golshandvr.aiworkbench.autonomy

// ============================================================================
// MACRO-SPRINT 13 — GROUP A: AI Execution & Context Optimization
// MS13-01: Sliding-Window Context Pinning Manager
// MS13-02: Multi-Model Cost-vs-Quality Pareto Frontier Selector
// MS13-03: Structured Tool-Output Size Guard & Summarizer
// MS13-04: Autonomous Task Dependency Auto-Inferrer
// MS13-05: Worker Output Determinism & Flake Scorer
// ============================================================================

/**
 * MS13-01: Sliding-Window Context Pinning Manager.
 */
class PinnedContextWindowEngine(private val maxTransientItems: Int = 6) {
    private val pinned = linkedMapOf<String, String>()
    private val transientQueue = ArrayDeque<Pair<String, String>>()

    fun pin(id: String, content: String) {
        pinned[id] = content
    }

    fun pushTransient(id: String, content: String) {
        transientQueue.addLast(id to content)
        while (transientQueue.size > maxTransientItems.coerceAtLeast(1)) {
            transientQueue.removeFirst()
        }
    }

    fun renderContext(): String = buildString {
        pinned.forEach { (id, text) -> appendLine("[PINNED:$id] $text") }
        transientQueue.forEach { (id, text) -> appendLine("[RECENT:$id] $text") }
    }.trim()
}

/**
 * MS13-02: Multi-Model Cost-vs-Quality Pareto Frontier Selector.
 */
object ParetoModelSelectorEngine {
    data class ModelPoint(val id: String, val qualityScore: Double, val costUsd: Double, val latencyMs: Long)

    fun paretoFrontier(models: List<ModelPoint>): List<ModelPoint> =
        models.filter { candidate ->
            models.none { other ->
                other.id != candidate.id &&
                    other.qualityScore >= candidate.qualityScore &&
                    other.costUsd <= candidate.costUsd &&
                    other.latencyMs <= candidate.latencyMs &&
                    (other.qualityScore > candidate.qualityScore || other.costUsd < candidate.costUsd || other.latencyMs < candidate.latencyMs)
            }
        }
}

/**
 * MS13-03: Structured Tool-Output Size Guard & Summarizer (head + tail).
 */
object ToolOutputTruncatorEngine {
    fun truncate(rawOutput: String, maxLines: Int = 80): String {
        val lines = rawOutput.lines()
        if (lines.size <= maxLines) return rawOutput
        val headCount = (maxLines / 2).coerceAtLeast(1)
        val tailCount = (maxLines - headCount).coerceAtLeast(1)
        val omitted = lines.size - headCount - tailCount
        return buildString {
            lines.take(headCount).forEach { appendLine(it) }
            appendLine("... [$omitted line(s) omitted] ...")
            lines.takeLast(tailCount).forEach { appendLine(it) }
        }.trimEnd()
    }
}

/**
 * MS13-04: Autonomous Task Dependency Auto-Inferrer.
 */
object DependencyAutoInferrerEngine {
    fun inferMissingDeps(tasks: List<AutonomousTask>): Map<String, List<String>> {
        val ids = tasks.map { it.id }
        val result = linkedMapOf<String, List<String>>()
        for (t in tasks) {
            val inferred = ids.filter { otherId ->
                otherId != t.id &&
                    otherId !in t.dependsOn &&
                    (t.description.contains(otherId) || t.title.contains(otherId))
            }
            if (inferred.isNotEmpty()) result[t.id] = inferred
        }
        return result
    }
}

/**
 * MS13-05: Worker Output Determinism & Flake Scorer.
 */
object OutputStabilityScorerEngine {
    fun consistencyRatio(outputs: List<String>): Double {
        if (outputs.size <= 1) return 1.0
        val normalized = outputs.map { it.trim() }
        val topFreq = normalized.groupingBy { it }.eachCount().values.maxOrNull() ?: 1
        return topFreq.toDouble() / normalized.size.toDouble()
    }
}
