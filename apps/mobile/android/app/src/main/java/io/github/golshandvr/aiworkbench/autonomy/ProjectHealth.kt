package io.github.golshandvr.aiworkbench.autonomy

import java.io.File

/**
 * Starter project blueprints & actionable local Project Health Audit (v4.7.0).
 *
 * Separates verified failures, warnings, recommendations, and unknown conditions —
 * never claiming a project is healthy when no checks were actually executed.
 */
data class StarterBlueprint(
    val id: String,
    val title: String,
    val description: String,
    val projectInstructions: String,
    val samplePrompt: String,
)

enum class HealthFindingCategory(val label: String) {
    VERIFIED_FAILURE("Verified Failure"),
    WARNING("Warning"),
    RECOMMENDATION("Recommendation"),
    UNKNOWN("Unknown / Not Verified"),
}

data class HealthFinding(
    val id: String,
    val title: String,
    val category: HealthFindingCategory,
    val severity: ProblemSeverity,
    val affectedComponents: List<String> = emptyList(),
    val explanation: String,
    val evidence: String = "",
    val likelyCause: String = "",
    val recommendedSolution: String,
    val safeAutoRepair: Boolean = false,
    val requiresApproval: Boolean = false,
    val recoveryAction: RecoveryAction? = null,
)

data class ProjectHealthReport(
    val score: Int, // 0..100 (informational summary; never >0 if no checks passed)
    val grade: String, // HEALTHY | GOOD | NEEDS_ATTENTION | NOT_VERIFIED
    val fileCount: Int,
    val totalLines: Int,
    val syntaxOk: Boolean,
    val jsonOk: Boolean,
    val xmlOk: Boolean,
    val specApproved: Boolean,
    val acceptedTasks: Int,
    val totalTasks: Int,
    val commitCount: Int,
    val findings: List<String>,
    val structuredFindings: List<HealthFinding> = emptyList(),
    val checksExecuted: Int = 0,
) {
    val verifiedFailures: List<HealthFinding> get() = structuredFindings.filter { it.category == HealthFindingCategory.VERIFIED_FAILURE }
    val warnings: List<HealthFinding> get() = structuredFindings.filter { it.category == HealthFindingCategory.WARNING }
    val recommendations: List<HealthFinding> get() = structuredFindings.filter { it.category == HealthFindingCategory.RECOMMENDATION }
    val unknownConditions: List<HealthFinding> get() = structuredFindings.filter { it.category == HealthFindingCategory.UNKNOWN }

    fun toMarkdown(): String = buildString {
        appendLine("# Project Health: $grade ($score%)")
        appendLine()
        appendLine("## Verified Summary")
        appendLine("- Checks executed: $checksExecuted")
        appendLine("- Workspace files: $fileCount ($totalLines lines)")
        appendLine("- Specification: ${if (specApproved) "Approved" else "Not approved yet"}")
        appendLine("- Tasks accepted: $acceptedTasks / $totalTasks")
        appendLine("- Local snapshots: $commitCount")
        appendLine()
        appendLine("## Automated Checks")
        if (fileCount == 0) {
            appendLine("- Syntax / JSON / XML checks: NOT RUN (no workspace files yet)")
        } else {
            appendLine("- Syntax check: ${if (syntaxOk) "PASSED" else "FAILED"}")
            appendLine("- JSON validation: ${if (jsonOk) "PASSED" else "FAILED"}")
            appendLine("- XML validation: ${if (xmlOk) "PASSED" else "FAILED"}")
        }
        fun renderGroup(header: String, items: List<HealthFinding>) {
            if (items.isEmpty()) return
            appendLine()
            appendLine("## $header (${items.size})")
            for (f in items) {
                appendLine("- ${f.title}: ${f.explanation}")
                if (f.evidence.isNotBlank()) appendLine("  Evidence: ${f.evidence}")
                appendLine("  Fix: ${f.recommendedSolution}")
            }
        }
        renderGroup("Verified Failures", verifiedFailures)
        renderGroup("Warnings", warnings)
        renderGroup("Unknown Conditions", unknownConditions)
        renderGroup("Recommendations", recommendations)
    }
}

