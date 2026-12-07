package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import java.io.File

/**
 * Dual-Model Adversarial Review (#3), Tap-to-Fix from Screenshot (#4),
 * Cost-Aware Dynamic Model Routing (#6), and Live Model A/B Arena (#7) — v6.0.0.
 */
data class AdversarialReviewPlan(
    val authorModelId: String,
    val reviewerProvider: ProviderConnection,
    val reviewerProfile: ModelProfile,
    val independentModelVerified: Boolean,
    val prompt: String,
)

object DualModelReviewCoordinator {
    /**
     * Selects a DIFFERENT enabled model than [authorModelId] when available to perform
     * independent adversarial security, logic, and edge-case code review.
     */
    fun buildReviewPlan(
        config: GlobalAutonomyConfig,
        authorModelId: String,
        diffs: Map<String, String>,
        nowMs: Long = System.currentTimeMillis(),
    ): AdversarialReviewPlan? {
        val providersById = config.providers.filter { it.enabled }.associateBy { it.id }
        val candidates = config.modelProfiles
            .filter { it.enabled && it.providerId in providersById }
            .map { providersById.getValue(it.providerId) to it }
            .filterNot { it.first.quota.isInCooldown(nowMs) }
        if (candidates.isEmpty()) return null

        val independent = candidates.firstOrNull { it.second.modelId != authorModelId }
        val (prov, prof) = independent ?: candidates.first()
        val diffBlock = diffs.entries.take(8).joinToString("\n\n") { (path, d) ->
            "### $path\n```diff\n${d.take(1800)}\n```"
        }
        val prompt = buildString {
            appendLine("You are an INDEPENDENT ADVERSARIAL CODE REVIEWER. Another AI model ('$authorModelId') wrote these changes.")
            appendLine("Find real bugs, race conditions, null-safety hazards, security flaws, or missing edge cases.")
            appendLine("Output: APPROVE or REQUEST_CHANGES followed by concrete file:line findings.")
            appendLine()
            appendLine(diffBlock.ifBlank { "(No workspace diffs provided)" })
        }
        return AdversarialReviewPlan(
            authorModelId = authorModelId,
            reviewerProvider = prov,
            reviewerProfile = prof,
            independentModelVerified = independent != null,
            prompt = prompt,
        )
    }
}

/** Idea #4: Maps a user-uploaded UI bug screenshot + caption to real workspace layout/Activity files. */
object ScreenshotToFixEngine {
    fun buildUiFixTask(
        state: ProjectAutonomousState,
        userCaption: String,
        screenshotName: String,
        workspaceFiles: List<String>,
        developerAgentId: String = "tpl-developer",
    ): AutonomousTask {
        val uiCandidates = workspaceFiles.filter { f ->
            val l = f.lowercase(Locale.US)
            l.endsWith(".xml") || l.contains("activity") || l.contains("fragment") ||
                l.contains("view") || l.contains("ui") || l.endsWith(".css") || l.endsWith(".html")
        }.take(12)
        val nextNum = state.tasks.size + 1
        return AutonomousTask(
            id = "T$nextNum",
            title = "UI Fix from Screenshot: ${userCaption.take(48).ifBlank { screenshotName }}",
            description = buildString {
                appendLine("User reported a visual/UI bug via screenshot '$screenshotName'.")
                if (userCaption.isNotBlank()) appendLine("User note: $userCaption")
                if (uiCandidates.isNotEmpty()) {
                    appendLine("Candidate UI/layout files to inspect: ${uiCandidates.joinToString(", ")}")
                }
                append("Inspect the relevant UI files, fix the layout/rendering/interaction bug cleanly, validate with check-syntax, and call complete_task.")
            },
            expectedOutput = "Verified UI/layout fix addressing the reported screenshot issue.",
            ownerAgentId = developerAgentId,
            status = WorkerTaskStatus.QUEUED,
            priority = 95,
            allowedPaths = uiCandidates.ifEmpty { listOf("*") },
            validationCommand = "check-syntax",
        )
    }
}

/** Idea #6: Cost-Aware Dynamic Model Routing based on task complexity & budget policy. */
enum class TaskComplexityTier { LOW, MEDIUM, HIGH }

data class DynamicRoutingSelection(
    val complexity: TaskComplexityTier,
    val selected: Pair<ProviderConnection, ModelProfile>?,
    val reason: String,
)

object DynamicCostRouter {
    fun estimateComplexity(task: AutonomousTask, agentRole: String): TaskComplexityTier {
        val text = "${task.title} ${task.description}".lowercase(Locale.US)
        return when {
            task.attemptCount >= 2 || agentRole in setOf("architect", "debugger") ||
                text.contains("architect") || text.contains("security") || text.contains("concurrency") ||
                text.contains("migration") || task.requiredFiles.size >= 4 -> TaskComplexityTier.HIGH
            agentRole == "doc_writer" || text.contains("readme") || text.contains("changelog") ||
                text.contains("yaml") || text.contains("comment") || text.contains("rename") -> TaskComplexityTier.LOW
            else -> TaskComplexityTier.MEDIUM
        }
    }

