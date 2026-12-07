package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson

/**
 * Typed domain models and versioned JSON persistence codecs for the autonomous,
 * local-first, multi-agent Android platform (ADR-010).
 *
 * All sensitive API keys are intentionally excluded from these JSON models and
 * stored exclusively in [SecretStore] (Android Keystore on device).
 */
object AutonomySchema {
    const val CURRENT_VERSION = 1
}

enum class ApiFormat(val wire: String) {
    OPENAI_COMPATIBLE("openai_compatible"),
    ANTHROPIC("anthropic"),
    GEMINI("gemini");

    companion object {
        fun parse(v: String?): ApiFormat =
            entries.firstOrNull { it.wire.equals(v?.trim(), ignoreCase = true) } ?: OPENAI_COMPATIBLE
    }
}

enum class AutonomyLevel(val wire: String) {
    MANUAL("manual"),
    SUPERVISED("supervised"),
    AUTONOMOUS("autonomous");

    companion object {
        fun parse(v: String?): AutonomyLevel =
            entries.firstOrNull { it.wire.equals(v?.trim(), ignoreCase = true) } ?: SUPERVISED
    }
}

enum class PermissionAction(val wire: String, val defaultSupervisedApproval: Boolean, val defaultAutonomousApproval: Boolean) {
    FILE_WRITE_IN_WORKSPACE("file_write_in_workspace", false, false),
    FILE_DELETE("file_delete", true, false),
    DEPENDENCY_INSTALL("dependency_install", true, true),
    SHELL_EXEC("shell_exec", false, false),
    NETWORK_ACCESS("network_access", true, true),
    GIT_PUSH("git_push", true, true),
    MERGE_MAIN("merge_main", true, true),
    DEPLOY("deploy", true, true),
    OUTSIDE_WORKSPACE("outside_workspace", true, true),
    LARGE_CHANGE("large_change", true, false),
    BUDGET_EXCEEDED("budget_exceeded", true, true);

    companion object {
        fun parse(v: String?): PermissionAction? =
            entries.firstOrNull { it.wire.equals(v?.trim(), ignoreCase = true) }
    }
}

enum class WorkerTaskStatus(val wire: String) {
    DRAFT("draft"),
    QUEUED("queued"),
    STARTING("starting"),
    RUNNING("running"),
    WAITING_INPUT("waiting_input"),
    PAUSING("pausing"),
    PAUSED("paused"),
    CANCELLING("cancelling"),
    CANCELLED("cancelled"),
    FAILED("failed"),
    COMPLETED("completed"),
    UNDER_REVIEW("under_review"),
    ACCEPTED("accepted"),
    REJECTED("rejected");

    fun isTerminal(): Boolean = this in setOf(CANCELLED, ACCEPTED)
    fun isActive(): Boolean = this in setOf(STARTING, RUNNING, PAUSING, CANCELLING)

    companion object {
        fun parse(v: String?): WorkerTaskStatus =
            entries.firstOrNull { it.wire.equals(v?.trim(), ignoreCase = true) } ?: DRAFT
    }
}

enum class ApprovalStatus(val wire: String) {
    PENDING("pending"),
    APPROVED("approved"),
    DENIED("denied");

    companion object {
        fun parse(v: String?): ApprovalStatus =
            entries.firstOrNull { it.wire.equals(v?.trim(), ignoreCase = true) } ?: PENDING
    }
}

enum class BackendKind(val wire: String) {
    ANDROID_LOCAL("android_local"),
    REMOTE_SANDBOX_CLOUDFLARE("remote_sandbox_cloudflare"),
    DESKTOP_LINUX("desktop_linux");

    companion object {
        fun parse(v: String?): BackendKind =
            entries.firstOrNull { it.wire.equals(v?.trim(), ignoreCase = true) } ?: ANDROID_LOCAL
    }
}

data class ProviderCapabilities(
    val streaming: Boolean = true,
    val toolCalling: Boolean = true,
    val structuredJson: Boolean = true,
    val multimodal: Boolean = false,
    val modelDiscovery: Boolean = true,
) {
    fun toMap(): Obj = linkedMapOf(
        "streaming" to streaming,
        "tool_calling" to toolCalling,
        "structured_json" to structuredJson,
        "multimodal" to multimodal,
        "model_discovery" to modelDiscovery,
    )

    companion object {
        fun fromMap(m: Obj): ProviderCapabilities = ProviderCapabilities(
            streaming = (m["streaming"] as? Boolean) ?: true,
            toolCalling = (m["tool_calling"] as? Boolean) ?: true,
            structuredJson = (m["structured_json"] as? Boolean) ?: true,
            multimodal = (m["multimodal"] as? Boolean) ?: false,
            modelDiscovery = (m["model_discovery"] as? Boolean) ?: true,
        )
    }
}

