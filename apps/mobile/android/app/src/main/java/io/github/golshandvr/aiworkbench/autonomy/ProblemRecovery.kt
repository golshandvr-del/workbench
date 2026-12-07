package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.ModelError
import java.io.IOException
import java.util.UUID

/**
 * Centralized structured error classification and guided recovery architecture (v4.7.0).
 *
 * Every user-facing failure is translated into a [UserFacingProblem] with:
 * - Plain-language title & explanation (never just "HTTP 429" or "Error")
 * - Explicit data-safety reassurance
 * - Most likely cause
 * - One primary actionable [RecoveryAction] + optional alternatives
 * - Expandable technical details and a diagnostic reference ID
 */
enum class ProblemSeverity(val wire: String, val badgeTone: String, val label: String) {
    INFO("info", "active", "INFO"),
    WARNING("warning", "warn", "WARNING"),
    RECOVERABLE_ERROR("recoverable_error", "warn", "ACTION NEEDED"),
    BLOCKING_ERROR("blocking_error", "err", "BLOCKED"),
    CRITICAL("critical", "err", "CRITICAL"),
}

enum class ProblemCategory(val wire: String) {
    API_PROVIDER("api_provider"),
    QUOTA_AND_BILLING("quota_and_billing"),
    AGENT_AND_AUTOMATION("agent_and_automation"),
    WORKSPACE_AND_GIT("workspace_and_git"),
    DEVICE_AND_LIFECYCLE("device_and_lifecycle"),
    CONFIGURATION("configuration"),
}

enum class RecoveryActionId(val wire: String) {
    OPEN_PROVIDER_SETTINGS("open_provider_settings"),
    TEST_PROVIDER("test_provider"),
    CLEAR_COOLDOWN("clear_cooldown"),
    RETRY_FAILED_TASKS("retry_failed_tasks"),
    RESUME_INTERRUPTED_TASKS("resume_interrupted_tasks"),
    REASSIGN_WORKER("reassign_worker"),
    OPEN_AGENTS_LIBRARY("open_agents_library"),
    OPEN_FILES_TAB("open_files_tab"),
    OPEN_TEAM_TAB("open_team_tab"),
    OPEN_PM_CHAT("open_pm_chat"),
    OPEN_EVENTS_TAB("open_events_tab"),
    CREATE_STARTER_INSTRUCTIONS("create_starter_instructions"),
    CREATE_LOCAL_SNAPSHOT("create_local_snapshot"),
    RUN_SYNTAX_CHECK("run_syntax_check"),
    RUN_HEALTH_AUDIT("run_health_audit"),
    APPROVE_SPEC("approve_spec"),
    GENERATE_PLAN("generate_plan"),
    RUN_WORKERS("run_workers"),
    PLAN_NEXT_PHASE("plan_next_phase"),
    EXPORT_ZIP("export_zip"),
    CREATE_PROJECT("create_project"),
    STOP_EXECUTION("stop_execution"),
    REVIEW_APPROVALS("review_approvals"),
}

data class RecoveryAction(
    val id: RecoveryActionId,
    val label: String,
    val description: String = "",
    val requiresConfirmation: Boolean = false,
    val reversible: Boolean = true,
    val automatable: Boolean = false,
    val expectedResult: String = "",
)

data class UserFacingProblem(
    val code: String,
    val category: ProblemCategory,
    val severity: ProblemSeverity,
    val title: String,
    val explanation: String,
    val attemptedAction: String,
    val blockerReason: String,
    val dataSafetyNote: String = "Your project files and completed work are safe.",
    val likelyCause: String = "",
    val retryable: Boolean = false,
    val recoverable: Boolean = true,
    val primaryAction: RecoveryAction,
    val alternativeActions: List<RecoveryAction> = emptyList(),
    val technicalDetails: String = "",
    val projectId: String = "",
    val taskId: String = "",
    val agentId: String = "",
    val diagnosticId: String = "DIAG-${UUID.randomUUID().toString().take(8).uppercase(Locale.US)}",
)

object ProblemClassifier {