object ProjectBlueprints {
    val ALL: List<StarterBlueprint> = listOf(
        StarterBlueprint(
            id = "android-kotlin",
            title = "Android Kotlin App",
            description = "Modern Kotlin + Material/clean architecture targeting Android.",
            projectInstructions = "Target Android (Kotlin). Keep UI modular, follow clean separation of state and views, and include unit tests.",
            samplePrompt = "Build a clean, offline-first Android app in Kotlin with intuitive UI and unit tests.",
        ),
        StarterBlueprint(
            id = "python-cli",
            title = "Python CLI / Automation Tool",
            description = "Clean Python 3 command-line utility with modular packages and tests.",
            projectInstructions = "Use Python 3 standard library where possible, type hints, clean CLI argument parsing, and unittest coverage.",
            samplePrompt = "Build a modular Python 3 CLI tool with clean error handling and automated tests.",
        ),
        StarterBlueprint(
            id = "web-app",
            title = "Web App (HTML / CSS / JS)",
            description = "Responsive, modern single-page web application with zero build bloat.",
            projectInstructions = "Build responsive, accessible HTML5/CSS3/ES6 JavaScript with clean state management and dark/light aesthetics.",
            samplePrompt = "Build a sleek responsive web application with modern UI and local storage persistence.",
        ),
        StarterBlueprint(
            id = "rest-api",
            title = "Backend REST API Service",
            description = "Structured API service with JSON schemas, validation, and tests.",
            projectInstructions = "Design clean REST endpoints, strict input validation, structured error responses, and integration tests.",
            samplePrompt = "Build a clean REST API service with JSON schema validation and automated endpoint tests.",
        ),
        StarterBlueprint(
            id = "blank",
            title = "Blank Custom Project",
            description = "Start completely from scratch with no preset constraints.",
            projectInstructions = "",
            samplePrompt = "",
        ),
    )
}