data class ProviderConnection(
    val id: String,
    val name: String,
    val format: ApiFormat = ApiFormat.OPENAI_COMPATIBLE,
    val baseUrl: String,
    val customHeaders: Map<String, String> = emptyMap(),
    val capabilities: ProviderCapabilities = ProviderCapabilities(),
    val status: String = "untested", // untested | ok | error
    val lastTestedAt: String = "",
    val lastError: String = "",
    val enabled: Boolean = true,
    val priority: Int = 10,
    val quota: ProviderQuotaStatus = ProviderQuotaStatus(),
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "name" to name,
        "format" to format.wire,
        "base_url" to baseUrl,
        "custom_headers" to LinkedHashMap<String, Any?>(customHeaders),
        "capabilities" to capabilities.toMap(),
        "status" to status,
        "last_tested_at" to lastTestedAt,
        "last_error" to lastError,
        "enabled" to enabled,
        "priority" to priority.toLong(),
        "quota" to quota.toMap(),
    )

    companion object {
        fun fromMap(m: Obj): ProviderConnection = ProviderConnection(
            id = Json.str(m["id"]),
            name = Json.str(m["name"]),
            format = ApiFormat.parse(Json.str(m["format"])),
            baseUrl = Json.str(m["base_url"]),
            customHeaders = Json.obj(m["custom_headers"]).mapValues { Json.str(it.value) },
            capabilities = ProviderCapabilities.fromMap(Json.obj(m["capabilities"])),
            status = Json.str(m["status"]).ifEmpty { "untested" },
            lastTestedAt = Json.str(m["last_tested_at"]),
            lastError = Json.str(m["last_error"]),
            enabled = (m["enabled"] as? Boolean) ?: true,
            priority = Json.int(m["priority"]).takeIf { it > 0 } ?: 10,
            quota = ProviderQuotaStatus.fromMap(Json.obj(m["quota"])),
        )
    }
}

data class ModelProfile(
    val id: String,
    val displayName: String,
    val providerId: String,
    val modelId: String,
    val temperature: Double = 0.2,
    val maxTokens: Int = 4096,
    val contextLimit: Int = 128_000,
    val costPer1kInputUsd: Double = 0.0,
    val costPer1kOutputUsd: Double = 0.0,
    val capabilities: ProviderCapabilities = ProviderCapabilities(),
    val enabled: Boolean = true,
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "display_name" to displayName,
        "provider_id" to providerId,
        "model_id" to modelId,
        "temperature" to temperature,
        "max_tokens" to maxTokens.toLong(),
        "context_limit" to contextLimit.toLong(),
        "cost_per_1k_input_usd" to costPer1kInputUsd,
        "cost_per_1k_output_usd" to costPer1kOutputUsd,
        "capabilities" to capabilities.toMap(),
        "enabled" to enabled,
    )

    companion object {
        fun fromMap(m: Obj): ModelProfile = ModelProfile(
            id = Json.str(m["id"]),
            displayName = Json.str(m["display_name"]),
            providerId = Json.str(m["provider_id"]),
            modelId = Json.str(m["model_id"]),
            temperature = (m["temperature"] as? Number)?.toDouble() ?: 0.2,
            maxTokens = Json.int(m["max_tokens"]).takeIf { it > 0 } ?: 4096,
            contextLimit = Json.int(m["context_limit"]).takeIf { it > 0 } ?: 128_000,
            costPer1kInputUsd = (m["cost_per_1k_input_usd"] as? Number)?.toDouble() ?: 0.0,
            costPer1kOutputUsd = (m["cost_per_1k_output_usd"] as? Number)?.toDouble() ?: 0.0,
            capabilities = ProviderCapabilities.fromMap(Json.obj(m["capabilities"])),
            enabled = (m["enabled"] as? Boolean) ?: true,
        )
    }
}

data class SkillDefinition(
    val id: String,
    val name: String,
    val category: String = "general",
    val description: String = "",
    val content: String,
    val version: Int = 1,
    val untrustedImported: Boolean = false,
    val enabled: Boolean = true,
    val updatedAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "name" to name,
        "category" to category,
        "description" to description,
        "content" to content,
        "version" to version.toLong(),
        "untrusted_imported" to untrustedImported,
        "enabled" to enabled,
        "updated_at" to updatedAt,
    )

    companion object {
        fun fromMap(m: Obj): SkillDefinition = SkillDefinition(
            id = Json.str(m["id"]),
            name = Json.str(m["name"]),
            category = Json.str(m["category"]).ifEmpty { "general" },
            description = Json.str(m["description"]),
            content = Json.str(m["content"]),
            version = Json.int(m["version"]).coerceAtLeast(1),
            untrustedImported = (m["untrusted_imported"] as? Boolean) ?: false,
            enabled = (m["enabled"] as? Boolean) ?: true,
            updatedAt = Json.str(m["updated_at"]),
        )
    }
}

