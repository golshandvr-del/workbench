package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

/**
 * Autonomous Workflow Intelligence (CICD-01 .. CICD-05)
 *
 * Eliminates the root causes of GitHub Actions dispatch 404/422 failures:
 * - Smart workflow discovery & priority ranking (never hardcodes non-existent "ci.yml")
 * - Surgical zero-touch `workflow_dispatch:` YAML injection
 * - Android Debug APK workflow auto-synthesis with modern v4 actions
 * - Default-branch registration planning (GitHub's hidden workflow_dispatch rule)
 * - Static & security preflight linting for workflow YAML before push
 */

// ---------------------------------------------------------------------------
// CICD-01: Smart Workflow Discovery & Priority Ranker
// ---------------------------------------------------------------------------
data class WorkflowSelectionResult(
    val selectedWorkflow: String?,
    val source: String, // remote_discovered | local_workspace | synthesized_default
    val rankedCandidates: List<String>,
    val reason: String,
)

object WorkflowDiscoveryResolver {
    fun selectBestWorkflow(
        remoteWorkflows: List<String>,
        localWorkspaceFiles: List<String>,
        preferApkBuild: Boolean = true,
    ): WorkflowSelectionResult {
        val localWorkflows = localWorkspaceFiles
            .filter { p ->
                val lower = p.lowercase(Locale.US)
                lower.startsWith(".github/workflows/") && (lower.endsWith(".yml") || lower.endsWith(".yaml"))
            }
            .map { it.substringAfterLast('/') }
            .distinct()

        val allRemote = remoteWorkflows.map { it.substringAfterLast('/') }.filter { it.isNotBlank() }.distinct()
        if (allRemote.isNotEmpty()) {
            val ranked = allRemote.sortedByDescending { scoreWorkflowName(it, preferApkBuild) }
            val best = ranked.first()
            return WorkflowSelectionResult(
                selectedWorkflow = best,
                source = "remote_discovered",
                rankedCandidates = ranked,
                reason = "Selected highest-priority remote workflow '$best' from ${ranked.size} discovered workflow(s).",
            )
        }
        if (localWorkflows.isNotEmpty()) {
            val ranked = localWorkflows.sortedByDescending { scoreWorkflowName(it, preferApkBuild) }
            val best = ranked.first()
            return WorkflowSelectionResult(
                selectedWorkflow = best,
                source = "local_workspace",
                rankedCandidates = ranked,
                reason = "No remote workflows registered yet; selected local workspace workflow '$best' for sync & registration.",
            )
        }
        return WorkflowSelectionResult(
            selectedWorkflow = "build.yml",
            source = "synthesized_default",
            rankedCandidates = listOf("build.yml"),
            reason = "No workflow found remotely or locally; will auto-synthesize '.github/workflows/build.yml'.",
        )
    }

    private fun scoreWorkflowName(name: String, preferApkBuild: Boolean): Int {
        val lower = name.lowercase(Locale.US)
        var score = 10
        if (preferApkBuild) {
            if (lower.contains("apk")) score += 60
            if (lower.contains("android")) score += 50
            if (lower.contains("build")) score += 45
            if (lower.contains("release")) score += 30
            if (lower.contains("ci")) score += 25
            if (lower.contains("visual")) score += 15
        } else {
            if (lower.contains("ci")) score += 50
            if (lower.contains("build")) score += 40
            if (lower.contains("test")) score += 35
            if (lower.contains("android")) score += 30
        }
        return score
    }
}

// ---------------------------------------------------------------------------
// CICD-02: Zero-Touch `workflow_dispatch` YAML Auto-Injector
// ---------------------------------------------------------------------------
data class WorkflowDispatchPatchResult(
    val patchedYaml: String,
    val modified: Boolean,
    val summary: String,
)

object WorkflowDispatchAutoInjector {
    private val HAS_DISPATCH_REGEX = Regex("\\bworkflow_dispatch\\b")
    private val INLINE_ARRAY_ON_REGEX = Regex("^(\\s*on\\s*:\\s*)\\[([^\\]]*)\\]\\s*$", RegexOption.MULTILINE)
    private val SINGLE_SCALAR_ON_REGEX = Regex("^(\\s*on\\s*:\\s*)([A-Za-z0-9_-]+)\\s*$", RegexOption.MULTILINE)
    private val BLOCK_ON_REGEX = Regex("^(\\s*on\\s*:)\\s*$", RegexOption.MULTILINE)

