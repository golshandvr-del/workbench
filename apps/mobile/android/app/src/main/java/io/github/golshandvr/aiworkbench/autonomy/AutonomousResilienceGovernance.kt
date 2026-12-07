package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.State
import java.io.File
import java.util.Locale

/**
 * Autonomous Resilience Governance (ERR-16 .. ERR-20)
 *
 * Workspace rollback-on-regression guard, stuck-task time & token-burn watchdog,
 * cross-project failure anti-pattern blocker, dependency deadlock auto-breaker,
 * and explainable error-to-resolution audit timeline.
 */

// ---------------------------------------------------------------------------
// ERR-16: Workspace Rollback-on-Regression Guard
// ---------------------------------------------------------------------------
data class WorkspaceChecksumSnapshot(
    val capturedAt: String = State.nowUtc(),
    val fileChecksums: Map<String, Long>,
)

data class RegressionAuditResult(
    val regressed: Boolean,
    val deletedProtectedFiles: List<String>,
    val corruptedEmptyFiles: List<String>,
    val summary: String,
)

object WorkspaceRegressionGuard {
    fun captureSnapshot(workspaceDir: File, relativeFiles: List<String>): WorkspaceChecksumSnapshot {
        val map = LinkedHashMap<String, Long>()
        for (rel in relativeFiles) {
            val f = File(workspaceDir, rel)
            if (f.exists() && f.isFile) {
                map[rel] = simpleChecksum(f)
            }
        }
        return WorkspaceChecksumSnapshot(fileChecksums = map)
    }

    fun detectRegression(
        before: WorkspaceChecksumSnapshot,
        workspaceDir: File,
        allowedDeletions: Set<String> = emptySet(),
    ): RegressionAuditResult {
        val deleted = ArrayList<String>()
        val emptied = ArrayList<String>()
        for ((rel, prevHash) in before.fileChecksums) {
            val f = File(workspaceDir, rel)
            if (!f.exists() && rel !in allowedDeletions) {
                deleted.add(rel)
            } else if (f.exists() && f.length() == 0L && prevHash != 0L) {
                emptied.add(rel)
            }
        }
        val regressed = deleted.isNotEmpty() || emptied.isNotEmpty()
        val summary = if (!regressed) {
            "Workspace regression check passed (${before.fileChecksums.size} protected file(s) intact)."
        } else {
            "Regression detected: deleted=${deleted.joinToString(", ").ifEmpty { "none" }}, truncated=${emptied.joinToString(", ").ifEmpty { "none" }}."
        }
        return RegressionAuditResult(regressed, deleted, emptied, summary)
    }

    private fun simpleChecksum(file: File): Long {
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return 0L
        if (bytes.isEmpty()) return 0L
        var h = 1125899906842597L
        for (b in bytes) {
            h = 31L * h + (b.toInt() and 0xFF)
        }
        return h
    }
}

// ---------------------------------------------------------------------------
// ERR-17: Stuck-Task Time & Token-Burn Watchdog
// ---------------------------------------------------------------------------
data class WatchdogBudgetVerdict(
    val shouldAbort: Boolean,
    val reason: String,
    val recommendPmReplan: Boolean,
)

object StuckTaskBudgetWatchdog {
    fun evaluate(
        elapsedMs: Long,
        timeoutSeconds: Int,
        tokensConsumed: Int,
        maxTokensPerTask: Int,
        repeatedToolCalls: Int,
    ): WatchdogBudgetVerdict {
        val timeoutMs = timeoutSeconds.coerceAtLeast(30) * 1000L
        if (elapsedMs > timeoutMs) {
            return WatchdogBudgetVerdict(
                shouldAbort = true,
                reason = "Task exceeded time budget (${elapsedMs / 1000}s > ${timeoutSeconds}s).",
                recommendPmReplan = true,
            )
        }
        if (maxTokensPerTask > 0 && tokensConsumed > maxTokensPerTask) {
            return WatchdogBudgetVerdict(
                shouldAbort = true,
                reason = "Task exceeded token burn budget ($tokensConsumed > $maxTokensPerTask tokens).",
                recommendPmReplan = true,
            )
        }
        if (repeatedToolCalls >= 4) {
            return WatchdogBudgetVerdict(
                shouldAbort = true,
                reason = "Worker stuck repeating identical tool call $repeatedToolCalls times without progress.",
                recommendPmReplan = true,
            )
        }
        return WatchdogBudgetVerdict(
            shouldAbort = false,
            reason = "Within time, token, and tool-loop budgets.",
            recommendPmReplan = false,
        )
    }
}

// ---------------------------------------------------------------------------
// ERR-18: Cross-Project Failure Anti-Pattern Blocker
// ---------------------------------------------------------------------------
data class PlanningAntiPattern(
    val signature: String,
    val rule: String,
    val occurrences: Int = 1,
)

class FailureAntiPatternRegistry {
    private val patterns = LinkedHashMap<String, PlanningAntiPattern>()