data class AgentTemplate(
    val id: String,
    val name: String,
    val role: String, // architect | developer | debugger | reviewer | qa_tester | doc_writer | custom
    val description: String = "",
    val systemInstructions: String,
    val agentMd: String = "",
    val modelProfileId: String = "",
    val attachedSkillIds: List<String> = emptyList(),
    val allowedTools: List<String> = DEFAULT_WORKER_TOOLS,
    val allowedPaths: List<String> = listOf("*"),
    val maxConcurrency: Int = 1,
    val maxRetries: Int = 2,
    val maxTokensPerTask: Int = 32_000,
    val timeoutSeconds: Int = 180,
    val enabled: Boolean = true,
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "name" to name,
        "role" to role,
        "description" to description,
        "system_instructions" to systemInstructions,
        "agent_md" to agentMd,
        "model_profile_id" to modelProfileId,
        "attached_skill_ids" to ArrayList<Any?>(attachedSkillIds),
        "allowed_tools" to ArrayList<Any?>(allowedTools),
        "allowed_paths" to ArrayList<Any?>(allowedPaths),
        "max_concurrency" to maxConcurrency.toLong(),
        "max_retries" to maxRetries.toLong(),
        "max_tokens_per_task" to maxTokensPerTask.toLong(),
        "timeout_seconds" to timeoutSeconds.toLong(),
        "enabled" to enabled,
    )

    companion object {
        val DEFAULT_WORKER_TOOLS = listOf(
            "list_files", "read_file", "write_file", "delete_file",
            "search_files", "inspect_structure", "apply_patch",
            "run_validation", "git_diff", "complete_task",
        )

        fun fromMap(m: Obj): AgentTemplate = AgentTemplate(
            id = Json.str(m["id"]),
            name = Json.str(m["name"]),
            role = Json.str(m["role"]).ifEmpty { "developer" },
            description = Json.str(m["description"]),
            systemInstructions = Json.str(m["system_instructions"]),
            agentMd = Json.str(m["agent_md"]),
            modelProfileId = Json.str(m["model_profile_id"]),
            attachedSkillIds = Json.strs(m["attached_skill_ids"]),
            allowedTools = Json.strs(m["allowed_tools"]).ifEmpty { DEFAULT_WORKER_TOOLS },
            allowedPaths = Json.strs(m["allowed_paths"]).ifEmpty { listOf("*") },
            maxConcurrency = Json.int(m["max_concurrency"]).coerceIn(1, 4),
            maxRetries = Json.int(m["max_retries"]).coerceIn(0, 5),
            maxTokensPerTask = Json.int(m["max_tokens_per_task"]).takeIf { it > 0 } ?: 32_000,
            timeoutSeconds = Json.int(m["timeout_seconds"]).takeIf { it > 0 } ?: 180,
            enabled = (m["enabled"] as? Boolean) ?: true,
        )
    }
}

