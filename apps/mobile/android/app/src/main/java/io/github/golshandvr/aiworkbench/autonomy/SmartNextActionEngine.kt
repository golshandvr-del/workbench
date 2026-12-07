package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import java.io.File

/**
 * Unified Automatic Project Readiness Check & Smart Next Action Engine (v4.7.0).
 *
 * Shared single source of truth across:
 * - Home dashboard ([MainActivity])
 * - Project Workspace guidance banner ([ProjectWorkspaceActivity])
 * - Project Manager pre-execution validation ([ProjectManagerEngine])
 * - Project Health Audit ([ProjectHealthAudit])
 *
 * Guarantees that Home, Workspace, and Error Recovery never give contradictory advice.
 */
data class ReadinessReport(
    val ready: Boolean,
    val blockers: List<UserFacingProblem> = emptyList(),
    val warnings: List<UserFacingProblem> = emptyList(),
    val checkedItems: List<String> = emptyList(),
)

data class NextActionRecommendation(
    val badgeText: String,
    val tone: String, // ok | active | warn | err | muted
    val title: String,
    val summary: String,
    val primaryAction: RecoveryAction,
    val secondaryActions: List<RecoveryAction> = emptyList(),
    val activeProblem: UserFacingProblem? = null,
    val readiness: ReadinessReport? = null,
)

object ProjectReadinessCheck {

