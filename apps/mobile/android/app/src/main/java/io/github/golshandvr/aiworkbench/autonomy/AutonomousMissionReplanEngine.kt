package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import java.util.Locale

/**
 * Autonomous Mission Replan Engine (ERR-06 .. ERR-10)
 *
 * The live bridge that lets ExecutionSupervisor hand a structured failure brief to the
 * Project Manager, receive a surgical Mission Map patch (REPLACE_TASK, SPLIT_AND_REPLACE,
 * or SKIP_AND_REWIRE), atomically rewire all downstream DAG dependencies, unblock paused
 * downstream tasks, and seamlessly resume autonomous worker execution with zero user clicks.
 */

// ---------------------------------------------------------------------------
// ERR-06: Live Supervisor-to-PM Replan Bridge
// ---------------------------------------------------------------------------
enum class MissionPatchOperation(val wire: String) {
    REPLACE_TASK("replace_task"),
    SPLIT_AND_REPLACE("split_and_replace"),
    SKIP_AND_REWIRE("skip_and_rewire");

    companion object {
        fun parse(v: String?): MissionPatchOperation =
            entries.firstOrNull { it.wire.equals(v?.trim(), ignoreCase = true) } ?: REPLACE_TASK
    }
}

data class PmReplanBrief(
    val projectId: String,
    val failedTask: AutonomousTask,
    val exactError: String,
    val failureCategory: String,
    val errorSignature: String,
    val trajectorySummary: String,
    val directDependents: List<String>,
    val transitiveDependents: List<String>,
    val workspaceFiles: List<String>,
    val supervisorDiagnosis: String,
    val extractedContext: ExtractedErrorContext,
) {
    fun renderPrompt(
        specMarkdown: String,
        enabledAgents: List<AgentTemplate>,
        antiPatterns: List<String> = emptyList(),
        nextTaskNumber: Int = 1,
    ): String = buildString {
        appendLine("# SUPERVISOR -> PROJECT MANAGER URGENT MISSION MAP REPAIR REQUEST")
        appendLine("A worker task failed repeatedly or hit an impossible/broken contract. You MUST repair the Mission Map so autonomous execution can continue immediately WITHOUT asking the human to manually delete or replan tasks.")
        appendLine()
        appendLine("## Failed Task")
        appendLine("- ID: ${failedTask.id}")
        appendLine("- Title: ${failedTask.title}")
        appendLine("- Description: ${failedTask.description}")
        appendLine("- Owner: ${failedTask.ownerAgentId}")
        appendLine("- Depends On: ${failedTask.dependsOn.joinToString(", ").ifEmpty { "none" }}")
        appendLine("- Required Files: ${failedTask.requiredFiles.joinToString(", ").ifEmpty { "none" }}")
        appendLine("- Validation Command: ${failedTask.validationCommand}")
        appendLine("- Attempts so far: ${failedTask.attemptCount} | Prior PM Replans: ${failedTask.pmReplanCount}")
        appendLine()
        appendLine("## Exact Error Reported to User & Supervisor")
        appendLine("- Category: $failureCategory")
        appendLine("- Signature: $errorSignature")
        appendLine("- Exact Error: $exactError")
        appendLine("- Supervisor Diagnosis: $supervisorDiagnosis")
        appendLine("- Trajectory: $trajectorySummary")
        if (extractedContext.filePath.isNotBlank()) {
            appendLine("- Referenced File: ${extractedContext.filePath}${if (extractedContext.lineNumber > 0) ":${extractedContext.lineNumber}" else ""}")
        }
        if (failedTask.errorHistory.isNotEmpty()) {
            appendLine("- Prior Attempt Errors:")
            failedTask.errorHistory.takeLast(4).forEachIndexed { i, e -> appendLine("  ${i + 1}. ${e.take(180)}") }
        }
        appendLine()
        appendLine("## Downstream Impact on Mission Map")
        appendLine("- Direct dependents: ${directDependents.joinToString(", ").ifEmpty { "none" }}")
        appendLine("- All transitive dependents: ${transitiveDependents.joinToString(", ").ifEmpty { "none" }}")
        appendLine()
        appendLine("## Current Workspace Files (${workspaceFiles.size})")
        appendLine(workspaceFiles.take(40).joinToString(", ").ifEmpty { "(empty)" })
        appendLine()
        appendLine("## Available Workers")
        enabledAgents.forEach { a -> appendLine("- id=${a.id} name=${a.name} role=${a.role}") }
        appendLine()
        appendLine("## Environment Rules (STRICT)")
        appendLine("- Android phone environment: ONLY built-in validators allowed (check-syntax, validate-json, validate-xml, validate-yaml, check-files).")
        appendLine("- NEVER require local ./gradlew, gradle, docker, adb, or compiled .apk/.aab files in required_files.")
        if (antiPatterns.isNotEmpty()) {
            appendLine("- KNOWN ANTI-PATTERNS TO AVOID:")
            antiPatterns.take(5).forEach { appendLine("  * $it") }
        }
        appendLine()
        appendLine("## Project Specification Excerpt")
        appendLine(specMarkdown.take(1500))
        appendLine()
        appendLine("## Choose ONE Operation and Return STRICT JSON Only:")
        appendLine("1. \"replace_task\": Rewrite ${failedTask.id} in-place with a feasible description, valid required_files, and built-in validation_command.")
        appendLine("2. \"split_and_replace\": Cancel ${failedTask.id}, create 1-3 smaller feasible replacement tasks starting at T$nextTaskNumber, and downstream tasks will be automatically rewired to them.")
        appendLine("3. \"skip_and_rewire\": Cancel ${failedTask.id} because it is obsolete/impossible on-device, and automatically rewire all downstream tasks directly to ${failedTask.id}'s prerequisites.")
        appendLine()
        appendLine("JSON schema:")
        appendLine("""{"operation": "replace_task|split_and_replace|skip_and_rewire", "rationale": "short clear explanation", "replacement_tasks": [{"id": "T$nextTaskNumber", "title": "...", "description": "...", "expected_output": "...", "owner_agent_id": "tpl-developer", "priority": 85, "depends_on": [], "acceptance_criteria": ["..."], "required_files": ["..."], "allowed_paths": ["*"], "validation_command": "check-syntax"}]}""")
    }
}