data class AutonomyPolicy(
    val level: AutonomyLevel = AutonomyLevel.SUPERVISED,
    val maxParallelWorkers: Int = 2,
    val maxBudgetUsd: Double = 5.0,
    val maxRetriesPerTask: Int = 3,
    val circuitBreakerFailures: Int = 5,
    val largeChangeFileThreshold: Int = 12,
    val approvalOverrides: Map<String, Boolean> = emptyMap(),
) {
    fun requiresApproval(action: PermissionAction): Boolean {
        approvalOverrides[action.wire]?.let { return it }
        return when (level) {
            AutonomyLevel.MANUAL -> true
            AutonomyLevel.SUPERVISED -> action.defaultSupervisedApproval
            AutonomyLevel.AUTONOMOUS -> action.defaultAutonomousApproval
        }
    }

    fun toMap(): Obj = linkedMapOf(
        "level" to level.wire,
        "max_parallel_workers" to maxParallelWorkers.toLong(),
        "max_budget_usd" to maxBudgetUsd,
        "max_retries_per_task" to maxRetriesPerTask.toLong(),
        "circuit_breaker_failures" to circuitBreakerFailures.toLong(),
        "large_change_file_threshold" to largeChangeFileThreshold.toLong(),
        "approval_overrides" to LinkedHashMap<String, Any?>(approvalOverrides),
    )

    companion object {
        fun fromMap(m: Obj): AutonomyPolicy = AutonomyPolicy(
            level = AutonomyLevel.parse(Json.str(m["level"])),
            maxParallelWorkers = Json.int(m["max_parallel_workers"]).takeIf { it in 1..4 } ?: 2,
            maxBudgetUsd = (m["max_budget_usd"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 5.0,
            maxRetriesPerTask = Json.int(m["max_retries_per_task"]).takeIf { it in 0..5 } ?: 3,
            circuitBreakerFailures = Json.int(m["circuit_breaker_failures"]).takeIf { it in 1..20 } ?: 5,
            largeChangeFileThreshold = Json.int(m["large_change_file_threshold"]).takeIf { it > 0 } ?: 12,
            approvalOverrides = Json.obj(m["approval_overrides"]).mapNotNull { (k, v) ->
                (v as? Boolean)?.let { k to it }
            }.toMap(),
        )
    }
}

data class ProjectSpec(
    val title: String = "",
    val summary: String = "",
    val goals: List<String> = emptyList(),
    val functionalRequirements: List<String> = emptyList(),
    val technicalConstraints: List<String> = emptyList(),
    val environmentConstraints: List<String> = emptyList(),
    val architectureOverview: String = "",
    val acceptanceCriteria: List<String> = emptyList(),
    val assumptions: List<String> = emptyList(),
    val uncertainties: List<String> = emptyList(),
    val approved: Boolean = false,
    val approvedAt: String = "",
    val revision: Int = 0,
) {
    fun toMarkdown(): String = buildString {
        appendLine("# ${title.ifBlank { "Project Specification" }}")
        appendLine()
        appendLine("- Status: ${if (approved) "APPROVED ($approvedAt)" else "DRAFT (awaiting approval)"}")
        appendLine("- Revision: $revision")
        appendLine()
        if (summary.isNotBlank()) {
            appendLine("## Summary")
            appendLine(summary)
            appendLine()
        }
        fun section(heading: String, items: List<String>) {
            if (items.isNotEmpty()) {
                appendLine("## $heading")
                items.forEach { appendLine("- $it") }
                appendLine()
            }
        }
        section("Goals", goals)
        section("Functional Requirements", functionalRequirements)
        section("Technical Constraints", technicalConstraints)
        section("Environment Constraints", environmentConstraints)
        if (architectureOverview.isNotBlank()) {
            appendLine("## Proposed Architecture")
            appendLine(architectureOverview)
            appendLine()
        }
        section("Acceptance Criteria", acceptanceCriteria)
        section("Assumptions", assumptions)
        section("Open Uncertainties", uncertainties)
    }

    fun toMap(): Obj = linkedMapOf(
        "title" to title,
        "summary" to summary,
        "goals" to ArrayList<Any?>(goals),
        "functional_requirements" to ArrayList<Any?>(functionalRequirements),
        "technical_constraints" to ArrayList<Any?>(technicalConstraints),
        "environment_constraints" to ArrayList<Any?>(environmentConstraints),
        "architecture_overview" to architectureOverview,
        "acceptance_criteria" to ArrayList<Any?>(acceptanceCriteria),
        "assumptions" to ArrayList<Any?>(assumptions),
        "uncertainties" to ArrayList<Any?>(uncertainties),
        "approved" to approved,
        "approved_at" to approvedAt,
        "revision" to revision.toLong(),
    )

    companion object {
        fun fromMap(m: Obj): ProjectSpec = ProjectSpec(
            title = Json.str(m["title"]),
            summary = Json.str(m["summary"]),
            goals = Json.strs(m["goals"]),
            functionalRequirements = Json.strs(m["functional_requirements"]),
            technicalConstraints = Json.strs(m["technical_constraints"]),
            environmentConstraints = Json.strs(m["environment_constraints"]),
            architectureOverview = Json.str(m["architecture_overview"]),
            acceptanceCriteria = Json.strs(m["acceptance_criteria"]),
            assumptions = Json.strs(m["assumptions"]),
            uncertainties = Json.strs(m["uncertainties"]),
            approved = (m["approved"] as? Boolean) ?: false,
            approvedAt = Json.str(m["approved_at"]),
            revision = Json.int(m["revision"]),
        )
    }
}

data class AutonomousTask(
    val id: String,
    val title: String,
    val description: String,
    val expectedOutput: String = "",
    val ownerAgentId: String,
    val status: WorkerTaskStatus = WorkerTaskStatus.DRAFT,
    val priority: Int = 50, // higher = sooner
    val dependsOn: List<String> = emptyList(),
    val acceptanceCriteria: List<String> = emptyList(),
    val requiredFiles: List<String> = emptyList(),
    val allowedPaths: List<String> = listOf("*"),
    val allowedTools: List<String> = AgentTemplate.DEFAULT_WORKER_TOOLS,
    val attachedSkillIds: List<String> = emptyList(),
    val validationCommand: String = "check-syntax",
    val attemptId: String = "",
    val attemptCount: Int = 0,
    val maxRetries: Int = 2,
    val revision: Int = 1,
    val branchName: String = "",
    val changedFiles: List<String> = emptyList(),
    val validationSummary: String = "",
    val failureCategory: String = "",
    val lastError: String = "",
    val workerNotes: String = "",
    val extraInstructions: String = "",
    val startedAt: String = "",
    val finishedAt: String = "",
    val createdAt: String = State.nowUtc(),
    val updatedAt: String = State.nowUtc(),
    val errorHistory: List<String> = emptyList(),
    val pmReplanCount: Int = 0,
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "title" to title,
        "description" to description,
        "expected_output" to expectedOutput,
        "owner_agent_id" to ownerAgentId,
        "status" to status.wire,
        "priority" to priority.toLong(),
        "depends_on" to ArrayList<Any?>(dependsOn),
        "acceptance_criteria" to ArrayList<Any?>(acceptanceCriteria),
        "required_files" to ArrayList<Any?>(requiredFiles),
        "allowed_paths" to ArrayList<Any?>(allowedPaths),
        "allowed_tools" to ArrayList<Any?>(allowedTools),
        "attached_skill_ids" to ArrayList<Any?>(attachedSkillIds),
        "validation_command" to validationCommand,
        "attempt_id" to attemptId,
        "attempt_count" to attemptCount.toLong(),
        "max_retries" to maxRetries.toLong(),
        "revision" to revision.toLong(),
        "branch_name" to branchName,
        "changed_files" to ArrayList<Any?>(changedFiles),
        "validation_summary" to validationSummary,
        "failure_category" to failureCategory,
        "last_error" to lastError,
        "worker_notes" to workerNotes,
        "extra_instructions" to extraInstructions,
        "started_at" to startedAt,
        "finished_at" to finishedAt,
        "created_at" to createdAt,
        "updated_at" to updatedAt,
        "error_history" to ArrayList<Any?>(errorHistory),
        "pm_replan_count" to pmReplanCount.toLong(),
    )

    companion object {
        fun fromMap(m: Obj): AutonomousTask = AutonomousTask(
            id = Json.str(m["id"]),
            title = Json.str(m["title"]),
            description = Json.str(m["description"]),
            expectedOutput = Json.str(m["expected_output"]),
            ownerAgentId = Json.str(m["owner_agent_id"]),
            status = WorkerTaskStatus.parse(Json.str(m["status"])),
            priority = Json.int(m["priority"]).takeIf { it > 0 } ?: 50,
            dependsOn = Json.strs(m["depends_on"]),
            acceptanceCriteria = Json.strs(m["acceptance_criteria"]),
            requiredFiles = Json.strs(m["required_files"]),
            allowedPaths = Json.strs(m["allowed_paths"]).ifEmpty { listOf("*") },
            allowedTools = Json.strs(m["allowed_tools"]).ifEmpty { AgentTemplate.DEFAULT_WORKER_TOOLS },
            attachedSkillIds = Json.strs(m["attached_skill_ids"]),
            validationCommand = Json.str(m["validation_command"]).ifEmpty { "check-syntax" },
            attemptId = Json.str(m["attempt_id"]),
            attemptCount = Json.int(m["attempt_count"]),
            maxRetries = Json.int(m["max_retries"]).takeIf { it >= 0 } ?: 2,
            revision = Json.int(m["revision"]).coerceAtLeast(1),
            branchName = Json.str(m["branch_name"]),
            changedFiles = Json.strs(m["changed_files"]),
            validationSummary = Json.str(m["validation_summary"]),
            failureCategory = Json.str(m["failure_category"]),
            lastError = Json.str(m["last_error"]),
            workerNotes = Json.str(m["worker_notes"]),
            extraInstructions = Json.str(m["extra_instructions"]),
            startedAt = Json.str(m["started_at"]),
            finishedAt = Json.str(m["finished_at"]),
            createdAt = Json.str(m["created_at"]),
            updatedAt = Json.str(m["updated_at"]),
            errorHistory = Json.strs(m["error_history"]),
            pmReplanCount = Json.int(m["pm_replan_count"]).coerceAtLeast(0),
        )
    }
}

data class TaskBrief(
    val projectId: String,
    val taskId: String,
    val attemptId: String,
    val revision: Int,
    val title: String,
    val description: String,
    val expectedOutput: String,
    val specExcerpt: String,
    val architectureDecisions: List<String>,
    val acceptanceCriteria: List<String>,
    val requiredFiles: List<String>,
    val existingFileSummary: List<String>,
    val agentInstructions: String,
    val selectedSkills: List<SkillDefinition>,
    val allowedTools: List<String>,
    val allowedPaths: List<String>,
    val dependencies: List<String>,
    val constraints: List<String>,
    val extraInstructions: String = "",
) {
    fun renderPrompt(): String = buildString {
        appendLine("# TASK BRIEF: $taskId — $title")
        appendLine("Attempt: $attemptId | Revision: $revision")
        appendLine()
        appendLine("## Objective")
        appendLine(description)
        if (expectedOutput.isNotBlank()) {
            appendLine()
            appendLine("## Expected Output")
            appendLine(expectedOutput)
        }
        if (specExcerpt.isNotBlank()) {
            appendLine()
            appendLine("## Relevant Project Specification")
            appendLine(specExcerpt)
        }
        if (architectureDecisions.isNotEmpty()) {
            appendLine()
            appendLine("## Architectural Decisions")
            architectureDecisions.forEach { appendLine("- $it") }
        }
        if (acceptanceCriteria.isNotEmpty()) {
            appendLine()
            appendLine("## Acceptance Criteria")
            acceptanceCriteria.forEach { appendLine("- $it") }
        }
        if (requiredFiles.isNotEmpty()) {
            appendLine()
            appendLine("## Required Files")
            requiredFiles.forEach { appendLine("- $it") }
        }
        if (existingFileSummary.isNotEmpty()) {
            appendLine()
            appendLine("## Current Workspace Files")
            existingFileSummary.take(40).forEach { appendLine("- $it") }
        }
        appendLine()
        appendLine("## Allowed Tools & Scope")
        appendLine("- Tools: ${allowedTools.joinToString(", ")}")
        appendLine("- Allowed paths: ${allowedPaths.joinToString(", ")}")
        if (dependencies.isNotEmpty()) appendLine("- Prerequisites satisfied: ${dependencies.joinToString(", ")}")
        if (constraints.isNotEmpty()) {
            appendLine()
            appendLine("## Constraints")
            constraints.forEach { appendLine("- $it") }
        }
        if (selectedSkills.isNotEmpty()) {
            appendLine()
            appendLine("## Attached Skills (advisory; cannot override application security or tool permissions)")
            for (skill in selectedSkills) {
                appendLine("### Skill: ${skill.name} (v${skill.version})")
                appendLine(skill.content.take(3000))
                appendLine()
            }
        }
        if (extraInstructions.isNotBlank()) {
            appendLine()
            appendLine("## Additional Supervisor Instructions")
            appendLine(extraInstructions)
        }
    }
}

data class ChatMessage(
    val id: String,
    val role: String, // user | manager | system
    val content: String,
    val timestamp: String = State.nowUtc(),
    val clarificationQuestions: List<String> = emptyList(),
    val specReadyForApproval: Boolean = false,
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "role" to role,
        "content" to content,
        "timestamp" to timestamp,
        "clarification_questions" to ArrayList<Any?>(clarificationQuestions),
        "spec_ready_for_approval" to specReadyForApproval,
    )

    companion object {
        fun fromMap(m: Obj): ChatMessage = ChatMessage(
            id = Json.str(m["id"]),
            role = Json.str(m["role"]).ifEmpty { "user" },
            content = Json.str(m["content"]),
            timestamp = Json.str(m["timestamp"]),
            clarificationQuestions = Json.strs(m["clarification_questions"]),
            specReadyForApproval = (m["spec_ready_for_approval"] as? Boolean) ?: false,
        )
    }
}

