package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.util.UUID

/**
 * Durable Mission State, Cross-Model Continuity Context Packages,
 * Unified Verification Registry & Worker Performance Intelligence (v4.8.0).
 *
 * Ensures a mission can resume seamlessly after app closure, process kill,
 * API failure, or model/provider replacement without relying on any previous
 * worker's private conversation history.
 */
enum class MissionStatus(val wire: String) {
    PLANNED("planned"),
    ACTIVE("active"),
    PAUSED("paused"),
    BLOCKED("blocked"),
    COMPLETED("completed"),
    FAILED("failed"),
    ;

    companion object {
        fun parse(raw: String): MissionStatus = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: PLANNED
    }
}

data class MissionState(
    val missionId: String,
    val projectId: String,
    val objective: String,
    val acceptanceCriteria: List<String> = emptyList(),
    val changeScope: ChangeScope = ChangeScope(),
    val assignedWorkerIds: List<String> = emptyList(),
    val dependencies: List<String> = emptyList(),
    val status: MissionStatus = MissionStatus.PLANNED,
    val completedSteps: List<String> = emptyList(),
    val remainingSteps: List<String> = emptyList(),
    val modifiedFiles: List<String> = emptyList(),
    val relatedModules: List<String> = emptyList(),
    val relatedFeatureIds: List<String> = emptyList(),
    val relevantAdrIds: List<String> = emptyList(),
    val gitBranch: String = "aiwb/main",
    val checkpointCommitSha: String = "",
    val verificationIds: List<String> = emptyList(),
    val knownFailures: List<String> = emptyList(),
    val recoveryAttempts: Int = 0,
    val pendingAssistanceIds: List<String> = emptyList(),
    val nextRecommendedAction: String = "",
    val lastWorkerModelId: String = "",
    val updatedAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "mission_id" to missionId,
        "project_id" to projectId,
        "objective" to objective,
        "acceptance_criteria" to acceptanceCriteria,
        "change_scope" to changeScope.toMap(),
        "assigned_worker_ids" to assignedWorkerIds,
        "dependencies" to dependencies,
        "status" to status.wire,
        "completed_steps" to completedSteps,
        "remaining_steps" to remainingSteps,
        "modified_files" to modifiedFiles,
        "related_modules" to relatedModules,
        "related_feature_ids" to relatedFeatureIds,
        "relevant_adr_ids" to relevantAdrIds,
        "git_branch" to gitBranch,
        "checkpoint_commit_sha" to checkpointCommitSha,
        "verification_ids" to verificationIds,
        "known_failures" to knownFailures,
        "recovery_attempts" to recoveryAttempts.toLong(),
        "pending_assistance_ids" to pendingAssistanceIds,
        "next_recommended_action" to nextRecommendedAction,
        "last_worker_model_id" to lastWorkerModelId,
        "updated_at" to updatedAt,
    )

    companion object {
        fun fromMap(m: Obj): MissionState = MissionState(
            missionId = Json.str(m["mission_id"]),
            projectId = Json.str(m["project_id"]),
            objective = Json.str(m["objective"]),
            acceptanceCriteria = Json.strs(m["acceptance_criteria"]),
            changeScope = ChangeScope.fromMap(Json.obj(m["change_scope"])),
            assignedWorkerIds = Json.strs(m["assigned_worker_ids"]),
            dependencies = Json.strs(m["dependencies"]),
            status = MissionStatus.parse(Json.str(m["status"])),
            completedSteps = Json.strs(m["completed_steps"]),
            remainingSteps = Json.strs(m["remaining_steps"]),
            modifiedFiles = Json.strs(m["modified_files"]),
            relatedModules = Json.strs(m["related_modules"]),
            relatedFeatureIds = Json.strs(m["related_feature_ids"]),
            relevantAdrIds = Json.strs(m["relevant_adr_ids"]),
            gitBranch = Json.str(m["git_branch"]).ifEmpty { "aiwb/main" },
            checkpointCommitSha = Json.str(m["checkpoint_commit_sha"]),
            verificationIds = Json.strs(m["verification_ids"]),
            knownFailures = Json.strs(m["known_failures"]),
            recoveryAttempts = Json.int(m["recovery_attempts"]),
            pendingAssistanceIds = Json.strs(m["pending_assistance_ids"]),
            nextRecommendedAction = Json.str(m["next_recommended_action"]),
            lastWorkerModelId = Json.str(m["last_worker_model_id"]),
            updatedAt = Json.str(m["updated_at"]),
        )
    }
}

class MissionStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<MissionState> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["missions"]).map { MissionState.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    fun upsert(mission: MissionState): MissionState = synchronized(lock) {
        val all = loadAll()
        val stamped = mission.copy(updatedAt = State.nowUtc())
        val next = if (all.any { it.missionId == stamped.missionId }) {
            all.map { if (it.missionId == stamped.missionId) stamped else it }
        } else {
            all + stamped
        }
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "missions" to next.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
        stamped
    }