data class MissionMapPatch(
    val operation: MissionPatchOperation,
    val rationale: String,
    val replacementTasks: List<AutonomousTask>,
    val source: String, // pm_llm | deterministic_fallback
)

data class MissionPatchApplyResult(
    val updatedTasks: List<AutonomousTask>,
    val rewiredTaskIds: List<String>,
    val unblockedTaskIds: List<String>,
    val addedTaskIds: List<String>,
    val supersededTaskId: String,
    val summary: String,
)

// ---------------------------------------------------------------------------
// ERR-07: Downstream DAG Auto-Rewirer & Cycle Guard
// ---------------------------------------------------------------------------
object MissionMapPatchEngine {

    /** Parses the PM LLM's JSON patch response into a typed [MissionMapPatch]. */
    fun parsePmPatch(
        parsed: Obj,
        failedTask: AutonomousTask,
        existingIds: Set<String>,
        enabledAgents: List<AgentTemplate>,
        enabledSkills: List<SkillDefinition>,
        nextTaskNum: Int,
        maxRetries: Int,
    ): MissionMapPatch? {
        val opStr = Json.str(parsed["operation"]).trim()
        if (opStr.isEmpty()) return null
        val operation = MissionPatchOperation.parse(opStr)
        val rationale = Json.str(parsed["rationale"]).ifEmpty {
            "Project Manager repaired ${failedTask.id} via ${operation.wire}."
        }

        val validAgentIds = enabledAgents.map { it.id }.toSet()
        val defaultDevId = enabledAgents.firstOrNull { it.role == "developer" }?.id
            ?: enabledAgents.firstOrNull()?.id
            ?: failedTask.ownerAgentId
        val validSkillIds = enabledSkills.map { it.id }.toSet()

        val rawReplacements = Json.list(parsed["replacement_tasks"])
        val parsedTasks = rawReplacements.mapIndexed { idx, raw ->
            val m = Json.obj(raw)
            val proposedId = Json.str(m["id"]).trim()
            val resolvedId = when {
                operation == MissionPatchOperation.REPLACE_TASK && idx == 0 -> failedTask.id
                proposedId.isNotEmpty() && proposedId !in existingIds -> proposedId
                else -> "T${nextTaskNum + idx}"
            }
            val owner = Json.str(m["owner_agent_id"]).takeIf { it in validAgentIds } ?: defaultDevId
            val reqFiles = Json.strs(m["required_files"]).filterNot { ExecutionSupervisor.isImpossibleLocalDeliverable(it) }
            val rawValidator = Json.str(m["validation_command"]).ifEmpty { "check-syntax" }
            val safeValidator = if (ExecutionSupervisor.isUnsupportedCommandFailure(rawValidator)) {
                ValidationCommandAutoSynthesizer.synthesizeForFiles(reqFiles)
            } else rawValidator
            val deps = Json.strs(m["depends_on"]).ifEmpty {
                if (idx == 0) failedTask.dependsOn else listOf("T${nextTaskNum + idx - 1}")
            }.filter { it != resolvedId }

            AutonomousTask(
                id = resolvedId,
                title = Json.str(m["title"]).ifEmpty { failedTask.title },
                description = Json.str(m["description"]).ifEmpty { failedTask.description },
                expectedOutput = Json.str(m["expected_output"]).ifEmpty { failedTask.expectedOutput },
                ownerAgentId = owner,
                status = WorkerTaskStatus.QUEUED,
                priority = Json.int(m["priority"]).takeIf { it > 0 } ?: failedTask.priority,
                dependsOn = deps,
                acceptanceCriteria = Json.strs(m["acceptance_criteria"]).ifEmpty { failedTask.acceptanceCriteria },
                requiredFiles = reqFiles,
                allowedPaths = Json.strs(m["allowed_paths"]).ifEmpty { listOf("*") },
                allowedTools = (failedTask.allowedTools + listOf("write_file", "apply_patch", "run_validation", "complete_task")).distinct(),
                attachedSkillIds = Json.strs(m["attached_skill_ids"]).filter { it in validSkillIds },
                validationCommand = safeValidator,
                attemptCount = 0,
                maxRetries = maxRetries,
                revision = failedTask.revision + 1,
                extraInstructions = "PM REPLAN (${operation.wire}): $rationale",
                pmReplanCount = failedTask.pmReplanCount + 1,
                updatedAt = State.nowUtc(),
            )
        }

        if (operation != MissionPatchOperation.SKIP_AND_REWIRE && parsedTasks.isEmpty()) {
            return null
        }

        return MissionMapPatch(
            operation = operation,
            rationale = rationale,
            replacementTasks = parsedTasks,
            source = "pm_llm",
        )
    }

