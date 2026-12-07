package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.ModelError
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Autonomous AI Project Manager & Orchestrator (ADR-010).
 *
 * 1. Analyses natural-language user requests, identifies ambiguities, and asks
 *    concise clarification questions before jumping into code.
 * 2. Builds & persists structured [ProjectSpec] and Markdown project artifacts
 *    (`PROJECT_SPEC.md`, `ARCHITECTURE.md`, `DECISIONS.md`, `TASKS.md`, `CHANGELOG.md`).
 * 3. After explicit user approval, generates a dependency-aware task DAG, selects
 *    suitable workers & relevant skills, and executes tasks with bounded parallelism.
 * 4. Evaluates real [QualityGate] evidence, merges approved worker workspaces with
 *    conflict detection & backups, and automatically retries or recovers failures.
 */
data class ManagerChatTurnResult(
    val assistantMessage: ChatMessage,
    val updatedSpec: ProjectSpec,
    val specReadyForApproval: Boolean,
    val clarificationQuestions: List<String>,
)

data class OrchestrationRunSummary(
    val completedTasks: List<String>,
    val failedTasks: List<String>,
    val waitingApprovals: List<ApprovalRequest>,
    val mergedFiles: List<String>,
    val finalReport: String,
)

class ProjectManagerEngine(
    private val projectStore: AutonomousProjectStore,
    private val configStore: GlobalConfigStore,
    private val gateway: LlmGateway,
    private val backend: ExecutionBackend,
    private val gitManager: LocalGitManager,
    private val observabilityStore: AgentObservabilityStore? = null,
    private val githubBindingStore: GitHubBindingStore? = null,
    private val remoteExecutionStore: RemoteExecutionStore? = null,
    private val assistanceStore: HumanAssistanceQueueStore? = null,
    private val crossProjectMemoryStore: CrossProjectMemoryStore? = null,
) {
    private val antiPatternRegistry = FailureAntiPatternRegistry()
    private val workerRuntime = WorkerRuntime(gateway, backend, gitManager)

    fun resolveManagerCandidates(): List<Pair<ProviderConnection, ModelProfile>> {
        val cfg = configStore.load()
        val st = projectStore.load()
        val profileId = st.managerModelProfileId.ifEmpty { cfg.defaultManagerProfileId }
        val candidates = ProviderRouter.buildCandidates(cfg, profileId)
        if (candidates.isEmpty()) throw ModelError("No enabled Model Profile configured for the Project Manager. Configure an API provider and model profile in Settings.")
        return candidates
    }

    fun resolveWorkerCandidates(agent: AgentTemplate): List<Pair<ProviderConnection, ModelProfile>> {
        val cfg = configStore.load()
        val candidates = ProviderRouter.buildCandidates(cfg, agent.modelProfileId)
        if (candidates.isEmpty()) throw ModelError("No enabled Model Profile configured for worker '${agent.name}'.")
        return candidates
    }

    /** Resolves the configured Project Manager (ProviderConnection, ModelProfile). */
    fun resolveManagerModel(): Pair<ProviderConnection, ModelProfile> {
        val cfg = configStore.load()
        val st = projectStore.load()
        val profileId = st.managerModelProfileId.ifEmpty { cfg.defaultManagerProfileId }
        val profile = cfg.modelProfiles.firstOrNull { it.id == profileId && it.enabled }
            ?: cfg.modelProfiles.firstOrNull { it.enabled }
            ?: throw ModelError("No enabled Model Profile configured for the Project Manager. Configure an API provider and model profile in Settings.")
        val provider = cfg.providers.firstOrNull { it.id == profile.providerId && it.enabled }
            ?: throw ModelError("Provider '${profile.providerId}' for model '${profile.displayName}' is missing or disabled.")
        return provider to profile
    }

    /** Resolves a worker's (ProviderConnection, ModelProfile), falling back to any enabled profile. */
    fun resolveWorkerModel(agent: AgentTemplate): Pair<ProviderConnection, ModelProfile> {
        val cfg = configStore.load()
        val profile = cfg.modelProfiles.firstOrNull { it.id == agent.modelProfileId && it.enabled }
            ?: cfg.modelProfiles.firstOrNull { it.enabled }
            ?: throw ModelError("No enabled Model Profile configured for worker '${agent.name}'.")
        val provider = cfg.providers.firstOrNull { it.id == profile.providerId && it.enabled }
            ?: throw ModelError("Provider '${profile.providerId}' is missing or disabled.")
        return provider to profile
    }

    /**
     * Phase 1: Persistent Project Manager conversation.
     * Asks focused clarification questions when requirements are ambiguous, or
     * produces a structured [ProjectSpec] ready for explicit user approval.
     */
    /** Builds a live, authoritative project status snapshot so the Project Manager NEVER hallucinates counts, APKs, or links. */
    fun buildLiveStatusSnapshot(state: ProjectAutonomousState): String {
        val files = runCatching { backend.listFiles(projectStore.filesDir) }.getOrDefault(emptyList())
        val apkFiles = files.filter { it.endsWith(".apk", ignoreCase = true) || it.endsWith(".aab", ignoreCase = true) }
        val done = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val active = state.tasks.count { it.status.isActive() }
        val queued = state.tasks.count { it.status == WorkerTaskStatus.QUEUED }
        val paused = state.tasks.count { it.status == WorkerTaskStatus.PAUSED }
        val failed = state.tasks.count { it.status == WorkerTaskStatus.FAILED }
        val gh = runCatching { githubBindingStore?.load() }.getOrNull()
        val remoteRuns = runCatching { remoteExecutionStore?.loadAll().orEmpty() }.getOrDefault(emptyList())

        return buildString {
            appendLine("LIVE PROJECT SNAPSHOT (AUTHORITATIVE GROUND TRUTH — ALWAYS USE THESE EXACT NUMBERS):")
            appendLine("- Project ID: ${state.projectId}")
            appendLine("- Tasks Summary: $done/${state.tasks.size} ACCEPTED (Active=$active, Queued=$queued, Paused=$paused, Failed=$failed)")
            if (state.tasks.isNotEmpty()) {
                state.tasks.forEach { task ->
                    val err = if (task.lastError.isNotBlank()) " | lastError=${task.lastError.take(100)}" else ""
                    appendLine("  * ${task.id} [${task.status.wire.uppercase(Locale.US)}]: ${task.title}$err")
                }
            }
            appendLine("- Workspace Files (${files.size} total): ${files.take(40).joinToString(", ").ifEmpty { "none" }}")
            appendLine("- Built APK/AAB files present in local workspace: ${if (apkFiles.isEmpty()) "NONE (Android phone cannot run local Gradle builds; APKs MUST be built via GitHub Actions)" else apkFiles.joinToString(", ")}")
            if (gh != null && gh.isBound) {
                appendLine("- GitHub Repository: ${gh.htmlUrl.ifEmpty { "https://github.com/${gh.fullName}" }} (branch=${gh.activeBranch}, sync=${gh.syncState.wire}, private=${gh.isPrivate})")
            } else {
                appendLine("- GitHub Repository: NOT BOUND YET (user must open GitHub & Remote Execution to connect & bind a repo)")
            }
            if (remoteRuns.isNotEmpty()) {
                appendLine("- Remote GitHub Actions Runs (${remoteRuns.size}):")
                remoteRuns.takeLast(5).forEach { r ->
                    appendLine("  * #${r.remoteRunId} ${r.request.workflowFile}: state=${r.state.wire}, conclusion=${r.conclusion.ifEmpty { "pending" }}, url=${r.htmlUrl}")
                }
            } else {
                appendLine("- Remote GitHub Actions Runs: NONE dispatched yet")
            }
        }.trimEnd()
    }

    fun sendUserMessage(
        userText: String,
        images: List<LlmImageAttachment> = emptyList(),
        onStreamChunk: ((String) -> Unit)? = null,
    ): ManagerChatTurnResult {
        val trimmed = userText.trim()
        if (trimmed.isEmpty() && images.isEmpty()) throw ModelError("Message cannot be empty")
        val displayContent = trimmed.ifEmpty { "[Attached ${images.size} image(s)]" }
        val managerCandidates = resolveManagerCandidates()

        val userMsg = ChatMessage(
            id = "MSG-${UUID.randomUUID().toString().take(8)}",
            role = "user",
            content = displayContent,
            timestamp = State.nowUtc(),
        )
        val stateBefore = projectStore.update { st ->
            st.copy(conversations = st.conversations + userMsg)
        }

        val messages = ArrayList<LlmMessage>()
        messages.add(LlmMessage("system", MANAGER_CHAT_SYSTEM_PROMPT))
        messages.add(LlmMessage("system", buildLiveStatusSnapshot(stateBefore)))
        if (stateBefore.spec.summary.isNotBlank()) {
            messages.add(LlmMessage("system", "Current structured specification:\n${stateBefore.spec.toMarkdown()}"))
        }
        // Keep conversation window compact (last 12 turns); attach multimodal images to the latest user turn
        val recent = stateBefore.conversations.takeLast(12)
        recent.forEachIndexed { idx, m ->
            val role = if (m.role == "manager") "assistant" else "user"
            val attachImgs = if (idx == recent.lastIndex && role == "user") images else emptyList()
            messages.add(LlmMessage(role, m.content, images = attachImgs))
        }

        val (resp, _) = gateway.completeWithFailover(
            candidates = managerCandidates,
            request = LlmRequest(
                projectId = stateBefore.projectId,
                agentId = "project-manager",
                messages = messages,
                jsonMode = true,
                stream = onStreamChunk != null,
            ),
            onStreamChunk = onStreamChunk,
        )

        val parsed = parseManagerJson(resp.content)
        val reply = Json.str(parsed["reply"]).ifEmpty { resp.content.trim() }
        val questions = Json.strs(parsed["clarification_questions"])
        val readyForApproval = (parsed["spec_ready_for_approval"] as? Boolean) ?: false
        val specObj = parsed["spec"] as? Map<*, *>

        val updatedSpec = if (specObj != null) {
            val sMap = Json.obj(specObj)
            val prev = stateBefore.spec
            prev.copy(
                title = Json.str(sMap["title"]).ifEmpty { prev.title },
                summary = Json.str(sMap["summary"]).ifEmpty { prev.summary },
                goals = Json.strs(sMap["goals"]).ifEmpty { prev.goals },
                functionalRequirements = Json.strs(sMap["functional_requirements"]).ifEmpty { prev.functionalRequirements },
                technicalConstraints = Json.strs(sMap["technical_constraints"]).ifEmpty { prev.technicalConstraints },
                environmentConstraints = Json.strs(sMap["environment_constraints"]).ifEmpty { prev.environmentConstraints },
                architectureOverview = Json.str(sMap["architecture_overview"]).ifEmpty { prev.architectureOverview },
                acceptanceCriteria = Json.strs(sMap["acceptance_criteria"]).ifEmpty { prev.acceptanceCriteria },
                assumptions = Json.strs(sMap["assumptions"]).ifEmpty { prev.assumptions },
                uncertainties = Json.strs(sMap["uncertainties"]).ifEmpty { prev.uncertainties },
                revision = prev.revision + 1,
            )
        } else {
            stateBefore.spec
        }

        val assistantMsg = ChatMessage(
            id = "MSG-${UUID.randomUUID().toString().take(8)}",
            role = "manager",
            content = reply,
            timestamp = State.nowUtc(),
            clarificationQuestions = questions,
            specReadyForApproval = readyForApproval,
        )

        val savedState = projectStore.update { st ->
            val nextUsage = resp.usageRecord?.let { st.usage + it } ?: st.usage
            val ev = ExecutionEvent(
                id = "EVT-${UUID.randomUUID().toString().take(8)}",
                projectId = st.projectId,
                agentId = "project-manager",
                type = "progress",
                message = if (readyForApproval) "Specification draft ready for user approval (rev ${updatedSpec.revision})"
                else if (questions.isNotEmpty()) "Manager asked ${questions.size} clarification question(s)"
                else "Manager responded in chat",
            )
            st.copy(
                spec = updatedSpec,
                conversations = st.conversations + assistantMsg,
                usage = nextUsage,
                events = st.events + ev,
            )
        }
        projectStore.syncMarkdownArtifacts(savedState, backend)
        return ManagerChatTurnResult(assistantMsg, updatedSpec, readyForApproval, questions)
    }

    /** Explicit user approval gate for the structured Project Specification. */
    fun approveSpecification(): ProjectAutonomousState {
        val updated = projectStore.update { st ->
            if (st.spec.summary.isBlank() && st.spec.goals.isEmpty()) {
                throw ModelError("No project specification draft exists yet. Describe your project to the Project Manager first.")
            }
            val approvedSpec = st.spec.copy(approved = true, approvedAt = State.nowUtc())
            val dec = ProjectDecision(
                id = "DEC-${st.decisions.size + 1}",
                title = "Approved Project Specification (rev ${approvedSpec.revision})",
                rationale = approvedSpec.summary.take(300),
            )
            val ev = ExecutionEvent(
                id = "EVT-${UUID.randomUUID().toString().take(8)}",
                projectId = st.projectId,
                agentId = "project-manager",
                type = "approval",
                message = "User approved Project Specification (rev ${approvedSpec.revision})",
            )
            st.copy(spec = approvedSpec, decisions = st.decisions + dec, events = st.events + ev)
        }
        projectStore.syncMarkdownArtifacts(updated, backend)
        return updated
    }

    /**
     * Phase 2: Generates a dependency-aware task DAG from the approved ProjectSpec,
     * assigns specialized workers & relevant skills, validates for cycles, and persists.
     */
    fun generateDevelopmentPlan(): List<AutonomousTask> {
        val st = projectStore.load()
        if (!st.spec.approved) {
            throw ModelError("Approve the Project Specification before generating the development plan.")
        }
        val cfg = configStore.load()
        val managerCandidates = resolveManagerCandidates()
        val enabledAgents = cfg.agentTemplates.filter { it.enabled }
        if (enabledAgents.isEmpty()) throw ModelError("No enabled worker templates found. Enable at least one worker in Agent Library.")
        val enabledSkills = cfg.skills.filter { it.enabled }

        val planPrompt = buildString {
            appendLine("Create a complete, end-to-end, dependency-aware development plan (3 to 6 concrete tasks) covering project structure, core logic, UI/entry point, and validation/docs — do NOT stop at a single setup task.")
            appendLine("CRITICAL ANDROID ENVIRONMENT RULE: Workers run on an Android phone with ONLY built-in validators (check-syntax, validate-json, validate-xml, validate-yaml, check-files). NEVER create tasks requiring local ./gradlew, gradle, act, docker, or compiled .apk/.aab files in required_files. For APK builds, create a task to write/verify .github/workflows/build.yml instead.")
            appendLine()
            appendLine(st.spec.toMarkdown())
            appendLine("Available workers:")
            enabledAgents.forEach { a -> appendLine("- id=${a.id} name=${a.name} role=${a.role}: ${a.description}") }
            appendLine()
            appendLine("Available skills:")
            enabledSkills.forEach { s -> appendLine("- id=${s.id} name=${s.name} category=${s.category}: ${s.description}") }
            appendLine()
            appendLine("Respond with strict JSON: {\"tasks\": [{\"id\": \"T1\", \"title\": \"...\", \"description\": \"...\", \"expected_output\": \"...\", \"owner_agent_id\": \"tpl-developer\", \"priority\": 80, \"depends_on\": [], \"acceptance_criteria\": [\"...\"], \"required_files\": [\"...\"], \"allowed_paths\": [\"*\"], \"attached_skill_ids\": [\"skill-safe-edits\"], \"validation_command\": \"check-syntax\"}]}")
        }

        val (resp, _) = gateway.completeWithFailover(
            candidates = managerCandidates,
            request = LlmRequest(
                projectId = st.projectId,
                agentId = "project-manager",
                messages = listOf(
                    LlmMessage("system", "You are an autonomous AI Project Manager. Output strictly valid JSON with a 'tasks' array forming a DAG."),
                    LlmMessage("user", planPrompt),
                ),
                jsonMode = true,
            ),
        )

        val parsed = parseManagerJson(resp.content)
        val rawTasks = Json.list(parsed["tasks"])
        if (rawTasks.isEmpty()) throw ModelError("Project Manager plan returned no tasks.")

        val validAgentIds = enabledAgents.map { it.id }.toSet()
        val defaultDevId = enabledAgents.firstOrNull { it.role == "developer" }?.id ?: enabledAgents.first().id
        val validSkillIds = enabledSkills.map { it.id }.toSet()

        val createdTasks = rawTasks.mapIndexed { idx, raw ->
            val m = Json.obj(raw)
            val id = Json.str(m["id"]).ifEmpty { "T${idx + 1}" }
            val owner = Json.str(m["owner_agent_id"]).takeIf { it in validAgentIds } ?: defaultDevId
            val skills = Json.strs(m["attached_skill_ids"]).filter { it in validSkillIds }
            AutonomousTask(
                id = id,
                title = Json.str(m["title"]).ifEmpty { "Task $id" },
                description = Json.str(m["description"]).ifEmpty { Json.str(m["title"]) },
                expectedOutput = Json.str(m["expected_output"]),
                ownerAgentId = owner,
                status = WorkerTaskStatus.QUEUED,
                priority = Json.int(m["priority"]).takeIf { it > 0 } ?: (100 - idx * 5),
                dependsOn = Json.strs(m["depends_on"]),
                acceptanceCriteria = Json.strs(m["acceptance_criteria"]),
                requiredFiles = Json.strs(m["required_files"]),
                allowedPaths = Json.strs(m["allowed_paths"]).ifEmpty { listOf("*") },
                attachedSkillIds = skills,
                validationCommand = Json.str(m["validation_command"]).ifEmpty { "check-syntax" },
                maxRetries = st.autonomyPolicy.maxRetriesPerTask,
            )
        }

        val cycle = TaskScheduler.detectCycles(createdTasks)
        if (cycle.isNotEmpty()) {
            throw ModelError("Project Manager produced a dependency cycle involving: ${cycle.joinToString(", ")}")
        }

        val saved = projectStore.update { cur ->
            val nextUsage = resp.usageRecord?.let { cur.usage + it } ?: cur.usage
            val ev = ExecutionEvent(
                id = "EVT-${UUID.randomUUID().toString().take(8)}",
                projectId = cur.projectId,
                agentId = "project-manager",
                type = "progress",
                message = "Generated development plan with ${createdTasks.size} task(s)",
            )
            cur.copy(tasks = createdTasks, usage = nextUsage, events = cur.events + ev)
        }
        projectStore.syncMarkdownArtifacts(saved, backend)
        return createdTasks
    }

    /**
     * Phase 3: Autonomous Execution Loop.
     * Runs ready DAG waves in bounded parallelism, evaluates QualityGate evidence,
     * merges approved changes with conflict detection/backups, and retries failures
     * within policy limits & circuit breaker.
     */
    fun runAutonomousCycle(
        approvedActions: Set<PermissionAction> = emptySet(),
        cancelFlag: AtomicBoolean = AtomicBoolean(false),
        onEvent: ((ExecutionEvent) -> Unit)? = null,
    ): OrchestrationRunSummary {
        val completed = ArrayList<String>()
        val failed = ArrayList<String>()
        val waitingApprovals = ArrayList<ApprovalRequest>()
        val allMergedFiles = ArrayList<String>()

        // Recover any tasks left in RUNNING/STARTING from a prior process kill before starting
        val preState = projectStore.load()
        if (preState.tasks.any { it.status in setOf(WorkerTaskStatus.STARTING, WorkerTaskStatus.RUNNING, WorkerTaskStatus.PAUSING) }) {
            projectStore.recoverInterruptedTasks()
        }
        // Auto-resume any PAUSED tasks (so users never have to tap Resume/Retry one by one) and reset circuit breaker
        projectStore.update { cur ->
            val resumed = cur.tasks.map { t ->
                if (t.status == WorkerTaskStatus.PAUSED) t.copy(status = WorkerTaskStatus.QUEUED, updatedAt = State.nowUtc()) else t
            }
            cur.copy(tasks = resumed, consecutiveFailures = 0)
        }
        val cfg = configStore.load()
        val agentMap = cfg.agentTemplates.associateBy { it.id }

        var guardRounds = 0
        while (!cancelFlag.get() && guardRounds++ < 40) {
            val st = projectStore.load()
            val batch = TaskScheduler.selectNextBatch(st.tasks, agentMap, st.autonomyPolicy, st.consecutiveFailures)
            if (batch.isEmpty()) {
                // ERR-10: Before giving up on a blocked DAG, check if a FAILED prerequisite can be auto-repaired by PM
                val recoverableBlockers = ZeroTouchAutoResumeController.findRecoverableBlockingFailures(st.tasks)
                if (recoverableBlockers.isNotEmpty()) {
                    val blocker = recoverableBlockers.first()
                    val fTask = blocker.failedPrerequisite
                    val wsFiles = backend.listFiles(projectStore.filesDir)
                    val brief = PmReplanBrief(
                        projectId = st.projectId,
                        failedTask = fTask,
                        exactError = fTask.lastError.ifBlank { "Prerequisite task failed and blocked downstream Mission Map." },
                        failureCategory = fTask.failureCategory.ifBlank { FailureCategory.VALIDATION_FAILED.wire },
                        errorSignature = ErrorSignatureFingerprinter.fingerprint(fTask.lastError, fTask.failureCategory).fingerprint,
                        trajectorySummary = "Prerequisite ${fTask.id} is FAILED and blocking ${blocker.blockedDownstreamIds.size} downstream task(s).",
                        directDependents = st.tasks.filter { fTask.id in it.dependsOn && !it.status.isTerminal() }.map { it.id },
                        transitiveDependents = blocker.blockedDownstreamIds,
                        workspaceFiles = wsFiles,
                        supervisorDiagnosis = "Zero-Touch Auto-Resume detected blocked Mission Map caused by failed prerequisite ${fTask.id}.",
                        extractedContext = ErrorContextDiffExtractor.extract(fTask.lastError),
                    )
                    coordinateSupervisorReplanWithPm(
                        brief = brief,
                        cfg = cfg,
                        onEvent = onEvent,
                    )
                    continue
                }

                val blockedMap = TaskScheduler.findBlockedByDependencies(st.tasks)
                if (blockedMap.isNotEmpty()) {
                    val blockEvents = blockedMap.map { (tid, reason) ->
                        ExecutionEvent(
                            id = "EVT-${UUID.randomUUID().toString().take(8)}",
                            projectId = st.projectId,
                            taskId = tid,
                            agentId = "project-manager",
                            type = "blocked",
                            message = "$tid paused: $reason",
                        ).also { onEvent?.invoke(it) }
                    }
                    projectStore.update { cur ->
                        val nextTasks = cur.tasks.map { t ->
                            val reason = blockedMap[t.id]
                            if (reason != null) t.copy(status = WorkerTaskStatus.PAUSED, lastError = "Blocked: $reason", updatedAt = State.nowUtc()) else t
                        }
                        cur.copy(tasks = nextTasks, events = cur.events + blockEvents)
                    }
                }
                break
            }

            // ERR-03: Pre-Dispatch Task Feasibility Preflight Validator
            val wsFilesForPreflight = backend.listFiles(projectStore.filesDir)
            var preflightTriggeredReplan = false
            val preHealedBatchIds = LinkedHashMap<String, AutonomousTask>()
            for (candidate in batch) {
                val preflight = TaskFeasibilityPreflightValidator.validateAndPreHeal(
                    task = candidate,
                    allTasks = st.tasks,
                    workspaceFiles = wsFilesForPreflight,
                    agents = agentMap,
                )
                if (preflight.requiresPmReplan && ZeroTouchAutoResumeController.canPmReplan(candidate)) {
                    val preflightErr = preflight.issues.joinToString("; ") { it.detail }
                    val brief = PmReplanBrief(
                        projectId = st.projectId,
                        failedTask = candidate,
                        exactError = preflightErr,
                        failureCategory = FailureCategory.MISSING_DELIVERABLE.wire,
                        errorSignature = ErrorSignatureFingerprinter.fingerprint(preflightErr, "preflight").fingerprint,
                        trajectorySummary = "Pre-dispatch feasibility check rejected impossible task before burning worker tokens.",
                        directDependents = st.tasks.filter { candidate.id in it.dependsOn && !it.status.isTerminal() }.map { it.id },
                        transitiveDependents = TaskScheduler.findTransitiveDependents(st.tasks, candidate.id),
                        workspaceFiles = wsFilesForPreflight,
                        supervisorDiagnosis = "Preflight Validator intercepted impossible task ${candidate.id}: $preflightErr",
                        extractedContext = ErrorContextDiffExtractor.extract(preflightErr),
                    )
                    coordinateSupervisorReplanWithPm(brief = brief, cfg = cfg, onEvent = onEvent)
                    preflightTriggeredReplan = true
                    break
                } else if (preflight.autoFixed) {
                    preHealedBatchIds[candidate.id] = preflight.task
                }
            }
            if (preflightTriggeredReplan) continue
            if (preHealedBatchIds.isNotEmpty()) {
                projectStore.update { cur ->
                    cur.copy(tasks = cur.tasks.map { t -> preHealedBatchIds[t.id] ?: t })
                }
            }

            // Mark selected tasks as RUNNING with fresh attempt IDs
            val startedTasks = ArrayList<AutonomousTask>()
            val stRunning = projectStore.update { cur ->
                val updated = cur.tasks.map { t ->
                    if (batch.any { it.id == t.id }) {
                        val att = "ATT-${UUID.randomUUID().toString().take(8)}"
                        val started = t.copy(
                            status = WorkerTaskStatus.RUNNING,
                            attemptId = att,
                            attemptCount = t.attemptCount + 1,
                            branchName = "aiwb/task-${t.id.lowercase(Locale.US)}",
                            startedAt = State.nowUtc(),
                            updatedAt = State.nowUtc(),
                        )
                        startedTasks.add(started)
                        started
                    } else t
                }
                cur.copy(tasks = updated)
            }

            // Record PM -> Worker task delegation in Agent Observability Graph
            observabilityStore?.let { obs ->
                for (t in startedTasks) {
                    val aName = agentMap[t.ownerAgentId]?.name ?: t.ownerAgentId
                    runCatching {
                        obs.record(AgentMessage(
                            missionId = stRunning.projectId,
                            taskId = t.id,
                            senderAgentId = "Project Manager",
                            receiverAgentId = aName,
                            senderRole = "manager",
                            messageType = AgentMessageType.TASK_ASSIGNMENT,
                            payload = "Assigned ${t.id} (${t.title}) — attempt #${t.attemptCount}",
                        ))
                    }
                }
            }

            // Execute batch with bounded parallelism
            val pool = Executors.newFixedThreadPool(startedTasks.size.coerceIn(1, stRunning.autonomyPolicy.maxParallelWorkers))
            val results = try {
                val futures = startedTasks.map { task ->
                    pool.submit(Callable {
                        val agent = agentMap[task.ownerAgentId]?.takeIf { it.enabled }
                            ?: cfg.agentTemplates.firstOrNull { it.enabled && it.role == "developer" }
                            ?: cfg.agentTemplates.firstOrNull { it.enabled }
                            ?: throw ModelError("No enabled worker template available for task '${task.id}'. Enable a worker in Agent Library.")
                        val candidates = resolveWorkerCandidates(agent)
                        val routeChoice = LiveCostRoutingCoordinator.selectCandidate(
                            config = cfg,
                            task = task,
                            agentRole = agent.role,
                            candidates = candidates,
                            currentProjectCostUsd = stRunning.totalCostUsd(),
                        )
                        val escalation = ModelTierEscalator.selectForAttempt(
                            attemptCount = task.attemptCount,
                            currentCandidate = routeChoice.provider to routeChoice.profile,
                            allCandidates = candidates,
                        )
                        val provider = escalation.selectedCandidate?.first ?: routeChoice.provider
                        val profile = escalation.selectedCandidate?.second ?: routeChoice.profile
                        val advGate = LiveAdversarialReviewGate.evaluateForTask(
                            config = cfg,
                            task = task,
                            authorModelId = profile.modelId,
                        )
                        val recalled = crossProjectMemoryStore?.recallLessonsFor("${task.title} ${task.description} ${task.lastError}", limit = 3).orEmpty()
                        val extraBlocks = mutableListOf<String>()
                        if (task.extraInstructions.isNotBlank()) extraBlocks.add(task.extraInstructions)
                        if (recalled.isNotEmpty()) {
                            val lessonBlock = recalled.joinToString("\n") { "- [Past Lesson: ${it.errorPattern}] ${it.provenFix}" }
                            extraBlocks.add("CROSS-PROJECT MEMORY:\n$lessonBlock")
                        }
                        if (advGate.triggered) {
                            extraBlocks.add("ADVERSARIAL REVIEW GATE ACTIVE: ${advGate.summary} Verify edge cases, security, and error paths explicitly.")
                        }
                        val enrichedTask = if (extraBlocks.isNotEmpty()) {
                            task.copy(extraInstructions = extraBlocks.joinToString("\n\n"))
                        } else task
                        workerRuntime.executeTask(
                            state = stRunning,
                            task = enrichedTask,
                            agent = agent,
                            provider = provider,
                            profile = profile,
                            allSkills = cfg.skills,
                            fallbackCandidates = candidates,
                            economyMode = cfg.economyMode,
                            approvedActions = approvedActions,
                            cancelFlag = cancelFlag,
                            onEvent = onEvent,
                        )
                    })
                }
                futures.map { it.get() }
            } finally {
                pool.shutdownNow()
            }

            // Process results deterministically (revision-checked, conflict-checked, backed up)
            for (res in results) {
                val latestState = projectStore.load()
                val currentTask = latestState.tasks.firstOrNull { it.id == res.taskId }
                if (currentTask == null || !TaskScheduler.isAttemptCurrent(currentTask, res.attemptId, res.expectedRevision)) {
                    gitManager.cleanupWorkspace(res.workspace)
                    continue
                }

                when (res.status) {
                    WorkerTaskStatus.UNDER_REVIEW -> {
                        val merge = gitManager.mergeWorkspace(
                            ws = res.workspace,
                            commitMessage = "${currentTask.id}: ${currentTask.title}",
                            branch = latestState.activeBranch,
                        )
                        gitManager.cleanupWorkspace(res.workspace)
                        if (merge.ok) {
                            completed.add(currentTask.id)
                            allMergedFiles.addAll(merge.mergedFiles)
                            runCatching {
                                observabilityStore?.record(AgentMessage(
                                    missionId = latestState.projectId,
                                    taskId = currentTask.id,
                                    senderAgentId = agentMap[currentTask.ownerAgentId]?.name ?: currentTask.ownerAgentId,
                                    receiverAgentId = "Quality Gate",
                                    senderRole = "worker",
                                    messageType = AgentMessageType.APPROVAL,
                                    payload = "Accepted ${currentTask.id} (${merge.mergedFiles.size} file(s) merged)",
                                ))
                            }
                            projectStore.update { cur ->
                                val nextTasks = cur.tasks.map { t ->
                                    if (t.id == currentTask.id) {
                                        t.copy(
                                            status = WorkerTaskStatus.ACCEPTED,
                                            changedFiles = merge.mergedFiles,
                                            validationSummary = res.qualityReport?.summary ?: "Passed",
                                            workerNotes = res.workerNotes,
                                            lastError = "",
                                            failureCategory = "",
                                            finishedAt = State.nowUtc(),
                                            updatedAt = State.nowUtc(),
                                        )
                                    } else t
                                }
                                val nextCommits = merge.commit?.let { cur.commits + it } ?: cur.commits
                                cur.copy(
                                    tasks = nextTasks,
                                    commits = nextCommits,
                                    events = cur.events + res.events, usage = cur.usage + res.usageRecords,
                                    consecutiveFailures = 0,
                                )
                            }
                        } else {
                            failed.add(currentTask.id)
                            projectStore.update { cur ->
                                val nextTasks = cur.tasks.map { t ->
                                    if (t.id == currentTask.id) {
                                        t.copy(
                                            status = WorkerTaskStatus.FAILED,
                                            lastError = merge.message,
                                            failureCategory = FailureCategory.CONFLICT.wire,
                                            updatedAt = State.nowUtc(),
                                        )
                                    } else t
                                }
                                cur.copy(
                                    tasks = nextTasks,
                                    events = cur.events + res.events, usage = cur.usage + res.usageRecords,
                                    consecutiveFailures = cur.consecutiveFailures + 1,
                                )
                            }
                        }
                    }

                    WorkerTaskStatus.WAITING_INPUT -> {
                        gitManager.cleanupWorkspace(res.workspace)
                        res.pendingApproval?.let { waitingApprovals.add(it) }
                        projectStore.update { cur ->
                            val nextTasks = cur.tasks.map { t ->
                                if (t.id == currentTask.id) t.copy(status = WorkerTaskStatus.WAITING_INPUT, updatedAt = State.nowUtc()) else t
                            }
                            val nextApprovals = res.pendingApproval?.let { cur.approvals + it } ?: cur.approvals
                            cur.copy(tasks = nextTasks, approvals = nextApprovals, events = cur.events + res.events, usage = cur.usage + res.usageRecords)
                        }
                    }

                    WorkerTaskStatus.CANCELLED -> {
                        gitManager.cleanupWorkspace(res.workspace)
                        projectStore.update { cur ->
                            val nextTasks = cur.tasks.map { t ->
                                if (t.id == currentTask.id) t.copy(status = WorkerTaskStatus.CANCELLED, lastError = res.error, updatedAt = State.nowUtc()) else t
                            }
                            cur.copy(tasks = nextTasks, events = cur.events + res.events, usage = cur.usage + res.usageRecords)
                        }
                    }

                    else -> {
                        antiPatternRegistry.recordFromFailure(currentTask, res.error)
                        val intervention = ExecutionSupervisor.diagnoseAndIntervene(
                            task = currentTask,
                            res = res,
                            state = latestState,
                            agents = agentMap,
                            workspaceDir = res.workspace.rootDir,
                        )
                        val workerName = agentMap[currentTask.ownerAgentId]?.name ?: currentTask.ownerAgentId
                        if (intervention.action in setOf(SupervisorAction.ACCEPT_AFTER_HEAL, SupervisorAction.SELF_HEAL_AND_RETRY, SupervisorAction.REASSIGN_AND_RETRY)) {
                            runCatching {
                                crossProjectMemoryStore?.recordLesson(
                                    EngineeringLesson(
                                        stack = CiWorkflowGenerator.detectStack(backend.listFiles(projectStore.filesDir)).label,
                                        errorPattern = res.error.take(120).ifBlank { res.failureCategory.wire },
                                        rootCause = intervention.diagnosis.take(200),
                                        provenFix = intervention.resolution.take(240),
                                        sourceProjectId = latestState.projectId,
                                    ),
                                )
                            }
                        }
                        val supEvent = ExecutionEvent(
                            id = "EVT-${UUID.randomUUID().toString().take(8)}",
                            projectId = latestState.projectId,
                            taskId = currentTask.id,
                            agentId = "execution-supervisor",
                            type = "supervisor",
                            message = "[Supervisor · ${intervention.action.label}] ${intervention.resolution}",
                        )
                        onEvent?.invoke(supEvent)

                        // Record Supervisor -> Worker & Supervisor -> PM observability links
                        runCatching {
                            observabilityStore?.record(AgentMessage(
                                missionId = latestState.projectId,
                                taskId = currentTask.id,
                                senderAgentId = ExecutionSupervisor.AGENT_NAME,
                                receiverAgentId = workerName,
                                senderRole = "supervisor",
                                messageType = when (intervention.action) {
                                    SupervisorAction.ACCEPT_AFTER_HEAL -> AgentMessageType.APPROVAL
                                    SupervisorAction.ESCALATE_TO_HUMAN -> AgentMessageType.ESCALATION
                                    else -> AgentMessageType.HANDOFF
                                },
                                payload = "${intervention.diagnosis} -> ${intervention.resolution}",
                            ))
                            if (intervention.pmNotification.isNotBlank()) {
                                observabilityStore?.record(AgentMessage(
                                    missionId = latestState.projectId,
                                    taskId = currentTask.id,
                                    senderAgentId = ExecutionSupervisor.AGENT_NAME,
                                    receiverAgentId = "Project Manager",
                                    senderRole = "supervisor",
                                    messageType = AgentMessageType.TASK_UPDATE,
                                    payload = intervention.pmNotification,
                                ))
                            }
                        }

                        if (intervention.shouldAcceptWorkspace) {
                            val merge = gitManager.mergeWorkspace(
                                ws = res.workspace,
                                commitMessage = "${currentTask.id}: ${currentTask.title} (supervisor-healed)",
                                branch = latestState.activeBranch,
                            )
                            gitManager.cleanupWorkspace(res.workspace)
                            if (merge.ok) {
                                completed.add(currentTask.id)
                                allMergedFiles.addAll(merge.mergedFiles)
                                projectStore.update { cur ->
                                    val nextTasks = cur.tasks.map { task ->
                                        if (task.id == currentTask.id) {
                                            intervention.updatedTask.copy(
                                                status = WorkerTaskStatus.ACCEPTED,
                                                changedFiles = merge.mergedFiles,
                                                workerNotes = res.workerNotes,
                                                finishedAt = State.nowUtc(),
                                                updatedAt = State.nowUtc(),
                                            )
                                        } else task
                                    }
                                    val nextCommits = merge.commit?.let { cur.commits + it } ?: cur.commits
                                    val nextChats = if (intervention.pmNotification.isNotBlank()) {
                                        cur.conversations + ChatMessage(
                                            id = "MSG-${UUID.randomUUID().toString().take(8)}",
                                            role = "manager",
                                            content = intervention.pmNotification,
                                            timestamp = State.nowUtc(),
                                        )
                                    } else cur.conversations
                                    cur.copy(
                                        tasks = nextTasks,
                                        commits = nextCommits,
                                        conversations = nextChats,
                                        events = cur.events + res.events + supEvent,
                                        usage = cur.usage + res.usageRecords,
                                        consecutiveFailures = 0,
                                    )
                                }
                            } else {
                                failed.add(currentTask.id)
                                projectStore.update { cur ->
                                    val nextTasks = cur.tasks.map { task ->
                                        if (task.id == currentTask.id) {
                                            task.copy(
                                                status = WorkerTaskStatus.FAILED,
                                                lastError = merge.message,
                                                failureCategory = FailureCategory.CONFLICT.wire,
                                                updatedAt = State.nowUtc(),
                                            )
                                        } else task
                                    }
                                    cur.copy(
                                        tasks = nextTasks,
                                        events = cur.events + res.events + supEvent,
                                        usage = cur.usage + res.usageRecords,
                                        consecutiveFailures = cur.consecutiveFailures + 1,
                                    )
                                }
                            }
                        } else if (intervention.action == SupervisorAction.COORDINATE_WITH_PM && intervention.pmReplanBrief != null) {
                            gitManager.cleanupWorkspace(res.workspace)
                            projectStore.update { cur ->
                                val nextTasks = cur.tasks.map { task ->
                                    if (task.id == currentTask.id) intervention.updatedTask else task
                                }
                                cur.copy(
                                    tasks = nextTasks,
                                    events = cur.events + res.events + supEvent,
                                    usage = cur.usage + res.usageRecords,
                                )
                            }
                            coordinateSupervisorReplanWithPm(
                                brief = intervention.pmReplanBrief,
                                cfg = cfg,
                                onEvent = onEvent,
                            )
                        } else {
                            gitManager.cleanupWorkspace(res.workspace)
                            val isEscalated = intervention.action == SupervisorAction.ESCALATE_TO_HUMAN
                            val isTransient = intervention.action == SupervisorAction.BACKOFF_AND_RETRY
                            val nextFailures = if (isTransient) latestState.consecutiveFailures else if (isEscalated) latestState.consecutiveFailures + 1 else latestState.consecutiveFailures
                            if (isEscalated) {
                                failed.add(currentTask.id)
                                runCatching {
                                    assistanceStore?.enqueue(
                                        HumanAssistanceRequest(
                                            projectId = latestState.projectId,
                                            missionId = currentTask.id,
                                            category = AssistanceCategory.OTHER,
                                            title = "Supervisor Escalation: ${currentTask.id} (${currentTask.title})",
                                            description = intervention.humanEscalationReason.ifBlank { intervention.diagnosis },
                                            preparedInstructions = "Review the blocker in Diagnostic Log, adjust API/task instructions if needed, then resume.",
                                        ),
                                    )
                                }
                            }
                            projectStore.update { cur ->
                                val nextTasks = cur.tasks.map { task ->
                                    if (task.id == currentTask.id) intervention.updatedTask else task
                                }
                                val nextChats = if (intervention.pmNotification.isNotBlank()) {
                                    cur.conversations + ChatMessage(
                                        id = "MSG-${UUID.randomUUID().toString().take(8)}",
                                        role = "manager",
                                        content = intervention.pmNotification,
                                        timestamp = State.nowUtc(),
                                    )
                                } else cur.conversations
                                cur.copy(
                                    tasks = nextTasks,
                                    conversations = nextChats,
                                    events = cur.events + res.events + supEvent,
                                    usage = cur.usage + res.usageRecords,
                                    consecutiveFailures = nextFailures,
                                )
                            }
                            if (intervention.backoffMs > 0L && !cancelFlag.get()) {
                                var slept = 0L
                                while (slept < intervention.backoffMs && !cancelFlag.get()) {
                                    val step = minOf(250L, intervention.backoffMs - slept)
                                    runCatching { Thread.sleep(step) }
                                    slept += step
                                }
                            }
                        }
                    }
                }
            }
        }

        val report = buildString {
            appendLine("Autonomous cycle finished.")
            appendLine("- Accepted tasks: ${completed.size} (${completed.joinToString(", ").ifEmpty { "none" }})")
            appendLine("- Failed tasks: ${failed.size} (${failed.joinToString(", ").ifEmpty { "none" }})")
            appendLine("- Pending approvals: ${waitingApprovals.size}")
            appendLine("- Merged files: ${allMergedFiles.distinct().size}")
        }
        val finalState = if (completed.isNotEmpty() || failed.isNotEmpty()) {
            val chatSummary = buildString {
                if (completed.isNotEmpty()) {
                    appendLine("Completed ${completed.size} task(s): ${completed.joinToString(", ")}.")
                    if (allMergedFiles.isNotEmpty()) {
                        appendLine("Files created/updated (${allMergedFiles.distinct().size}): ${allMergedFiles.distinct().take(10).joinToString(", ")}.")
                    }
                    append("Next: inspect the files, export a ZIP, or tap 'Plan Next Phase' if more features remain.")
                } else {
                    append("Cycle stopped with ${failed.size} failed task(s). Check AI Team for error details and retry or adjust instructions.")
                }
            }
            projectStore.update { cur ->
                cur.copy(
                    conversations = cur.conversations + ChatMessage(
                        id = "MSG-${UUID.randomUUID().toString().take(8)}",
                        role = "manager",
                        content = chatSummary,
                        timestamp = State.nowUtc(),
                    ),
                )
            }
        } else projectStore.load()
        projectStore.syncMarkdownArtifacts(finalState, backend)
        return OrchestrationRunSummary(completed, failed, waitingApprovals, allMergedFiles.distinct(), report)
    }

    /**
     * Live Supervisor -> Project Manager Mission Map Repair (ERR-06 .. ERR-10, ERR-20).
     *
     * Invokes the PM LLM with the exact failure reason, error history, workspace snapshot,
     * and downstream dependent tasks, applies the surgical Mission Map patch (REPLACE_TASK,
     * SPLIT_AND_REPLACE, or SKIP_AND_REWIRE), rewires all downstream DAG dependencies,
     * unblocks paused tasks, and falls back deterministically if the PM LLM is unavailable.
     */
    fun coordinateSupervisorReplanWithPm(
        brief: PmReplanBrief,
        cfg: GlobalAutonomyConfig = configStore.load(),
        onEvent: ((ExecutionEvent) -> Unit)? = null,
    ): MissionPatchApplyResult {
        val st = projectStore.load()
        val enabledAgents = cfg.agentTemplates.filter { it.enabled }
        val enabledSkills = cfg.skills.filter { it.enabled }
        val existingIds = st.tasks.map { it.id }.toSet()
        val nextTaskNum = st.tasks.size + 1
        val maxRetries = st.autonomyPolicy.maxRetriesPerTask

        var pmUsage: UsageRecord? = null
        val pmPatch: MissionMapPatch? = runCatching {
            val managerCandidates = resolveManagerCandidates()
            val prompt = brief.renderPrompt(
                specMarkdown = st.spec.toMarkdown(),
                enabledAgents = enabledAgents,
                antiPatterns = antiPatternRegistry.topConstraints(5),
                nextTaskNumber = nextTaskNum,
            )
            val (resp, _) = gateway.completeWithFailover(
                candidates = managerCandidates,
                request = LlmRequest(
                    projectId = st.projectId,
                    agentId = "project-manager",
                    messages = listOf(
                        LlmMessage(
                            "system",
                            "You are the autonomous AI Project Manager repairing a failed Mission Map task reported by the Execution Supervisor. Return STRICT valid JSON only with operation, rationale, and replacement_tasks.",
                        ),
                        LlmMessage("user", prompt),
                    ),
                    jsonMode = true,
                ),
            )
            pmUsage = resp.usageRecord
            val parsed = parseManagerJson(resp.content)
            MissionMapPatchEngine.parsePmPatch(
                parsed = parsed,
                failedTask = brief.failedTask,
                existingIds = existingIds,
                enabledAgents = enabledAgents,
                enabledSkills = enabledSkills,
                nextTaskNum = nextTaskNum,
                maxRetries = maxRetries,
            )
        }.getOrNull()

        val resolvedPatch = pmPatch ?: DeterministicMissionFallbackRepairer.buildFallbackPatch(
            failedTask = brief.failedTask,
            error = brief.exactError,
            workspaceFiles = brief.workspaceFiles,
            nextTaskNum = nextTaskNum,
            maxRetries = maxRetries,
        )

        val applyResult = MissionMapPatchEngine.applyPatch(
            tasks = st.tasks,
            failedTaskId = brief.failedTask.id,
            patch = resolvedPatch,
        )

        val timelineNarrative = ExplainableHealingTimeline.formatNarrative(
            taskId = brief.failedTask.id,
            taskTitle = brief.failedTask.title,
            error = brief.exactError,
            supervisorDiagnosis = brief.supervisorDiagnosis,
            patchSummary = applyResult.summary,
            resumed = true,
        )

        val replanEvent = ExecutionEvent(
            id = "EVT-${UUID.randomUUID().toString().take(8)}",
            projectId = st.projectId,
            taskId = brief.failedTask.id,
            agentId = "project-manager",
            type = "pm_replan",
            message = "[PM Auto-Replan] ${applyResult.summary}",
        )
        onEvent?.invoke(replanEvent)

        runCatching {
            observabilityStore?.record(
                AgentMessage(
                    missionId = st.projectId,
                    taskId = brief.failedTask.id,
                    senderAgentId = "Project Manager",
                    receiverAgentId = ExecutionSupervisor.AGENT_NAME,
                    senderRole = "manager",
                    messageType = AgentMessageType.TASK_UPDATE,
                    payload = applyResult.summary,
                ),
            )
        }

        val updatedState = projectStore.update { cur ->
            val nextUsage = pmUsage?.let { cur.usage + it } ?: cur.usage
            cur.copy(
                tasks = applyResult.updatedTasks,
                consecutiveFailures = 0,
                usage = nextUsage,
                events = cur.events + replanEvent,
                conversations = cur.conversations + ChatMessage(
                    id = "MSG-${UUID.randomUUID().toString().take(8)}",
                    role = "manager",
                    content = timelineNarrative,
                    timestamp = State.nowUtc(),
                ),
            )
        }
        projectStore.syncMarkdownArtifacts(updatedState, backend)
        return applyResult
    }

    /** Plans the next wave of tasks based on the approved spec, existing completed tasks, and current workspace files. */
    fun planNextPhase(focusNote: String = ""): List<AutonomousTask> {
        val st = projectStore.load()
        if (!st.spec.approved) throw ModelError("Approve the Project Specification first.")
        val cfg = configStore.load()
        val managerCandidates = resolveManagerCandidates()
        val enabledAgents = cfg.agentTemplates.filter { it.enabled }
        if (enabledAgents.isEmpty()) throw ModelError("No enabled worker templates found. Enable at least one worker in Agent Library.")
        val enabledSkills = cfg.skills.filter { it.enabled }
        val existingFiles = backend.listFiles(projectStore.filesDir)
        val existingIds = st.tasks.map { it.id }.toSet()
        val nextNum = st.tasks.size + 1

        val prompt = buildString {
            appendLine("Plan the NEXT phase of concrete tasks to finish remaining features of this approved project.")
            appendLine("CRITICAL ANDROID ENVIRONMENT RULE: Workers run on an Android phone with ONLY built-in validators (check-syntax, validate-json, validate-xml, validate-yaml, check-files). NEVER create tasks requiring local ./gradlew, gradle, act, docker, or compiled .apk/.aab files in required_files. For APK builds, create a task to write/verify .github/workflows/build.yml instead.")
            appendLine("Start task IDs at T$nextNum. Do NOT repeat already completed tasks.")
            val learnedConstraints = antiPatternRegistry.topConstraints(5)
            if (learnedConstraints.isNotEmpty()) {
                appendLine("LEARNED FAILURE ANTI-PATTERNS (DO NOT REPEAT):")
                learnedConstraints.forEach { appendLine("- $it") }
            }
            if (focusNote.isNotBlank()) appendLine("User focus request: $focusNote")
            appendLine()
            appendLine(st.spec.toMarkdown())
            appendLine("Already completed tasks:")
            st.tasks.forEach { t -> appendLine("- ${t.id} (${t.status.wire}): ${t.title}") }
            appendLine()
            appendLine("Current workspace files (${existingFiles.size}): ${existingFiles.take(30).joinToString(", ")}")
            appendLine()
            appendLine("Available workers:")
            enabledAgents.forEach { a -> appendLine("- id=${a.id} name=${a.name} role=${a.role}") }
            appendLine()
            appendLine("Respond with strict JSON: {\"tasks\": [{\"id\": \"T$nextNum\", \"title\": \"...\", \"description\": \"...\", \"expected_output\": \"...\", \"owner_agent_id\": \"tpl-developer\", \"priority\": 80, \"depends_on\": [], \"acceptance_criteria\": [\"...\"], \"required_files\": [\"...\"], \"allowed_paths\": [\"*\"], \"attached_skill_ids\": [\"skill-safe-edits\"], \"validation_command\": \"check-syntax\"}]}")
        }

        val (resp, _) = gateway.completeWithFailover(
            candidates = managerCandidates,
            request = LlmRequest(
                projectId = st.projectId,
                agentId = "project-manager",
                messages = listOf(
                    LlmMessage("system", "You are an autonomous AI Project Manager. Output strictly valid JSON with a 'tasks' array for the next development phase."),
                    LlmMessage("user", prompt),
                ),
                jsonMode = true,
            ),
        )
        val parsed = parseManagerJson(resp.content)
        val rawTasks = Json.list(parsed["tasks"])
        if (rawTasks.isEmpty()) throw ModelError("Project Manager returned no next-phase tasks.")

        val validAgentIds = enabledAgents.map { it.id }.toSet()
        val defaultDevId = enabledAgents.firstOrNull { it.role == "developer" }?.id ?: enabledAgents.first().id
        val validSkillIds = enabledSkills.map { it.id }.toSet()

        val newTasks = rawTasks.mapIndexed { idx, raw ->
            val m = Json.obj(raw)
            var id = Json.str(m["id"]).ifEmpty { "T${nextNum + idx}" }
            if (id in existingIds) id = "T${nextNum + idx}"
            val owner = Json.str(m["owner_agent_id"]).takeIf { it in validAgentIds } ?: defaultDevId
            val skills = Json.strs(m["attached_skill_ids"]).filter { it in validSkillIds }
            AutonomousTask(
                id = id,
                title = Json.str(m["title"]).ifEmpty { "Task $id" },
                description = Json.str(m["description"]).ifEmpty { Json.str(m["title"]) },
                expectedOutput = Json.str(m["expected_output"]),
                ownerAgentId = owner,
                status = WorkerTaskStatus.QUEUED,
                priority = Json.int(m["priority"]).takeIf { it > 0 } ?: (90 - idx * 5),
                dependsOn = Json.strs(m["depends_on"]),
                acceptanceCriteria = Json.strs(m["acceptance_criteria"]),
                requiredFiles = Json.strs(m["required_files"]),
                allowedPaths = Json.strs(m["allowed_paths"]).ifEmpty { listOf("*") },
                attachedSkillIds = skills,
                validationCommand = Json.str(m["validation_command"]).ifEmpty { "check-syntax" },
                maxRetries = st.autonomyPolicy.maxRetriesPerTask,
            )
        }

        val combined = st.tasks + newTasks
        val cycle = TaskScheduler.detectCycles(combined)
        if (cycle.isNotEmpty()) throw ModelError("Next-phase plan contains a dependency cycle: ${cycle.joinToString(", ")}")

        val saved = projectStore.update { cur ->
            val nextUsage = resp.usageRecord?.let { cur.usage + it } ?: cur.usage
            val ev = ExecutionEvent(
                id = "EVT-${UUID.randomUUID().toString().take(8)}",
                projectId = cur.projectId,
                agentId = "project-manager",
                type = "progress",
                message = "Planned next phase with ${newTasks.size} new task(s)",
            )
            cur.copy(tasks = combined, usage = nextUsage, events = cur.events + ev)
        }
        projectStore.syncMarkdownArtifacts(saved, backend)
        return newTasks
    }

    /** Manual control actions from the AI Team monitoring screen. */
    fun pauseTask(taskId: String) = updateTask(taskId) { it.copy(status = WorkerTaskStatus.PAUSED, revision = it.revision + 1) }
    fun resumeTask(taskId: String) = updateTask(taskId) { it.copy(status = WorkerTaskStatus.QUEUED, attemptCount = 0, lastError = "", failureCategory = "", errorHistory = emptyList(), pmReplanCount = 0, revision = it.revision + 1) }

    fun retryFailedTasks(): ProjectAutonomousState = projectStore.update { st ->
        st.copy(
            consecutiveFailures = 0,
            tasks = st.tasks.map { t ->
                if (t.status == WorkerTaskStatus.FAILED || t.status == WorkerTaskStatus.PAUSED || (t.status == WorkerTaskStatus.QUEUED && t.lastError.isNotBlank())) {
                    t.copy(status = WorkerTaskStatus.QUEUED, attemptCount = 0, lastError = "", failureCategory = "", errorHistory = emptyList(), pmReplanCount = 0, revision = t.revision + 1, updatedAt = State.nowUtc())
                } else t
            },
        )
    }
    fun cancelTask(taskId: String) = updateTask(taskId) { it.copy(status = WorkerTaskStatus.CANCELLED, revision = it.revision + 1) }
    fun reassignTask(taskId: String, newAgentId: String) = updateTask(taskId) {
        it.copy(ownerAgentId = newAgentId, status = WorkerTaskStatus.QUEUED, revision = it.revision + 1)
    }
    fun addTaskInstruction(taskId: String, instruction: String) = updateTask(taskId) {
        it.copy(extraInstructions = (it.extraInstructions + "\n" + instruction.trim()).trim(), revision = it.revision + 1)
    }

    fun resolveApproval(approvalId: String, approved: Boolean): ProjectAutonomousState = projectStore.update { st ->
        val target = st.approvals.firstOrNull { it.id == approvalId }
        val nextApprovals = st.approvals.map { a ->
            if (a.id == approvalId) a.copy(status = if (approved) ApprovalStatus.APPROVED else ApprovalStatus.DENIED, resolvedAt = State.nowUtc())
            else a
        }
        val nextTasks = st.tasks.map { t ->
            if (target != null && t.id == target.taskId && t.status == WorkerTaskStatus.WAITING_INPUT) {
                t.copy(status = if (approved) WorkerTaskStatus.QUEUED else WorkerTaskStatus.CANCELLED, revision = t.revision + 1)
            } else t
        }
        st.copy(approvals = nextApprovals, tasks = nextTasks)
    }

    private fun updateTask(taskId: String, transform: (AutonomousTask) -> AutonomousTask): ProjectAutonomousState =
        projectStore.update { st ->
            st.copy(tasks = st.tasks.map { if (it.id == taskId) transform(it).copy(updatedAt = State.nowUtc()) else it })
        }

    private fun parseManagerJson(raw: String): Obj {
        val cleaned = raw.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        return try {
            Json.parseObj(cleaned)
        } catch (_: Exception) {
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) {
                try { Json.parseObj(cleaned.substring(start, end + 1)) } catch (_: Exception) { linkedMapOf("reply" to raw) }
            } else {
                linkedMapOf("reply" to raw)
            }
        }
    }

    companion object {
        private val MANAGER_CHAT_SYSTEM_PROMPT = """
            You are the AI Project Manager inside AI Workbench (an autonomous local-first Android development platform).
            Your job is to understand the user's software project deeply before code is written:
            - If requirements are ambiguous or missing key constraints, ask 2-4 focused, practical clarification questions (never an endless questionnaire).
            - Do NOT ask questions whose answers are already known.
            - Progressively build a structured specification with goals, functional requirements, technical/environment constraints, proposed architecture, acceptance criteria, assumptions, and remaining uncertainties.
            - Once you have enough clarity, set "spec_ready_for_approval": true and present a concise summary so the user can approve it.
            STRICT HONESTY & LIVE-STATE RULES (NEVER VIOLATE):
            - ALWAYS check the LIVE PROJECT SNAPSHOT injected into the system context for exact task counts (e.g. 17/18 accepted), exact remaining tasks, workspace files, GitHub repository URL, and GitHub Actions runs. Never guess or reuse stale task counts from older messages.
            - NEVER claim you started or completed a local Gradle/APK build, tested UI on a device, or pushed to GitHub unless it is explicitly shown in the LIVE PROJECT SNAPSHOT.
            - Remember that AI Workbench runs on an Android phone and CANNOT compile APKs locally. If the user asks to build an APK, honestly explain that APK builds run remotely via GitHub Actions (direct them to tap 'GitHub' / 'GitHub & Remote Execution' to push code and dispatch a workflow), and provide the exact repository URL if bound.
            Always respond with a single JSON object:
            {
              "reply": "Clear conversational message to the user",
              "clarification_questions": ["optional focused questions"],
              "spec_ready_for_approval": false,
              "spec": {
                "title": "...",
                "summary": "...",
                "goals": ["..."],
                "functional_requirements": ["..."],
                "technical_constraints": ["..."],
                "environment_constraints": ["..."],
                "architecture_overview": "...",
                "acceptance_criteria": ["..."],
                "assumptions": ["..."],
                "uncertainties": ["..."]
              }
            }
        """.trimIndent()
    }
}
