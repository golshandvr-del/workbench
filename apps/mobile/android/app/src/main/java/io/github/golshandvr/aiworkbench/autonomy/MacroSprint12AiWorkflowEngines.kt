package io.github.golshandvr.aiworkbench.autonomy

import java.security.MessageDigest
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 12 — GROUP A: AI Workflow & Prompt Operations
// MS12-01: Autonomous Task Batching & Dependency Wave Planner
// MS12-02: Prompt PII Pre-Send Redaction Guard
// MS12-03: Response Truncation & Incomplete-Code Detector
// MS12-04: Model Fallback Chain Health Validator
// MS12-05: Deterministic Prompt A/B Hash Bucketer
// ============================================================================

/**
 * MS12-01: Autonomous Task Batching & Dependency Wave Planner.
 */
object DagWavePlannerEngine {
    data class ExecutionWave(val waveNumber: Int, val taskIds: List<String>)

    fun planWaves(tasks: List<AutonomousTask>): List<ExecutionWave> {
        val remaining = tasks.associateBy { it.id }.toMutableMap()
        val done = mutableSetOf<String>()
        val waves = mutableListOf<ExecutionWave>()
        var waveNum = 1
        while (remaining.isNotEmpty()) {
            val ready = remaining.values
                .filter { t -> t.dependsOn.all { dep -> dep in done || dep !in remaining } }
                .sortedByDescending { it.priority }
                .map { it.id }
            if (ready.isEmpty()) break // cycle guard
            waves.add(ExecutionWave(waveNum++, ready))
            ready.forEach { id ->
                remaining.remove(id)
                done.add(id)
            }
        }
        return waves
    }
}

/**
 * MS12-02: Prompt PII Pre-Send Redaction Guard.
 */
object PromptPiiPreSendGuard {
    data class RedactionResult(val sanitizedPrompt: String, val redactedCount: Int)

    private val EMAIL_RE = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val CARD_RE = Regex("""\b(?:4\d{3}|5[1-5]\d{2})[- ]?\d{4}[- ]?\d{4}[- ]?\d{4}\b""")
    private val SSN_RE = Regex("""\b\d{3}-\d{2}-\d{4}\b""")

    fun redact(prompt: String): RedactionResult {
        var count = 0
        var out = prompt
        for ((re, token) in listOf(CARD_RE to "[REDACTED_CARD]", SSN_RE to "[REDACTED_ID]", EMAIL_RE to "[REDACTED_EMAIL]")) {
            val matches = re.findAll(out).count()
            if (matches > 0) {
                count += matches
                out = out.replace(re, token)
            }
        }
        return RedactionResult(out, count)
    }
}

/**
 * MS12-03: Response Truncation & Incomplete-Code Detector.
 */
object ResponseTruncationDetector {
    data class TruncationCheck(val likelyTruncated: Boolean, val reasons: List<String>)

    fun check(responseText: String): TruncationCheck {
        val reasons = mutableListOf<String>()
        val fences = responseText.lines().count { it.trimStart().startsWith("```") }
        if (fences % 2 != 0) reasons.add("Unclosed markdown code fence.")
        var braceBalance = 0
        for (c in responseText) {
            if (c == '{') braceBalance++
            else if (c == '}') braceBalance--
        }
        if (braceBalance > 0) reasons.add("Unclosed curly braces (balance=$braceBalance).")
        return TruncationCheck(reasons.isNotEmpty(), reasons)
    }
}

/**
 * MS12-04: Model Fallback Chain Health Validator.
 */
object FallbackChainValidatorEngine {
    data class ChainAudit(val healthy: Boolean, val warnings: List<String>)

    fun validate(config: GlobalAutonomyConfig): ChainAudit {
        val warnings = mutableListOf<String>()
        val enabledProvs = config.providers.filter { it.enabled }
        val enabledProfiles = config.modelProfiles.filter { it.enabled }
        if (enabledProvs.size < 2) warnings.add("Fewer than 2 enabled providers — Auto-Failover has no backup.")
        if (enabledProfiles.isEmpty()) warnings.add("No enabled model profiles configured.")
        val provIds = enabledProvs.map { it.id }.toSet()
        val orphaned = enabledProfiles.filter { it.providerId !in provIds }
        if (orphaned.isNotEmpty()) warnings.add("${orphaned.size} enabled profile(s) reference disabled/missing providers.")
        return ChainAudit(warnings.isEmpty(), warnings)
    }
}

/**
 * MS12-05: Deterministic Prompt A/B Hash Bucketer.
 */
object PromptExperimentBucketer {
    enum class Bucket { CONTROL, VARIANT }

    fun assign(experimentId: String, subjectId: String, variantPercent: Int = 50): Bucket {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$experimentId:$subjectId".toByteArray(Charsets.UTF_8))
        val slot = ((digest[0].toInt() and 0xFF) * 256 + (digest[1].toInt() and 0xFF)) % 100
        return if (slot < variantPercent.coerceIn(0, 100)) Bucket.VARIANT else Bucket.CONTROL
    }
}
