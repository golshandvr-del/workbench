package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Diagnose
import io.github.golshandvr.aiworkbench.core.Files

/**
 * Deterministic permission & boundary engine (ADR-010, root-cause fix v4.4.1).
 *
 * AI output and imported skills are untrusted input and can never bypass these checks.
 * - Workspace boundary & path-traversal checks apply to ALL path-bearing tools (read & write).
 * - Narrow task write-scope (`allowedPaths`) applies ONLY to mutating tools (`write_file`,
 *   `apply_patch`, `delete_file`), so workers can freely read `PROJECT_SPEC.md`, specs,
 *   and cross-module interfaces anywhere inside the authorized project workspace.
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

    private val mutatingFileTools = setOf("write_file", "apply_patch", "delete_file")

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
            return gate(PermissionAction.BUDGET_EXCEEDED, "Project spend (\$${String.format(Locale.US, "%.4f", currentCostUsd)}) reached budget limit (\$${String.format(Locale.US, "%.2f", policy.maxBudgetUsd)})")
        }

        // 2. Agent & task tool allowlist
        if (toolName !in agent.allowedTools || toolName !in task.allowedTools) {
            return PermissionDecision.Deny("Tool '$toolName' is not permitted for agent '${agent.name}' on task '${task.id}'")
        }

        // 3. Path traversal & workspace boundary check (all path tools) + write-scope check (mutating tools only)
        val rawPath = targetPath?.trim()
        val isRootDot = toolName == "list_files" && (rawPath == "." || rawPath == "./")
        if (rawPath != null && rawPath.isNotEmpty() && !isRootDot) {
            val safe = Files.safePath(rawPath)
            if (safe.isEmpty()) {
                return PermissionDecision.Deny("Blocked unsafe or outside-workspace path: '$rawPath'")
            }
            if (toolName in mutatingFileTools) {
                val taskPaths = (task.allowedPaths + task.requiredFiles).distinct()
                val effectiveAllowed = intersectPaths(agent.allowedPaths, taskPaths)
                val bothRestricted = agent.allowedPaths.isNotEmpty() && "*" !in agent.allowedPaths &&
                    taskPaths.isNotEmpty() && "*" !in taskPaths
                if ((bothRestricted && effectiveAllowed.isEmpty()) || !Diagnose.inScope(safe, effectiveAllowed)) {
                    return PermissionDecision.Deny("Path '$safe' is outside allowed write scope (${effectiveAllowed.joinToString(", ")})")
                }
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
                    gate(PermissionAction.FILE_WRITE_IN_WORKSPACE, "Write file '${rawPath.orEmpty()}' in workspace")
                }
            }

            "delete_file" ->
                gate(PermissionAction.FILE_DELETE, "Delete file '${rawPath.orEmpty()}' from workspace")

            "run_validation", "run_command" -> {
                val cmd = command.orEmpty().trim()
                val lower = cmd.lowercase(Locale.US).replace(Regex("""\s+"""), " ")
                if (dangerousShellTokens.any { lower.contains(it) }) {
                    return PermissionDecision.Deny("Blocked disallowed command pattern: '$cmd'")
                }
                if (lower.startsWith("npm install") || lower.startsWith("pip install") || (lower.startsWith("gradle ") && lower.contains("install"))) {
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
        val fromTask = taskPaths.filter { tp -> Diagnose.inScope(tp.trimEnd('/', '*'), agentPaths) }
        val fromAgent = agentPaths.filter { ap -> Diagnose.inScope(ap.trimEnd('/', '*'), taskPaths) }
        return (fromTask + fromAgent).distinct()
    }
}