    /**
     * Atomically applies a [MissionMapPatch] to the project's task list, rewires all downstream
     * `dependsOn` edges cleanly, unblocks any PAUSED downstream tasks, and verifies zero cycles.
     */
    fun applyPatch(
        tasks: List<AutonomousTask>,
        failedTaskId: String,
        patch: MissionMapPatch,
    ): MissionPatchApplyResult {
        val failedTask = tasks.firstOrNull { it.id == failedTaskId }
            ?: return MissionPatchApplyResult(
                updatedTasks = tasks,
                rewiredTaskIds = emptyList(),
                unblockedTaskIds = emptyList(),
                addedTaskIds = emptyList(),
                supersededTaskId = failedTaskId,
                summary = "Task $failedTaskId not found for Mission Map patch.",
            )

        val rewired = ArrayList<String>()
        val unblocked = ArrayList<String>()
        val added = ArrayList<String>()

        val candidateTasks: List<AutonomousTask> = when (patch.operation) {
            MissionPatchOperation.REPLACE_TASK -> {
                val replacement = patch.replacementTasks.first().copy(
                    id = failedTask.id,
                    status = WorkerTaskStatus.QUEUED,
                    attemptCount = 0,
                    lastError = "",
                    failureCategory = "",
                    revision = failedTask.revision + 1,
                    pmReplanCount = failedTask.pmReplanCount + 1,
                    updatedAt = State.nowUtc(),
                )
                tasks.map { t ->
                    when {
                        t.id == failedTask.id -> replacement
                        t.status == WorkerTaskStatus.PAUSED && failedTask.id in t.dependsOn -> {
                            unblocked.add(t.id)
                            t.copy(status = WorkerTaskStatus.QUEUED, lastError = "", updatedAt = State.nowUtc())
                        }
                        else -> t
                    }
                }
            }

            MissionPatchOperation.SPLIT_AND_REPLACE -> {
                val replacements = patch.replacementTasks.map { r ->
                    r.copy(
                        status = WorkerTaskStatus.QUEUED,
                        attemptCount = 0,
                        pmReplanCount = failedTask.pmReplanCount + 1,
                        updatedAt = State.nowUtc(),
                    )
                }
                added.addAll(replacements.map { it.id })
                // Leaf replacement IDs = replacement tasks that no other replacement task depends on
                val internalDeps = replacements.flatMap { it.dependsOn }.toSet()
                val leafIds = replacements.map { it.id }.filter { it !in internalDeps }.ifEmpty { listOf(replacements.last().id) }

                val baseUpdated = tasks.map { t ->
                    when {
                        t.id == failedTask.id -> t.copy(
                            status = WorkerTaskStatus.CANCELLED,
                            lastError = "Superseded by PM replan (${replacements.joinToString(", ") { it.id }}): ${patch.rationale}",
                            pmReplanCount = failedTask.pmReplanCount + 1,
                            revision = t.revision + 1,
                            updatedAt = State.nowUtc(),
                        )
                        failedTask.id in t.dependsOn -> {
                            rewired.add(t.id)
                            val newDeps = (t.dependsOn.filterNot { it == failedTask.id } + leafIds).distinct()
                            val shouldUnblock = t.status == WorkerTaskStatus.PAUSED
                            if (shouldUnblock) unblocked.add(t.id)
                            t.copy(
                                dependsOn = newDeps,
                                status = if (shouldUnblock) WorkerTaskStatus.QUEUED else t.status,
                                lastError = if (shouldUnblock) "" else t.lastError,
                                revision = t.revision + 1,
                                updatedAt = State.nowUtc(),
                            )
                        }
                        else -> t
                    }
                }
                baseUpdated + replacements
            }

            MissionPatchOperation.SKIP_AND_REWIRE -> {
                val fallbackDeps = failedTask.dependsOn
                tasks.map { t ->
                    when {
                        t.id == failedTask.id -> t.copy(
                            status = WorkerTaskStatus.CANCELLED,
                            lastError = "Skipped by PM replan: ${patch.rationale}",
                            pmReplanCount = failedTask.pmReplanCount + 1,
                            revision = t.revision + 1,
                            updatedAt = State.nowUtc(),
                        )
                        failedTask.id in t.dependsOn -> {
                            rewired.add(t.id)
                            val newDeps = (t.dependsOn.filterNot { it == failedTask.id } + fallbackDeps)
                                .filter { it != t.id }
                                .distinct()
                            val shouldUnblock = t.status == WorkerTaskStatus.PAUSED
                            if (shouldUnblock) unblocked.add(t.id)
                            t.copy(
                                dependsOn = newDeps,
                                status = if (shouldUnblock) WorkerTaskStatus.QUEUED else t.status,
                                lastError = if (shouldUnblock) "" else t.lastError,
                                revision = t.revision + 1,
                                updatedAt = State.nowUtc(),
                            )
                        }
                        else -> t
                    }
                }
            }
        }

        // Unblock any transitively paused downstream tasks that are no longer blocked
        val stillBlocked = TaskScheduler.findBlockedByDependencies(candidateTasks)
        val finalTasks = candidateTasks.map { t ->
            if (t.status == WorkerTaskStatus.PAUSED && t.id !in stillBlocked && t.lastError.startsWith("Blocked:", ignoreCase = true)) {
                if (t.id !in unblocked) unblocked.add(t.id)
                t.copy(status = WorkerTaskStatus.QUEUED, lastError = "", updatedAt = State.nowUtc())
            } else t
        }

        // Cycle safety guard: if a malformed LLM patch introduced a cycle, break it deterministically
        val safeTasks = if (TaskScheduler.detectCycles(finalTasks).isNotEmpty()) {
            DependencyDeadlockAutoBreaker.breakDeadlocks(finalTasks).tasks
        } else finalTasks

        val summary = buildString {
            append("Mission Map repaired (${patch.operation.wire} via ${patch.source}): ${patch.rationale}")
            if (added.isNotEmpty()) append(" | Added: ${added.joinToString(", ")}")
            if (rewired.isNotEmpty()) append(" | Rewired: ${rewired.joinToString(", ")}")
            if (unblocked.isNotEmpty()) append(" | Auto-unblocked: ${unblocked.joinToString(", ")}")
        }

        return MissionPatchApplyResult(
            updatedTasks = safeTasks,
            rewiredTaskIds = rewired,
            unblockedTaskIds = unblocked,
            addedTaskIds = added,
            supersededTaskId = failedTaskId,
            summary = summary,
        )
    }
}