    fun ensureWorkflowDispatch(yaml: String): WorkflowDispatchPatchResult {
        if (HAS_DISPATCH_REGEX.containsMatchIn(yaml)) {
            return WorkflowDispatchPatchResult(yaml, false, "Workflow already declares 'workflow_dispatch' trigger.")
        }

        // Case 1: on: [push, pull_request]
        INLINE_ARRAY_ON_REGEX.find(yaml)?.let { m ->
            val items = m.groupValues[2].trim()
            val updatedList = if (items.isEmpty()) "workflow_dispatch" else "$items, workflow_dispatch"
            val replaced = yaml.replaceRange(m.range, "${m.groupValues[1]}[$updatedList]")
            return WorkflowDispatchPatchResult(replaced, true, "Injected 'workflow_dispatch' into inline 'on: [...]' trigger list.")
        }

        // Case 2: on: push
        SINGLE_SCALAR_ON_REGEX.find(yaml)?.let { m ->
            val trigger = m.groupValues[2].trim()
            val replaced = yaml.replaceRange(m.range, "${m.groupValues[1]}[$trigger, workflow_dispatch]")
            return WorkflowDispatchPatchResult(replaced, true, "Expanded scalar 'on: $trigger' to 'on: [$trigger, workflow_dispatch]'.")
        }

        // Case 3: multiline on:\n  push:\n ...
        BLOCK_ON_REGEX.find(yaml)?.let { m ->
            val replacement = "${m.groupValues[1]}\n  workflow_dispatch:"
            val replaced = yaml.replaceRange(m.range, replacement)
            return WorkflowDispatchPatchResult(replaced, true, "Added 'workflow_dispatch:' under multiline 'on:' block.")
        }

        // Case 4: No 'on:' block at all -> prepend safely after 'name:' or at top
        val lines = yaml.lines().toMutableList()
        val nameIdx = lines.indexOfFirst { it.trimStart().startsWith("name:") }
        val insertAt = if (nameIdx >= 0) nameIdx + 1 else 0
        lines.add(insertAt, "on:\n  workflow_dispatch:\n  push:")
        return WorkflowDispatchPatchResult(
            patchedYaml = lines.joinToString("\n"),
            modified = true,
            summary = "Inserted missing 'on: workflow_dispatch' block into workflow YAML.",
        )
    }
}

// ---------------------------------------------------------------------------
// CICD-03: Android APK Workflow Auto-Synthesizer
// ---------------------------------------------------------------------------
object AndroidApkWorkflowSynthesizer {
    /**
     * Detects Android Gradle project root (root or nested like `apps/mobile/android`) and
     * synthesizes a modern, working GitHub Actions workflow that builds a Debug APK and
     * uploads it via `actions/upload-artifact@v4`.
     */
    fun synthesizeAndroidBuildWorkflow(workspaceFiles: List<String>): Pair<String, String> {
        val gradleDir = detectAndroidGradleDir(workspaceFiles)
        val hasWrapper = workspaceFiles.any {
            val norm = it.replace('\\', '/')
            if (gradleDir.isEmpty()) norm == "gradlew" else norm == "$gradleDir/gradlew"
        }
        val workDirLine = if (gradleDir.isNotEmpty()) "      working-directory: $gradleDir\n" else ""
        val buildStep = if (hasWrapper) {
            """    - name: Build Debug APK
${workDirLine}      run: |
        chmod +x ./gradlew
        ./gradlew assembleDebug --no-daemon"""
        } else {
            """    - name: Setup Gradle (wrapper fallback)
      uses: gradle/actions/setup-gradle@v4
      with:
        gradle-version: '8.7'
    - name: Build Debug APK
${workDirLine}      run: gradle assembleDebug --no-daemon"""
        }
        val apkGlob = if (gradleDir.isEmpty()) "app/build/outputs/apk/debug/*.apk" else "$gradleDir/app/build/outputs/apk/debug/*.apk"

        val yaml = """name: Build Android Debug APK
on:
  workflow_dispatch:
  push:
    branches: [ main, "aiwb/**" ]

jobs:
  build-apk:
    runs-on: ubuntu-latest
    steps:
    - name: Checkout repository
      uses: actions/checkout@v4
    - name: Set up JDK 17
      uses: actions/setup-java@v4
      with:
        distribution: temurin
        java-version: '17'
        cache: gradle
$buildStep
    - name: Upload Debug APK Artifact
      uses: actions/upload-artifact@v4
      with:
        name: app-debug-apk
        path: $apkGlob
        if-no-files-found: error
""".trimIndent() + "\n"
        return ".github/workflows/build.yml" to yaml
    }