    fun fromThrowable(
        error: Throwable,
        attemptedAction: String = "Run AI operation",
        projectId: String = "",
        taskId: String = "",
        agentId: String = "",
        quotaResetMs: Long = 0L,
    ): UserFacingProblem {
        val raw = error.message.orEmpty().ifBlank { error.javaClass.simpleName }
        val lower = raw.lowercase(Locale.US)

        if (error is LlmException) {
            return fromLlmException(error, attemptedAction, projectId, taskId, agentId, quotaResetMs)
        }

        // Configuration & missing model/provider errors
        if (error is ModelError) {
            return when {
                lower.contains("no enabled model profile") || lower.contains("configure an api provider") -> UserFacingProblem(
                    code = "CFG_NO_MODEL",
                    category = ProblemCategory.CONFIGURATION,
                    severity = ProblemSeverity.BLOCKING_ERROR,
                    title = "No AI model is ready",
                    explanation = "Workbench needs at least one enabled API provider and model profile before it can run.",
                    attemptedAction = attemptedAction,
                    blockerReason = "No active model profile was found in your settings.",
                    likelyCause = "You haven't connected an API provider yet, or all model profiles are disabled.",
                    retryable = false,
                    primaryAction = RecoveryAction(
                        id = RecoveryActionId.OPEN_PROVIDER_SETTINGS,
                        label = "Configure API & Model",
                        description = "Add an API provider using a 1-tap preset (OpenRouter, Groq, Gemini, OpenAI, or Anthropic).",
                        expectedResult = "Enables the Project Manager and all Workers immediately.",
                    ),
                    technicalDetails = raw,
                    projectId = projectId,
                    taskId = taskId,
                    agentId = agentId,
                )

                lower.contains("approve the project specification") -> UserFacingProblem(
                    code = "FLOW_SPEC_UNAPPROVED",
                    category = ProblemCategory.AGENT_AND_AUTOMATION,
                    severity = ProblemSeverity.WARNING,
                    title = "Specification needs your approval first",
                    explanation = "Before generating tasks or writing code, please review and approve your project specification.",
                    attemptedAction = attemptedAction,
                    blockerReason = "The current specification is still in draft status.",
                    likelyCause = "Approval protects you from spending API credits on the wrong plan.",
                    retryable = true,
                    primaryAction = RecoveryAction(
                        id = RecoveryActionId.APPROVE_SPEC,
                        label = "Approve Specification",
                        description = "Approve the current specification draft so planning can proceed.",
                    ),
                    alternativeActions = listOf(
                        RecoveryAction(RecoveryActionId.OPEN_PM_CHAT, "Review in PM Chat", "Inspect or refine the specification first."),
                    ),
                    technicalDetails = raw,
                    projectId = projectId,
                )

                lower.contains("dependency cycle") -> UserFacingProblem(
                    code = "PLAN_DEPENDENCY_CYCLE",
                    category = ProblemCategory.AGENT_AND_AUTOMATION,
                    severity = ProblemSeverity.RECOVERABLE_ERROR,
                    title = "Task plan has a circular dependency",
                    explanation = "Two or more planned tasks depend on each other, so neither can start first.",
                    attemptedAction = attemptedAction,
                    blockerReason = "The generated task graph contains a dependency loop.",
                    likelyCause = "The AI model linked tasks in a cycle while generating the plan.",
                    retryable = true,
                    primaryAction = RecoveryAction(
                        id = RecoveryActionId.GENERATE_PLAN,
                        label = "Regenerate Build Plan",
                        description = "Ask the Project Manager to generate a clean, acyclic task plan.",
                    ),
                    technicalDetails = raw,
                    projectId = projectId,
                )

                lower.contains("outside workspace") || lower.contains("path traversal") || lower.contains("unsafe") -> UserFacingProblem(
                    code = "WS_UNSAFE_PATH",
                    category = ProblemCategory.WORKSPACE_AND_GIT,
                    severity = ProblemSeverity.BLOCKING_ERROR,
                    title = "Blocked an unsafe file path",
                    explanation = "Workbench stopped an attempt to access a file outside your project folder.",
                    attemptedAction = attemptedAction,
                    blockerReason = "Path boundary security policy rejected the requested path.",
                    likelyCause = "An AI tool call or manual input used '..' or an absolute path outside the project workspace.",
                    retryable = false,
                    primaryAction = RecoveryAction(
                        id = RecoveryActionId.OPEN_FILES_TAB,
                        label = "Inspect Workspace Files",
                        description = "View valid files inside this project's workspace.",
                    ),
                    technicalDetails = raw,
                    projectId = projectId,
                    taskId = taskId,
                )

                else -> UserFacingProblem(
                    code = "MODEL_ERROR",
                    category = ProblemCategory.AGENT_AND_AUTOMATION,
                    severity = ProblemSeverity.RECOVERABLE_ERROR,
                    title = "Could not complete this step",
                    explanation = raw.take(240),
                    attemptedAction = attemptedAction,
                    blockerReason = raw.take(180),
                    likelyCause = "A prerequisite or project state requirement was not met.",
                    retryable = true,
                    primaryAction = RecoveryAction(
                        id = RecoveryActionId.RUN_HEALTH_AUDIT,
                        label = "Run Project Health Audit",
                        description = "Check project configuration, files, and readiness.",
                    ),
                    alternativeActions = listOf(
                        RecoveryAction(RecoveryActionId.OPEN_PM_CHAT, "Open PM Chat", "Discuss or adjust the plan with the Project Manager."),
                    ),
                    technicalDetails = raw,
                    projectId = projectId,
                    taskId = taskId,
                    agentId = agentId,
                )
            }
        }

        // Storage / IO / ZIP / Network errors
        if (error is IOException || lower.contains("no space left") || lower.contains("enospc")) {
            val isStorage = lower.contains("no space left") || lower.contains("enospc") || lower.contains("storage")
            return UserFacingProblem(
                code = if (isStorage) "DEV_STORAGE_FULL" else "WS_IO_ERROR",
                category = if (isStorage) ProblemCategory.DEVICE_AND_LIFECYCLE else ProblemCategory.WORKSPACE_AND_GIT,
                severity = ProblemSeverity.BLOCKING_ERROR,
                title = if (isStorage) "Device storage is full" else "File or storage operation failed",
                explanation = if (isStorage) {
                    "Android could not write project files because available storage space is exhausted."
                } else {
                    "Workbench could not read or save a file during this operation."
                },
                attemptedAction = attemptedAction,
                blockerReason = raw.take(180),
                likelyCause = if (isStorage) "Low internal storage on the device." else "Temporary file I/O interruption or invalid destination.",
                retryable = !isStorage,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.OPEN_FILES_TAB,
                    label = "Open Project Files",
                    description = "Check your existing project files and snapshots.",
                ),
                technicalDetails = "${error.javaClass.simpleName}: $raw",
                projectId = projectId,
                taskId = taskId,
            )
        }