// ---------------------------------------------------------------------------
// ERR-08: Missing-File Prerequisite Auto-Injector
// ---------------------------------------------------------------------------
data class MissingFileResolution(
    val missingPath: String,
    val fuzzyMatchedWorkspacePath: String?,
    val synthesizedPrerequisiteTask: AutonomousTask?,
)

object MissingFilePrerequisiteInjector {
    private val MISSING_FILE_PATTERNS = listOf(
        Regex("(?:file not found|no such file|cannot find|missing(?: required)? file)[:\\s'\"]*([A-Za-z0-9_./-]+\\.[A-Za-z0-9]{1,8})", RegexOption.IGNORE_CASE),
        Regex("([A-Za-z0-9_./-]+\\.[A-Za-z0-9]{1,8})\\s+(?:does not exist|was not found|is missing)", RegexOption.IGNORE_CASE),
    )

    fun analyzeMissingFile(
        error: String,
        failedTask: AutonomousTask,
        workspaceFiles: List<String>,
        nextTaskId: String,
    ): MissingFileResolution? {
        val missingPath = MISSING_FILE_PATTERNS.firstNotNullOfOrNull { it.find(error)?.groupValues?.getOrNull(1) }
            ?: return null
        if (ExecutionSupervisor.isImpossibleLocalDeliverable(missingPath)) return null

        val targetBase = missingPath.substringAfterLast('/').lowercase(Locale.US)
        val fuzzyMatch = workspaceFiles.firstOrNull { wf ->
            wf.substringAfterLast('/').lowercase(Locale.US) == targetBase && wf != missingPath
        }
        if (fuzzyMatch != null) {
            return MissingFileResolution(
                missingPath = missingPath,
                fuzzyMatchedWorkspacePath = fuzzyMatch,
                synthesizedPrerequisiteTask = null,
            )
        }

        val prereq = AutonomousTask(
            id = nextTaskId,
            title = "Scaffold missing prerequisite: ${missingPath.substringAfterLast('/')}",
            description = "Create the missing prerequisite file '$missingPath' required by ${failedTask.id} (${failedTask.title}) with clean, compilable structure matching the project architecture.",
            expectedOutput = "Valid '$missingPath' file ready for ${failedTask.id}.",
            ownerAgentId = failedTask.ownerAgentId,
            status = WorkerTaskStatus.QUEUED,
            priority = (failedTask.priority + 5).coerceAtMost(100),
            dependsOn = failedTask.dependsOn,
            acceptanceCriteria = listOf("File '$missingPath' exists and passes syntax validation."),
            requiredFiles = listOf(missingPath),
            allowedPaths = listOf("*"),
            validationCommand = ValidationCommandAutoSynthesizer.synthesizeForFiles(listOf(missingPath)),
            extraInstructions = "AUTO-INJECTED PREREQUISITE: Create '$missingPath' cleanly so downstream task ${failedTask.id} can succeed.",
        )
        return MissingFileResolution(
            missingPath = missingPath,
            fuzzyMatchedWorkspacePath = null,
            synthesizedPrerequisiteTask = prereq,
        )
    }
}