    fun detectAndroidGradleDir(workspaceFiles: List<String>): String {
        val settingsFile = workspaceFiles.firstOrNull {
            val base = it.substringAfterLast('/')
            base == "settings.gradle" || base == "settings.gradle.kts"
        } ?: return ""
        return if ('/' in settingsFile) settingsFile.substringBeforeLast('/') else ""
    }
}

// ---------------------------------------------------------------------------
// CICD-04: Default-Branch Workflow Registration Planner
// ---------------------------------------------------------------------------
data class WorkflowRegistrationPlan(
    val workflowPath: String,
    val targetCodeBranch: String,
    val defaultBranch: String,
    val mustRegisterOnDefaultBranch: Boolean,
    val dispatchRef: String,
    val explanation: String,
)

object DefaultBranchWorkflowRegistrationPlanner {
    fun plan(
        workflowFile: String,
        activeBranch: String,
        defaultBranch: String,
        remoteWorkflows: List<String>,
    ): WorkflowRegistrationPlan {
        val cleanWf = workflowFile.substringAfterLast('/')
        val wfPath = ".github/workflows/$cleanWf"
        val defBranch = defaultBranch.ifBlank { "main" }
        val actBranch = activeBranch.ifBlank { defBranch }
        val alreadyRegisteredRemotely = remoteWorkflows.any { it.substringAfterLast('/').equals(cleanWf, ignoreCase = true) }
        val mustRegisterOnDefault = !alreadyRegisteredRemotely && actBranch != defBranch
        return WorkflowRegistrationPlan(
            workflowPath = wfPath,
            targetCodeBranch = actBranch,
            defaultBranch = defBranch,
            mustRegisterOnDefaultBranch = mustRegisterOnDefault,
            dispatchRef = actBranch,
            explanation = if (mustRegisterOnDefault) {
                "GitHub Actions requires '$wfPath' to exist on default branch '$defBranch' before dispatching on '$actBranch'. Will sync workflow to '$defBranch' first, then dispatch on '$actBranch'."
            } else {
                "Workflow '$wfPath' can be dispatched directly on '$actBranch'."
            },
        )
    }
}

// ---------------------------------------------------------------------------
// CICD-05: Workflow YAML Static & Security Preflight Linter
// ---------------------------------------------------------------------------
data class WorkflowLintIssue(
    val code: String,
    val severity: String, // error | warning
    val detail: String,
    val autoFixable: Boolean,
)

data class WorkflowLintReport(
    val ok: Boolean,
    val issues: List<WorkflowLintIssue>,
)

object WorkflowYamlPreflightLinter {
    private val DEPRECATED_ACTIONS = listOf(
        "actions/upload-artifact@v1",
        "actions/upload-artifact@v2",
        "actions/upload-artifact@v3",
        "actions/download-artifact@v1",
        "actions/download-artifact@v2",
        "actions/download-artifact@v3",
        "actions/checkout@v2",
        "actions/setup-java@v2",
    )

    fun lint(yaml: String): WorkflowLintReport {
        val issues = ArrayList<WorkflowLintIssue>()
        if (yaml.contains("\t")) {
            issues.add(WorkflowLintIssue("YAML_TAB_INDENT", "error", "Workflow YAML contains tab characters which GitHub Actions rejects.", true))
        }
        if (!yaml.contains("workflow_dispatch")) {
            issues.add(WorkflowLintIssue("MISSING_WORKFLOW_DISPATCH", "error", "Missing 'workflow_dispatch' trigger; manual Run Workflow will fail with HTTP 422.", true))
        }
        if (!yaml.contains("jobs:")) {
            issues.add(WorkflowLintIssue("MISSING_JOBS_BLOCK", "error", "Workflow YAML has no 'jobs:' section.", false))
        }
        if (!yaml.contains("runs-on:")) {
            issues.add(WorkflowLintIssue("MISSING_RUNS_ON", "error", "Workflow job is missing 'runs-on:' runner declaration.", false))
        }
        for (dep in DEPRECATED_ACTIONS) {
            if (yaml.contains(dep, ignoreCase = true)) {
                issues.add(WorkflowLintIssue("DEPRECATED_ACTION", "error", "Uses deprecated/shutdown action '$dep' (must upgrade to @v4).", true))
            }
        }
        if (yaml.contains("java-version: '11'") || yaml.contains("java-version: 11")) {
            issues.add(WorkflowLintIssue("OLD_JDK_11", "warning", "JDK 11 is incompatible with Android Gradle Plugin 8+; recommend JDK 17.", true))
        }
        val hasErrors = issues.any { it.severity == "error" }
        return WorkflowLintReport(!hasErrors, issues)
    }
}