        // GitHub Actions / Workflow Dispatch / PAT Scope forensic classification (CICD-06)
        val isGitHubContext = attemptedAction.contains("github", ignoreCase = true) ||
            attemptedAction.contains("workflow", ignoreCase = true) ||
            lower.contains("github") || lower.contains("workflow_dispatch") ||
            lower.contains("/actions/workflows/") || lower.contains("github token")
        if (isGitHubContext) {
            val diag = GitHubErrorForensicClassifier.classify(raw)
            return UserFacingProblem(
                code = "GH_${diag.kind.wire.uppercase(Locale.US)}",
                category = ProblemCategory.WORKSPACE_AND_GIT,
                severity = if (diag.autoRecoverable) ProblemSeverity.RECOVERABLE_ERROR else ProblemSeverity.BLOCKING_ERROR,
                title = diag.title,
                explanation = diag.plainCause,
                attemptedAction = attemptedAction,
                blockerReason = diag.plainCause,
                likelyCause = diag.recommendedFix,
                retryable = diag.autoRecoverable,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.OPEN_EVENTS_TAB,
                    label = "Inspect Event Logs",
                    description = diag.recommendedFix,
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.RUN_HEALTH_AUDIT, "Run Project Health Audit", "Check workflow YAML, branch sync, and token configuration."),
                ),
                technicalDetails = "${error.javaClass.simpleName}: $raw",
                projectId = projectId,
                taskId = taskId,
                agentId = agentId,
            )
        }

        return UserFacingProblem(
            code = "UNEXPECTED_ERROR",
            category = ProblemCategory.AGENT_AND_AUTOMATION,
            severity = ProblemSeverity.RECOVERABLE_ERROR,
            title = "Something interrupted this operation",
            explanation = "Workbench encountered an unexpected issue while trying to: $attemptedAction.",
            attemptedAction = attemptedAction,
            blockerReason = raw.take(180),
            likelyCause = "A transient runtime or provider response issue occurred.",
            retryable = true,
            primaryAction = RecoveryAction(
                id = RecoveryActionId.OPEN_EVENTS_TAB,
                label = "Inspect Event Logs",
                description = "View the recent activity trail to diagnose what happened.",
            ),
            alternativeActions = listOf(
                RecoveryAction(RecoveryActionId.RUN_HEALTH_AUDIT, "Run Project Health Audit", "Check project configuration and workspace health."),
            ),
            technicalDetails = "${error.javaClass.name}: $raw",
            projectId = projectId,
            taskId = taskId,
            agentId = agentId,
        )
    }

    fun fromLlmException(
        error: LlmException,
        attemptedAction: String = "Contact AI provider",
        projectId: String = "",
        taskId: String = "",
        agentId: String = "",
        quotaResetMs: Long = 0L,
    ): UserFacingProblem {
        val raw = error.message.orEmpty()
        val lower = raw.lowercase(Locale.US)

        // Detect tool-calling incompatibility explicitly
        if (lower.contains("tool") && (lower.contains("not support") || lower.contains("unsupported") || lower.contains("does not support"))) {
            return UserFacingProblem(
                code = "API_TOOLS_UNSUPPORTED",
                category = ProblemCategory.API_PROVIDER,
                severity = ProblemSeverity.BLOCKING_ERROR,
                title = "Selected model does not support tool calling",
                explanation = "Autonomous workers need a model that supports function/tool calling to read and write files.",
                attemptedAction = attemptedAction,
                blockerReason = "The provider rejected tool definitions for this model.",
                likelyCause = "Some small or legacy models only support plain text chat, not structured tool calls.",
                retryable = false,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.OPEN_PROVIDER_SETTINGS,
                    label = "Choose a Tool-Capable Model",
                    description = "Switch to a model that supports tool calling (e.g. Llama 3.3 70B, Gemini 2.5 Flash, GPT-4o-mini, or Claude 3.5 Sonnet).",
                ),
                technicalDetails = raw,
                projectId = projectId,
                taskId = taskId,
                agentId = agentId,
            )
        }

        return when (error.kind) {
            LlmErrorKind.AUTH_FAILED -> UserFacingProblem(
                code = "API_AUTH_FAILED",
                category = ProblemCategory.API_PROVIDER,
                severity = ProblemSeverity.BLOCKING_ERROR,
                title = "API key was rejected by the provider",
                explanation = "The AI provider could not verify your API key (HTTP ${if (error.httpCode > 0) error.httpCode else 401}). Retrying won't fix this until the key is updated.",
                attemptedAction = attemptedAction,
                blockerReason = "Authentication failed at the provider endpoint.",
                likelyCause = "The API key is missing, expired, mistyped, or lacks permission for this model.",
                retryable = false,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.OPEN_PROVIDER_SETTINGS,
                    label = "Fix API Key in Settings",
                    description = "Update or test your provider API key in Settings.",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.RETRY_FAILED_TASKS, "Retry Failed Tasks", "Try again after updating your key or switching providers."),
                ),
                technicalDetails = raw,
                projectId = projectId,
                taskId = taskId,
                agentId = agentId,
            )

            LlmErrorKind.RATE_LIMITED -> {
                val resetHint = if (quotaResetMs > System.currentTimeMillis()) {
                    " The provider indicated it should reset in about ${QuotaParser.formatCountdown(quotaResetMs)}."
                } else {
                    " The provider did not specify an exact reset time."
                }
                UserFacingProblem(
                    code = "API_RATE_LIMITED",
                    category = ProblemCategory.QUOTA_AND_BILLING,
                    severity = ProblemSeverity.RECOVERABLE_ERROR,
                    title = "AI provider reached its request limit",
                    explanation = "This provider temporarily declined requests due to rate or daily quota limits (HTTP 429).$resetHint",
                    attemptedAction = attemptedAction,
                    blockerReason = "Provider rate limit or daily free-tier quota exceeded.",
                    likelyCause = "Free-tier daily cap reached or too many requests sent in a short window.",
                    retryable = true,
                    primaryAction = RecoveryAction(
                        id = RecoveryActionId.OPEN_PROVIDER_SETTINGS,
                        label = "Add Backup API or Check Quota",
                        description = "Add a 2nd free API (such as Groq or Gemini) so Auto-Failover switches seamlessly.",
                    ),
                    alternativeActions = listOf(
                        RecoveryAction(RecoveryActionId.RETRY_FAILED_TASKS, "Retry When Ready", "Retry queued or failed tasks once quota resets."),
                    ),
                    technicalDetails = raw,
                    projectId = projectId,
                    taskId = taskId,
                    agentId = agentId,
                )
            }

            LlmErrorKind.INSUFFICIENT_CREDITS -> UserFacingProblem(
                code = "API_NO_CREDITS",
                category = ProblemCategory.QUOTA_AND_BILLING,
                severity = ProblemSeverity.BLOCKING_ERROR,
                title = "Provider account has insufficient credits",
                explanation = "This API provider reported that your account balance is too low to run this request (HTTP 402).",
                attemptedAction = attemptedAction,
                blockerReason = "Insufficient provider credits.",
                likelyCause = "Account credit balance is depleted or a paid model was selected without credits.",
                retryable = false,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.OPEN_PROVIDER_SETTINGS,
                    label = "Switch to Free / Backup Provider",
                    description = "Configure a free-tier model or add a backup API provider.",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.RETRY_FAILED_TASKS, "Retry Failed Tasks on Backup API", "Resume failed tasks using your healthy backup provider."),
                ),
                technicalDetails = raw,
                projectId = projectId,
                taskId = taskId,
                agentId = agentId,
            )

            LlmErrorKind.CONTEXT_LENGTH -> UserFacingProblem(
                code = "API_CONTEXT_OVERFLOW",
                category = ProblemCategory.API_PROVIDER,
                severity = ProblemSeverity.RECOVERABLE_ERROR,
                title = "Request exceeded the model's context limit",
                explanation = "The conversation or task brief was longer than this model allows.",
                attemptedAction = attemptedAction,
                blockerReason = "Context window limit exceeded (HTTP 400).",
                likelyCause = "A large file or long conversation history exceeded the selected model's token limit.",
                retryable = true,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.OPEN_PROVIDER_SETTINGS,
                    label = "Select a Larger-Context Model",
                    description = "Choose a model with a larger context window (e.g. Gemini 2.5 Flash or Claude 3.5).",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.OPEN_PM_CHAT, "Break Into Smaller Tasks", "Ask the Project Manager to split the work into smaller tasks."),
                ),
                technicalDetails = raw,
                projectId = projectId,
                taskId = taskId,
                agentId = agentId,
            )

            LlmErrorKind.TIMEOUT, LlmErrorKind.NETWORK_ERROR -> UserFacingProblem(
                code = if (error.kind == LlmErrorKind.TIMEOUT) "API_TIMEOUT" else "API_NETWORK_ERROR",
                category = ProblemCategory.DEVICE_AND_LIFECYCLE,
                severity = ProblemSeverity.RECOVERABLE_ERROR,
                title = if (error.kind == LlmErrorKind.TIMEOUT) "AI provider took too long to respond" else "Could not reach the AI provider",
                explanation = if (error.kind == LlmErrorKind.TIMEOUT) {
                    "The connection timed out while waiting for a response."
                } else {
                    "Your phone could not connect to the AI provider endpoint."
                },
                attemptedAction = attemptedAction,
                blockerReason = raw.take(180),
                likelyCause = "Unstable mobile internet, VPN/firewall blocking, or an incorrect Base URL.",
                retryable = true,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.RETRY_FAILED_TASKS,
                    label = "Retry Operation",
                    description = "Try again once your internet connection is stable.",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.OPEN_PROVIDER_SETTINGS, "Verify Base URL & Connection", "Test your provider URL and connectivity in Settings."),
                ),
                technicalDetails = raw,
                projectId = projectId,
                taskId = taskId,
                agentId = agentId,
            )

            LlmErrorKind.PROVIDER_OUTAGE -> UserFacingProblem(
                code = "API_PROVIDER_OUTAGE",
                category = ProblemCategory.API_PROVIDER,
                severity = ProblemSeverity.RECOVERABLE_ERROR,
                title = "AI provider service is temporarily down",
                explanation = "The provider returned a server error (HTTP ${if (error.httpCode > 0) error.httpCode else 500}). This is on the provider's side.",
                attemptedAction = attemptedAction,
                blockerReason = "Upstream provider server outage.",
                likelyCause = "Temporary overload or maintenance at the AI provider.",
                retryable = true,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.RETRY_FAILED_TASKS,
                    label = "Retry or Failover",
                    description = "Retry now or let Auto-Failover use a backup provider.",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.OPEN_PROVIDER_SETTINGS, "Add Backup Provider", "Add a second provider so Workbench automatically switches during outages."),
                ),
                technicalDetails = raw,
                projectId = projectId,
                taskId = taskId,
                agentId = agentId,
            )

            LlmErrorKind.CONFIGURATION_ERROR -> UserFacingProblem(
                code = "API_CONFIG_ERROR",
                category = ProblemCategory.CONFIGURATION,
                severity = ProblemSeverity.BLOCKING_ERROR,
                title = "API provider configuration is incomplete",
                explanation = "Workbench cannot connect because the provider's API key or Base URL is missing or invalid.",
                attemptedAction = attemptedAction,
                blockerReason = raw.take(180),
                likelyCause = "Missing API key in Android Keystore or malformed Base URL.",
                retryable = false,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.OPEN_PROVIDER_SETTINGS,
                    label = "Open API Settings",
                    description = "Enter a valid Base URL and API key, then tap Test.",
                ),
                technicalDetails = raw,
                projectId = projectId,
                taskId = taskId,
                agentId = agentId,
            )

            LlmErrorKind.INVALID_RESPONSE -> UserFacingProblem(
                code = "API_INVALID_RESPONSE",
                category = ProblemCategory.API_PROVIDER,
                severity = ProblemSeverity.RECOVERABLE_ERROR,
                title = "AI returned an unreadable response",
                explanation = "The provider replied, but the response was truncated or did not match the expected format.",
                attemptedAction = attemptedAction,
                blockerReason = "Malformed or incomplete response payload.",
                likelyCause = "Temporary streaming cut-off or a model that struggled with structured JSON output.",
                retryable = true,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.RETRY_FAILED_TASKS,
                    label = "Retry Step",
                    description = "Re-run the step safely; previous work is preserved.",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.OPEN_PROVIDER_SETTINGS, "Try Another Model", "Switch to a more reliable model profile."),
                ),
                technicalDetails = raw,
                projectId = projectId,
                taskId = taskId,
                agentId = agentId,
            )
        }
    }

    fun fromTaskFailure(task: AutonomousTask, projectId: String): UserFacingProblem {
        val cat = FailureCategory.entries.firstOrNull { it.wire == task.failureCategory } ?: FailureCategory.NONE
        val detail = task.lastError.ifBlank { task.validationSummary }.ifBlank { "Task did not pass the quality gate." }

        return when (cat) {
            FailureCategory.MISSING_DELIVERABLE, FailureCategory.NO_CHANGES -> UserFacingProblem(
                code = "TASK_MISSING_DELIVERABLE",
                category = ProblemCategory.AGENT_AND_AUTOMATION,
                severity = ProblemSeverity.RECOVERABLE_ERROR,
                title = "${task.id} finished without creating required files",
                explanation = "The worker stopped before writing all expected deliverable files (${task.requiredFiles.joinToString(", ").ifEmpty { "required outputs" }}).",
                attemptedAction = "Execute task ${task.id}: ${task.title}",
                blockerReason = detail.take(200),
                likelyCause = "The model stopped early or did not call write_file for every required file.",
                retryable = true,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.RETRY_FAILED_TASKS,
                    label = "Retry Task",
                    description = "Reset attempt counter and re-run ${task.id} with a deliverable reminder.",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.REASSIGN_WORKER, "Reassign or Add Hint", "Give extra instructions or assign a different worker."),
                ),
                technicalDetails = detail,
                projectId = projectId,
                taskId = task.id,
                agentId = task.ownerAgentId,
            )

            FailureCategory.SCOPE_VIOLATION, FailureCategory.PERMISSION_DENIED -> UserFacingProblem(
                code = "TASK_PERMISSION_SCOPE",
                category = ProblemCategory.WORKSPACE_AND_GIT,
                severity = ProblemSeverity.BLOCKING_ERROR,
                title = "${task.id} tried to modify a file outside its allowed paths",
                explanation = "Workbench protected your workspace by blocking a file write outside this task's allowed scope (${task.allowedPaths.joinToString(", ")}).",
                attemptedAction = "Write files for ${task.id}",
                blockerReason = detail.take(200),
                likelyCause = "The task's allowed path scope is narrower than the file the worker tried to edit.",
                retryable = false,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.OPEN_TEAM_TAB,
                    label = "Review Task & Worker Scope",
                    description = "Inspect the task actions, add guidance, or reassign to a worker with the right permissions.",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.OPEN_FILES_TAB, "Inspect Workspace Files", "Check which files currently exist."),
                ),
                technicalDetails = detail,
                projectId = projectId,
                taskId = task.id,
                agentId = task.ownerAgentId,
            )

            FailureCategory.SYNTAX_ERROR, FailureCategory.VALIDATION_FAILED -> UserFacingProblem(
                code = "TASK_VALIDATION_FAILED",
                category = ProblemCategory.AGENT_AND_AUTOMATION,
                severity = ProblemSeverity.RECOVERABLE_ERROR,
                title = "${task.id} produced code that failed validation",
                explanation = "The Quality Gate caught syntax or validation issues before merging, so your main workspace remains clean.",
                attemptedAction = "Validate output of ${task.id}",
                blockerReason = detail.take(200),
                likelyCause = "Unbalanced delimiters, invalid JSON/XML, or failing validation command in the worker's draft.",
                retryable = true,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.RETRY_FAILED_TASKS,
                    label = "Retry with Error Feedback",
                    description = "Re-run ${task.id} so the worker fixes the syntax/validation issues.",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.OPEN_FILES_TAB, "Inspect Files & Run Check", "Inspect current workspace files and run syntax validation."),
                ),
                technicalDetails = detail,
                projectId = projectId,
                taskId = task.id,
                agentId = task.ownerAgentId,
            )

            FailureCategory.CONFLICT -> UserFacingProblem(
                code = "GIT_MERGE_CONFLICT",
                category = ProblemCategory.WORKSPACE_AND_GIT,
                severity = ProblemSeverity.RECOVERABLE_ERROR,
                title = "File conflict while merging ${task.id}",
                explanation = "Another task or manual edit changed the same file while ${task.id} was running. Workbench cancelled the merge to protect your files.",
                attemptedAction = "Merge ${task.id} into project workspace",
                blockerReason = detail.take(200),
                likelyCause = "Parallel workers edited the same file concurrently.",
                retryable = true,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.RETRY_FAILED_TASKS,
                    label = "Re-run ${task.id} on Latest Files",
                    description = "Run ${task.id} again against the latest merged workspace files.",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.OPEN_FILES_TAB, "Review Files & Diff", "Compare workspace files and local snapshots."),
                ),
                technicalDetails = detail,
                projectId = projectId,
                taskId = task.id,
                agentId = task.ownerAgentId,
            )

            FailureCategory.PROVIDER_ERROR -> {
                val lower = detail.lowercase(Locale.US)
                val kind = when {
                    lower.contains("401") || lower.contains("403") || lower.contains("auth") -> LlmErrorKind.AUTH_FAILED
                    lower.contains("429") || lower.contains("rate limit") || lower.contains("quota") -> LlmErrorKind.RATE_LIMITED
                    lower.contains("402") || lower.contains("credit") -> LlmErrorKind.INSUFFICIENT_CREDITS
                    lower.contains("timeout") -> LlmErrorKind.TIMEOUT
                    else -> LlmErrorKind.PROVIDER_OUTAGE
                }
                fromLlmException(LlmException(kind, detail), "Execute task ${task.id}", projectId, task.id, task.ownerAgentId)
            }

            else -> UserFacingProblem(
                code = "TASK_FAILED",
                category = ProblemCategory.AGENT_AND_AUTOMATION,
                severity = ProblemSeverity.RECOVERABLE_ERROR,
                title = "${task.id} (${task.title}) needs attention",
                explanation = detail.take(220),
                attemptedAction = "Execute task ${task.id}",
                blockerReason = detail.take(180),
                likelyCause = "The worker encountered an issue before completing the quality gate.",
                retryable = true,
                primaryAction = RecoveryAction(
                    id = RecoveryActionId.RETRY_FAILED_TASKS,
                    label = "Retry Failed & Continue",
                    description = "Reset failed tasks and continue building.",
                ),
                alternativeActions = listOf(
                    RecoveryAction(RecoveryActionId.OPEN_TEAM_TAB, "Inspect Task Details", "Check worker assignment, logs, or add extra instructions."),
                ),
                technicalDetails = detail,
                projectId = projectId,
                taskId = task.id,
                agentId = task.ownerAgentId,
            )
        }
    }
}
