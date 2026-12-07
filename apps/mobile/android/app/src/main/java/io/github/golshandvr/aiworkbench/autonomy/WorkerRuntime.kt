package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real Worker Runtime (ADR-010).
 *
 * Builds a compact [TaskBrief], executes a multi-turn tool-calling loop against
 * [LlmGateway] inside an isolated [WorkerWorkspace], enforces [PermissionEngine]
 * on every single tool invocation, emits structured [ExecutionEvent]s, supports real
 * cancellation via [AtomicBoolean], and runs [QualityGate] on real workspace files.
 */
data class WorkerExecutionResult(
    val taskId: String,
    val attemptId: String,
    val expectedRevision: Int,
    val status: WorkerTaskStatus,
    val workspace: WorkerWorkspace,
    val changedFiles: List<String>,
    val diffs: Map<String, String>,
    val validationResult: CommandResult?,
    val qualityReport: QualityGateReport?,
    val pendingApproval: ApprovalRequest? = null,
    val workerNotes: String = "",
    val error: String = "",
    val failureCategory: FailureCategory = FailureCategory.NONE,
    val events: List<ExecutionEvent> = emptyList(),
    val usageRecords: List<UsageRecord> = emptyList(),
)

class WorkerRuntime(
    private val gateway: LlmGateway,
    private val backend: ExecutionBackend,
    private val gitManager: LocalGitManager,
    private val maxToolTurns: Int = 12,
) {
    fun buildTaskBrief(
        state: ProjectAutonomousState,
        task: AutonomousTask,
        agent: AgentTemplate,
        allSkills: List<SkillDefinition>,
        workspaceDir: File,
    ): TaskBrief {
        val wantedSkillIds = (agent.attachedSkillIds + task.attachedSkillIds).toSet()
        val selectedSkills = allSkills.filter { it.enabled && it.id in wantedSkillIds }
        val existingFiles = backend.listFiles(workspaceDir)
        val specExcerpt = buildString {
            if (state.spec.summary.isNotBlank()) appendLine(state.spec.summary)
            if (state.spec.functionalRequirements.isNotEmpty()) {
                appendLine("Key requirements: " + state.spec.functionalRequirements.take(6).joinToString("; "))
            }
        }.trim()
        val constraints = state.spec.technicalConstraints + state.spec.environmentConstraints +
            listOf("Android local workspace execution. Never reference API keys or secrets.")

        return TaskBrief(
            projectId = state.projectId,
            taskId = task.id,
            attemptId = task.attemptId,
            revision = task.revision,
            title = task.title,
            description = task.description,
            expectedOutput = task.expectedOutput,
            specExcerpt = specExcerpt,
            architectureDecisions = state.decisions.takeLast(5).map { "${it.title}: ${it.rationale}" },
            acceptanceCriteria = task.acceptanceCriteria,
            requiredFiles = task.requiredFiles,
            existingFileSummary = existingFiles,
            agentInstructions = buildString {
                appendLine(agent.systemInstructions)
                if (agent.agentMd.isNotBlank()) {
                    appendLine()
                    appendLine(agent.agentMd)
                }
                if (state.projectInstructions.isNotBlank()) {
                    appendLine()
                    appendLine("## Project Instructions")
                    appendLine(state.projectInstructions)
                }
            }.trim(),
            selectedSkills = selectedSkills,
            allowedTools = agent.allowedTools.intersect(task.allowedTools.toSet()).toList(),
            allowedPaths = task.allowedPaths,
            dependencies = task.dependsOn,
            constraints = constraints,
            extraInstructions = task.extraInstructions,
        )
    }

    fun executeTask(
        state: ProjectAutonomousState,
        task: AutonomousTask,
        agent: AgentTemplate,
        provider: ProviderConnection,
        profile: ModelProfile,
        allSkills: List<SkillDefinition>,
        fallbackCandidates: List<Pair<ProviderConnection, ModelProfile>> = listOf(provider to profile),
        economyMode: Boolean = true,
        approvedActions: Set<PermissionAction> = emptySet(),
        cancelFlag: AtomicBoolean = AtomicBoolean(false),
        onEvent: ((ExecutionEvent) -> Unit)? = null,
    ): WorkerExecutionResult {
        val attemptId = task.attemptId.ifEmpty { "ATT-${UUID.randomUUID().toString().take(8)}" }
        val ws = gitManager.createWorkerWorkspace(task.id, attemptId)
        val events = ArrayList<ExecutionEvent>()
        val usageRecords = ArrayList<UsageRecord>()
        fun emit(type: String, msg: String, details: Map<String, String> = emptyMap()) {
            val ev = ExecutionEvent(
                id = "EVT-${UUID.randomUUID().toString().take(8)}",
                timestamp = State.nowUtc(),
                projectId = state.projectId,
                taskId = task.id,
                agentId = agent.id,
                attemptId = attemptId,
                type = type,
                message = msg,
                details = details,
            )
            events.add(ev)
            onEvent?.invoke(ev)
        }

        emit("task_started", "Worker '${agent.name}' started ${task.id} (${task.title}) in isolated branch ${ws.branchName}")

        val brief = buildTaskBrief(state, task.copy(attemptId = attemptId), agent, allSkills, ws.rootDir)
        val permEngine = PermissionEngine(state.autonomyPolicy, approvedActions)
        val messages = ArrayList<LlmMessage>()
        val isReadOnlyAgent = "write_file" !in brief.allowedTools && "apply_patch" !in brief.allowedTools
        val roleHint = if (isReadOnlyAgent) {
            "\n\nREAD-ONLY REVIEWER MODE: You do NOT have write_file or apply_patch permissions. Never call write_file or apply_patch. Inspect the workspace files, run validation if allowed, and call complete_task with your structured review findings."
        } else {
            "\n\nUse the provided workspace tools to inspect, write, validate, and then call complete_task."
        }
        val ecoHint = if (economyMode) "\n\nECONOMY MODE: Minimize API round-trips — batch multiple tool calls in a single turn whenever possible, avoid unnecessary repeated list_files/read_file calls, then run run_validation and complete_task." else ""
        messages.add(LlmMessage("system", brief.agentInstructions + roleHint + ecoHint))
        messages.add(LlmMessage("user", brief.renderPrompt()))

        val toolSpecs = buildToolSpecs(brief.allowedTools)
        var lastValidation: CommandResult? = null
        var workerNotes = ""
        var completedByTool = false
        val toolCallCounts = HashMap<String, Int>()
        val readOnlyCache = HashMap<String, String>()
        val readOnlyTools = setOf("read_file", "list_files", "inspect_structure", "search_files", "git_diff")
        var consecutiveDenials = 0
        var watchdogTrippedReason = "" 

        try {
            for (turn in 1..maxToolTurns) {
                if (cancelFlag.get()) {
                    emit("error", "Task ${task.id} cancelled during turn $turn")
                    return WorkerExecutionResult(
                        task.id, attemptId, task.revision, WorkerTaskStatus.CANCELLED, ws,
                        gitManager.inspectWorkspaceChanges(ws), gitManager.diffWorkspace(ws),
                        lastValidation, null, error = "Cancelled by user", failureCategory = FailureCategory.CANCELLED, events = events, usageRecords = usageRecords,
                    )
                }

                val (resp, _) = gateway.completeWithFailover(
                    candidates = fallbackCandidates.ifEmpty { listOf(provider to profile) },
                    request = LlmRequest(
                        projectId = state.projectId,
                        taskId = task.id,
                        agentId = agent.id,
                        attemptId = attemptId,
                        messages = messages,
                        tools = toolSpecs,
                    ),
                    onFailover = { from, to, reason ->
                        emit("progress", "Auto-failover: ${from.name} -> ${to.name} ($reason)")
                    },
                )

                resp.usageRecord?.let { usageRecords.add(it) }
                if (resp.content.isNotBlank()) {
                    workerNotes = resp.content.take(2000)
                    emit("progress", resp.content.take(200))
                }

                if (resp.toolCalls.isEmpty()) {
                    messages.add(LlmMessage("assistant", resp.content))
                    val missingReq = if (isReadOnlyAgent) emptyList() else task.requiredFiles.filter { req -> !QualityGate.hasMatchingDeliverable(ws.rootDir, req) }
                    if (missingReq.isNotEmpty() && turn < maxToolTurns - 1) {
                        emit("progress", "Nudging worker to write missing deliverable(s): ${missingReq.joinToString(", ")}")
                        messages.add(LlmMessage("user", "You have not created required file(s): ${missingReq.joinToString(", ")}. Call write_file to create them now, then run run_validation and complete_task."))
                        continue
                    }
                    break
                }

                messages.add(LlmMessage("assistant", resp.content, toolCalls = resp.toolCalls))

                for (call in resp.toolCalls) {
                    if (cancelFlag.get()) {
                        return WorkerExecutionResult(
                            task.id, attemptId, task.revision, WorkerTaskStatus.CANCELLED, ws,
                            gitManager.inspectWorkspaceChanges(ws), gitManager.diffWorkspace(ws),
                            lastValidation, null, error = "Cancelled by user", failureCategory = FailureCategory.CANCELLED, events = events, usageRecords = usageRecords,
                        )
                    }
                    val args = call.argumentsObj()
                    val pathArg = Json.str(args["path"]).ifEmpty { null }
                    val cmdArg = Json.str(args["command"]).ifEmpty { null }
                    val changedSoFar = gitManager.inspectWorkspaceChanges(ws).size

                    // Intelligent Self-Correcting Watchdog (v5.1.0):
                    // Cache read-only calls so a model re-reading a file receives the cached content + firm
                    // steering instead of aborting the task and forcing the user to tap Retry.
                    val callSig = "${call.name}:${call.argumentsJson.trim()}"
                    val repeatCount = (toolCallCounts[callSig] ?: 0) + 1
                    toolCallCounts[callSig] = repeatCount
                    val isReadOnly = call.name in readOnlyTools
                    val hardLimit = 3
                    if (repeatCount >= hardLimit) {
                        watchdogTrippedReason = "Worker Watchdog stopped a repeated loop: called '${call.name}' with identical arguments $repeatCount times."
                        emit("error", watchdogTrippedReason)
                        break
                    }
                    if (repeatCount >= 2) {
                        emit("progress", "Watchdog: worker repeated ${call.name} (#$repeatCount); steering forward without aborting")
                        val cached = if (isReadOnly) readOnlyCache[callSig] else null
                        val notice = if (cached != null) {
                            "WATCHDOG_CACHED_RESULT: You already called ${call.name} with these exact arguments. Do NOT call it again; proceed directly to write_file, apply_patch, run_validation, or complete_task.\n\nCached output:\n${cached.take(3500)}"
                        } else {
                            "WATCHDOG_NOTICE: You already called ${call.name} with identical arguments (#$repeatCount). Do NOT repeat it; take the next concrete action (write_file, run_validation, or complete_task)."
                        }
                        messages.add(LlmMessage("tool", notice, toolCallId = call.id, toolName = call.name))
                        continue
                    }

                    emit("tool_started", "Tool ${call.name}${if (pathArg != null) " ($pathArg)" else ""}")

                    val decision = permEngine.evaluateToolCall(
                        agent = agent,
                        task = task,
                        toolName = call.name,
                        targetPath = pathArg,
                        command = cmdArg,
                        currentCostUsd = state.totalCostUsd(),
                        changedFileCount = changedSoFar,
                    )

                    when (decision) {
                        is PermissionDecision.Deny -> {
                            consecutiveDenials++
                            emit("error", "Permission denied for ${call.name}: ${decision.reason}")
                            messages.add(LlmMessage("tool", "PERMISSION_DENIED: ${decision.reason}", toolCallId = call.id, toolName = call.name))
                            if (consecutiveDenials >= 3) {
                                watchdogTrippedReason = "Worker Watchdog stopped after $consecutiveDenials consecutive permission denials (${decision.reason})."
                                emit("error", watchdogTrippedReason)
                                break
                            }
                            continue
                        }
                        is PermissionDecision.RequireApproval -> {
                            val req = ApprovalRequest(
                                id = "APR-${UUID.randomUUID().toString().take(8)}",
                                projectId = state.projectId,
                                taskId = task.id,
                                agentId = agent.id,
                                action = decision.action,
                                summary = decision.reason,
                                details = "Tool: ${call.name}, Args: ${call.argumentsJson.take(300)}",
                            )
                            emit("needs_input", "Approval required: ${decision.reason}")
                            return WorkerExecutionResult(
                                task.id, attemptId, task.revision, WorkerTaskStatus.WAITING_INPUT, ws,
                                gitManager.inspectWorkspaceChanges(ws), gitManager.diffWorkspace(ws),
                                lastValidation, null, pendingApproval = req, workerNotes = workerNotes, events = events, usageRecords = usageRecords,
                            )
                        }
                        PermissionDecision.Allow -> { consecutiveDenials = 0 }
                    }

                    val toolOutput = runCatching {
                        when (call.name) {
                            "list_files" -> {
                                val files = backend.listFiles(ws.rootDir, Json.str(args["path"]))
                                if (files.isEmpty()) "(no files)" else files.joinToString("\n")
                            }
                            "read_file" -> {
                                val p = Json.str(args["path"])
                                emit("file_read", "Read $p")
                                backend.readFile(ws.rootDir, p)
                            }
                            "write_file" -> {
                                val p = Json.str(args["path"])
                                val content = Json.str(args["content"])
                                val sha = backend.writeFile(ws.rootDir, p, content)
                                emit("file_changed", "Wrote $p (${content.length} chars)", mapOf("path" to p, "sha256" to sha.take(12)))
                                "Wrote $p (${content.length} chars, sha256=${sha.take(12)})"
                            }
                            "delete_file" -> {
                                val p = Json.str(args["path"])
                                val deleted = backend.deleteFile(ws.rootDir, p)
                                if (deleted) emit("file_changed", "Deleted $p", mapOf("path" to p))
                                if (deleted) "Deleted $p" else "File not found: $p"
                            }
                            "search_files" -> {
                                val q = Json.str(args["query"])
                                val matches = backend.searchContent(ws.rootDir, q)
                                if (matches.isEmpty()) "(no matches)" else matches.joinToString("\n") { "${it.path}:${it.lineNumber}: ${it.lineText}" }
                            }
                            "inspect_structure" -> backend.inspectStructure(ws.rootDir)
                            "apply_patch" -> {
                                val p = Json.str(args["path"])
                                val ok = backend.applyPatch(ws.rootDir, p, Json.str(args["find"]), Json.str(args["replace"]))
                                if (ok) emit("file_changed", "Patched $p", mapOf("path" to p))
                                if (ok) "Patched $p successfully" else "Patch target not found in $p"
                            }
                            "run_validation" -> {
                                val cmd = Json.str(args["command"]).ifEmpty { task.validationCommand }
                                val res = backend.runCommand(ws.rootDir, cmd, agent.timeoutSeconds.coerceAtMost(60), cancelFlag)
                                lastValidation = res
                                if (!res.ok) emit("test_failed", "Validation '$cmd' failed (exit ${res.exitCode}): ${res.stderr.take(200)}")
                                StrictJson.stringify(
                                    linkedMapOf<String, Any?>(
                                        "command" to res.command,
                                        "exit_code" to res.exitCode.toLong(),
                                        "ok" to res.ok,
                                        "supported" to res.supported,
                                        "stdout" to res.stdout.take(4000),
                                        "stderr" to res.stderr.take(2000),
                                    ),
                                )
                            }
                            "git_diff" -> {
                                val diffs = gitManager.diffWorkspace(ws)
                                if (diffs.isEmpty()) "(no changes)" else diffs.values.joinToString("\n").take(6000)
                            }
                            "complete_task" -> {
                                completedByTool = true
                                workerNotes = Json.str(args["summary"]).ifEmpty { workerNotes }
                                "Task completion recorded."
                            }
                            else -> "Unknown tool: ${call.name}"
                        }
                    }.getOrElse { e ->
                        emit("error", "Tool ${call.name} failed: ${e.message}")
                        "TOOL_ERROR: ${e.message}"
                    }

                    if (isReadOnly) {
                        readOnlyCache[callSig] = toolOutput
                    } else if (call.name in setOf("write_file", "apply_patch", "delete_file")) {
                        readOnlyCache.clear()
                        toolCallCounts.keys.removeAll { sig -> readOnlyTools.any { sig.startsWith("$it:") } }
                    }
                    emit("tool_completed", "Completed ${call.name}")
                    messages.add(LlmMessage("tool", toolOutput, toolCallId = call.id, toolName = call.name))
                }
                if (completedByTool || watchdogTrippedReason.isNotEmpty()) break
            }
            if (watchdogTrippedReason.isNotEmpty() && !completedByTool) {
                val changedBeforeAbort = gitManager.inspectWorkspaceChanges(ws)
                if (changedBeforeAbort.isEmpty() || consecutiveDenials >= 3) {
                    return WorkerExecutionResult(
                        task.id, attemptId, task.revision, WorkerTaskStatus.FAILED, ws,
                        changedBeforeAbort, gitManager.diffWorkspace(ws),
                        lastValidation, null, workerNotes = workerNotes,
                        error = watchdogTrippedReason,
                        failureCategory = if (consecutiveDenials >= 3) FailureCategory.PERMISSION_DENIED else FailureCategory.VALIDATION_FAILED,
                        events = events, usageRecords = usageRecords,
                    )
                }
                emit("progress", "Watchdog triggered after ${changedBeforeAbort.size} file change(s); evaluating QualityGate before failing")
            }

            // Always run a real validation check if the worker did not already run one
            val changed = gitManager.inspectWorkspaceChanges(ws)
            if (lastValidation == null && changed.isNotEmpty()) {
                lastValidation = backend.runCommand(ws.rootDir, task.validationCommand, 30, cancelFlag)
            }
            val gate = QualityGate.evaluate(task, ws.rootDir, changed, lastValidation, readOnlyAgent = isReadOnlyAgent)
            val finalStatus = if (gate.passed) WorkerTaskStatus.UNDER_REVIEW else WorkerTaskStatus.FAILED
            emit(
                if (gate.passed) "task_completed" else "test_failed",
                gate.summary,
                mapOf("changed_count" to changed.size.toString()),
            )
            return WorkerExecutionResult(
                taskId = task.id,
                attemptId = attemptId,
                expectedRevision = task.revision,
                status = finalStatus,
                workspace = ws,
                changedFiles = changed,
                diffs = gitManager.diffWorkspace(ws),
                validationResult = lastValidation,
                qualityReport = gate,
                workerNotes = workerNotes,
                error = if (gate.passed) "" else gate.summary,
                failureCategory = gate.category,
                events = events, usageRecords = usageRecords,
            )
        } catch (e: LlmException) {
            emit("error", "Provider error: ${e.message}")
            return WorkerExecutionResult(
                task.id, attemptId, task.revision, WorkerTaskStatus.FAILED, ws,
                gitManager.inspectWorkspaceChanges(ws), gitManager.diffWorkspace(ws),
                lastValidation, null, workerNotes = workerNotes,
                error = e.message ?: e.kind.name, failureCategory = FailureCategory.PROVIDER_ERROR, events = events, usageRecords = usageRecords,
            )
        } catch (e: Exception) {
            emit("error", "Worker exception: ${e.message}")
            return WorkerExecutionResult(
                task.id, attemptId, task.revision, WorkerTaskStatus.FAILED, ws,
                gitManager.inspectWorkspaceChanges(ws), gitManager.diffWorkspace(ws),
                lastValidation, null, workerNotes = workerNotes,
                error = e.message ?: e.javaClass.simpleName, failureCategory = FailureCategory.PROVIDER_ERROR, events = events, usageRecords = usageRecords,
            )
        }
    }

    private fun buildToolSpecs(allowed: List<String>): List<LlmToolSpec> {
        fun schema(vararg props: Pair<String, String>, required: List<String> = emptyList()): Obj = linkedMapOf(
            "type" to "object",
            "properties" to linkedMapOf<String, Any?>().also { p ->
                props.forEach { (k, desc) -> p[k] = linkedMapOf("type" to "string", "description" to desc) }
            },
            "required" to ArrayList<Any?>(required),
        )
        val all = listOf(
            LlmToolSpec("list_files", "List files in the project workspace.", schema("path" to "Optional relative subdirectory")),
            LlmToolSpec("read_file", "Read a file from the workspace.", schema("path" to "Relative file path", required = listOf("path"))),
            LlmToolSpec("write_file", "Create or overwrite a file in the workspace.", schema("path" to "Relative file path", "content" to "Full UTF-8 file content", required = listOf("path", "content"))),
            LlmToolSpec("delete_file", "Delete a file from the workspace.", schema("path" to "Relative file path", required = listOf("path"))),
            LlmToolSpec("search_files", "Search workspace files for text.", schema("query" to "Search query", required = listOf("query"))),
            LlmToolSpec("inspect_structure", "Inspect the workspace file tree and sizes.", schema()),
            LlmToolSpec("apply_patch", "Replace an exact substring in a workspace file.", schema("path" to "Relative file path", "find" to "Exact text to find", "replace" to "Replacement text", required = listOf("path", "find", "replace"))),
            LlmToolSpec("run_validation", "Run a local validation or test command (e.g. check-syntax, validate-json, check-files).", schema("command" to "Validation command to run", required = listOf("command"))),
            LlmToolSpec("git_diff", "Inspect unified diff of your workspace changes.", schema()),
            LlmToolSpec("complete_task", "Signal that the task is ready for quality gate & review.", schema("summary" to "Concise summary of completed work", required = listOf("summary"))),
        )
        return all.filter { it.name in allowed }
    }
}
