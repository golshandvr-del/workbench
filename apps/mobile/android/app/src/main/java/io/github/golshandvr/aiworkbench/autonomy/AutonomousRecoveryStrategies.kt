package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

/**
 * Autonomous Recovery Strategies (ERR-11 .. ERR-15)
 *
 * Adaptive worker-level self-healing: automatic model-tier escalation on repeated failure,
 * smart partial-progress salvaging, tool-permission & role auto-negotiation,
 * built-in validation-command synthesis, and flaky-API circuit-isolated rerouting.
 */

// ---------------------------------------------------------------------------
// ERR-11: Automatic Model-Tier Escalation on Repeated Failure
// ---------------------------------------------------------------------------
data class ModelEscalationDecision(
    val escalated: Boolean,
    val selectedCandidate: Pair<ProviderConnection, ModelProfile>?,
    val reason: String,
)

object ModelTierEscalator {
    /**
     * When a task is on retry attempt >= 2 and multiple model candidates exist, promotes the
     * task to the highest-capability (largest context / highest tier) model profile instead
     * of repeating the same weak or fast-tier model.
     */
    fun selectForAttempt(
        attemptCount: Int,
        currentCandidate: Pair<ProviderConnection, ModelProfile>,
        allCandidates: List<Pair<ProviderConnection, ModelProfile>>,
    ): ModelEscalationDecision {
        if (attemptCount < 2 || allCandidates.size <= 1) {
            return ModelEscalationDecision(
                escalated = false,
                selectedCandidate = currentCandidate,
                reason = "Attempt #$attemptCount uses default routed model (${currentCandidate.second.modelId}).",
            )
        }
        val ranked = allCandidates.sortedWith(
            compareByDescending<Pair<ProviderConnection, ModelProfile>> { scoreCapability(it.second) }
                .thenByDescending { it.second.contextLimit },
        )
        val best = ranked.first()
        val escalated = best.second.id != currentCandidate.second.id
        return ModelEscalationDecision(
            escalated = escalated,
            selectedCandidate = best,
            reason = if (escalated) {
                "Escalated attempt #$attemptCount from '${currentCandidate.second.displayName}' to stronger model '${best.second.displayName}'."
            } else {
                "Already using highest-capability model '${best.second.displayName}'."
            },
        )
    }

    private fun scoreCapability(p: ModelProfile): Int {
        val m = p.modelId.lowercase(Locale.US)
        var score = (p.costPer1kOutputUsd * 100.0).toInt().coerceIn(0, 200)
        if (m.contains("pro") || m.contains("opus") || m.contains("sonnet") || m.contains("gpt-5") || m.contains("o3") || m.contains("o1") || m.contains("reasoner")) {
            score += 100
        }
        if (m.contains("mini") || m.contains("flash-lite") || m.contains("nano") || m.contains("haiku")) {
            score -= 40
        }
        return score
    }
}

// ---------------------------------------------------------------------------
// ERR-12: Smart Partial-Progress Salvager
// ---------------------------------------------------------------------------
data class SalvageReport(
    val validCompletedFiles: List<String>,
    val missingRequiredFiles: List<String>,
    val salvageRatio: Double,
    val deltaDirective: String,
)

object PartialProgressSalvager {
    fun analyze(
        requiredFiles: List<String>,
        changedFiles: List<String>,
        workspaceDir: File,
    ): SalvageReport {
        val validCompleted = ArrayList<String>()
        val missing = ArrayList<String>()
        for (req in requiredFiles) {
            if (QualityGate.hasMatchingDeliverable(workspaceDir, req)) {
                validCompleted.add(req)
            } else {
                missing.add(req)
            }
        }
        val extraProduced = changedFiles.filter { it !in validCompleted && File(workspaceDir, it).exists() }
        val totalExpected = requiredFiles.size.coerceAtLeast(1)
        val ratio = (validCompleted.size.toDouble() / totalExpected.toDouble()).coerceIn(0.0, 1.0)
        val directive = buildString {
            if (validCompleted.isNotEmpty() || extraProduced.isNotEmpty()) {
                append("PARTIAL PROGRESS SALVAGED: Already produced ")
                append((validCompleted + extraProduced).distinct().take(8).joinToString(", "))
                append(". ")
            }
            if (missing.isNotEmpty()) {
                append("Focus ONLY on writing/fixing the remaining missing deliverable(s): ")
                append(missing.joinToString(", "))
                append(", then run check-syntax and call complete_task.")
            } else {
                append("All required files exist; fix only the reported validation error and call complete_task.")
            }
        }
        return SalvageReport(
            validCompletedFiles = validCompleted,
            missingRequiredFiles = missing,
            salvageRatio = ratio,
            deltaDirective = directive,
        )
    }
}

// ---------------------------------------------------------------------------
// ERR-13: Tool-Permission & Role Auto-Negotiator
// ---------------------------------------------------------------------------
data class PermissionNegotiationResult(
    val resolved: Boolean,
    val targetAgentId: String,
    val expandedTools: List<String>,
    val summary: String,
)

