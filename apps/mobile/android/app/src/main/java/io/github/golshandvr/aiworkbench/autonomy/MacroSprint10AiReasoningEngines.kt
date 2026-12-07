package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale
import kotlin.math.ln

// ============================================================================
// MACRO-SPRINT 10 — GROUP A: AI Reasoning, Planning & Evaluation
// MS10-01: Multi-Step Hypothesis & Root-Cause Tree Builder
// MS10-02: Context Relevance TF-IDF File Ranker
// MS10-03: Structured Diff Patch Validator
// MS10-04: Autonomous Escalation Severity Classifier
// MS10-05: Prompt Cost Simulator Across Model Tiers
// ============================================================================

/**
 * MS10-01: Multi-Step Hypothesis & Root-Cause Tree Builder.
 */
object RootCauseTreeEngine {
    data class HypothesisNode(val cause: String, val likelihood: Double, val verificationStep: String)

    data class RootCauseTree(val symptom: String, val hypotheses: List<HypothesisNode>)

    fun build(symptom: String): RootCauseTree {
        val low = symptom.lowercase(Locale.US)
        val nodes = mutableListOf<HypothesisNode>()
        if (low.contains("429") || low.contains("rate")) {
            nodes.add(HypothesisNode("Provider free-tier RPM/TPM quota exhausted", 0.85, "Check ProviderQuotaStatus and enable Auto-Failover."))
        }
        if (low.contains("null") || low.contains("npe")) {
            nodes.add(HypothesisNode("Missing null-guard on optional JSON or state field", 0.80, "Inspect stack trace line and replace unsafe dereference."))
        }
        if (low.contains("lint") || low.contains("newapi")) {
            nodes.add(HypothesisNode("Java/Android API exceeds minSdk 24", 0.90, "Replace API-26+ call with pure-Kotlin or API-24 compatible helper."))
        }
        if (nodes.isEmpty()) {
            nodes.add(HypothesisNode("Logic or environment mismatch in target task", 0.60, "Reproduce with isolated unit test and inspect diagnostic log."))
        }
        return RootCauseTree(symptom, nodes.sortedByDescending { it.likelihood })
    }
}

/**
 * MS10-02: Context Relevance TF-IDF File Ranker.
 */
object TfIdfFileRankerEngine {
    data class RankedFile(val path: String, val score: Double)

    private fun tokens(s: String): List<String> =
        s.lowercase(Locale.US).split(Regex("""[^a-z0-9_]+""")).filter { it.length >= 3 }

    fun rank(workspaceDir: File, query: String, limit: Int = 10): List<RankedFile> {
        val qTerms = tokens(query).distinct()
        if (qTerms.isEmpty()) return emptyList()
        val files = workspaceDir.walkTopDown()
            .filter { it.isFile && it.length() < 256_000 && it.extension in setOf("kt", "java", "py", "ts", "js", "md") && !it.path.contains(".git") }
            .toList()
        if (files.isEmpty()) return emptyList()
        val docs = files.associateWith { tokens(runCatching { it.readText() }.getOrDefault("")) }
        val n = docs.size.toDouble()
        val df = qTerms.associateWith { term -> docs.values.count { term in it }.coerceAtLeast(1) }

        return docs.entries.mapNotNull { (f, words) ->
            if (words.isEmpty()) return@mapNotNull null
            var score = 0.0
            for (term in qTerms) {
                val tf = words.count { it == term }.toDouble() / words.size.toDouble()
                val idf = ln((n + 1.0) / (df[term] ?: 1).toDouble()) + 1.0
                score += tf * idf
            }
            if (score <= 0.0) null else RankedFile(f.relativeTo(workspaceDir).path.replace('\\', '/'), score)
        }.sortedByDescending { it.score }.take(limit)
    }
}

/**
 * MS10-03: Structured Diff Patch Validator.
 */
object PatchIntegrityValidator {
    data class PatchValidation(val valid: Boolean, val hunkCount: Int, val errors: List<String>)

    fun validate(unifiedDiff: String): PatchValidation {
        val lines = unifiedDiff.lines()
        val errors = mutableListOf<String>()
        val hasOld = lines.any { it.startsWith("--- ") }
        val hasNew = lines.any { it.startsWith("+++ ") }
        val hunks = lines.count { it.startsWith("@@ ") && it.contains(" @@") }
        if (!hasOld) errors.add("Missing '--- ' original file header.")
        if (!hasNew) errors.add("Missing '+++ ' modified file header.")
        if (hunks == 0) errors.add("No unified diff '@@ ... @@' hunks found.")
        return PatchValidation(errors.isEmpty(), hunks, errors)
    }
}

/**
 * MS10-04: Autonomous Escalation Severity Classifier.
 */
object EscalationSeverityClassifier {
    enum class Severity { P0_CRITICAL, P1_HIGH, P2_MEDIUM, P3_LOW }

    fun classify(message: String): Severity {
        val low = message.lowercase(Locale.US)
        return when {
            low.contains("secret") || low.contains("credential") || low.contains("data loss") || low.contains("corrupt") -> Severity.P0_CRITICAL
            low.contains("build failed") || low.contains("deadlock") || low.contains("budget") -> Severity.P1_HIGH
            low.contains("timeout") || low.contains("retry") || low.contains("warning") -> Severity.P2_MEDIUM
            else -> Severity.P3_LOW
        }
    }
}

/**
 * MS10-05: Prompt Cost Simulator Across Model Tiers.
 */
object PromptCostSimulatorEngine {
    data class ModelCostEstimate(val profileId: String, val displayName: String, val estimatedUsd: Double)

    fun simulate(profiles: List<ModelProfile>, inputTokens: Int, expectedOutputTokens: Int): List<ModelCostEstimate> =
        profiles.filter { it.enabled }.map { p ->
            val cost = ((inputTokens / 1000.0) * p.costPer1kInputUsd) + ((expectedOutputTokens / 1000.0) * p.costPer1kOutputUsd)
            ModelCostEstimate(p.id, p.displayName, cost)
        }.sortedBy { it.estimatedUsd }
}
