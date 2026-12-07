package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 5 — GROUP A: Data & AI Operations
// MS5-01: Token Cost-Per-Feature Attribution Engine
// MS5-02: Prompt Quality & Clarity Scorer
// MS5-03: LLM Hallucination & Unverified-File Guard
// MS5-04: Structured JSON Output Auto-Repairer
// MS5-05: Model Context-Window Fit Estimator
// ============================================================================

/**
 * MS5-01: Token Cost-Per-Feature Attribution Engine.
 */
object FeatureCostAttributionEngine {
    data class CategorySpend(val category: String, val usd: Double, val sharePercent: Double)

    data class AttributionReport(val totalUsd: Double, val breakdown: List<CategorySpend>) {
        fun toMarkdown(): String = buildString {
            appendLine("## Feature Cost Attribution")
            appendLine("- **Total Spend:** \$${String.format(Locale.US, "%.4f", totalUsd)}")
            breakdown.forEach {
                appendLine("- **${it.category}:** \$${String.format(Locale.US, "%.4f", it.usd)} (${String.format(Locale.US, "%.1f", it.sharePercent)}%)")
            }
        }
    }

    private fun categorize(taskTitle: String): String {
        val t = taskTitle.lowercase(Locale.US)
        return when {
            t.contains("test") || t.contains("qa") -> "Testing & QA"
            t.contains("sec") || t.contains("auth") || t.contains("vault") -> "Security"
            t.contains("ui") || t.contains("layout") || t.contains("screen") -> "UI & UX"
            t.contains("doc") || t.contains("readme") -> "Documentation"
            else -> "Core Engineering"
        }
    }

    fun analyze(state: ProjectAutonomousState): AttributionReport {
        val taskById = state.tasks.associateBy { it.id }
        val sums = linkedMapOf<String, Double>()
        for (u in state.usage) {
            val cat = categorize(taskById[u.taskId]?.title.orEmpty())
            sums[cat] = (sums[cat] ?: 0.0) + u.estimatedCostUsd
        }
        val total = sums.values.sum()
        val breakdown = sums.entries.sortedByDescending { it.value }.map { (k, v) ->
            val pct = if (total > 0.0) (v / total) * 100.0 else 0.0
            CategorySpend(k, v, pct)
        }
        return AttributionReport(total, breakdown)
    }
}

/**
 * MS5-02: Prompt Quality & Clarity Scorer.
 */
object PromptQualityScorerEngine {
    data class PromptScore(val score: Int, val warnings: List<String>, val grade: String)

    fun score(prompt: String): PromptScore {
        val t = prompt.trim()
        val warnings = mutableListOf<String>()
        var pts = 100
        if (t.length < 25) {
            pts -= 35
            warnings.add("Prompt is very short; add target files, constraints, or expected behavior.")
        }
        if (Regex("""\b(fix it|make it better|do something|improve stuff)\b""", RegexOption.IGNORE_CASE).containsMatchIn(t)) {
            pts -= 25
            warnings.add("Contains vague directive; specify concrete acceptance criteria.")
        }
        if (!t.contains(".") && !t.contains("\n") && t.length > 180) {
            pts -= 10
            warnings.add("Long run-on prompt; break into numbered requirements.")
        }
        val finalPts = pts.coerceIn(0, 100)
        val grade = when {
            finalPts >= 85 -> "A"
            finalPts >= 70 -> "B"
            finalPts >= 50 -> "C"
            else -> "D"
        }
        return PromptScore(finalPts, warnings, grade)
    }
}

/**
 * MS5-03: LLM Hallucination & Unverified-File Guard.
 */
object HallucinationFileGuardEngine {
    data class VerificationResult(
        val verifiedPaths: List<String>,
        val hallucinatedPaths: List<String>,
        val allVerified: Boolean,
    )

    fun verifyClaimedPaths(workspaceDir: File, claimedPaths: List<String>): VerificationResult {
        val verified = mutableListOf<String>()
        val missing = mutableListOf<String>()
        val rootCanon = workspaceDir.canonicalPath
        for (raw in claimedPaths.distinct()) {
            val clean = raw.trim().removePrefix("./")
            if (clean.isEmpty()) continue
            val f = File(workspaceDir, clean)
            val inBounds = runCatching { f.canonicalPath.startsWith(rootCanon) }.getOrDefault(false)
            if (inBounds && f.exists()) verified.add(clean) else missing.add(clean)
        }
        return VerificationResult(verified, missing, missing.isEmpty())
    }
}

/**
 * MS5-04: Structured JSON Output Auto-Repairer.
 */
object JsonOutputRepairEngine {
    fun repair(rawModelOutput: String): String {
        var s = rawModelOutput.trim()
        // Strip markdown code fences if present
        val fenceRe = Regex("""```(?:json)?\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)
        fenceRe.find(s)?.let { s = it.groupValues[1].trim() }
        // Extract outermost {...} or [...]
        val objStart = s.indexOf('{')
        val arrStart = s.indexOf('[')
        val start = listOf(objStart, arrStart).filter { it >= 0 }.minOrNull() ?: return s
        val endChar = if (s[start] == '{') '}' else ']'
        val end = s.lastIndexOf(endChar)
        if (end > start) s = s.substring(start, end + 1)
        // Remove trailing commas before } or ]
        s = s.replace(Regex(""",\s*([}\]])"""), "$1")
        return s.trim()
    }
}

/**
 * MS5-05: Model Context-Window Fit Estimator.
 */
object ContextWindowFitEngine {
    data class FitAssessment(
        val estimatedInputTokens: Int,
        val reservedOutputTokens: Int,
        val contextLimitTokens: Int,
        val fits: Boolean,
        val utilizationPercent: Double,
    )

    fun evaluate(promptText: String, contextLimitTokens: Int, reservedOutputTokens: Int = 2048): FitAssessment {
        val inputTok = ((promptText.length + 3) / 4).coerceAtLeast(0)
        val total = inputTok + reservedOutputTokens
        val limit = contextLimitTokens.coerceAtLeast(1024)
        val util = (total.toDouble() / limit.toDouble()) * 100.0
        return FitAssessment(inputTok, reservedOutputTokens, limit, total <= limit, util)
    }
}
