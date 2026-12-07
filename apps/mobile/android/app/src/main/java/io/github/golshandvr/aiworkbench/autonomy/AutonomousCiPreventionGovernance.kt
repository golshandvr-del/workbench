package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

/**
 * Autonomous CI Prevention & Governance (CICD-16 .. CICD-20)
 *
 * Deprecated GitHub Action auto-upgrader, duplicate workflow storm guard, CI failure
 * anti-pattern memory, pre-dispatch 6-point readiness checklist, and explainable CI timeline.
 */

// ---------------------------------------------------------------------------
// CICD-16: Deprecated GitHub Action Auto-Upgrader
// ---------------------------------------------------------------------------
data class ActionUpgradeResult(
    val updatedYaml: String,
    val upgradedCount: Int,
    val changes: List<String>,
)

object DeprecatedGitHubActionUpgrader {
    private val UPGRADE_MAP = listOf(
        "actions/upload-artifact@v1" to "actions/upload-artifact@v4",
        "actions/upload-artifact@v2" to "actions/upload-artifact@v4",
        "actions/upload-artifact@v3" to "actions/upload-artifact@v4",
        "actions/download-artifact@v1" to "actions/download-artifact@v4",
        "actions/download-artifact@v2" to "actions/download-artifact@v4",
        "actions/download-artifact@v3" to "actions/download-artifact@v4",
        "actions/checkout@v2" to "actions/checkout@v4",
        "actions/checkout@v3" to "actions/checkout@v4",
        "actions/setup-java@v2" to "actions/setup-java@v4",
        "actions/setup-java@v3" to "actions/setup-java@v4",
    )

    fun upgrade(yaml: String): ActionUpgradeResult {
        var current = yaml
        val changes = ArrayList<String>()
        for ((oldRef, newRef) in UPGRADE_MAP) {
            if (current.contains(oldRef)) {
                current = current.replace(oldRef, newRef)
                changes.add("$oldRef -> $newRef")
            }
        }
        return ActionUpgradeResult(current, changes.size, changes)
    }
}

// ---------------------------------------------------------------------------
// CICD-17: GitHub Actions Quota & Concurrency Guard
// ---------------------------------------------------------------------------
data class DuplicateRunGuardResult(
    val allowNewDispatch: Boolean,
    val existingActiveRun: RemoteExecutionRun?,
    val reason: String,
)

object CiConcurrencyStormGuard {
    fun check(
        existingRuns: List<RemoteExecutionRun>,
        workflowFile: String,
        targetRef: String,
    ): DuplicateRunGuardResult {
        val active = existingRuns.firstOrNull { r ->
            !r.state.isTerminal() &&
                r.request.workflowFile.equals(workflowFile, ignoreCase = true) &&
                r.request.ref.equals(targetRef, ignoreCase = true)
        }
        return if (active != null) {
            DuplicateRunGuardResult(
                allowNewDispatch = false,
                existingActiveRun = active,
                reason = "Workflow '$workflowFile' is already ${active.state.wire} on '$targetRef' (run #${active.remoteRunId}); attach/poll instead of duplicating.",
            )
        } else {
            DuplicateRunGuardResult(true, null, "No conflicting active workflow run on '$targetRef'.")
        }
    }
}

// ---------------------------------------------------------------------------
// CICD-18: CI Failure Anti-Pattern Memory Injector
// ---------------------------------------------------------------------------
class CiAntiPatternMemory {
    private val learned = LinkedHashMap<String, Int>()

    @Synchronized
    fun recordCiFailure(rawError: String) {
        val diag = GitHubErrorForensicClassifier.classify(rawError)
        val key = "${diag.kind.wire}: ${diag.recommendedFix}"
        learned[key] = (learned[key] ?: 0) + 1
    }

    @Synchronized
    fun activePreventionRules(limit: Int = 5): List<String> =
        learned.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { "[Prevented ${it.value}x] ${it.key}" }
}

