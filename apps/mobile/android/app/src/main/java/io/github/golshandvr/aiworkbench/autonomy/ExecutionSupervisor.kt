package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.State
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Live Execution Supervisor (v6.1 — Autonomous Error-Intelligence & Live PM Replan Bridge).
 *
 * Monitors every worker outcome in real time. Instead of blindly retrying impossible tasks or
 * abandoning the Mission Map to the human:
 * 1. Fingerprints every failure and breaks identical-error / oscillating loops immediately
 * 2. Self-heals environment-impossible deliverables, permission mismatches, narrow scopes,
 *    unsupported validators, and flaky API errors
 * 3. Salvages partial progress so workers only fix the missing delta
 * 4. Actively invokes [SupervisorAction.COORDINATE_WITH_PM] with a structured [PmReplanBrief]
 *    so the Project Manager rewrites/splits/skips impossible tasks and rewires downstream DAGs
 * 5. Escalates to the human via [HumanAssistanceQueueStore] ONLY after automated healing and
 *    PM Mission Map replanning are genuinely exhausted.
 */
enum class SupervisorAction(val wire: String, val label: String) {
    ACCEPT_AFTER_HEAL("accept_after_heal", "Healed & Accepted"),
    SELF_HEAL_AND_RETRY("self_heal_and_retry", "Auto-Healed & Retried"),
    REASSIGN_AND_RETRY("reassign_and_retry", "Reassigned Worker"),
    BACKOFF_AND_RETRY("backoff_and_retry", "Backoff & Auto-Retried"),
    COORDINATE_WITH_PM("coordinate_with_pm", "Coordinated with PM"),
    ESCALATE_TO_HUMAN("escalate_to_human", "Escalated to Human"),
}

data class SupervisorIntervention(
    val id: String = "SUP-${UUID.randomUUID().toString().take(8)}",
    val timestamp: String = State.nowUtc(),
    val taskId: String,
    val action: SupervisorAction,
    val diagnosis: String,
    val resolution: String,
    val updatedTask: AutonomousTask,
    val backoffMs: Long = 0L,
    val shouldAcceptWorkspace: Boolean = false,
    val pmNotification: String = "",
    val humanEscalationReason: String = "",
    val pmReplanBrief: PmReplanBrief? = null,
)

object ExecutionSupervisor {
    const val AGENT_NAME = "Execution Supervisor"
    private val IMPOSSIBLE_BINARY_EXTS = listOf(".apk", ".aab", ".ipa", ".exe", ".dmg", ".jar", ".so")
    private val UNSUPPORTED_CMD_HINTS = listOf(
        "unsupported_on_device",
        "./gradlew",
        "gradle ",
        "which ",
        "cannot execute 'git'",
        "not available in the android local execution allowlist",
        "unknown option",
        "bad arg",
    )

    fun isImpossibleLocalDeliverable(path: String): Boolean {
        val lower = path.trim().lowercase(Locale.US)
        return IMPOSSIBLE_BINARY_EXTS.any { lower.endsWith(it) } ||
            lower.contains("build/outputs/apk") ||
            lower.contains("build/outputs/bundle")
    }

    fun isUnsupportedCommandFailure(error: String): Boolean {
        val lower = error.lowercase(Locale.US)
        return UNSUPPORTED_CMD_HINTS.any { lower.contains(it) }
    }

