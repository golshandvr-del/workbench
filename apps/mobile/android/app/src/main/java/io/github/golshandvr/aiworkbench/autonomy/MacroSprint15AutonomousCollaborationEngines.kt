package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.State
import java.io.File
import java.util.Locale

/**
 * Macro-Sprint 15 — Autonomous Collaboration & Context Precision Engines (MS15-01 .. MS15-05)
 */

// MS15-01: Cross-Task Artifact Contract Verifier
data class ContractVerificationResult(
    val satisfied: Boolean,
    val verifiedFiles: List<String>,
    val missingOrEmptyFiles: List<String>,
    val summary: String,
)

object CrossTaskArtifactContractVerifier {
    fun verifyUpstreamOutputs(upstreamTask: AutonomousTask, workspaceDir: File): ContractVerificationResult {
        val verified = ArrayList<String>()
        val missing = ArrayList<String>()
        for (rel in upstreamTask.requiredFiles) {
            if (ExecutionSupervisor.isImpossibleLocalDeliverable(rel)) continue
            val f = File(workspaceDir, rel)
            if (f.exists() && f.isFile && f.length() > 0L) verified.add(rel) else missing.add(rel)
        }
        val ok = missing.isEmpty()
        val summary = if (ok) {
            "Upstream contract ${upstreamTask.id} verified (${verified.size} non-empty deliverable(s))."
        } else {
            "Upstream contract ${upstreamTask.id} incomplete: missing/empty ${missing.joinToString(", ")}."
        }
        return ContractVerificationResult(ok, verified, missing, summary)
    }
}

// MS15-02: Smart Context Window Budget Allocator
data class ContextBudgetAllocation(
    val specChars: Int,
    val filesChars: Int,
    val errorHistoryChars: Int,
    val skillsChars: Int,
    val totalAllocatedChars: Int,
)

object SmartContextWindowAllocator {
    fun allocate(
        maxContextTokens: Int,
        hasErrors: Boolean,
        skillCount: Int,
    ): ContextBudgetAllocation {
        val totalChars = (maxContextTokens.coerceIn(4_000, 128_000) * 3) / 4
        val errorRatio = if (hasErrors) 0.25 else 0.05
        val skillRatio = if (skillCount > 0) 0.20 else 0.05
        val specRatio = 0.35
        val filesRatio = (1.0 - errorRatio - skillRatio - specRatio).coerceAtLeast(0.15)
        val spec = (totalChars * specRatio).toInt()
        val files = (totalChars * filesRatio).toInt()
        val errors = (totalChars * errorRatio).toInt()
        val skills = (totalChars * skillRatio).toInt()
        return ContextBudgetAllocation(spec, files, errors, skills, spec + files + errors + skills)
    }
}

// MS15-03: Agent Specialization Load Balancer
data class SpecialistSelection(
    val agentId: String,
    val score: Double,
    val rationale: String,
)

object AgentSpecializationLoadBalancer {
    fun selectBestAgent(
        task: AutonomousTask,
        agents: List<AgentTemplate>,
        activeLoads: Map<String, Int>,
        acceptanceRates: Map<String, Double>,
    ): SpecialistSelection? {
        val enabled = agents.filter { it.enabled }
        if (enabled.isEmpty()) return null
        val text = "${task.title} ${task.description}".lowercase(Locale.US)
        val desiredRole = when {
            text.contains("test") || text.contains("qa") -> "qa_tester"
            text.contains("doc") || text.contains("readme") -> "doc_writer"
            text.contains("review") || text.contains("audit") -> "reviewer"
            text.contains("debug") || text.contains("fix") -> "debugger"
            else -> "developer"
        }
        val scored = enabled.map { a ->
            val roleBonus = if (a.role.equals(desiredRole, ignoreCase = true)) 50.0 else if (a.role == "developer") 25.0 else 10.0
            val rateBonus = (acceptanceRates[a.id] ?: 0.85).coerceIn(0.0, 1.0) * 35.0
            val loadPenalty = (activeLoads[a.id] ?: 0) * 15.0
            val writePenalty = if (task.requiredFiles.isNotEmpty() && "write_file" !in a.allowedTools) 40.0 else 0.0
            val total = (roleBonus + rateBonus - loadPenalty - writePenalty).coerceAtLeast(0.0)
            Triple(a, total, "role=$desiredRole match=${a.role}, load=${activeLoads[a.id] ?: 0}")
        }.sortedByDescending { it.second }
        val winner = scored.first()
        return SpecialistSelection(winner.first.id, winner.second, winner.third)
    }
}

// MS15-04: Mission Checkpoint Snapshotter & Resume Planner
data class MissionCheckpoint(
    val capturedAt: String = State.nowUtc(),
    val projectId: String,
    val acceptedCount: Int,
    val pendingFrontierIds: List<String>,
    val blockedCount: Int,
    val estimatedProgressPct: Int,
)

object MissionCheckpointPlanner {
    fun createCheckpoint(state: ProjectAutonomousState): MissionCheckpoint {
        val total = state.tasks.size.coerceAtLeast(1)
        val accepted = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val byId = state.tasks.associateBy { it.id }
        val frontier = state.tasks
            .filter { it.status in setOf(WorkerTaskStatus.QUEUED, WorkerTaskStatus.DRAFT) && TaskScheduler.prerequisitesSatisfied(it, byId) }
            .map { it.id }
        val blocked = TaskScheduler.findBlockedByDependencies(state.tasks).size
        val pct = ((accepted * 100) / total).coerceIn(0, 100)
        return MissionCheckpoint(
            projectId = state.projectId,
            acceptedCount = accepted,
            pendingFrontierIds = frontier,
            blockedCount = blocked,
            estimatedProgressPct = pct,
        )
    }
}

// MS15-05: Structured Stakeholder Digest Generator
object StakeholderDigestGenerator {
    fun buildDigest(state: ProjectAutonomousState): String {
        val total = state.tasks.size
        val accepted = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val failed = state.tasks.count { it.status == WorkerTaskStatus.FAILED }
        val replanned = state.tasks.count { it.pmReplanCount > 0 }
        val cost = String.format(Locale.US, "%.4f", state.totalCostUsd())
        return buildString {
            appendLine("Project Digest: ${state.spec.title.ifBlank { state.projectId }}")
            appendLine("- Progress: $accepted/$total task(s) accepted ($failed failed, $replanned auto-replanned)")
            appendLine("- Total Spend: \$$cost USD")
            append("- Active Branch: ${state.activeBranch}")
        }
    }
}