object ToolPermissionAutoNegotiator {
    private val TOOL_NAME_REGEX = Regex("tool\\s+['\"`]?([a-z_]+)['\"`]?\\s+is not permitted", RegexOption.IGNORE_CASE)

    fun negotiate(
        task: AutonomousTask,
        error: String,
        agents: Map<String, AgentTemplate>,
    ): PermissionNegotiationResult {
        val deniedTool = TOOL_NAME_REGEX.find(error)?.groupValues?.getOrNull(1)?.lowercase(Locale.US) ?: "write_file"
        val specialist = agents.values.firstOrNull { a ->
            a.enabled && a.id != task.ownerAgentId && deniedTool in a.allowedTools
        } ?: agents.values.firstOrNull { a ->
            a.enabled && a.role == "developer" && "write_file" in a.allowedTools
        }
        if (specialist != null) {
            return PermissionNegotiationResult(
                resolved = true,
                targetAgentId = specialist.id,
                expandedTools = (task.allowedTools + deniedTool + listOf("run_validation", "complete_task")).distinct(),
                summary = "Negotiated tool '$deniedTool' by reassigning ${task.id} to specialist '${specialist.name}'.",
            )
        }
        // Fallback: grant minimal safe workspace tool to current task if it's in the safe worker allowlist
        val safeAllowlist = AgentTemplate.DEFAULT_WORKER_TOOLS.toSet()
        if (deniedTool in safeAllowlist) {
            return PermissionNegotiationResult(
                resolved = true,
                targetAgentId = task.ownerAgentId,
                expandedTools = (task.allowedTools + deniedTool).distinct(),
                summary = "Expanded task-level allowlist to include safe tool '$deniedTool'.",
            )
        }
        return PermissionNegotiationResult(
            resolved = false,
            targetAgentId = task.ownerAgentId,
            expandedTools = task.allowedTools,
            summary = "Cannot safely grant '$deniedTool' automatically; requires PM replan or human approval.",
        )
    }
}

// ---------------------------------------------------------------------------
// ERR-14: Validation-Command Auto-Synthesizer
// ---------------------------------------------------------------------------
object ValidationCommandAutoSynthesizer {
    fun synthesizeForFiles(files: List<String>): String {
        val lowerFiles = files.map { it.trim().lowercase(Locale.US) }
        return when {
            lowerFiles.isNotEmpty() && lowerFiles.all { it.endsWith(".json") } -> "validate-json"
            lowerFiles.isNotEmpty() && lowerFiles.all { it.endsWith(".xml") } -> "validate-xml"
            lowerFiles.isNotEmpty() && lowerFiles.all { it.endsWith(".yml") || it.endsWith(".yaml") } -> "validate-yaml"
            lowerFiles.any { it.endsWith(".kt") || it.endsWith(".java") || it.endsWith(".py") || it.endsWith(".js") || it.endsWith(".ts") } -> "check-syntax"
            else -> "check-files"
        }
    }
}

// ---------------------------------------------------------------------------
// ERR-15: Flaky-API Circuit-Isolated Rerouter
// ---------------------------------------------------------------------------
data class ProviderRerouteDecision(
    val isTransient: Boolean,
    val backoffMs: Long,
    val quarantineProviderId: String?,
    val nextProviderId: String?,
    val summary: String,
)

object FlakyApiCircuitRerouter {
    private val TRANSIENT_HINTS = listOf(
        "429", "rate limit", "too many requests", "502", "503", "504",
        "timeout", "timed out", "connection reset", "temporarily unavailable", "overloaded",
    )

    fun evaluate(
        error: String,
        failedProviderId: String,
        attemptCount: Int,
        availableProviderIds: List<String>,
    ): ProviderRerouteDecision {
        val lower = error.lowercase(Locale.US)
        val isTransient = TRANSIENT_HINTS.any { lower.contains(it) }
        if (!isTransient) {
            return ProviderRerouteDecision(
                isTransient = false,
                backoffMs = 0L,
                quarantineProviderId = null,
                nextProviderId = null,
                summary = "Non-transient provider error; standard recovery applies.",
            )
        }
        val baseBackoff = (1500L * (1 shl (attemptCount.coerceIn(1, 3) - 1))).coerceIn(1500L, 9000L)
        val alternate = availableProviderIds.firstOrNull { it != failedProviderId }
        return ProviderRerouteDecision(
            isTransient = true,
            backoffMs = if (alternate != null) 1000L else baseBackoff,
            quarantineProviderId = failedProviderId.ifBlank { null },
            nextProviderId = alternate,
            summary = if (alternate != null) {
                "Transient API error on '$failedProviderId'; quarantining provider and rerouting to '$alternate' after 1s."
            } else {
                "Transient API error; applying isolated ${baseBackoff / 1000}s backoff without tripping global circuit breaker."
            },
        )
    }
}