    /**
     * Evaluates a failed/rejected worker execution result and decides the highest-autonomy
     * recovery action — including live PM Mission Map replanning whenever a task is impossible,
     * stuck in an identical-error loop, or exhausts local worker retries.
     */
    fun diagnoseAndIntervene(
        task: AutonomousTask,
        res: WorkerExecutionResult,
        state: ProjectAutonomousState,
        agents: Map<String, AgentTemplate>,
        workspaceDir: File,
    ): SupervisorIntervention {
        val error = res.error.ifBlank { res.qualityReport?.summary ?: "Worker task failed without error details." }
        val updatedHistory = (task.errorHistory + error.take(220)).takeLast(6)
        val taskWithHistory = task.copy(
            errorHistory = updatedHistory,
            lastError = error.take(300),
            failureCategory = res.failureCategory.wire,
            updatedAt = State.nowUtc(),
        )

        val impossibleReqs = task.requiredFiles.filter { isImpossibleLocalDeliverable(it) }
        val remainingRealReqs = task.requiredFiles.filterNot { isImpossibleLocalDeliverable(it) }
        val maxSupervisorAttempts = maxOf(task.maxRetries, state.autonomyPolicy.maxRetriesPerTask, 3) + 1
        val canRetryAgain = task.attemptCount < maxSupervisorAttempts
        val canCoordinateWithPm = ZeroTouchAutoResumeController.canPmReplan(task)

        val loopDecision = IdenticalErrorLoopBreaker.evaluate(
            previousErrors = task.errorHistory,
            currentError = error,
            category = res.failureCategory.wire,
        )
        val trajectory = MultiAttemptTrajectoryAnalyzer.analyze(
            errorHistory = task.errorHistory,
            currentError = error,
            category = res.failureCategory.wire,
        )
        val extractedContext = ErrorContextDiffExtractor.extract(error) { rel ->
            val f = File(workspaceDir, rel)
            if (f.exists() && f.isFile) f.readText() else null
        }

        // 0. Hard credential failure cannot be fixed by PM replanning — escalate immediately
        if (res.failureCategory == FailureCategory.PROVIDER_ERROR) {
            val lower = error.lowercase(Locale.US)
            val isHardCredentialFailure = lower.contains("no enabled api provider") ||
                lower.contains("no enabled model profile") ||
                lower.contains("invalid api key") ||
                lower.contains("401 unauthorized")
            if (isHardCredentialFailure) {
                return escalateToHuman(
                    task = taskWithHistory,
                    res = res,
                    error = error,
                    diagnosis = "Hard provider/credential error: ${error.take(180)}",
                )
            }
        }

        // 1. Environment-impossible local binary deliverable (e.g. app-debug.apk on Android phone)
        if (impossibleReqs.isNotEmpty() && (res.failureCategory == FailureCategory.MISSING_DELIVERABLE || res.failureCategory == FailureCategory.NO_CHANGES || error.contains(".apk", ignoreCase = true))) {
            val allRealReqsPresent = remainingRealReqs.all { QualityGate.hasMatchingDeliverable(workspaceDir, it) }
            if (res.changedFiles.isNotEmpty() && allRealReqsPresent) {
                val healed = taskWithHistory.copy(
                    requiredFiles = remainingRealReqs,
                    validationCommand = "check-syntax",
                    lastError = "",
                    failureCategory = "",
                    validationSummary = "Supervisor healed impossible local APK deliverable; verified ${res.changedFiles.size} workspace file(s) for remote CI build.",
                    updatedAt = State.nowUtc(),
                )
                return SupervisorIntervention(
                    taskId = task.id,
                    action = SupervisorAction.ACCEPT_AFTER_HEAL,
                    diagnosis = "Task ${task.id} required local binary output (${impossibleReqs.joinToString(", ")}), which cannot be compiled on an Android phone.",
                    resolution = "Removed impossible local binary requirement and accepted the ${res.changedFiles.size} valid source/workflow file(s) so GitHub Actions can build the APK remotely.",
                    updatedTask = healed,
                    shouldAcceptWorkspace = true,
                    pmNotification = "Execution Supervisor resolved ${task.id}: local APK compilation is not possible on Android, so the worker's updated build/workflow files (${res.changedFiles.joinToString(", ")}) were accepted.",
                )
            }
            if (remainingRealReqs.isEmpty() && canCoordinateWithPm) {
                return coordinateWithPm(
                    task = taskWithHistory,
                    state = state,
                    workspaceDir = workspaceDir,
                    error = error,
                    category = res.failureCategory.wire,
                    signature = loopDecision.signature.fingerprint,
                    trajectorySummary = "Impossible task contract: required ONLY on-device compiled binary (${impossibleReqs.joinToString(", ")}).",
                    diagnosis = "Task ${task.id} is structurally impossible on Android because it only requires local binary output (${impossibleReqs.joinToString(", ")}).",
                    extractedContext = extractedContext,
                )
            }
            if (canRetryAgain && loopDecision.verdict == LoopBreakVerdict.CONTINUE_LOCAL_RETRY) {
                val healed = taskWithHistory.copy(
                    status = WorkerTaskStatus.QUEUED,
                    requiredFiles = remainingRealReqs,
                    validationCommand = "check-syntax",
                    extraInstructions = "SUPERVISOR DIRECTIVE: Local Gradle/APK compilation is NOT available on this Android device. Do NOT try to run ./gradlew, gradle, which, or git, and do NOT look for ${impossibleReqs.joinToString(", ")}. Instead, verify or update the project's GitHub Actions workflow (.github/workflows/build.yml) and build configuration so CI builds the APK cleanly, run check-syntax, and call complete_task.",
                    lastError = "",
                    failureCategory = "",
                    updatedAt = State.nowUtc(),
                )
                return SupervisorIntervention(
                    taskId = task.id,
                    action = SupervisorAction.SELF_HEAL_AND_RETRY,
                    diagnosis = "Task ${task.id} was blocked by impossible on-device binary requirement: ${impossibleReqs.joinToString(", ")}.",
                    resolution = "Stripped impossible binary deliverable, reset validator to check-syntax, and re-queued with CI-oriented instructions.",
                    updatedTask = healed,
                    pmNotification = "Execution Supervisor adapted ${task.id} from impossible local APK output (${impossibleReqs.joinToString(", ")}) to CI workflow verification.",
                )
            }
        }

        // 2. Identical-Error Loop Breaker OR Oscillating/Stagnant Trajectory -> LIVE PM MISSION MAP REPLAN!
        val isTransientProviderError = res.failureCategory == FailureCategory.PROVIDER_ERROR &&
            FlakyApiCircuitRerouter.evaluate(error, "", task.attemptCount, emptyList()).isTransient
        if (!isTransientProviderError && canCoordinateWithPm &&
            (loopDecision.verdict == LoopBreakVerdict.ESCALATE_TO_PM_REPLAN || trajectory.recommendPmReplan)
        ) {
            return coordinateWithPm(
                task = taskWithHistory,
                state = state,
                workspaceDir = workspaceDir,
                error = error,
                category = res.failureCategory.wire,
                signature = loopDecision.signature.fingerprint,
                trajectorySummary = trajectory.summary,
                diagnosis = loopDecision.reason,
                extractedContext = extractedContext,
            )
        }

        // 3. Permission denied -> Tool-Permission & Role Auto-Negotiator
        if ((res.failureCategory == FailureCategory.PERMISSION_DENIED || error.contains("is not permitted for agent", ignoreCase = true)) && canRetryAgain) {
            val negotiation = ToolPermissionAutoNegotiator.negotiate(taskWithHistory, error, agents)
            if (negotiation.resolved) {
                val reassigned = taskWithHistory.copy(
                    status = WorkerTaskStatus.QUEUED,
                    ownerAgentId = negotiation.targetAgentId,
                    allowedTools = negotiation.expandedTools,
                    extraInstructions = "SUPERVISOR REASSIGNMENT: ${negotiation.summary} Apply the required fixes cleanly, validate with check-syntax, and call complete_task.",
                    lastError = "",
                    failureCategory = "",
                    updatedAt = State.nowUtc(),
                )
                return SupervisorIntervention(
                    taskId = task.id,
                    action = SupervisorAction.REASSIGN_AND_RETRY,
                    diagnosis = "Assigned agent lacked required tool permissions ($error).",
                    resolution = negotiation.summary,
                    updatedTask = reassigned,
                    pmNotification = "Execution Supervisor auto-negotiated permissions for ${task.id}: ${negotiation.summary}",
                )
            }
        }

        // 4. Scope violation -> safely expand allowedPaths to workspace root
        if (res.failureCategory == FailureCategory.SCOPE_VIOLATION && canRetryAgain) {
            val expanded = taskWithHistory.copy(
                status = WorkerTaskStatus.QUEUED,
                allowedPaths = listOf("*"),
                extraInstructions = "SUPERVISOR DIRECTIVE: Expanded workspace path scope after scope rejection ($error). Re-apply your changes cleanly and call complete_task.",
                lastError = "",
                failureCategory = "",
                updatedAt = State.nowUtc(),
            )
            return SupervisorIntervention(
                taskId = task.id,
                action = SupervisorAction.SELF_HEAL_AND_RETRY,
                diagnosis = "Task ${task.id} failed due to overly narrow allowedPaths scope.",
                resolution = "Expanded task allowedPaths to workspace root ('*') and re-queued.",
                updatedTask = expanded,
            )
        }

        // 5. Unsupported shell command / validation failure -> synthesize built-in validator & steer
        if ((res.failureCategory == FailureCategory.VALIDATION_FAILED || isUnsupportedCommandFailure(error)) && canRetryAgain) {
            val synthesizedValidator = ValidationCommandAutoSynthesizer.synthesizeForFiles(
                task.requiredFiles + res.changedFiles,
            )
            val contextHint = if (extractedContext.filePath.isNotBlank()) {
                " Focus on ${extractedContext.filePath}${if (extractedContext.lineNumber > 0) ":${extractedContext.lineNumber}" else ""}."
            } else ""
            val healed = taskWithHistory.copy(
                status = WorkerTaskStatus.QUEUED,
                validationCommand = synthesizedValidator,
                extraInstructions = "SUPERVISOR DIRECTIVE: Only built-in Android validators are supported (check-syntax, validate-json, validate-xml, validate-yaml, check-files). NEVER run ./gradlew, gradle, which, git, or shell pipes.$contextHint Fix the error ($error), run '$synthesizedValidator', and call complete_task.",
                updatedAt = State.nowUtc(),
            )
            return SupervisorIntervention(
                taskId = task.id,
                action = SupervisorAction.SELF_HEAL_AND_RETRY,
                diagnosis = "Worker attempted an unsupported command or failed validation (${error.take(120)}).",
                resolution = "Synthesized built-in validator '$synthesizedValidator' and injected targeted fix context.",
                updatedTask = healed,
            )
        }

        // 6. Transient Provider / Rate-Limit / Network error -> Circuit-Isolated Backoff & Retry
        if (res.failureCategory == FailureCategory.PROVIDER_ERROR && canRetryAgain) {
            val reroute = FlakyApiCircuitRerouter.evaluate(error, "", task.attemptCount, emptyList())
            val waitMs = if (reroute.backoffMs > 0L) reroute.backoffMs else (task.attemptCount * 3000L).coerceIn(2500L, 10000L)
            val retried = taskWithHistory.copy(
                status = WorkerTaskStatus.QUEUED,
                extraInstructions = "SUPERVISOR DIRECTIVE: Previous attempt hit a transient API/network error (${error.take(140)}). Continue cleanly from the task brief and call complete_task.",
                updatedAt = State.nowUtc(),
            )
            return SupervisorIntervention(
                taskId = task.id,
                action = SupervisorAction.BACKOFF_AND_RETRY,
                diagnosis = "Transient API/network/rate-limit failure: ${error.take(140)}",
                resolution = reroute.summary,
                updatedTask = retried,
                backoffMs = waitMs,
            )
        }

        // 7. Standard repairable failure within retry budget -> Salvage partial progress & steer
        if (canRetryAgain) {
            val salvage = PartialProgressSalvager.analyze(task.requiredFiles, res.changedFiles, workspaceDir)
            val directive = when {
                error.contains("Watchdog", ignoreCase = true) ->
                    "SUPERVISOR DIRECTIVE: Previous attempt triggered Watchdog loop ($error). Do NOT repeat read_file/list_files/search_files. Immediately write the required files and call complete_task."
                res.failureCategory == FailureCategory.MISSING_DELIVERABLE ->
                    "SUPERVISOR DIRECTIVE: ${salvage.deltaDirective}"
                else ->
                    "SUPERVISOR DIRECTIVE: Previous attempt failed [${res.failureCategory.wire}]: $error. ${salvage.deltaDirective}"
            }
            val retried = taskWithHistory.copy(
                status = WorkerTaskStatus.QUEUED,
                extraInstructions = directive,
                updatedAt = State.nowUtc(),
            )
            return SupervisorIntervention(
                taskId = task.id,
                action = SupervisorAction.SELF_HEAL_AND_RETRY,
                diagnosis = "Attempt #${task.attemptCount} failed [${res.failureCategory.wire}]: ${error.take(160)}",
                resolution = "Injected targeted Supervisor recovery directive (salvaged ${salvage.validCompletedFiles.size}/${task.requiredFiles.size} deliverables) and re-queued ${task.id}.",
                updatedTask = retried,
            )
        }

        // 8. Local retries exhausted -> BEFORE giving up to human, coordinate LIVE with PM to repair Mission Map!
        if (canCoordinateWithPm) {
            return coordinateWithPm(
                task = taskWithHistory,
                state = state,
                workspaceDir = workspaceDir,
                error = error,
                category = res.failureCategory.wire,
                signature = loopDecision.signature.fingerprint,
                trajectorySummary = trajectory.summary,
                diagnosis = "Local retries exhausted (${task.attemptCount} attempts) on ${task.id}: ${error.take(160)}. Handing exact error to Project Manager to repair Mission Map.",
                extractedContext = extractedContext,
            )
        }

        // 9. True Last Resort -> Escalate to Human ONLY after both local retries AND PM replanning failed
        return escalateToHuman(
            task = taskWithHistory,
            res = res,
            error = error,
            diagnosis = "Task ${task.id} still failed after ${task.attemptCount} supervised attempt(s) and ${task.pmReplanCount} PM replan(s): ${error.take(180)}",
        )
    }