    @Synchronized
    fun recordFromFailure(task: AutonomousTask, error: String) {
        val sig = ErrorSignatureFingerprinter.fingerprint(error, task.failureCategory).fingerprint
        val rule = buildRule(task, error)
        val existing = patterns[sig]
        patterns[sig] = if (existing != null) {
            existing.copy(occurrences = existing.occurrences + 1)
        } else {
            PlanningAntiPattern(signature = sig, rule = rule, occurrences = 1)
        }
    }

    @Synchronized
    fun topConstraints(limit: Int = 5): List<String> =
        patterns.values
            .sortedByDescending { it.occurrences }
            .take(limit)
            .map { "[Seen ${it.occurrences}x] ${it.rule}" }

    private fun buildRule(task: AutonomousTask, error: String): String {
        val lower = error.lowercase(Locale.US)
        return when {
            lower.contains(".apk") || lower.contains("gradlew") ->
                "Do NOT create tasks requiring local Gradle execution or compiled .apk deliverables on Android."
            lower.contains("is not permitted") ->
                "Assign write/edit tasks only to worker templates with 'write_file' permission (e.g. Developer)."
            lower.contains("not found") || lower.contains("does not exist") ->
                "Ensure every referenced source file exists in workspace or is created by an earlier prerequisite task."
            else ->
                "Avoid task contracts similar to '${task.title.take(60)}' that failed with: ${error.take(100)}"
        }
    }
}

// ---------------------------------------------------------------------------
// ERR-19: Dependency Deadlock & Orphan-Task Auto-Breaker
// ---------------------------------------------------------------------------
data class DeadlockBreakResult(
    val tasks: List<AutonomousTask>,
    val removedEdges: List<String>,
    val repairedDanglingIds: List<String>,
    val summary: String,
)

object DependencyDeadlockAutoBreaker {
    fun breakDeadlocks(tasks: List<AutonomousTask>): DeadlockBreakResult {
        val idSet = tasks.map { it.id }.toSet()
        val removedEdges = ArrayList<String>()
        val danglingIds = ArrayList<String>()

        // 1. Strip self-dependencies and dangling non-existent IDs
        var current = tasks.map { t ->
            val bad = t.dependsOn.filter { it == t.id || it !in idSet }
            if (bad.isNotEmpty()) {
                danglingIds.addAll(bad.map { "${t.id}->$it" })
                t.copy(dependsOn = t.dependsOn.filter { it != t.id && it in idSet }, revision = t.revision + 1)
            } else t
        }

        // 2. Iteratively break any remaining dependency cycles by cutting the lowest-priority edge in the cycle
        var guard = 0
        while (guard++ < 20) {
            val cycleIds = TaskScheduler.detectCycles(current)
            if (cycleIds.isEmpty()) break
            val cycleSet = cycleIds.toSet()
            val victim = current
                .filter { it.id in cycleSet }
                .minWithOrNull(compareBy<AutonomousTask> { it.priority }.thenByDescending { it.id })
                ?: break
            val cutDep = victim.dependsOn.firstOrNull { it in cycleSet } ?: break
            removedEdges.add("${victim.id}->$cutDep")
            current = current.map { t ->
                if (t.id == victim.id) {
                    t.copy(dependsOn = t.dependsOn.filterNot { it == cutDep }, revision = t.revision + 1)
                } else t
            }
        }

        val summary = if (removedEdges.isEmpty() && danglingIds.isEmpty()) {
            "DAG verified acyclic with zero dangling prerequisites."
        } else {
            "DAG deadlock auto-breaker removed ${removedEdges.size} cycle edge(s) and ${danglingIds.size} dangling reference(s)."
        }
        return DeadlockBreakResult(current, removedEdges, danglingIds, summary)
    }
}

// ---------------------------------------------------------------------------
// ERR-20: Explainable Error-to-Resolution Audit Timeline
// ---------------------------------------------------------------------------
data class HealingTimelineEntry(
    val timestamp: String = State.nowUtc(),
    val taskId: String,
    val stage: String, // ERROR_DETECTED | SUPERVISOR_DIAGNOSIS | PM_MISSION_PATCH | AUTO_RESUMED
    val detail: String,
)

object ExplainableHealingTimeline {
    fun formatNarrative(
        taskId: String,
        taskTitle: String,
        error: String,
        supervisorDiagnosis: String,
        patchSummary: String,
        resumed: Boolean,
    ): String = buildString {
        appendLine("Autonomous Self-Heal Report for $taskId ($taskTitle):")
        appendLine("1. Error Detected: ${error.take(200)}")
        appendLine("2. Supervisor Diagnosis: $supervisorDiagnosis")
        appendLine("3. PM Mission Map Repair: $patchSummary")
        append("4. Auto-Resume: ${if (resumed) "Mission Map updated and workers automatically resumed without human intervention." else "Escalated to Human Assistance Queue."}")
    }
}