    /** Safely pauses any ACTIVE mission after process death so a replacement model can resume it. */
    fun recoverInterruptedMissions(): List<MissionState> = synchronized(lock) {
        val all = loadAll()
        val recovered = ArrayList<MissionState>()
        val next = all.map { m ->
            if (m.status == MissionStatus.ACTIVE) {
                val r = m.copy(
                    status = MissionStatus.PAUSED,
                    recoveryAttempts = m.recoveryAttempts + 1,
                    nextRecommendedAction = "Resume mission from checkpoint ${m.checkpointCommitSha.take(8).ifEmpty { "workspace" }}",
                    updatedAt = State.nowUtc(),
                )
                recovered.add(r)
                r
            } else m
        }
        if (recovered.isNotEmpty()) {
            val json = StrictJson.stringify(
                linkedMapOf<String, Any?>(
                    "schema_version" to 1L,
                    "missions" to next.map { it.toMap() },
                ),
            )
            atomicWrite(file, json)
        }
        recovered
    }
}

/**
 * Builds a bounded, evidence-traceable context package for a replacement worker or new model,
 * retrieving only relevant modules, files, ADRs, and verification history rather than the entire repo.
 */
data class MissionContextPackage(
    val missionId: String,
    val targetModelId: String,
    val previousModelId: String,
    val includedFiles: List<String>,
    val includedAdrIds: List<String>,
    val renderedPrompt: String,
)

object ContextPackageBuilder {
    fun build(
        mission: MissionState,
        graph: ProjectKnowledgeGraph,
        adrs: List<ArchitectureDecisionRecord>,
        verifications: List<VerificationRecord>,
        filesDir: File,
        backend: ExecutionBackend,
        targetModelId: String,
        maxChars: Int = 10_000,
    ): MissionContextPackage {
        val candidateFiles = LinkedHashSet<String>()
        candidateFiles.addAll(mission.modifiedFiles)
        for (mod in mission.relatedModules) {
            graph.filesForModule(mod).forEach { candidateFiles.add(it.path) }
        }
        val relevantAdrs = adrs.filter {
            it.status == AdrStatus.ACCEPTED && (
                it.id in mission.relevantAdrIds ||
                    it.affectedModules.any { m -> m in mission.relatedModules }
            )
        }
        val missionVerifs = verifications.filter { it.missionId == mission.missionId }.takeLast(5)

        val included = ArrayList<String>()
        val sb = StringBuilder()
        sb.appendLine("# Mission Handoff Context Package (${mission.missionId})")
        sb.appendLine("Objective: ${mission.objective}")
        sb.appendLine("Status: ${mission.status.wire} | Branch: ${mission.gitBranch} | Checkpoint: ${mission.checkpointCommitSha.ifEmpty { "none" }}")
        if (mission.lastWorkerModelId.isNotBlank() && mission.lastWorkerModelId != targetModelId) {
            sb.appendLine("Model handoff: continuing work previously executed by '${mission.lastWorkerModelId}' using '$targetModelId'.")
        }
        if (mission.acceptanceCriteria.isNotEmpty()) {
            sb.appendLine("\n## Acceptance Criteria")
            mission.acceptanceCriteria.forEach { sb.appendLine("- $it") }
        }
        if (mission.completedSteps.isNotEmpty()) {
            sb.appendLine("\n## Completed Steps")
            mission.completedSteps.forEach { sb.appendLine("- [x] $it") }
        }
        if (mission.remainingSteps.isNotEmpty()) {
            sb.appendLine("\n## Remaining Steps")
            mission.remainingSteps.forEach { sb.appendLine("- [ ] $it") }
        }
        sb.appendLine("\n## Change Scope")
        sb.appendLine("- Permitted paths: ${mission.changeScope.permittedPaths.joinToString(", ")}")
        if (mission.changeScope.protectedContracts.isNotEmpty()) {
            sb.appendLine("- Protected contracts (do not break): ${mission.changeScope.protectedContracts.joinToString(", ")}")
        }
        if (relevantAdrs.isNotEmpty()) {
            sb.appendLine("\n## Relevant Architecture Decisions (ADRs)")
            for (a in relevantAdrs) {
                sb.appendLine("- ${a.id} (${a.title}): ${a.decision}")
            }
        }
        if (missionVerifs.isNotEmpty()) {
            sb.appendLine("\n## Latest Verification Evidence")
            for (v in missionVerifs) {
                sb.appendLine("- [${v.status.wire.uppercase(Locale.US)}] ${v.kind.wire} @ ${v.commitSha.take(8).ifEmpty { "working-tree" }}: ${v.summary}")
            }
        }
        if (mission.knownFailures.isNotEmpty()) {
            sb.appendLine("\n## Known Failures to Resolve")
            mission.knownFailures.forEach { sb.appendLine("- $it") }
        }

        sb.appendLine("\n## Relevant Source Excerpts")
        for (rel in candidateFiles) {
            if (sb.length >= maxChars) break
            val content = runCatching { backend.readFile(filesDir, rel) }.getOrNull() ?: continue
            val budget = (maxChars - sb.length).coerceAtMost(2400)
            if (budget < 120) break
            included.add(rel)
            sb.appendLine("\n### $rel")
            sb.appendLine(content.take(budget))
        }

        return MissionContextPackage(
            missionId = mission.missionId,
            targetModelId = targetModelId,
            previousModelId = mission.lastWorkerModelId,
            includedFiles = included,
            includedAdrIds = relevantAdrs.map { it.id },
            renderedPrompt = sb.toString(),
        )
    }
}

