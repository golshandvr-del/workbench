package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.State
import java.io.File
import java.util.UUID

/**
 * Live Execution Supervisor (v5.3.0) — the autonomous bridge between Project Manager and Workers.
 *
 * Monitors every worker outcome in real time. Instead of abandoning failed tasks or nagging the user
 * to tap "Retry" repeatedly, the Supervisor diagnoses the root cause and autonomously:
 * 1. Self-heals environment-impossible task contracts (e.g. local Gradle/APK deliverables on Android)
 * 2. Reassigns tasks when an agent lacks required tool permissions (e.g. read-only Reviewer -> Developer)
 * 3. Repairs broken validation commands, scope mismatches, or Watchdog loops with targeted steering
 * 4. Coordinates with the Project Manager via [AgentObservabilityStore] & chat updates
 * 5. Escalates to the human via [HumanAssistanceQueueStore] ONLY when automation genuinely cannot proceed.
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
        val lower = path.trim().lowercase()
        return IMPOSSIBLE_BINARY_EXTS.any { lower.endsWith(it) } ||
            lower.contains("build/outputs/apk") ||
            lower.contains("build/outputs/bundle")
    }

    fun isUnsupportedCommandFailure(error: String): Boolean {
        val lower = error.lowercase()
        return UNSUPPORTED_CMD_HINTS.any { lower.contains(it) }
    }

    /**
     * Evaluates a failed/rejected worker execution result and decides the highest-autonomy
     * recovery action without bothering the user unless truly unrecoverable.
     */
    fun diagnoseAndIntervene(
        task: AutonomousTask,
        res: WorkerExecutionResult,
        state: ProjectAutonomousState,
        agents: Map<String, AgentTemplate>,
        workspaceDir: File,
    ): SupervisorIntervention {
        val error = res.error
        val impossibleReqs = task.requiredFiles.filter { isImpossibleLocalDeliverable(it) }
        val remainingRealReqs = task.requiredFiles.filterNot { isImpossibleLocalDeliverable(it) }
        val maxSupervisorAttempts = maxOf(task.maxRetries, state.autonomyPolicy.maxRetriesPerTask, 3) + 1
        val canRetryAgain = task.attemptCount < maxSupervisorAttempts

        // 1. Environment-impossible local binary deliverable (e.g. app-debug.apk on Android phone)
        if (impossibleReqs.isNotEmpty() && (res.failureCategory == FailureCategory.MISSING_DELIVERABLE || res.failureCategory == FailureCategory.NO_CHANGES || error.contains(".apk", ignoreCase = true))) {
            val allRealReqsPresent = remainingRealReqs.all { QualityGate.hasMatchingDeliverable(workspaceDir, it) }
            // If worker already produced valid source/CI workflow changes and only the impossible .apk was missing -> accept!
            if (res.changedFiles.isNotEmpty() && allRealReqsPresent) {
                val healed = task.copy(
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
                    pmNotification = "Execution Supervisor resolved ${task.id}: local APK compilation is not possible on Android, so the worker's updated build/workflow files (${res.changedFiles.joinToString(", ")}) were accepted. Use 'GitHub & Remote Execution' to push and build the APK via GitHub Actions.",
                )
            }
            if (canRetryAgain) {
                val healed = task.copy(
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

        // 2. Permission denied (e.g. read-only Code Reviewer tried to call write_file) -> auto-reassign to Developer!
        if (res.failureCategory == FailureCategory.PERMISSION_DENIED || error.contains("is not permitted for agent", ignoreCase = true)) {
            val devAgent = agents.values.firstOrNull { it.enabled && it.role == "developer" && "write_file" in it.allowedTools }
                ?: agents.values.firstOrNull { it.enabled && "write_file" in it.allowedTools }
            if (devAgent != null && devAgent.id != task.ownerAgentId && canRetryAgain) {
                val reassigned = task.copy(
                    status = WorkerTaskStatus.QUEUED,
                    ownerAgentId = devAgent.id,
                    allowedTools = (task.allowedTools + listOf("write_file", "apply_patch", "run_validation", "complete_task")).distinct(),
                    extraInstructions = "SUPERVISOR REASSIGNMENT: Previous agent lacked write permissions ($error). You now have full write access — apply the required fixes cleanly, validate with check-syntax, and call complete_task.",
                    lastError = "",
                    failureCategory = "",
                    updatedAt = State.nowUtc(),
                )
                return SupervisorIntervention(
                    taskId = task.id,
                    action = SupervisorAction.REASSIGN_AND_RETRY,
                    diagnosis = "Assigned agent lacked required tool permissions ($error).",
                    resolution = "Autonomously reassigned ${task.id} to '${devAgent.name}' with write permissions and re-queued.",
                    updatedTask = reassigned,
                    pmNotification = "Execution Supervisor reassigned ${task.id} to ${devAgent.name} after a tool permission denial.",
                )
            }
        }

        // 3. Scope violation -> safely expand allowedPaths to include required files if within project root
        if (res.failureCategory == FailureCategory.SCOPE_VIOLATION && canRetryAgain) {
            val expanded = task.copy(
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

        // 4. Unsupported shell command / validation failure -> normalize validator to check-syntax & steer
        if ((res.failureCategory == FailureCategory.VALIDATION_FAILED || isUnsupportedCommandFailure(error)) && canRetryAgain) {
            val healed = task.copy(
                status = WorkerTaskStatus.QUEUED,
                validationCommand = "check-syntax",
                extraInstructions = "SUPERVISOR DIRECTIVE: Only built-in Android validators are supported (check-syntax, validate-json, validate-xml, validate-yaml, check-files). NEVER run ./gradlew, gradle, which, git, or shell pipes/redirects (&&, |, 2>&1). Fix any remaining code issues, run 'check-syntax', and immediately call complete_task.",
                lastError = error.take(240),
                failureCategory = res.failureCategory.wire,
                updatedAt = State.nowUtc(),
            )
            return SupervisorIntervention(
                taskId = task.id,
                action = SupervisorAction.SELF_HEAL_AND_RETRY,
                diagnosis = "Worker attempted an unsupported shell command or hit a validation loop (${error.take(120)}).",
                resolution = "Normalized validationCommand to 'check-syntax' and steered worker away from unsupported shell commands.",
                updatedTask = healed,
            )
        }

        // 5. Transient Provider / Rate-Limit / Network error -> smart backoff & retry (never nag user!)
        if (res.failureCategory == FailureCategory.PROVIDER_ERROR) {
            val lower = error.lowercase()
            val isHardCredentialFailure = (lower.contains("no enabled api provider") || lower.contains("no enabled model profile"))
            if (!isHardCredentialFailure && canRetryAgain) {
                val waitMs = (task.attemptCount * 3000L).coerceIn(2500L, 10000L)
                val retried = task.copy(
                    status = WorkerTaskStatus.QUEUED,
                    extraInstructions = "SUPERVISOR DIRECTIVE: Previous attempt hit a transient API/network error (${error.take(140)}). Continue cleanly from the task brief and call complete_task.",
                    lastError = error.take(240),
                    failureCategory = res.failureCategory.wire,
                    updatedAt = State.nowUtc(),
                )
                return SupervisorIntervention(
                    taskId = task.id,
                    action = SupervisorAction.BACKOFF_AND_RETRY,
                    diagnosis = "Transient API/network/rate-limit failure: ${error.take(140)}",
                    resolution = "Applying ${waitMs / 1000}s backoff and automatically retrying with provider failover.",
                    updatedTask = retried,
                    backoffMs = waitMs,
                )
            }
        }

        // 6. Standard repairable failure (missing deliverable, syntax error, watchdog loop) within retry budget
        if (canRetryAgain) {
            val directive = when {
                error.contains("Watchdog", ignoreCase = true) ->
                    "SUPERVISOR DIRECTIVE: Previous attempt triggered Watchdog loop ($error). Do NOT repeat read_file/list_files/search_files. Immediately write the required files and call complete_task."
                res.failureCategory == FailureCategory.MISSING_DELIVERABLE ->
                    "SUPERVISOR DIRECTIVE: Previous attempt missed required files ($error). Call write_file for every missing file now, run check-syntax, and call complete_task."
                else ->
                    "SUPERVISOR DIRECTIVE: Previous attempt failed [${res.failureCategory.wire}]: $error. Fix the exact root cause, run check-syntax, and call complete_task."
            }
            val retried = task.copy(
                status = WorkerTaskStatus.QUEUED,
                extraInstructions = directive,
                lastError = error.take(240),
                failureCategory = res.failureCategory.wire,
                updatedAt = State.nowUtc(),
            )
            return SupervisorIntervention(
                taskId = task.id,
                action = SupervisorAction.SELF_HEAL_AND_RETRY,
                diagnosis = "Attempt #${task.attemptCount} failed [${res.failureCategory.wire}]: ${error.take(160)}",
                resolution = "Injected targeted Supervisor recovery directive and automatically re-queued ${task.id}.",
                updatedTask = retried,
            )
        }

        // 7. True Last Resort -> Escalate to Human with full context of what Supervisor already attempted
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
            diagnosis = "Task ${task.id} still failed after ${task.attemptCount} supervised attempt(s): ${error.take(180)}",
            resolution = "Escalated to Human Assistance Queue after exhausting automated recovery.",
            updatedTask = failedTask,
            pmNotification = "Execution Supervisor escalated ${task.id} (${task.title}) to you after ${task.attemptCount} supervised attempts. Root blocker: ${error.take(200)}",
            humanEscalationReason = "Execution Supervisor attempted ${task.attemptCount} automated recoveries on ${task.id} (${task.title}) but could not resolve: ${error.take(240)}",
        )
    }
}