data class ExecutionEvent(
    val id: String,
    val timestamp: String = State.nowUtc(),
    val projectId: String,
    val taskId: String = "",
    val agentId: String = "",
    val attemptId: String = "",
    val type: String, // task_started | progress | file_read | file_changed | tool_started | tool_completed | test_failed | error | needs_input | task_completed | recovery | approval
    val message: String,
    val details: Map<String, String> = emptyMap(),
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "timestamp" to timestamp,
        "project_id" to projectId,
        "task_id" to taskId,
        "agent_id" to agentId,
        "attempt_id" to attemptId,
        "type" to type,
        "message" to message,
        "details" to LinkedHashMap<String, Any?>(details),
    )

    companion object {
        fun fromMap(m: Obj): ExecutionEvent = ExecutionEvent(
            id = Json.str(m["id"]),
            timestamp = Json.str(m["timestamp"]),
            projectId = Json.str(m["project_id"]),
            taskId = Json.str(m["task_id"]),
            agentId = Json.str(m["agent_id"]),
            attemptId = Json.str(m["attempt_id"]),
            type = Json.str(m["type"]),
            message = Json.str(m["message"]),
            details = Json.obj(m["details"]).mapValues { Json.str(it.value) },
        )
    }
}

data class ApprovalRequest(
    val id: String,
    val projectId: String,
    val taskId: String = "",
    val agentId: String = "",
    val action: PermissionAction,
    val summary: String,
    val details: String = "",
    val status: ApprovalStatus = ApprovalStatus.PENDING,
    val createdAt: String = State.nowUtc(),
    val resolvedAt: String = "",
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "project_id" to projectId,
        "task_id" to taskId,
        "agent_id" to agentId,
        "action" to action.wire,
        "summary" to summary,
        "details" to details,
        "status" to status.wire,
        "created_at" to createdAt,
        "resolved_at" to resolvedAt,
    )

    companion object {
        fun fromMap(m: Obj): ApprovalRequest = ApprovalRequest(
            id = Json.str(m["id"]),
            projectId = Json.str(m["project_id"]),
            taskId = Json.str(m["task_id"]),
            agentId = Json.str(m["agent_id"]),
            action = PermissionAction.parse(Json.str(m["action"])) ?: PermissionAction.SHELL_EXEC,
            summary = Json.str(m["summary"]),
            details = Json.str(m["details"]),
            status = ApprovalStatus.parse(Json.str(m["status"])),
            createdAt = Json.str(m["created_at"]),
            resolvedAt = Json.str(m["resolved_at"]),
        )
    }
}