    private fun coordinateWithPm(
        task: AutonomousTask,
        state: ProjectAutonomousState,
        workspaceDir: File,
        error: String,
        category: String,
        signature: String,
        trajectorySummary: String,
        diagnosis: String,
        extractedContext: ExtractedErrorContext,
    ): SupervisorIntervention {
        val directDeps = state.tasks.filter { task.id in it.dependsOn && !it.status.isTerminal() }.map { it.id }
        val transitiveDeps = TaskScheduler.findTransitiveDependents(state.tasks, task.id)
        val workspaceFiles = listWorkspaceFilesSafe(workspaceDir)
        val brief = PmReplanBrief(
            projectId = state.projectId,
            failedTask = task,
            exactError = error,
            failureCategory = category,
            errorSignature = signature,
            trajectorySummary = trajectorySummary,
            directDependents = directDeps,
            transitiveDependents = transitiveDeps,
            workspaceFiles = workspaceFiles,
            supervisorDiagnosis = diagnosis,
            extractedContext = extractedContext,
        )
        return SupervisorIntervention(
            taskId = task.id,
            action = SupervisorAction.COORDINATE_WITH_PM,
            diagnosis = diagnosis,
            resolution = "Sent exact failure brief ($signature) and ${transitiveDeps.size} downstream dependent(s) to Project Manager for live Mission Map repair.",
            updatedTask = task,
            pmNotification = "Execution Supervisor -> Project Manager: ${task.id} (${task.title}) failed with '$error'. Requesting immediate Mission Map repair & downstream DAG rewiring.",
            pmReplanBrief = brief,
        )
    }