// ---------------------------------------------------------------------------
// ERR-09: Deterministic Offline Mission-Map Fallback Repairer
// ---------------------------------------------------------------------------
object DeterministicMissionFallbackRepairer {

    /**
     * Produces a safe, deterministic [MissionMapPatch] when the PM LLM is unreachable,
     * rate-limited, or returns unparseable JSON during Supervisor -> PM coordination.
     */
    fun buildFallbackPatch(
        failedTask: AutonomousTask,
        error: String,
        workspaceFiles: List<String>,
        nextTaskNum: Int,
        maxRetries: Int,
    ): MissionMapPatch {
        val impossibleBins = failedTask.requiredFiles.filter { ExecutionSupervisor.isImpossibleLocalDeliverable(it) }
        val realReqs = failedTask.requiredFiles.filterNot { ExecutionSupervisor.isImpossibleLocalDeliverable(it) }
        val lower = error.lowercase(Locale.US)

        // Case 1: Task ONLY wanted impossible on-device binaries or local build execution -> skip & rewire downstream!
        if ((impossibleBins.isNotEmpty() && realReqs.isEmpty()) ||
            lower.contains("impossible") ||
            lower.contains("cannot execute './gradlew'") ||
            lower.contains("not supported on android")
        ) {
            return MissionMapPatch(
                operation = MissionPatchOperation.SKIP_AND_REWIRE,
                rationale = "Task ${failedTask.id} depended on an unsupported on-device build/binary step (${error.take(120)}); skipped and rewired downstream tasks directly to completed prerequisites.",
                replacementTasks = emptyList(),
                source = "deterministic_fallback",
            )
        }

        // Case 2: Missing file that matches a relocated file in workspace -> rewrite path in-place!
        val missingRes = MissingFilePrerequisiteInjector.analyzeMissingFile(error, failedTask, workspaceFiles, "T$nextTaskNum")
        if (missingRes?.fuzzyMatchedWorkspacePath != null) {
            val fixedPath = missingRes.fuzzyMatchedWorkspacePath
            val updatedReqs = failedTask.requiredFiles.map { if (it == missingRes.missingPath) fixedPath else it }
            val replacement = failedTask.copy(
                requiredFiles = updatedReqs,
                allowedPaths = listOf("*"),
                validationCommand = ValidationCommandAutoSynthesizer.synthesizeForFiles(updatedReqs),
                extraInstructions = "FALLBACK REPLAN: '${missingRes.missingPath}' is actually located at '$fixedPath' in the workspace. Operate on '$fixedPath' instead and call complete_task.",
                status = WorkerTaskStatus.QUEUED,
                attemptCount = 0,
                maxRetries = maxRetries,
                lastError = "",
                failureCategory = "",
            )
            return MissionMapPatch(
                operation = MissionPatchOperation.REPLACE_TASK,
                rationale = "Corrected relocated/misspelled workspace path '${missingRes.missingPath}' -> '$fixedPath'.",
                replacementTasks = listOf(replacement),
                source = "deterministic_fallback",
            )
        }

        // Case 3: Missing prerequisite file -> split into prerequisite scaffolding task + original task
        if (missingRes?.synthesizedPrerequisiteTask != null) {
            val prereq = missingRes.synthesizedPrerequisiteTask.copy(maxRetries = maxRetries)
            val followUpId = "T${nextTaskNum + 1}"
            val followUp = failedTask.copy(
                id = followUpId,
                dependsOn = listOf(prereq.id),
                allowedPaths = listOf("*"),
                validationCommand = ValidationCommandAutoSynthesizer.synthesizeForFiles(realReqs),
                status = WorkerTaskStatus.QUEUED,
                attemptCount = 0,
                maxRetries = maxRetries,
                lastError = "",
                failureCategory = "",
                extraInstructions = "FALLBACK REPLAN: Missing prerequisite '${missingRes.missingPath}' is created first by ${prereq.id}. Complete this task cleanly now.",
            )
            return MissionMapPatch(
                operation = MissionPatchOperation.SPLIT_AND_REPLACE,
                rationale = "Split ${failedTask.id} into prerequisite scaffolding (${prereq.id} for '${missingRes.missingPath}') followed by $followUpId.",
                replacementTasks = listOf(prereq, followUp),
                source = "deterministic_fallback",
            )
        }

        // Case 4: Generic repeated failure -> if already replanned once, skip & rewire; otherwise rewrite with simplified contract
        if (failedTask.pmReplanCount >= 1) {
            return MissionMapPatch(
                operation = MissionPatchOperation.SKIP_AND_REWIRE,
                rationale = "Task ${failedTask.id} still failed after prior PM replan (${error.take(120)}); skipped and rewired downstream tasks so the remaining Mission Map can complete.",
                replacementTasks = emptyList(),
                source = "deterministic_fallback",
            )
        }

        val simplified = failedTask.copy(
            requiredFiles = realReqs,
            allowedPaths = listOf("*"),
            allowedTools = (failedTask.allowedTools + listOf("write_file", "apply_patch", "run_validation", "complete_task")).distinct(),
            validationCommand = ValidationCommandAutoSynthesizer.synthesizeForFiles(realReqs),
            extraInstructions = "FALLBACK REPLAN: Previous contract failed repeatedly with: ${error.take(200)}. Deliver the minimal clean working implementation using only built-in validators and call complete_task.",
            status = WorkerTaskStatus.QUEUED,
            attemptCount = 0,
            maxRetries = maxRetries,
            lastError = "",
            failureCategory = "",
        )
        return MissionMapPatch(
            operation = MissionPatchOperation.REPLACE_TASK,
            rationale = "Simplified ${failedTask.id} contract, normalized validator, and expanded workspace scope for clean recovery.",
            replacementTasks = listOf(simplified),
            source = "deterministic_fallback",
        )
    }
}