    fun evaluate(
        state: ProjectAutonomousState,
        config: GlobalAutonomyConfig,
        filesDir: File?,
        hasApiKey: (providerId: String) -> Boolean = { true },
        nowMs: Long = System.currentTimeMillis(),
    ): ReadinessReport {
        val blockers = ArrayList<UserFacingProblem>()
        val warnings = ArrayList<UserFacingProblem>()
        val checked = ArrayList<String>()

        val enabledProviders = config.providers.filter { it.enabled }
        val enabledProfiles = config.modelProfiles.filter { it.enabled && enabledProviders.any { p -> p.id == it.providerId } }
        val enabledWorkers = config.agentTemplates.filter { it.enabled }

        // 1. Provider & Model presence
        if (enabledProviders.isEmpty() || enabledProfiles.isEmpty()) {
            blockers.add(
                UserFacingProblem(
                    code = "READY_NO_API_MODEL",
                    category = ProblemCategory.CONFIGURATION,
                    severity = ProblemSeverity.BLOCKING_ERROR,
                    title = "Connect an AI provider and model",
                    explanation = "Add at least one API provider and model profile. One model automatically powers both the Project Manager and all Workers.",
                    attemptedAction = "Verify AI provider readiness",
                    blockerReason = "No enabled provider/model pair configured.",
                    primaryAction = RecoveryAction(RecoveryActionId.OPEN_PROVIDER_SETTINGS, "Configure API & Model", "Add a provider from 1-tap presets."),
                    projectId = state.projectId,
                ),
            )
        } else {
            checked.add("OK: ${enabledProviders.size} provider(s) and ${enabledProfiles.size} model profile(s) enabled")
            // 2. Keystore API key presence (skip local Ollama endpoints that don't require keys)
            val keyedProviders = enabledProviders.filter { p ->
                hasApiKey(p.id) || p.baseUrl.contains("127.0.0.1") || p.baseUrl.contains("localhost") || p.baseUrl.contains("192.168.") || p.baseUrl.contains("10.0.")
            }
            if (keyedProviders.isEmpty()) {
                blockers.add(
                    UserFacingProblem(
                        code = "READY_MISSING_API_KEY",
                        category = ProblemCategory.API_PROVIDER,
                        severity = ProblemSeverity.BLOCKING_ERROR,
                        title = "API key is missing",
                        explanation = "Your configured provider does not have an API key saved in Android Keystore.",
                        attemptedAction = "Verify API credentials",
                        blockerReason = "No API key stored for any enabled cloud provider.",
                        primaryAction = RecoveryAction(RecoveryActionId.OPEN_PROVIDER_SETTINGS, "Add API Key", "Open API Settings and save your provider key."),
                        projectId = state.projectId,
                    ),
                )
            } else {
                checked.add("OK: API credentials available for ${keyedProviders.size} provider(s)")
            }

            // 3. Cooldown / Quota availability
            val healthyProviders = enabledProviders.filterNot { it.quota.isInCooldown(nowMs) }
            if (healthyProviders.isEmpty()) {
                val soonest = enabledProviders.minOfOrNull { it.quota.effectiveResetMs() } ?: 0L
                val countdown = if (soonest > nowMs) QuotaParser.formatCountdown(soonest, nowMs) else "unknown"
                blockers.add(
                    UserFacingProblem(
                        code = "READY_ALL_PROVIDERS_COOLDOWN",
                        category = ProblemCategory.QUOTA_AND_BILLING,
                        severity = ProblemSeverity.BLOCKING_ERROR,
                        title = "All configured API providers are rate-limited",
                        explanation = "Every enabled provider hit its rate or quota limit (earliest reset: $countdown). Add a free backup API so Auto-Failover can continue immediately.",
                        attemptedAction = "Select a healthy AI provider",
                        blockerReason = "0 healthy providers available right now.",
                        primaryAction = RecoveryAction(RecoveryActionId.OPEN_PROVIDER_SETTINGS, "Add Backup API / Check Quota", "Add Groq, Gemini, or another backup API."),
                        alternativeActions = listOf(RecoveryAction(RecoveryActionId.CLEAR_COOLDOWN, "Clear Cooldown & Retry", "Force retry if you believe the quota has reset.")),
                        projectId = state.projectId,
                    ),
                )
            } else {
                checked.add("OK: ${healthyProviders.size}/${enabledProviders.size} provider(s) healthy")
            }
        }

        // 4. Worker availability
        if (enabledWorkers.isEmpty()) {
            blockers.add(
                UserFacingProblem(
                    code = "READY_NO_WORKERS",
                    category = ProblemCategory.AGENT_AND_AUTOMATION,
                    severity = ProblemSeverity.BLOCKING_ERROR,
                    title = "No AI workers are enabled",
                    explanation = "At least one worker template (such as Developer) must be enabled to execute project tasks.",
                    attemptedAction = "Check available workers",
                    blockerReason = "All agent templates are disabled.",
                    primaryAction = RecoveryAction(RecoveryActionId.OPEN_AGENTS_LIBRARY, "Enable a Worker", "Open Agent & Skill Library and enable Developer."),
                    projectId = state.projectId,
                ),
            )
        } else {
            checked.add("OK: ${enabledWorkers.size} worker template(s) enabled")
        }

        // 5. Task DAG cycle check
        if (state.tasks.isNotEmpty()) {
            val cycle = TaskScheduler.detectCycles(state.tasks)
            if (cycle.isNotEmpty()) {
                blockers.add(
                    UserFacingProblem(
                        code = "READY_DAG_CYCLE",
                        category = ProblemCategory.AGENT_AND_AUTOMATION,
                        severity = ProblemSeverity.BLOCKING_ERROR,
                        title = "Task dependencies contain a loop",
                        explanation = "Tasks ${cycle.joinToString(", ")} depend on each other and cannot start.",
                        attemptedAction = "Validate task dependency graph",
                        blockerReason = "Circular dependency detected.",
                        primaryAction = RecoveryAction(RecoveryActionId.GENERATE_PLAN, "Regenerate Clean Plan", "Ask the Project Manager to rebuild the task graph."),
                        projectId = state.projectId,
                    ),
                )
            } else {
                checked.add("OK: task graph is acyclic (${state.tasks.size} task(s))")
            }
        }

        // 6. Budget check
        if (state.autonomyPolicy.maxBudgetUsd > 0.0 && state.totalCostUsd() >= state.autonomyPolicy.maxBudgetUsd) {
            warnings.add(
                UserFacingProblem(
                    code = "READY_BUDGET_REACHED",
                    category = ProblemCategory.QUOTA_AND_BILLING,
                    severity = ProblemSeverity.WARNING,
                    title = "Estimated project budget limit reached",
                    explanation = "Estimated spend (\$${String.format(Locale.US, "%.3f", state.totalCostUsd())}) reached your limit (\$${String.format(Locale.US, "%.2f", state.autonomyPolicy.maxBudgetUsd)}). Workers may pause for approval.",
                    attemptedAction = "Check project budget",
                    blockerReason = "Budget ceiling reached.",
                    primaryAction = RecoveryAction(RecoveryActionId.OPEN_PROVIDER_SETTINGS, "Adjust Budget Limit", "Update Automation Limits in Settings."),
                    projectId = state.projectId,
                ),
            )
        }

        // 7. Workspace directory & free storage check
        if (filesDir != null) {
            val usableMb = filesDir.usableSpace / (1024L * 1024L)
            if (filesDir.exists() && usableMb in 1..49) {
                warnings.add(
                    UserFacingProblem(
                        code = "READY_LOW_STORAGE",
                        category = ProblemCategory.DEVICE_AND_LIFECYCLE,
                        severity = ProblemSeverity.WARNING,
                        title = "Device storage is running low (${usableMb}MB free)",
                        explanation = "Low storage can cause file writes, local Git snapshots, or ZIP exports to fail.",
                        attemptedAction = "Check device storage",
                        blockerReason = "Less than 50MB available.",
                        primaryAction = RecoveryAction(RecoveryActionId.OPEN_FILES_TAB, "Manage Project Files", "Export or clean up unused files."),
                        projectId = state.projectId,
                    ),
                )
            }
        }

        return ReadinessReport(
            ready = blockers.isEmpty(),
            blockers = blockers,
            warnings = warnings,
            checkedItems = checked,
        )
    }
}