data class UsageRecord(
    val id: String,
    val timestamp: String = State.nowUtc(),
    val projectId: String,
    val taskId: String = "",
    val agentId: String = "",
    val attemptId: String = "",
    val providerId: String,
    val modelProfileId: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val estimatedCostUsd: Double = 0.0,
    val latencyMs: Long = 0L,
    val success: Boolean = true,
    val errorCode: String = "",
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "timestamp" to timestamp,
        "project_id" to projectId,
        "task_id" to taskId,
        "agent_id" to agentId,
        "attempt_id" to attemptId,
        "provider_id" to providerId,
        "model_profile_id" to modelProfileId,
        "input_tokens" to inputTokens.toLong(),
        "output_tokens" to outputTokens.toLong(),
        "estimated_cost_usd" to estimatedCostUsd,
        "latency_ms" to latencyMs,
        "success" to success,
        "error_code" to errorCode,
    )

    companion object {
        fun fromMap(m: Obj): UsageRecord = UsageRecord(
            id = Json.str(m["id"]),
            timestamp = Json.str(m["timestamp"]),
            projectId = Json.str(m["project_id"]),
            taskId = Json.str(m["task_id"]),
            agentId = Json.str(m["agent_id"]),
            attemptId = Json.str(m["attempt_id"]),
            providerId = Json.str(m["provider_id"]),
            modelProfileId = Json.str(m["model_profile_id"]),
            inputTokens = Json.int(m["input_tokens"]),
            outputTokens = Json.int(m["output_tokens"]),
            estimatedCostUsd = (m["estimated_cost_usd"] as? Number)?.toDouble() ?: 0.0,
            latencyMs = (m["latency_ms"] as? Number)?.toLong() ?: 0L,
            success = (m["success"] as? Boolean) ?: true,
            errorCode = Json.str(m["error_code"]),
        )
    }
}