// --- Unified Verification Registry ---

enum class VerificationKind(val wire: String) {
    BUILD("build"),
    UNIT_TEST("unit_test"),
    INTEGRATION_TEST("integration_test"),
    STATIC_ANALYSIS("static_analysis"),
    ARCH_CHECK("arch_check"),
    VISUAL_INSPECTION("visual_inspection"),
    DEVICE_TEST("device_test"),
    ;

    companion object {
        fun parse(raw: String): VerificationKind = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: UNIT_TEST
    }
}

enum class VerificationStatus(val wire: String) {
    NOT_RUN("not_run"),
    PASSED("passed"),
    FAILED("failed"),
    PARTIAL("partial"),
    BLOCKED_ENV("blocked_env"),
    ;

    companion object {
        fun parse(raw: String): VerificationStatus = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: NOT_RUN
    }
}

data class VerificationRecord(
    val id: String = "VER-${UUID.randomUUID().toString().take(8)}",
    val missionId: String,
    val commitSha: String,
    val kind: VerificationKind,
    val status: VerificationStatus,
    val summary: String,
    val evidence: String = "",
    val durationMs: Long = 0L,
    val screenshotPath: String = "",
    val timestamp: String = State.nowUtc(),
) {
    /** Honest helper: only explicitly executed PASSED records count as verified. */
    val countsAsVerifiedPass: Boolean get() = status == VerificationStatus.PASSED

    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "mission_id" to missionId,
        "commit_sha" to commitSha,
        "kind" to kind.wire,
        "status" to status.wire,
        "summary" to summary,
        "evidence" to evidence,
        "duration_ms" to durationMs,
        "screenshot_path" to screenshotPath,
        "timestamp" to timestamp,
    )

    companion object {
        fun fromMap(m: Obj): VerificationRecord = VerificationRecord(
            id = Json.str(m["id"]),
            missionId = Json.str(m["mission_id"]),
            commitSha = Json.str(m["commit_sha"]),
            kind = VerificationKind.parse(Json.str(m["kind"])),
            status = VerificationStatus.parse(Json.str(m["status"])),
            summary = Json.str(m["summary"]),
            evidence = Json.str(m["evidence"]),
            durationMs = (m["duration_ms"] as? Number)?.toLong() ?: 0L,
            screenshotPath = Json.str(m["screenshot_path"]),
            timestamp = Json.str(m["timestamp"]),
        )
    }
}

class VerificationStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<VerificationRecord> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["verifications"]).map { VerificationRecord.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    fun record(rec: VerificationRecord): VerificationRecord = synchronized(lock) {
        val next = (loadAll() + rec).takeLast(400)
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "verifications" to next.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
        rec
    }
}

// --- Worker Performance Intelligence ---

data class WorkerPerformanceStats(
    val modelId: String,
    val taskCategory: String, // coding | architecture | testing | docs | debugging
    val attempted: Int = 0,
    val accepted: Int = 0,
    val reworkCount: Int = 0,
    val totalTokens: Int = 0,
    val totalCostUsd: Double = 0.0,
    val totalLatencyMs: Long = 0L,
) {
    val completionRate: Double get() = if (attempted == 0) 0.0 else accepted.toDouble() / attempted
    val averageLatencyMs: Long get() = if (attempted == 0) 0L else totalLatencyMs / attempted
}

object WorkerPerformanceAnalyzer {
    fun summarize(state: ProjectAutonomousState): List<WorkerPerformanceStats> {
        val byKey = LinkedHashMap<Pair<String, String>, WorkerPerformanceStats>()
        for (u in state.usage) {
            val cat = when {
                u.agentId.contains("architect") -> "architecture"
                u.agentId.contains("qa") || u.agentId.contains("test") -> "testing"
                u.agentId.contains("debug") -> "debugging"
                u.agentId.contains("doc") -> "docs"
                else -> "coding"
            }
            val key = u.modelProfileId to cat
            val prev = byKey[key] ?: WorkerPerformanceStats(u.modelProfileId, cat)
            byKey[key] = prev.copy(
                attempted = prev.attempted + 1,
                accepted = prev.accepted + (if (u.success) 1 else 0),
                reworkCount = prev.reworkCount + (if (!u.success) 1 else 0),
                totalTokens = prev.totalTokens + u.inputTokens + u.outputTokens,
                totalCostUsd = prev.totalCostUsd + u.estimatedCostUsd,
                totalLatencyMs = prev.totalLatencyMs + u.latencyMs,
            )
        }
        return byKey.values.sortedByDescending { it.completionRate }
    }
}