    fun selectModel(
        config: GlobalAutonomyConfig,
        task: AutonomousTask,
        agentRole: String,
        currentProjectCostUsd: Double = 0.0,
        nowMs: Long = System.currentTimeMillis(),
    ): DynamicRoutingSelection {
        val complexity = estimateComplexity(task, agentRole)
        val providersById = config.providers.filter { it.enabled }.associateBy { it.id }
        val pool = config.modelProfiles
            .filter { it.enabled && it.providerId in providersById }
            .map { providersById.getValue(it.providerId) to it }
            .filterNot { it.first.quota.isInCooldown(nowMs) }
        if (pool.isEmpty()) return DynamicRoutingSelection(complexity, null, "No healthy enabled models available")

        val budgetTight = config.defaultPolicy.maxBudgetUsd > 0.0 &&
            currentProjectCostUsd >= config.defaultPolicy.maxBudgetUsd * 0.75

        val picked = when {
            complexity == TaskComplexityTier.LOW || budgetTight -> {
                pool.minByOrNull { it.second.costPer1kInputUsd + it.second.costPer1kOutputUsd }
            }
            complexity == TaskComplexityTier.HIGH -> {
                pool.sortedWith(
                    compareByDescending<Pair<ProviderConnection, ModelProfile>> { it.first.status == "ok" }
                        .thenByDescending { it.second.maxTokens }
                        .thenBy { it.first.priority },
                ).firstOrNull()
            }
            else -> pool.minByOrNull { it.first.priority }
        }
        val reason = when {
            budgetTight -> "Budget >= 75% used; routed to lowest-cost model (${picked?.second?.displayName})"
            complexity == TaskComplexityTier.LOW -> "LOW complexity task routed to free/cheapest model (${picked?.second?.displayName})"
            complexity == TaskComplexityTier.HIGH -> "HIGH complexity task routed to highest-capability healthy model (${picked?.second?.displayName})"
            else -> "MEDIUM complexity task routed by provider priority (${picked?.second?.displayName})"
        }
        return DynamicRoutingSelection(complexity, picked, reason)
    }
}

/** Idea #7: Live Model Benchmark & A/B Arena comparing 2 models on the same task. */
data class ArenaCandidateOutcome(
    val modelProfileId: String,
    val displayName: String,
    val gatePassed: Boolean,
    val changedFileCount: Int,
    val latencyMs: Long,
    val totalTokens: Int,
    val estimatedCostUsd: Double,
    val summary: String,
)

data class ArenaComparisonReport(
    val taskId: String,
    val candidateA: ArenaCandidateOutcome,
    val candidateB: ArenaCandidateOutcome,
    val winnerProfileId: String,
    val rationale: String,
) {
    fun toMarkdown(): String = buildString {
        appendLine("# Model A/B Arena — Task $taskId")
        appendLine()
        appendLine("| Metric | ${candidateA.displayName} | ${candidateB.displayName} |")
        appendLine("|---|---|---|")
        appendLine("| Quality Gate | ${if (candidateA.gatePassed) "PASS" else "FAIL"} | ${if (candidateB.gatePassed) "PASS" else "FAIL"} |")
        appendLine("| Changed Files | ${candidateA.changedFileCount} | ${candidateB.changedFileCount} |")
        appendLine("| Latency | ${candidateA.latencyMs}ms | ${candidateB.latencyMs}ms |")
        appendLine("| Tokens | ${candidateA.totalTokens} | ${candidateB.totalTokens} |")
        appendLine("| Est. Cost | \$${String.format(Locale.US, "%.4f", candidateA.estimatedCostUsd)} | \$${String.format(Locale.US, "%.4f", candidateB.estimatedCostUsd)} |")
        appendLine()
        appendLine("**Recommended Winner:** `$winnerProfileId` — $rationale")
    }.trimEnd()
}

object ModelArenaEngine {
    fun compare(taskId: String, a: ArenaCandidateOutcome, b: ArenaCandidateOutcome): ArenaComparisonReport {
        val (winner, reason) = when {
            a.gatePassed && !b.gatePassed -> a.modelProfileId to "${a.displayName} passed Quality Gate while ${b.displayName} failed."
            b.gatePassed && !a.gatePassed -> b.modelProfileId to "${b.displayName} passed Quality Gate while ${a.displayName} failed."
            a.estimatedCostUsd < b.estimatedCostUsd * 0.8 && a.latencyMs <= b.latencyMs * 1.25 ->
                a.modelProfileId to "Both passed Quality Gate; ${a.displayName} was significantly cheaper at comparable speed."
            b.estimatedCostUsd < a.estimatedCostUsd * 0.8 && b.latencyMs <= a.latencyMs * 1.25 ->
                b.modelProfileId to "Both passed Quality Gate; ${b.displayName} was significantly cheaper at comparable speed."
            a.latencyMs <= b.latencyMs -> a.modelProfileId to "Both passed Quality Gate; ${a.displayName} finished faster (${a.latencyMs}ms vs ${b.latencyMs}ms)."
            else -> b.modelProfileId to "Both passed Quality Gate; ${b.displayName} finished faster (${b.latencyMs}ms vs ${a.latencyMs}ms)."
        }
        return ArenaComparisonReport(taskId, a, b, winner, reason)
    }
}