object ProjectHealthAudit {
    fun analyze(
        state: ProjectAutonomousState,
        filesDir: File,
        backend: ExecutionBackend,
        config: GlobalAutonomyConfig? = null,
    ): ProjectHealthReport {
        val files = backend.listFiles(filesDir)
        var totalLines = 0
        for (rel in files) {
            val txt = runCatching { backend.readFile(filesDir, rel) }.getOrDefault("")
            if (txt.isNotEmpty()) totalLines += txt.lines().size
        }

        val structured = ArrayList<HealthFinding>()
        var checksExecuted = 0

        val syntaxRes = if (files.isNotEmpty()) {
            checksExecuted++
            backend.runCommand(filesDir, "check-syntax")
        } else {
            CommandResult("check-syntax", 0, "", "")
        }
        val jsonRes = if (files.isNotEmpty()) {
            checksExecuted++
            backend.runCommand(filesDir, "validate-json")
        } else {
            CommandResult("validate-json", 0, "", "")
        }
        val xmlRes = if (files.isNotEmpty()) {
            checksExecuted++
            backend.runCommand(filesDir, "validate-xml")
        } else {
            CommandResult("validate-xml", 0, "", "")
        }

        val accepted = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val total = state.tasks.size
        val failedTasks = state.tasks.filter { it.status == WorkerTaskStatus.FAILED }

        // 1. Unknown / unverified when no files exist yet
        if (files.isEmpty()) {
            structured.add(
                HealthFinding(
                    id = "H-NO-FILES",
                    title = "No workspace files generated yet",
                    category = HealthFindingCategory.UNKNOWN,
                    severity = ProblemSeverity.INFO,
                    explanation = "Syntax, JSON, and XML checks were skipped because the workspace has no files yet.",
                    evidence = "0 files in workspace",
                    likelyCause = "Project has not run autonomous build tasks yet.",
                    recommendedSolution = "Describe your project in PM Chat, approve the spec, and run your workers.",
                    recoveryAction = RecoveryAction(RecoveryActionId.OPEN_PM_CHAT, "Open PM Chat"),
                ),
            )
        } else {
            if (!syntaxRes.ok) {
                structured.add(
                    HealthFinding(
                        id = "H-SYNTAX",
                        title = "Source syntax errors detected",
                        category = HealthFindingCategory.VERIFIED_FAILURE,
                        severity = ProblemSeverity.BLOCKING_ERROR,
                        explanation = "One or more source files have unbalanced delimiters or syntax errors.",
                        evidence = syntaxRes.stderr.ifBlank { syntaxRes.stdout }.take(220),
                        likelyCause = "Incomplete edit or syntax mistake in generated code.",
                        recommendedSolution = "Inspect the affected file or ask the Project Manager to fix it.",
                        recoveryAction = RecoveryAction(RecoveryActionId.OPEN_FILES_TAB, "Inspect Files"),
                    ),
                )
            }
            if (!jsonRes.ok) {
                structured.add(
                    HealthFinding(
                        id = "H-JSON",
                        title = "Invalid JSON file(s) detected",
                        category = HealthFindingCategory.VERIFIED_FAILURE,
                        severity = ProblemSeverity.BLOCKING_ERROR,
                        explanation = "One or more .json files failed strict JSON parsing.",
                        evidence = jsonRes.stderr.ifBlank { jsonRes.stdout }.take(220),
                        likelyCause = "Trailing comma, missing quote, or truncated JSON write.",
                        recommendedSolution = "Open the JSON file in Files to repair or re-run the responsible task.",
                        recoveryAction = RecoveryAction(RecoveryActionId.OPEN_FILES_TAB, "Open Files to Repair JSON"),
                    ),
                )
            }
            if (!xmlRes.ok) {
                structured.add(
                    HealthFinding(
                        id = "H-XML",
                        title = "Invalid XML file(s) detected",
                        category = HealthFindingCategory.VERIFIED_FAILURE,
                        severity = ProblemSeverity.BLOCKING_ERROR,
                        explanation = "One or more .xml files failed XML well-formedness checks.",
                        evidence = xmlRes.stderr.ifBlank { xmlRes.stdout }.take(220),
                        likelyCause = "Unclosed XML tag or malformed attribute.",
                        recommendedSolution = "Open the XML file in Files to fix the markup.",
                        recoveryAction = RecoveryAction(RecoveryActionId.OPEN_FILES_TAB, "Open Files to Repair XML"),
                    ),
                )
            }
        }

        // 2. Failed tasks
        if (failedTasks.isNotEmpty()) {
            structured.add(
                HealthFinding(
                    id = "H-FAILED-TASKS",
                    title = "${failedTasks.size} task(s) failed validation or execution",
                    category = HealthFindingCategory.VERIFIED_FAILURE,
                    severity = ProblemSeverity.RECOVERABLE_ERROR,
                    affectedComponents = failedTasks.map { it.id },
                    explanation = "Failed tasks block downstream work until retried or adjusted.",
                    evidence = failedTasks.take(3).joinToString("; ") { "${it.id}: ${it.lastError.take(80)}" },
                    likelyCause = "Provider error, missing deliverable, or validation failure.",
                    recommendedSolution = "Retry failed tasks or inspect their error details in AI Team.",
                    safeAutoRepair = true,
                    recoveryAction = RecoveryAction(RecoveryActionId.RETRY_FAILED_TASKS, "Retry Failed Tasks"),
                ),
            )
        }

        // 3. Specification approval
        if (!state.spec.approved) {
            structured.add(
                HealthFinding(
                    id = "H-SPEC-UNAPPROVED",
                    title = "Project Specification not approved",
                    category = HealthFindingCategory.WARNING,
                    severity = ProblemSeverity.WARNING,
                    explanation = "Autonomous task planning requires an approved specification.",
                    evidence = if (state.spec.summary.isBlank()) "No spec draft yet" else "Draft rev ${state.spec.revision}",
                    likelyCause = "Requirements are still being finalized.",
                    recommendedSolution = if (state.spec.summary.isBlank()) "Describe your project in PM Chat." else "Review and approve the specification.",
                    recoveryAction = if (state.spec.summary.isBlank()) {
                        RecoveryAction(RecoveryActionId.OPEN_PM_CHAT, "Open PM Chat")
                    } else {
                        RecoveryAction(RecoveryActionId.APPROVE_SPEC, "Approve Specification")
                    },
                ),
            )
        }

        // 4. Open tasks remaining
        if (total > 0 && accepted < total && failedTasks.isEmpty()) {
            structured.add(
                HealthFinding(
                    id = "H-OPEN-TASKS",
                    title = "${total - accepted} planned task(s) still open",
                    category = HealthFindingCategory.RECOMMENDATION,
                    severity = ProblemSeverity.INFO,
                    explanation = "Planned tasks are queued and ready for your autonomous workers.",
                    evidence = "$accepted / $total accepted",
                    recommendedSolution = "Run Autonomous Workers to complete the remaining tasks.",
                    recoveryAction = RecoveryAction(RecoveryActionId.RUN_WORKERS, "Run Autonomous Workers"),
                ),
            )
        }

        // 5. Missing project instructions
        if (state.projectInstructions.isBlank()) {
            structured.add(
                HealthFinding(
                    id = "H-NO-INSTRUCTIONS",
                    title = "No project-specific coding instructions",
                    category = HealthFindingCategory.RECOMMENDATION,
                    severity = ProblemSeverity.INFO,
                    explanation = "Adding brief architecture/style instructions helps workers produce more consistent code.",
                    recommendedSolution = "Add starter project instructions automatically.",
                    safeAutoRepair = true,
                    recoveryAction = RecoveryAction(RecoveryActionId.CREATE_STARTER_INSTRUCTIONS, "Add Starter Instructions"),
                ),
            )
        }

        // 6. Local snapshot commit check
        if (files.isNotEmpty() && state.commits.isEmpty()) {
            structured.add(
                HealthFinding(
                    id = "H-NO-SNAPSHOT",
                    title = "No local Git snapshot saved yet",
                    category = HealthFindingCategory.RECOMMENDATION,
                    severity = ProblemSeverity.INFO,
                    explanation = "Saving a local snapshot lets you compare diffs and restore safely if a future change breaks something.",
                    recommendedSolution = "Create a local snapshot commit.",
                    safeAutoRepair = true,
                    recoveryAction = RecoveryAction(RecoveryActionId.CREATE_LOCAL_SNAPSHOT, "Save Local Snapshot"),
                ),
            )
        }

        // 7. Optional global provider/worker readiness check
        if (config != null) {
            checksExecuted++
            if (config.providers.none { it.enabled } || config.modelProfiles.none { it.enabled }) {
                structured.add(
                    HealthFinding(
                        id = "H-NO-PROVIDER",
                        title = "No active AI provider or model configured",
                        category = HealthFindingCategory.VERIFIED_FAILURE,
                        severity = ProblemSeverity.BLOCKING_ERROR,
                        explanation = "Cannot run AI tasks until an API provider and model profile are enabled.",
                        recommendedSolution = "Configure an API provider in Settings.",
                        recoveryAction = RecoveryAction(RecoveryActionId.OPEN_PROVIDER_SETTINGS, "Configure API & Model"),
                    ),
                )
            }
            if (config.agentTemplates.none { it.enabled }) {
                structured.add(
                    HealthFinding(
                        id = "H-NO-WORKER",
                        title = "No worker templates are enabled",
                        category = HealthFindingCategory.VERIFIED_FAILURE,
                        severity = ProblemSeverity.BLOCKING_ERROR,
                        explanation = "All worker agents are disabled.",
                        recommendedSolution = "Enable at least one worker in Agent & Skill Library.",
                        recoveryAction = RecoveryAction(RecoveryActionId.OPEN_AGENTS_LIBRARY, "Open Agent Library"),
                    ),
                )
            }
        }

        var score = 0
        if (state.spec.approved) score += 20
        if (files.isNotEmpty()) {
            score += 20
            if (syntaxRes.ok) score += 25
            if (jsonRes.ok) score += 10
            if (xmlRes.ok) score += 10
        }
        if (total > 0 && accepted == total) score += 10
        if (state.commits.isNotEmpty()) score += 5

        val hasFailure = structured.any { it.category == HealthFindingCategory.VERIFIED_FAILURE }
        val grade = when {
            files.isEmpty() && !hasFailure -> "NOT_VERIFIED"
            hasFailure -> "NEEDS_ATTENTION"
            score >= 85 -> "HEALTHY"
            score >= 60 -> "GOOD"
            else -> "NEEDS_ATTENTION"
        }

        return ProjectHealthReport(
            score = score.coerceIn(0, 100),
            grade = grade,
            fileCount = files.size,
            totalLines = totalLines,
            syntaxOk = files.isNotEmpty() && syntaxRes.ok,
            jsonOk = files.isNotEmpty() && jsonRes.ok,
            xmlOk = files.isNotEmpty() && xmlRes.ok,
            specApproved = state.spec.approved,
            acceptedTasks = accepted,
            totalTasks = total,
            commitCount = state.commits.size,
            findings = structured.map { "${it.title}: ${it.recommendedSolution}" },
            structuredFindings = structured,
            checksExecuted = checksExecuted,
        )
    }
}