    private fun escalateToHuman(
        task: AutonomousTask,
        res: WorkerExecutionResult,
        error: String,
        diagnosis: String,
    ): SupervisorIntervention {
        val failedTask = task.copy(
            status = WorkerTaskStatus.FAILED,
            lastError = error.take(300),
            failureCategory = res.failureCategory.wire,
            validationSummary = res.qualityReport?.summary ?: error,
            updatedAt = State.nowUtc(),
        )
        return SupervisorIntervention(
            taskId = task.id,
            action = SupervisorAction.ESCALATE_TO_HUMAN,
            diagnosis = diagnosis,
            resolution = "Escalated to Human Assistance Queue after exhausting supervised retries and PM replanning.",
            updatedTask = failedTask,
            pmNotification = "Execution Supervisor escalated ${task.id} (${task.title}) to you after ${task.attemptCount} attempts and ${task.pmReplanCount} PM replan(s). Root blocker: ${error.take(200)}",
            humanEscalationReason = "Execution Supervisor attempted ${task.attemptCount} automated recoveries and ${task.pmReplanCount} PM Mission Map replan(s) on ${task.id} (${task.title}) but could not resolve: ${error.take(240)}",
        )
    }

    private fun listWorkspaceFilesSafe(rootDir: File): List<String> {
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()
        val out = ArrayList<String>()
        fun walk(dir: File, prefix: String) {
            val children = dir.listFiles() ?: return
            for (c in children.sortedBy { it.name }) {
                if (c.name.startsWith(".git")) continue
                val rel = if (prefix.isEmpty()) c.name else "$prefix/${c.name}"
                if (c.isDirectory) {
                    if (out.size < 80) walk(c, rel)
                } else {
                    out.add(rel)
                    if (out.size >= 80) return
                }
            }
        }
        walk(rootDir, "")
        return out
    }
}