// ---------------------------------------------------------------------------
// ERR-10: Zero-Touch Auto-Resume & Blocked-DAG Recovery Controller
// ---------------------------------------------------------------------------
data class BlockedRootCandidate(
    val failedPrerequisite: AutonomousTask,
    val blockedDownstreamIds: List<String>,
)

object ZeroTouchAutoResumeController {
    const val MAX_PM_REPLANS_PER_TASK = 2

    fun canPmReplan(task: AutonomousTask, maxReplans: Int = MAX_PM_REPLANS_PER_TASK): Boolean =
        task.pmReplanCount < maxReplans

    /**
     * Finds any FAILED task that is currently blocking downstream QUEUED/DRAFT/PAUSED tasks
     * and still has remaining PM replan budget, so the autonomous cycle can heal it automatically
     * instead of pausing the entire Mission Map.
     */
    fun findRecoverableBlockingFailures(
        tasks: List<AutonomousTask>,
        maxReplans: Int = MAX_PM_REPLANS_PER_TASK,
    ): List<BlockedRootCandidate> {
        val failedTasks = tasks.filter { it.status == WorkerTaskStatus.FAILED && canPmReplan(it, maxReplans) }
        val results = ArrayList<BlockedRootCandidate>()
        for (failed in failedTasks) {
            val dependents = TaskScheduler.findTransitiveDependents(tasks, failed.id)
            if (dependents.isNotEmpty()) {
                results.add(BlockedRootCandidate(failed, dependents))
            }
        }
        return results
    }
}
