package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 2 — GROUP C: Autonomous Ops, Cost Forecasting & Multi-Repo
// MS2-11: Project Cost & Token Burn-Rate Forecaster
// MS2-12: Multi-Repo Dependency & Cross-Workspace Orchestrator
// MS2-13: Automated Incident Post-Mortem Generator
// MS2-14: Worker Load Balancer & Concurrency Advisor
// MS2-15: Offline-First Sync Queue & Conflict Resolver
// ============================================================================

/**
 * MS2-11: Project Cost & Token Burn-Rate Forecaster.
 */
object CostForecastEngine {
    data class CostForecast(
        val spentSoFarUsd: Double,
        val completedTasks: Int,
        val remainingTasks: Int,
        val avgCostPerTaskUsd: Double,
        val projectedTotalUsd: Double,
        val budgetCapUsd: Double,
        val willExceedBudget: Boolean,
        val markdown: String,
    )

    fun forecast(state: ProjectAutonomousState): CostForecast {
        val spent = state.totalCostUsd()
        val done = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val remaining = state.tasks.count { it.status != WorkerTaskStatus.ACCEPTED && it.status != WorkerTaskStatus.CANCELLED }
        val avg = if (done > 0) spent / done.toDouble() else 0.02
        val projected = spent + (avg * remaining)
        val cap = state.autonomyPolicy.maxBudgetUsd
        val exceeds = cap > 0.0 && projected > cap
        val md = buildString {
            appendLine("## Mission Cost & Burn-Rate Forecast")
            appendLine("- **Spent So Far:** \$${String.format(Locale.US, "%.4f", spent)} ($done completed task(s))")
            appendLine("- **Remaining Tasks:** $remaining | **Avg/Task:** \$${String.format(Locale.US, "%.4f", avg)}")
            appendLine("- **Projected Total:** \$${String.format(Locale.US, "%.4f", projected)} / Cap \$${String.format(Locale.US, "%.2f", cap)} (${if (exceeds) "OVER BUDGET RISK" else "ON TRACK"})")
        }.trim()
        return CostForecast(spent, done, remaining, avg, projected, cap, exceeds, md)
    }
}

/**
 * MS2-12: Multi-Repo Dependency & Cross-Workspace Orchestrator.
 */
object MultiRepoOrchestratorEngine {
    data class RepoNode(
        val id: String,
        val dependsOn: List<String> = emptyList(),
    )

    data class ExecutionPlan(
        val orderedRepoIds: List<String>,
        val hasCycle: Boolean,
        val cycleMembers: List<String>,
    )

    fun computeExecutionOrder(repos: List<RepoNode>): ExecutionPlan {
        val graph = repos.associateBy { it.id }
        val inDegree = repos.associate { it.id to it.dependsOn.count { dep -> dep in graph } }.toMutableMap()
        val queue = ArrayDeque(inDegree.filterValues { it == 0 }.keys.sorted())
        val ordered = mutableListOf<String>()
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            ordered.add(cur)
            for (r in repos) {
                if (cur in r.dependsOn) {
                    val nextDeg = (inDegree[r.id] ?: 0) - 1
                    inDegree[r.id] = nextDeg
                    if (nextDeg == 0) queue.addLast(r.id)
                }
            }
        }
        val remaining = repos.map { it.id }.filter { it !in ordered }
        return ExecutionPlan(ordered, remaining.isNotEmpty(), remaining)
    }
}

/**
 * MS2-13: Automated Incident Post-Mortem Generator.
 */
object IncidentPostMortemEngine {
    fun generate(state: ProjectAutonomousState): String = buildString {
        val failed = state.tasks.filter { it.status == WorkerTaskStatus.FAILED }
        val errorEvents = state.events.filter { it.type in setOf("error", "test_failed", "recovery") }
        appendLine("# Blameless Incident Post-Mortem — ${state.projectId}")
        appendLine("## Executive Summary")
        appendLine("- Failed Tasks: **${failed.size}** | Error/Recovery Events: **${errorEvents.size}**")
        appendLine("## Timeline")
        if (errorEvents.isEmpty()) {
            appendLine("- No incident events recorded.")
        } else {
            errorEvents.takeLast(12).forEach { ev ->
                appendLine("- `[${ev.timestamp}]` (${ev.type}) ${ev.message}")
            }
        }
        appendLine("## Root Cause Signals")
        if (failed.isEmpty()) {
            appendLine("- All tasks recovered or succeeded.")
        } else {
            failed.forEach { t ->
                appendLine("- Task `${t.id}` (${t.title}): ${t.lastError.ifBlank { "No error detail recorded" }}")
            }
        }
        appendLine("## Recommended Action Items")
        appendLine("1. Add regression unit tests for every failed task signature above.")
        appendLine("2. Enable Dynamic Cost Routing & Cross-Project Memory to avoid repeating known failures.")
    }.trim()
}

/**
 * MS2-14: Worker Load Balancer & Concurrency Advisor.
 */
object WorkerLoadBalancerEngine {
    data class ConcurrencyRecommendation(
        val recommendedWorkers: Int,
        val rationale: String,
    )

    fun advise(
        readyTaskCount: Int,
        healthyProviders: Int,
        economyMode: Boolean,
        maxConfiguredWorkers: Int,
    ): ConcurrencyRecommendation {
        val cap = maxConfiguredWorkers.coerceIn(1, 8)
        if (readyTaskCount <= 1 || healthyProviders <= 0) {
            return ConcurrencyRecommendation(1, "Single worker sufficient ($readyTaskCount ready task(s), $healthyProviders healthy provider(s)).")
        }
        val safeTarget = if (economyMode) {
            minOf(readyTaskCount, healthyProviders, 2, cap)
        } else {
            minOf(readyTaskCount, (healthyProviders * 2).coerceAtLeast(1), cap)
        }.coerceAtLeast(1)
        return ConcurrencyRecommendation(
            recommendedWorkers = safeTarget,
            rationale = "Balanced $safeTarget worker(s) across $healthyProviders healthy provider(s) for $readyTaskCount ready task(s) (economyMode=$economyMode).",
        )
    }
}

/**
 * MS2-15: Offline-First Sync Queue & Conflict Resolver.
 */
object OfflineSyncQueueEngine {
    enum class ConflictPolicy { LOCAL_WINS, REMOTE_WINS, MANUAL_REVIEW }

    data class SyncItem(
        val path: String,
        val baseHash: String,
        val localHash: String,
        val remoteHash: String,
    )

    data class SyncResolution(
        val path: String,
        val action: String, // PUSH_LOCAL, PULL_REMOTE, NO_OP, CONFLICT_MANUAL
    )

    fun resolve(items: List<SyncItem>, policy: ConflictPolicy): List<SyncResolution> = items.map { item ->
        val action = when {
            item.localHash == item.remoteHash -> "NO_OP"
            item.remoteHash == item.baseHash -> "PUSH_LOCAL"
            item.localHash == item.baseHash -> "PULL_REMOTE"
            else -> when (policy) {
                ConflictPolicy.LOCAL_WINS -> "PUSH_LOCAL"
                ConflictPolicy.REMOTE_WINS -> "PULL_REMOTE"
                ConflictPolicy.MANUAL_REVIEW -> "CONFLICT_MANUAL"
            }
        }
        SyncResolution(item.path, action)
    }
}