data class ProjectDecision(
    val id: String,
    val title: String,
    val rationale: String,
    val timestamp: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf("id" to id, "title" to title, "rationale" to rationale, "timestamp" to timestamp)
    companion object {
        fun fromMap(m: Obj) = ProjectDecision(
            id = Json.str(m["id"]),
            title = Json.str(m["title"]),
            rationale = Json.str(m["rationale"]),
            timestamp = Json.str(m["timestamp"]),
        )
    }
}

data class GitCommitRecord(
    val sha: String,
    val branch: String,
    val message: String,
    val taskId: String = "",
    val files: List<String> = emptyList(),
    val timestamp: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "sha" to sha,
        "branch" to branch,
        "message" to message,
        "task_id" to taskId,
        "files" to ArrayList<Any?>(files),
        "timestamp" to timestamp,
    )

    companion object {
        fun fromMap(m: Obj) = GitCommitRecord(
            sha = Json.str(m["sha"]),
            branch = Json.str(m["branch"]),
            message = Json.str(m["message"]),
            taskId = Json.str(m["task_id"]),
            files = Json.strs(m["files"]),
            timestamp = Json.str(m["timestamp"]),
        )
    }
}

data class GlobalAutonomyConfig(
    val schemaVersion: Int = AutonomySchema.CURRENT_VERSION,
    val providers: List<ProviderConnection> = emptyList(),
    val modelProfiles: List<ModelProfile> = emptyList(),
    val agentTemplates: List<AgentTemplate> = emptyList(),
    val skills: List<SkillDefinition> = emptyList(),
    val defaultPolicy: AutonomyPolicy = AutonomyPolicy(),
    val defaultManagerProfileId: String = "",
    val backendKind: BackendKind = BackendKind.ANDROID_LOCAL,
    val autoFailover: Boolean = true,
    val economyMode: Boolean = true,
    val dynamicCostRouting: Boolean = true,
    val adversarialReviewEnabled: Boolean = false,
) {
    fun toJson(): String = StrictJson.stringify(
        linkedMapOf<String, Any?>(
            "schema_version" to schemaVersion.toLong(),
            "providers" to providers.map { it.toMap() },
            "model_profiles" to modelProfiles.map { it.toMap() },
            "agent_templates" to agentTemplates.map { it.toMap() },
            "skills" to skills.map { it.toMap() },
            "default_policy" to defaultPolicy.toMap(),
            "default_manager_profile_id" to defaultManagerProfileId,
            "backend_kind" to backendKind.wire,
            "auto_failover" to autoFailover,
            "economy_mode" to economyMode,
            "dynamic_cost_routing" to dynamicCostRouting,
            "adversarial_review_enabled" to adversarialReviewEnabled,
        ),
    )

    companion object {
        fun fromJson(text: String): GlobalAutonomyConfig {
            val m = Json.parseObj(text)
            val version = Json.int(m["schema_version"]).takeIf { it > 0 } ?: 1
            return GlobalAutonomyConfig(
                schemaVersion = version,
                providers = Json.list(m["providers"]).map { ProviderConnection.fromMap(Json.obj(it)) },
                modelProfiles = Json.list(m["model_profiles"]).map { ModelProfile.fromMap(Json.obj(it)) },
                agentTemplates = Json.list(m["agent_templates"]).map { AgentTemplate.fromMap(Json.obj(it)) },
                skills = Json.list(m["skills"]).map { SkillDefinition.fromMap(Json.obj(it)) },
                defaultPolicy = AutonomyPolicy.fromMap(Json.obj(m["default_policy"])),
                defaultManagerProfileId = Json.str(m["default_manager_profile_id"]),
                backendKind = BackendKind.parse(Json.str(m["backend_kind"])),
                autoFailover = (m["auto_failover"] as? Boolean) ?: true,
                economyMode = (m["economy_mode"] as? Boolean) ?: true,
                dynamicCostRouting = (m["dynamic_cost_routing"] as? Boolean) ?: true,
                adversarialReviewEnabled = (m["adversarial_review_enabled"] as? Boolean) ?: false,
            )
        }
    }
}

