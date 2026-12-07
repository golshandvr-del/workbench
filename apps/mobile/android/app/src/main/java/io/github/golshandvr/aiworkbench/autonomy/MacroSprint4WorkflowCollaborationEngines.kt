package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 4 — GROUP D: Autonomous Workflow, Collaboration & Product Polish
// MS4-16: Smart Sprint Capacity & Story-Point Estimator
// MS4-17: Automated Architecture Decision Record (ADR) Drafter
// MS4-18: Stakeholder Non-Technical Executive Release Summary (EN + FA)
// MS4-19: Interactive Workspace Health Score & Trend Comparator
// MS4-20: Multi-Agent Handoff Contract Validator
// ============================================================================

/**
 * MS4-16: Smart Sprint Capacity & Story-Point Estimator.
 */
object SprintCapacityEstimatorEngine {
    data class SprintEstimate(
        val totalStoryPoints: Int,
        val taskPoints: Map<String, Int>,
        val estimatedCycles: Int,
    )

    fun estimate(tasks: List<AutonomousTask>, pointsPerCycle: Int = 8): SprintEstimate {
        val safeVel = pointsPerCycle.coerceAtLeast(1)
        val map = linkedMapOf<String, Int>()
        for (t in tasks) {
            val pts = when {
                t.requiredFiles.size >= 5 || t.dependsOn.size >= 3 -> 5
                t.requiredFiles.size >= 2 || t.description.length > 250 -> 3
                else -> 1
            }
            map[t.id] = pts
        }
        val total = map.values.sum()
        val cycles = if (total == 0) 0 else (total + safeVel - 1) / safeVel
        return SprintEstimate(total, map, cycles)
    }
}

/**
 * MS4-17: Automated Architecture Decision Record (ADR) Drafter (MADR format).
 */
object AdrDrafterEngine {
    fun draft(
        adrNumber: Int,
        title: String,
        context: String,
        decision: String,
        consequences: List<String>,
        alternatives: List<String> = emptyList(),
    ): String = buildString {
        appendLine("# ADR-${String.format(Locale.US, "%04d", adrNumber)}: $title")
        appendLine()
        appendLine("- **Status:** Proposed")
        appendLine("## Context")
        appendLine(context.trim())
        appendLine()
        appendLine("## Decision")
        appendLine(decision.trim())
        appendLine()
        appendLine("## Consequences")
        consequences.forEach { appendLine("- $it") }
        if (alternatives.isNotEmpty()) {
            appendLine()
            appendLine("## Alternatives Considered")
            alternatives.forEach { appendLine("- $it") }
        }
    }.trim()
}

/**
 * MS4-18: Stakeholder Non-Technical Executive Release Summary (Bilingual EN/FA).
 */
object ExecutiveReleaseBriefEngine {
    fun generate(projectName: String, version: String, acceptedTasks: List<AutonomousTask>): String = buildString {
        appendLine("# Executive Release Brief — $projectName v$version")
        appendLine("## English Summary")
        appendLine("This release delivers **${acceptedTasks.size}** verified improvement(s) focused on reliability, automation, and user experience.")
        acceptedTasks.take(8).forEach { appendLine("- ${it.title}") }
        appendLine()
        appendLine("## خلاصه مدیریتی فارسی")
        appendLine("این نسخه شامل **${acceptedTasks.size}** بهبود تأییدشده برای افزایش پایداری، خودکارسازی و کیفیت تجربه کاربری است.")
    }.trim()
}

/**
 * MS4-19: Interactive Workspace Health Score & Trend Comparator.
 */
object WorkspaceHealthTrendEngine {
    data class HealthSnapshot(val label: String, val overallScore: Int, val dimensions: Map<String, Int>)

    data class TrendReport(
        val overallDelta: Int,
        val direction: String, // IMPROVED, REGRESSED, STABLE
        val improvedDimensions: List<String>,
        val regressedDimensions: List<String>,
    )

    fun compare(previous: HealthSnapshot, current: HealthSnapshot): TrendReport {
        val delta = current.overallScore - previous.overallScore
        val dir = when {
            delta > 0 -> "IMPROVED"
            delta < 0 -> "REGRESSED"
            else -> "STABLE"
        }
        val improved = mutableListOf<String>()
        val regressed = mutableListOf<String>()
        for ((dim, curVal) in current.dimensions) {
            val prevVal = previous.dimensions[dim] ?: continue
            if (curVal > prevVal) improved.add("$dim (+${curVal - prevVal})")
            else if (curVal < prevVal) regressed.add("$dim (${curVal - prevVal})")
        }
        return TrendReport(delta, dir, improved, regressed)
    }
}

/**
 * MS4-20: Multi-Agent Handoff Contract Validator.
 */
object AgentHandoffValidatorEngine {
    data class HandoffPayload(
        val fromAgentId: String,
        val toAgentId: String,
        val taskId: String,
        val summary: String,
        val changedFiles: List<String>,
        val unresolvedBlockers: List<String> = emptyList(),
    )

    data class HandoffValidation(val valid: Boolean, val errors: List<String>)

    fun validate(payload: HandoffPayload): HandoffValidation {
        val errors = mutableListOf<String>()
        if (payload.fromAgentId.isBlank() || payload.toAgentId.isBlank()) errors.add("Sender and receiver agent IDs are required.")
        if (payload.fromAgentId == payload.toAgentId) errors.add("Agent cannot hand off to itself.")
        if (payload.taskId.isBlank()) errors.add("Task ID cannot be blank.")
        if (payload.summary.trim().length < 10) errors.add("Handoff summary must be at least 10 characters.")
        if (payload.unresolvedBlockers.isNotEmpty()) errors.add("Cannot finalize handoff with ${payload.unresolvedBlockers.size} unresolved blocker(s).")
        return HandoffValidation(errors.isEmpty(), errors)
    }
}