object SmartNextActionEngine {

    fun evaluate(
        projectId: String?,
        state: ProjectAutonomousState?,
        config: GlobalAutonomyConfig,
        isRunning: Boolean = false,
        liveStatus: String = "",
        lastRuntimeProblem: UserFacingProblem? = null,
        fileCount: Int = 0,
        filesDir: File? = null,
        hasApiKey: (providerId: String) -> Boolean = { true },
        nowMs: Long = System.currentTimeMillis(),
    ): NextActionRecommendation {
        // 0. No project created yet
        if (projectId == null || state == null) {
            val hasModel = config.providers.any { it.enabled } && config.modelProfiles.any { it.enabled }
            return if (!hasModel) {
                NextActionRecommendation(
                    badgeText = "SETUP · CONNECT AI",
                    tone = "warn",
                    title = "Connect your first AI provider",
                    summary = "Add 1 API provider and model in Settings, or create a project first. One model powers both the Project Manager and all Workers.",
                    primaryAction = RecoveryAction(RecoveryActionId.OPEN_PROVIDER_SETTINGS, "Configure API & Model"),
                    secondaryActions = listOf(RecoveryAction(RecoveryActionId.CREATE_PROJECT, "Create Project")),
                )
            } else {
                NextActionRecommendation(
                    badgeText = "READY · START PROJECT",
                    tone = "active",
                    title = "Create your first autonomous project",
                    summary = "Your AI model is ready. Start a project from a starter blueprint or from scratch.",
                    primaryAction = RecoveryAction(RecoveryActionId.CREATE_PROJECT, "New Autonomous Project"),
                )
            }
        }

        val readiness = ProjectReadinessCheck.evaluate(state, config, filesDir, hasApiKey, nowMs)

        // 1. Live active run takes top visibility
        if (isRunning) {
            val msg = liveStatus.ifBlank { "Autonomous workers are building your project…" }
            return NextActionRecommendation(
                badgeText = "BUILDING LIVE",
                tone = "active",
                title = "Autonomous workers are running",
                summary = msg,
                primaryAction = RecoveryAction(RecoveryActionId.STOP_EXECUTION, "Stop Execution", requiresConfirmation = false),
                secondaryActions = listOf(RecoveryAction(RecoveryActionId.OPEN_TEAM_TAB, "Watch AI Team")),
                readiness = readiness,
            )
        }

        // 2. Interrupted tasks after process restart (active status while service is NOT running)
        val interrupted = state.tasks.filter {
            it.status in setOf(WorkerTaskStatus.STARTING, WorkerTaskStatus.RUNNING, WorkerTaskStatus.PAUSING)
        }
        if (interrupted.isNotEmpty()) {
            val prob = UserFacingProblem(
                code = "LIFECYCLE_INTERRUPTED",
                category = ProblemCategory.DEVICE_AND_LIFECYCLE,
                severity = ProblemSeverity.WARNING,
                title = "${interrupted.size} task(s) were interrupted when the app restarted",
                explanation = "Android closed the background process mid-run. Your previously merged files are safe, and these tasks can be safely resumed.",
                attemptedAction = "Resume autonomous run",
                blockerReason = "App process stopped while tasks were active.",
                likelyCause = "Android battery optimization, low memory, or manual app close.",
                retryable = true,
                primaryAction = RecoveryAction(RecoveryActionId.RESUME_INTERRUPTED_TASKS, "Recover & Resume Tasks"),
                projectId = projectId,
            )
            return NextActionRecommendation(
                badgeText = "INTERRUPTED · ${interrupted.size} TASK(S)",
                tone = "warn",
                title = prob.title,
                summary = prob.explanation,
                primaryAction = prob.primaryAction,
                activeProblem = prob,
                readiness = readiness,
            )
        }

        // 3. Blocking readiness issue (missing provider/model/key, all providers in cooldown, no workers)
        val firstBlocker = readiness.blockers.firstOrNull()
        if (firstBlocker != null) {
            return NextActionRecommendation(
                badgeText = "${firstBlocker.severity.label} · ${firstBlocker.code}",
                tone = firstBlocker.severity.badgeTone,
                title = firstBlocker.title,
                summary = firstBlocker.explanation,
                primaryAction = firstBlocker.primaryAction,
                secondaryActions = firstBlocker.alternativeActions,
                activeProblem = firstBlocker,
                readiness = readiness,
            )
        }

        // 4. Pending user approvals
        val pendingApprovals = state.approvals.count { it.status == ApprovalStatus.PENDING }
        if (pendingApprovals > 0) {
            return NextActionRecommendation(
                badgeText = "APPROVAL REQUIRED · $pendingApprovals",
                tone = "warn",
                title = "A worker paused for your permission",
                summary = "Review $pendingApprovals pending approval request(s) in AI Team so the worker can proceed safely.",
                primaryAction = RecoveryAction(RecoveryActionId.REVIEW_APPROVALS, "Review Pending Approvals"),
                readiness = readiness,
            )
        }

        // 5. Recent foreground runtime failure or failed tasks
        if (lastRuntimeProblem != null) {
            return NextActionRecommendation(
                badgeText = "${lastRuntimeProblem.severity.label} · LAST RUN",
                tone = lastRuntimeProblem.severity.badgeTone,
                title = lastRuntimeProblem.title,
                summary = lastRuntimeProblem.explanation,
                primaryAction = lastRuntimeProblem.primaryAction,
                secondaryActions = lastRuntimeProblem.alternativeActions,
                activeProblem = lastRuntimeProblem,
                readiness = readiness,
            )
        }

        val failedTasks = state.tasks.filter {
            it.status == WorkerTaskStatus.FAILED || (it.lastError.isNotBlank() && !it.status.isTerminal())
        }
        if (failedTasks.isNotEmpty()) {
            val prob = ProblemClassifier.fromTaskFailure(failedTasks.first(), projectId)
            val healthyProviders = config.providers.filter { p ->
                p.enabled && !p.quota.isInCooldown(nowMs) &&
                    config.modelProfiles.any { m -> m.enabled && m.providerId == p.id }
            }
            val retryAction = RecoveryAction(
                id = RecoveryActionId.RETRY_FAILED_TASKS,
                label = if (healthyProviders.isNotEmpty()) "Retry Failed & Continue (${healthyProviders.first().name})" else "Retry Failed & Continue Building",
                description = "Reset failed tasks and resume building with your healthy API provider.",
            )
            val primary = if (healthyProviders.isNotEmpty() && prob.primaryAction.id == RecoveryActionId.OPEN_PROVIDER_SETTINGS) {
                retryAction
            } else {
                prob.primaryAction
            }
            val secondary = buildList {
                if (primary.id != prob.primaryAction.id) add(prob.primaryAction)
                if (primary.id != RecoveryActionId.RETRY_FAILED_TASKS && prob.alternativeActions.none { it.id == RecoveryActionId.RETRY_FAILED_TASKS }) {
                    add(retryAction)
                }
                for (a in prob.alternativeActions) {
                    if (a.id != primary.id && none { it.id == a.id }) add(a)
                }
            }
            val summaryText = if (healthyProviders.isNotEmpty() && prob.primaryAction.id == RecoveryActionId.OPEN_PROVIDER_SETTINGS) {
                "${prob.explanation} Healthy API '${healthyProviders.first().name}' is ready — tap below to resume."
            } else {
                prob.explanation
            }
            return NextActionRecommendation(
                badgeText = "NEEDS ATTENTION · ${failedTasks.size} TASK(S)",
                tone = "err",
                title = prob.title,
                summary = summaryText,
                primaryAction = primary,
                secondaryActions = secondary,
                activeProblem = prob,
                readiness = readiness,
            )
        }

        // 6. Spec missing -> PM Chat
        if (state.spec.summary.isBlank()) {
            return NextActionRecommendation(
                badgeText = "DEFINE PROJECT",
                tone = "active",
                title = "Describe what you want to build",
                summary = "Chat with the Project Manager. It will ask short clarifying questions and draft your structured specification.",
                primaryAction = RecoveryAction(RecoveryActionId.OPEN_PM_CHAT, "Open PM Chat"),
                readiness = readiness,
            )
        }

        // 7. Spec draft ready -> Approve
        if (!state.spec.approved) {
            return NextActionRecommendation(
                badgeText = "APPROVE SPECIFICATION",
                tone = "warn",
                title = "Your specification draft is ready",
                summary = "Review the specification or approve it so the Project Manager can create a full build plan.",
                primaryAction = RecoveryAction(RecoveryActionId.APPROVE_SPEC, "Approve Specification"),
                secondaryActions = listOf(RecoveryAction(RecoveryActionId.OPEN_PM_CHAT, "Refine in PM Chat")),
                readiness = readiness,
            )
        }

        // 8. Approved spec, no tasks -> Generate Plan
        if (state.tasks.isEmpty()) {
            return NextActionRecommendation(
                badgeText = "CREATE BUILD PLAN",
                tone = "active",
                title = "Generate your development plan",
                summary = "Specification approved. Generate a dependency-aware task plan for your AI team.",
                primaryAction = RecoveryAction(RecoveryActionId.GENERATE_PLAN, "Generate Full Build Plan"),
                readiness = readiness,
            )
        }

        // 9. Open tasks ready -> Run Autonomous Workers
        val openTasks = state.tasks.count { !it.status.isTerminal() }
        if (openTasks > 0) {
            return NextActionRecommendation(
                badgeText = "READY TO BUILD · $openTasks OPEN",
                tone = "active",
                title = "$openTasks task(s) ready to build",
                summary = "All readiness checks passed. Start your autonomous workers to implement and validate your project.",
                primaryAction = RecoveryAction(RecoveryActionId.RUN_WORKERS, "Run Autonomous Workers"),
                secondaryActions = listOf(RecoveryAction(RecoveryActionId.OPEN_TEAM_TAB, "Inspect AI Team")),
                readiness = readiness,
            )
        }

        // 10. All planned tasks complete -> Verify, Plan Next Phase, or Export
        val acceptedCount = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        return NextActionRecommendation(
            badgeText = "PHASE COMPLETE · $acceptedCount DONE · $fileCount FILES",
            tone = "ok",
            title = "All planned tasks passed the quality gate",
            summary = "Run a Project Health Audit, continue building the next phase, inspect your code, or export a ZIP.",
            primaryAction = RecoveryAction(RecoveryActionId.PLAN_NEXT_PHASE, "Plan Next Phase (Continue Building)"),
            secondaryActions = listOf(
                RecoveryAction(RecoveryActionId.RUN_HEALTH_AUDIT, "Run Project Health Audit"),
                RecoveryAction(RecoveryActionId.EXPORT_ZIP, "Export Project as ZIP"),
                RecoveryAction(RecoveryActionId.OPEN_FILES_TAB, "Browse Project Files ($fileCount)"),
            ),
            readiness = readiness,
        )
    }
}