data class ProjectAutonomousState(
    val schemaVersion: Int = AutonomySchema.CURRENT_VERSION,
    val projectId: String,
    val managerModelProfileId: String = "",
    val autonomyPolicy: AutonomyPolicy = AutonomyPolicy(),
    val spec: ProjectSpec = ProjectSpec(),
    val projectInstructions: String = "",
    val conversations: List<ChatMessage> = emptyList(),
    val tasks: List<AutonomousTask> = emptyList(),
    val events: List<ExecutionEvent> = emptyList(),
    val approvals: List<ApprovalRequest> = emptyList(),
    val usage: List<UsageRecord> = emptyList(),
    val decisions: List<ProjectDecision> = emptyList(),
    val activeBranch: String = "aiwb/main",
    val branches: List<String> = listOf("aiwb/main"),
    val commits: List<GitCommitRecord> = emptyList(),
    val consecutiveFailures: Int = 0,
    val stateRevision: Int = 0,
    val updatedAt: String = State.nowUtc(),
) {
    fun totalCostUsd(): Double = usage.sumOf { it.estimatedCostUsd }
    fun totalTokens(): Int = usage.sumOf { it.inputTokens + it.outputTokens }

    fun toJson(): String = StrictJson.stringify(
        linkedMapOf<String, Any?>(
            "schema_version" to schemaVersion.toLong(),
            "project_id" to projectId,
            "manager_model_profile_id" to managerModelProfileId,
            "autonomy_policy" to autonomyPolicy.toMap(),
            "spec" to spec.toMap(),
            "project_instructions" to projectInstructions,
            "conversations" to conversations.map { it.toMap() },
            "tasks" to tasks.map { it.toMap() },
            "events" to events.takeLast(500).map { it.toMap() },
            "approvals" to approvals.map { it.toMap() },
            "usage" to usage.takeLast(500).map { it.toMap() },
            "decisions" to decisions.map { it.toMap() },
            "active_branch" to activeBranch,
            "branches" to ArrayList<Any?>(branches),
            "commits" to commits.takeLast(200).map { it.toMap() },
            "consecutive_failures" to consecutiveFailures.toLong(),
            "state_revision" to stateRevision.toLong(),
            "updated_at" to updatedAt,
        ),
    )

    companion object {
        fun fromJson(text: String, fallbackProjectId: String): ProjectAutonomousState {
            val m = Json.parseObj(text)
            val version = Json.int(m["schema_version"]).takeIf { it > 0 } ?: 1
            return ProjectAutonomousState(
                schemaVersion = version,
                projectId = Json.str(m["project_id"]).ifEmpty { fallbackProjectId },
                managerModelProfileId = Json.str(m["manager_model_profile_id"]),
                autonomyPolicy = AutonomyPolicy.fromMap(Json.obj(m["autonomy_policy"])),
                spec = ProjectSpec.fromMap(Json.obj(m["spec"])),
                projectInstructions = Json.str(m["project_instructions"]),
                conversations = Json.list(m["conversations"]).map { ChatMessage.fromMap(Json.obj(it)) },
                tasks = Json.list(m["tasks"]).map { AutonomousTask.fromMap(Json.obj(it)) },
                events = Json.list(m["events"]).map { ExecutionEvent.fromMap(Json.obj(it)) },
                approvals = Json.list(m["approvals"]).map { ApprovalRequest.fromMap(Json.obj(it)) },
                usage = Json.list(m["usage"]).map { UsageRecord.fromMap(Json.obj(it)) },
                decisions = Json.list(m["decisions"]).map { ProjectDecision.fromMap(Json.obj(it)) },
                activeBranch = Json.str(m["active_branch"]).ifEmpty { "aiwb/main" },
                branches = Json.strs(m["branches"]).ifEmpty { listOf("aiwb/main") },
                commits = Json.list(m["commits"]).map { GitCommitRecord.fromMap(Json.obj(it)) },
                consecutiveFailures = Json.int(m["consecutive_failures"]),
                stateRevision = Json.int(m["state_revision"]),
                updatedAt = Json.str(m["updated_at"]),
            )
        }
    }
}
