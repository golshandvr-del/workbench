package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.Diagnose
import io.github.golshandvr.aiworkbench.core.Files

/**
 * Deterministic permission & boundary engine (ADR-010).
 *
 * AI output and imported skills are untrusted input and can never bypass these checks.
 * Every tool call, file write/delete, command execution, Git operation, and budget
 * threshold is evaluated here before execution.
 */
sealed class PermissionDecision {
    data object Allow : PermissionDecision()
    data class RequireApproval(val action: PermissionAction, val reason: String) : PermissionDecision()
    data class Deny(val reason: String) : PermissionDecision()
}

class PermissionEngine(
    private val policy: AutonomyPolicy,
    private val approvedActions: Set<PermissionAction> = emptySet(),
) {
    private val dangerousShellTokens = listOf(
        "rm -rf /", "mkfs", "dd if=", ":(){", "shutdown", "reboot", "su ", "sudo ",
        "chmod 777 /", "curl ", "wget ", "nc ", "netcat", "python -c", "eval ",
    )

    fun evaluateToolCall(
        agent: AgentTemplate,
        task: AutonomousTask,
        toolName: String,
        targetPath: String? = null,
        command: String? = null,
        currentCostUsd: Double = 0.0,
        changedFileCount: Int = 0,
    ): PermissionDecision {
        // 1. Budget guard
        if (policy.maxBudgetUsd > 0.0 && currentCostUsd >= policy.maxBudgetUsd) {
            return gate(PermissionAction.BUDGET_EXCEEDED, "Project spend (\$${"%.4f".format(currentCostUsd)}) reached budget limit (\$${"%.2f".format(policy.maxBudgetUsd)})")
        }

        // 2. Agent & task tool allowlist
        if (toolName !in agent.allowedTools || toolName !in task.allowedTools) {
            return PermissionDecision.Deny("Tool '$toolName' is not permitted for agent '${agent.name}' on task '${task.id}'")
        }

        // 3. Path traversal & scope check for any path-bearing tool
        if (targetPath != null && targetPath.isNotBlank()) {
            val safe = Files.safePath(targetPath)
            if (safe.isEmpty()) {
                return PermissionDecision.Deny("Blocked unsafe or outside-workspace path: '$targetPath'")
            }
            val effectiveAllowed = intersectPaths(agent.allowedPaths, task.allowedPaths)
            if (!Diagnose.inScope(safe, effectiveAllowed)) {
                return PermissionDecision.Deny("Path '$safe' is outside allowed scope (${effectiveAllowed.joinToString(", ")})")
            }
        }

        // 4. Action-specific policy checks
        return when (toolName) {
            "list_files", "read_file", "search_files", "inspect_structure", "git_diff", "complete_task" ->
                PermissionDecision.Allow

            "write_file", "apply_patch" -> {
                if (changedFileCount >= policy.largeChangeFileThreshold) {
                    gate(PermissionAction.LARGE_CHANGE, "Change touches $changedFileCount+ files (threshold ${policy.largeChangeFileThreshold})")
                } else {
                    gate(PermissionAction.FILE_WRITE_IN_WORKSPACE, "Write file '${targetPath.orEmpty()}' in workspace")
                }
            }

            "delete_file" ->
                gate(PermissionAction.FILE_DELETE, "Delete file '${targetPath.orEmpty()}' from workspace")

            "run_validation", "run_command" -> {
                val cmd = command.orEmpty().trim()
                val lower = cmd.lowercase()
                if (dangerousShellTokens.any { lower.contains(it) }) {
                    return PermissionDecision.Deny("Blocked disallowed command pattern: '$cmd'")
                }
                if (lower.startsWith("npm install") || lower.startsWith("pip install") || lower.startsWith("gradle ") && lower.contains("install")) {
                    return gate(PermissionAction.DEPENDENCY_INSTALL, "Install dependencies via '$cmd'")
                }
                gate(PermissionAction.SHELL_EXEC, "Execute validation/command '$cmd'")
            }

            "git_push" -> gate(PermissionAction.GIT_PUSH, "Push commits to remote repository")
            "git_merge_main" -> gate(PermissionAction.MERGE_MAIN, "Merge changes into protected main branch")
            else -> PermissionDecision.Deny("Unknown tool '$toolName'")
        }
    }

    fun evaluateGitRemoteAction(action: PermissionAction, summary: String): PermissionDecision = gate(action, summary)

    private fun gate(action: PermissionAction, reason: String): PermissionDecision {
        if (action in approvedActions) return PermissionDecision.Allow
        return if (policy.requiresApproval(action)) {
            PermissionDecision.RequireApproval(action, reason)
        } else {
            PermissionDecision.Allow
        }
    }

    private fun intersectPaths(agentPaths: List<String>, taskPaths: List<String>): List<String> {
        if (agentPaths.isEmpty() || "*" in agentPaths) return taskPaths
        if (taskPaths.isEmpty() || "*" in taskPaths) return agentPaths
        val common = taskPaths.filter { tp -> Diagnose.inScope(tp.trimEnd('/', '*'), agentPaths) }
        return common.ifEmpty { taskPaths }
    }
}
