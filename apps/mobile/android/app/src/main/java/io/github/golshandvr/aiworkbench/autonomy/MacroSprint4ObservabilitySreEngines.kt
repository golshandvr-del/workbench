package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 4 — GROUP B: Observability, SRE & Performance Engineering
// MS4-06: Structured Log Quality & PII-Leak Linter
// MS4-07: SLO Error-Budget & Burn-Rate Calculator
// MS4-08: Memory Leak & Unclosed Resource Pattern Scanner
// MS4-09: Main-Thread Blocking Call Detector for Android
// MS4-10: Canary Rollout & Auto-Rollback Decision Engine
// ============================================================================

/**
 * MS4-06: Structured Log Quality & PII-Leak Linter.
 */
object LogQualityAuditorEngine {
    data class LogIssue(val file: String, val lineNumber: Int, val severity: String, val detail: String)

    private val LOG_CALL_RE = Regex("""(?:Log\.[dview]|println|logger\.(?:info|debug|warn|error))\s*\(""")
    private val SENSITIVE_VAR_RE = Regex("""\b(password|passwd|secret|apiKey|api_key|accessToken|privateKey)\b""", RegexOption.IGNORE_CASE)

    fun scan(workspaceDir: File): List<LogIssue> {
        val out = mutableListOf<LogIssue>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    if (LOG_CALL_RE.containsMatchIn(line) && SENSITIVE_VAR_RE.containsMatchIn(line)) {
                        out.add(LogIssue(rel, idx + 1, "HIGH", "Sensitive identifier referenced inside log statement: ${line.trim().take(100)}"))
                    }
                }
            }
        return out
    }
}

/**
 * MS4-07: SLO Error-Budget & Burn-Rate Calculator.
 */
object SloErrorBudgetEngine {
    data class SloReport(
        val totalRequests: Int,
        val failedRequests: Int,
        val observedAvailabilityPercent: Double,
        val targetSloPercent: Double,
        val remainingErrorBudgetPercent: Double,
        val healthy: Boolean,
        val markdown: String,
    )

    fun evaluate(totalRequests: Int, failedRequests: Int, targetSloPercent: Double = 99.0): SloReport {
        val safeTotal = totalRequests.coerceAtLeast(1)
        val safeFailed = failedRequests.coerceIn(0, safeTotal)
        val avail = ((safeTotal - safeFailed).toDouble() / safeTotal.toDouble()) * 100.0
        val allowedErrorPct = (100.0 - targetSloPercent).coerceAtLeast(0.001)
        val actualErrorPct = 100.0 - avail
        val remainingBudget = (((allowedErrorPct - actualErrorPct) / allowedErrorPct) * 100.0).coerceIn(0.0, 100.0)
        val ok = avail >= targetSloPercent
        val md = buildString {
            appendLine("## SLO & Error-Budget Report")
            appendLine("- **Observed Availability:** ${String.format(Locale.US, "%.2f", avail)}% (Target: ${String.format(Locale.US, "%.2f", targetSloPercent)}%)")
            appendLine("- **Remaining Error Budget:** ${String.format(Locale.US, "%.1f", remainingBudget)}% (${if (ok) "HEALTHY" else "BUDGET EXHAUSTED"})")
        }.trim()
        return SloReport(totalRequests, safeFailed, avail, targetSloPercent, remainingBudget, ok, md)
    }
}

/**
 * MS4-08: Memory Leak & Unclosed Resource Pattern Scanner.
 */
object ResourceLeakScannerEngine {
    data class ResourceLeakHint(val file: String, val lineNumber: Int, val resourceType: String)

    private val OPEN_RE = Regex("""\b(FileInputStream|FileOutputStream|ZipInputStream|Socket|ServerSocket)\s*\(""")

    fun scan(workspaceDir: File): List<ResourceLeakHint> {
        val hints = mutableListOf<ResourceLeakHint>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
                lines.forEachIndexed { idx, line ->
                    val m = OPEN_RE.find(line) ?: return@forEachIndexed
                    val window = lines.subList(idx, (idx + 4).coerceAtMost(lines.size)).joinToString(" ")
                    if (!window.contains(".use") && !window.contains("finally") && !window.contains("close()")) {
                        hints.add(ResourceLeakHint(rel, idx + 1, m.groupValues[1]))
                    }
                }
            }
        return hints
    }
}

/**
 * MS4-09: Main-Thread Blocking Call Detector for Android Activities.
 */
object MainThreadBlockingDetector {
    data class BlockingCallHit(val file: String, val lineNumber: Int, val call: String)

    private val BLOCKING_RE = Regex("""\b(Thread\.sleep|openConnection\s*\(\)|readBytes\s*\(\))""")

    fun scan(workspaceDir: File): List<BlockingCallHit> {
        val out = mutableListOf<BlockingCallHit>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith("Activity.kt") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
                lines.forEachIndexed { idx, line ->
                    val m = BLOCKING_RE.find(line) ?: return@forEachIndexed
                    val prevCtx = lines.subList((idx - 6).coerceAtLeast(0), idx + 1).joinToString(" ")
                    if (!prevCtx.contains("executor.execute") && !prevCtx.contains("Thread {") && !prevCtx.contains("Dispatchers.IO")) {
                        out.add(BlockingCallHit(rel, idx + 1, m.groupValues[1]))
                    }
                }
            }
        return out
    }
}

/**
 * MS4-10: Canary Rollout & Auto-Rollback Decision Engine.
 */
object CanaryRolloutDecisionEngine {
    enum class Decision { PROMOTE, HOLD, ROLLBACK }

    data class CanaryEvaluation(val decision: Decision, val reason: String)

    fun evaluate(
        baselineCrashRatePct: Double,
        canaryCrashRatePct: Double,
        baselineP95Ms: Double,
        canaryP95Ms: Double,
        minCanarySessions: Int = 100,
        observedCanarySessions: Int = 100,
    ): CanaryEvaluation {
        if (observedCanarySessions < minCanarySessions) {
            return CanaryEvaluation(Decision.HOLD, "Insufficient canary sample size ($observedCanarySessions / $minCanarySessions sessions).")
        }
        if (canaryCrashRatePct > baselineCrashRatePct + 0.5 || canaryCrashRatePct >= 2.0) {
            return CanaryEvaluation(Decision.ROLLBACK, "Canary crash rate (${String.format(Locale.US, "%.2f", canaryCrashRatePct)}%) exceeds safe threshold vs baseline (${String.format(Locale.US, "%.2f", baselineCrashRatePct)}%).")
        }
        if (baselineP95Ms > 0.0 && canaryP95Ms > baselineP95Ms * 1.25) {
            return CanaryEvaluation(Decision.HOLD, "Canary P95 latency regressed >25% (${String.format(Locale.US, "%.0f", canaryP95Ms)}ms vs ${String.format(Locale.US, "%.0f", baselineP95Ms)}ms).")
        }
        return CanaryEvaluation(Decision.PROMOTE, "Canary crash rate and P95 latency are within SLO bounds — safe to promote.")
    }
}