// ---------------------------------------------------------------------------
// CICD-19: Pre-Dispatch Dry-Run Readiness Checklist
// ---------------------------------------------------------------------------
data class CiReadinessCheck(
    val label: String,
    val passed: Boolean,
    val detail: String,
)

data class CiReadinessChecklist(
    val allPassed: Boolean,
    val checks: List<CiReadinessCheck>,
)

object PreDispatchReadinessChecklist {
    fun evaluate(
        hasToken: Boolean,
        binding: GitHubRepositoryBinding,
        workflowYaml: String?,
        workspaceFiles: List<String>,
    ): CiReadinessChecklist {
        val checks = ArrayList<CiReadinessCheck>()
        checks.add(CiReadinessCheck("GitHub Token", hasToken, if (hasToken) "Token configured." else "Missing GitHub PAT."))
        checks.add(CiReadinessCheck("Repository Binding", binding.isBound, if (binding.isBound) "Bound to ${binding.fullName}." else "Repository not bound."))
        val hasWf = !workflowYaml.isNullOrBlank()
        checks.add(CiReadinessCheck("Workflow YAML", hasWf, if (hasWf) "Workflow file ready." else "Will auto-synthesize build.yml."))
        val hasDispatch = workflowYaml?.contains("workflow_dispatch") == true
        checks.add(CiReadinessCheck("workflow_dispatch Trigger", hasDispatch, if (hasDispatch) "Manual dispatch enabled." else "Will auto-inject workflow_dispatch."))
        val lint = if (hasWf) WorkflowYamlPreflightLinter.lint(workflowYaml ?: "") else WorkflowLintReport(false, emptyList())
        checks.add(CiReadinessCheck("Modern v4 Actions & YAML Lint", lint.ok, if (lint.ok) "0 YAML/action errors." else "${lint.issues.size} issue(s) to auto-heal."))
        val gradle = PrePushGradleCompletenessGuard.inspect(workspaceFiles)
        val gradleOk = !gradle.isAndroidProject || (gradle.hasSettingsGradle && gradle.hasAppBuildGradle)
        checks.add(CiReadinessCheck("Android Gradle Structure", gradleOk, if (gradleOk) "Build files valid." else "Missing: ${gradle.missingItems.joinToString(", ")}"))
        return CiReadinessChecklist(checks.all { it.passed }, checks)
    }
}

// ---------------------------------------------------------------------------
// CICD-20: Explainable CI Pipeline Timeline & Plain-Language Status Translator
// ---------------------------------------------------------------------------
object ExplainableCiTimeline {
    fun formatStatus(
        repoFullName: String,
        workflowFile: String,
        branch: String,
        prepNotes: List<String>,
        run: RemoteExecutionRun,
    ): String = buildString {
        appendLine("GitHub Actions APK Build Pipeline — $repoFullName")
        appendLine("1. Workflow & Branch: $workflowFile on '$branch'")
        if (prepNotes.isNotEmpty()) {
            appendLine("2. Auto-Heal Applied: ${prepNotes.joinToString(" | ")}")
        } else {
            appendLine("2. Preflight Check: Passed cleanly.")
        }
        val stateLabel = run.state.wire.uppercase(Locale.US)
        appendLine("3. Remote Status: $stateLabel${if (run.conclusion.isNotBlank()) " (${run.conclusion})" else ""}")
        if (run.htmlUrl.isNotBlank()) {
            appendLine("4. GitHub Run URL: ${run.htmlUrl}")
        }
        val art = ApkArtifactReadinessInspector.inspect(run)
        if (art.readyToInstall && art.matchedArtifact != null) {
            append("5. APK Ready: ${art.matchedArtifact.name} — download from GitHub Actions Artifacts.")
        } else if (run.errorSummary.isNotBlank()) {
            append("5. Blocker: ${run.errorSummary}")
        } else {
            append("5. Next: Tap 'Refresh Active Workflow Status' to track build completion and APK artifact.")
        }
    }
}
