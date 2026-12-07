package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale
import kotlin.math.ceil

// ============================================================================
// MACRO-SPRINT 9 — GROUP A: AI Safety, Evaluation & Guardrails
// MS9-01: Agent Output Grounding & Citation Verifier
// MS9-02: Token Budget Allocation Planner Across Subtasks
// MS9-03: Multi-Provider Latency Percentile (P50/P95/P99) Calculator
// MS9-04: Deterministic Rubric-Based Answer Evaluator
// MS9-05: Safe Markdown Table & Code-Block Sanitizer
// ============================================================================

/**
 * MS9-01: Agent Output Grounding & Citation Verifier.
 */
object OutputGroundingVerifierEngine {
    data class GroundingReport(val totalCitedUrls: Int, val verifiedUrls: List<String>, val ungroundedUrls: List<String>, val fullyGrounded: Boolean)

    private val URL_RE = Regex("""https?://[^\s)\]"'<>]+""")

    fun verifyUrls(outputText: String, evidenceCorpus: String): GroundingReport {
        val cited = URL_RE.findAll(outputText).map { it.value.trimEnd('.', ',') }.distinct().toList()
        val verified = cited.filter { evidenceCorpus.contains(it) }
        val ungrounded = cited.filterNot { evidenceCorpus.contains(it) }
        return GroundingReport(cited.size, verified, ungrounded, ungrounded.isEmpty())
    }
}

/**
 * MS9-02: Token Budget Allocation Planner Across Subtasks.
 */
object TokenBudgetAllocatorEngine {
    fun allocate(tasks: List<AutonomousTask>, totalTokenBudget: Int): Map<String, Int> {
        if (tasks.isEmpty() || totalTokenBudget <= 0) return emptyMap()
        val weights = tasks.associate { it.id to (it.priority.coerceAtLeast(1) + it.requiredFiles.size * 10) }
        val sumW = weights.values.sum().coerceAtLeast(1)
        return weights.mapValues { (_, w) -> ((w.toDouble() / sumW.toDouble()) * totalTokenBudget).toInt().coerceAtLeast(256) }
    }
}

/**
 * MS9-03: Multi-Provider Latency Percentile (P50/P95/P99) Calculator.
 */
object LatencyPercentileCalculator {
    data class PercentileStats(val count: Int, val p50Ms: Long, val p95Ms: Long, val p99Ms: Long, val maxMs: Long)

    private fun pct(sorted: List<Long>, p: Double): Long {
        if (sorted.isEmpty()) return 0L
        val idx = (ceil((p / 100.0) * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }

    fun compute(latenciesMs: List<Long>): PercentileStats {
        if (latenciesMs.isEmpty()) return PercentileStats(0, 0L, 0L, 0L, 0L)
        val s = latenciesMs.sorted()
        return PercentileStats(s.size, pct(s, 50.0), pct(s, 95.0), pct(s, 99.0), s.last())
    }
}

/**
 * MS9-04: Deterministic Rubric-Based Answer Evaluator.
 */
object AnswerRubricEvaluatorEngine {
    data class Rubric(
        val requiredTerms: List<String> = emptyList(),
        val forbiddenTerms: List<String> = emptyList(),
        val minLength: Int = 0,
        val maxLength: Int = Int.MAX_VALUE,
    )

    data class RubricScore(val score: Int, val passed: Boolean, val failures: List<String>)

    fun evaluate(answer: String, rubric: Rubric): RubricScore {
        val low = answer.lowercase(Locale.US)
        val failures = mutableListOf<String>()
        if (answer.length < rubric.minLength) failures.add("Answer shorter than minLength (${answer.length} < ${rubric.minLength}).")
        if (answer.length > rubric.maxLength) failures.add("Answer longer than maxLength (${answer.length} > ${rubric.maxLength}).")
        rubric.requiredTerms.forEach { term ->
            if (!low.contains(term.lowercase(Locale.US))) failures.add("Missing required term '$term'.")
        }
        rubric.forbiddenTerms.forEach { term ->
            if (low.contains(term.lowercase(Locale.US))) failures.add("Contains forbidden term '$term'.")
        }
        val totalChecks = (2 + rubric.requiredTerms.size + rubric.forbiddenTerms.size).coerceAtLeast(1)
        val score = (((totalChecks - failures.size).coerceAtLeast(0)) * 100) / totalChecks
        return RubricScore(score, failures.isEmpty(), failures)
    }
}

/**
 * MS9-05: Safe Markdown Table & Code-Block Sanitizer.
 */
object MarkdownSanitizerEngine {
    fun balanceCodeFences(markdown: String): String {
        val fenceCount = markdown.lines().count { it.trimStart().startsWith("```") }
        return if (fenceCount % 2 != 0) "$markdown\n```" else markdown
    }
}
