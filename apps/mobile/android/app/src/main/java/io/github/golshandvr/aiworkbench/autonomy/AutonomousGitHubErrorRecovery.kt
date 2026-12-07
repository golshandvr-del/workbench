package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

/**
 * Autonomous GitHub Error Recovery (CICD-06 .. CICD-10)
 *
 * Forensic GitHub HTTP error classification, PAT scope verification, self-healing dispatch
 * retry state machine, branch alignment resolver, and pre-push Gradle completeness guard.
 */

// ---------------------------------------------------------------------------
// CICD-06: GitHub HTTP Error Forensic Classifier
// ---------------------------------------------------------------------------
enum class GitHubCiErrorKind(val wire: String) {
    WORKFLOW_NOT_FOUND("workflow_not_found"),
    MISSING_WORKFLOW_DISPATCH("missing_workflow_dispatch"),
    MISSING_WORKFLOW_SCOPE("missing_workflow_scope"),
    TOKEN_INVALID_OR_EXPIRED("token_invalid_or_expired"),
    REF_NOT_FOUND("ref_not_found"),
    ACTIONS_DISABLED("actions_disabled"),
    RATE_LIMITED("rate_limited"),
    TRANSIENT_SERVER("transient_server"),
    UNKNOWN("unknown"),
}

data class GitHubErrorDiagnosis(
    val kind: GitHubCiErrorKind,
    val title: String,
    val plainCause: String,
    val recommendedFix: String,
    val autoRecoverable: Boolean,
)

object GitHubErrorForensicClassifier {
    fun classify(rawError: String): GitHubErrorDiagnosis {
        val lower = rawError.lowercase(Locale.US)
        return when {
            lower.contains("workflow does not have 'workflow_dispatch'") ||
                (lower.contains("422") && lower.contains("workflow_dispatch")) ->
                GitHubErrorDiagnosis(
                    kind = GitHubCiErrorKind.MISSING_WORKFLOW_DISPATCH,
                    title = "Workflow is missing 'workflow_dispatch' trigger",
                    plainCause = "The YAML file in .github/workflows/ only runs on push/PR and cannot be dispatched manually.",
                    recommendedFix = "Auto-inject 'workflow_dispatch:' into the workflow YAML, push, and re-dispatch.",
                    autoRecoverable = true,
                )

            lower.contains("no ref found") || (lower.contains("422") && lower.contains("ref")) ->
                GitHubErrorDiagnosis(
                    kind = GitHubCiErrorKind.REF_NOT_FOUND,
                    title = "Target Git branch does not exist on GitHub yet",
                    plainCause = "You attempted to dispatch a workflow on a branch that hasn't been pushed to GitHub.",
                    recommendedFix = "Push workspace files to the branch first, then dispatch the workflow.",
                    autoRecoverable = true,
                )

            (lower.contains("404") && (lower.contains("workflow") || lower.contains("dispatches"))) ||
                lower.contains("not found") && lower.contains("/actions/workflows/") ->
                GitHubErrorDiagnosis(
                    kind = GitHubCiErrorKind.WORKFLOW_NOT_FOUND,
                    title = "Workflow not registered on default branch yet",
                    plainCause = "GitHub Actions requires the workflow YAML file to exist on your repository's default branch (e.g. main) before manual dispatch works, or the selected filename didn't exist.",
                    recommendedFix = "Auto-sync .github/workflows/build.yml to the default branch and re-dispatch.",
                    autoRecoverable = true,
                )

            lower.contains("refusing to allow") && lower.contains("workflow") ||
                (lower.contains("403") && (lower.contains("resource not accessible") || lower.contains("workflow") || lower.contains("actions"))) ->
                GitHubErrorDiagnosis(
                    kind = GitHubCiErrorKind.MISSING_WORKFLOW_SCOPE,
                    title = "GitHub Token lacks 'workflow' or 'Actions' permission",
                    plainCause = "Your GitHub Personal Access Token cannot push .github/workflows/ files or dispatch GitHub Actions.",
                    recommendedFix = "Update your GitHub token with 'workflow' scope (Classic PAT) or 'Actions: Read & Write' + 'Workflows: Read & Write' (Fine-grained PAT).",
                    autoRecoverable = false,
                )

            lower.contains("actions") && lower.contains("disabled") ->
                GitHubErrorDiagnosis(
                    kind = GitHubCiErrorKind.ACTIONS_DISABLED,
                    title = "GitHub Actions is disabled on this repository",
                    plainCause = "Repository settings currently have GitHub Actions turned off.",
                    recommendedFix = "Enable GitHub Actions under Repository Settings -> Actions -> General.",
                    autoRecoverable = false,
                )

            lower.contains("401") || lower.contains("bad credentials") || lower.contains("github token missing") ->
                GitHubErrorDiagnosis(
                    kind = GitHubCiErrorKind.TOKEN_INVALID_OR_EXPIRED,
                    title = "GitHub Token is missing, invalid, or expired",
                    plainCause = "GitHub rejected authentication for the stored token.",
                    recommendedFix = "Reconnect your GitHub account or paste a valid Personal Access Token.",
                    autoRecoverable = false,
                )

            lower.contains("429") || lower.contains("rate limit") ->
                GitHubErrorDiagnosis(
                    kind = GitHubCiErrorKind.RATE_LIMITED,
                    title = "GitHub API rate limit reached",
                    plainCause = "Too many GitHub API calls were made in a short period.",
                    recommendedFix = "Wait 60 seconds and retry automatically.",
                    autoRecoverable = true,
                )

            lower.contains("502") || lower.contains("503") || lower.contains("504") || lower.contains("timed out") ->
                GitHubErrorDiagnosis(
                    kind = GitHubCiErrorKind.TRANSIENT_SERVER,
                    title = "GitHub server temporarily unavailable",
                    plainCause = "GitHub returned a transient 5xx or network timeout error.",
                    recommendedFix = "Automatic short backoff and retry.",
                    autoRecoverable = true,
                )

            else ->
                GitHubErrorDiagnosis(
                    kind = GitHubCiErrorKind.UNKNOWN,
                    title = "GitHub Actions dispatch error",
                    plainCause = rawError.trim().take(220).ifBlank { "GitHub API rejected the workflow dispatch request." },
                    recommendedFix = "Inspect the exact GitHub error details and ensure your workflow & branch are synced.",
                    autoRecoverable = false,
                )
        }
    }
}

// ---------------------------------------------------------------------------
// CICD-07: PAT Permission & Scope Preflight Verifier
// ---------------------------------------------------------------------------
data class PatScopeAdvice(
    val tokenKind: String, // classic_pat | fine_grained_pat | unknown
    val requiredPermissions: List<String>,
    val userGuide: String,
)

object GitHubPatScopeVerifier {
    fun analyzeToken(token: String): PatScopeAdvice {
        val trimmed = token.trim()
        return when {
            trimmed.startsWith("github_pat_") -> PatScopeAdvice(
                tokenKind = "fine_grained_pat",
                requiredPermissions = listOf("Contents: Read and write", "Actions: Read and write", "Workflows: Read and write"),
                userGuide = "Fine-grained PAT detected. In GitHub Settings -> Fine-grained tokens, ensure Contents, Actions, and Workflows are all set to Read & Write.",
            )
            trimmed.startsWith("ghp_") -> PatScopeAdvice(
                tokenKind = "classic_pat",
                requiredPermissions = listOf("repo", "workflow"),
                userGuide = "Classic PAT detected. In GitHub Settings -> Tokens (classic), check BOTH 'repo' and 'workflow' scopes.",
            )
            else -> PatScopeAdvice(
                tokenKind = "unknown",
                requiredPermissions = listOf("repo", "workflow", "actions:write"),
                userGuide = "Ensure your GitHub token grants repository write, workflow write, and GitHub Actions dispatch permissions.",
            )
        }
    }
}

// ---------------------------------------------------------------------------
// CICD-08: Self-Healing Dispatch Retry State Machine
// ---------------------------------------------------------------------------
enum class DispatchRecoveryStep(val wire: String) {
    REGISTER_WORKFLOW_ON_DEFAULT_BRANCH("register_workflow_on_default_branch"),
    INJECT_WORKFLOW_DISPATCH_AND_PUSH("inject_workflow_dispatch_and_push"),
    PUSH_MISSING_REF_BRANCH("push_missing_ref_branch"),
    BACKOFF_AND_RETRY("backoff_and_retry"),
    SURFACE_TO_USER("surface_to_user"),
}

object SelfHealingDispatchStateMachine {
    fun nextRecoveryStep(error: String, attempt: Int): DispatchRecoveryStep {
        if (attempt >= 3) return DispatchRecoveryStep.SURFACE_TO_USER
        val diag = GitHubErrorForensicClassifier.classify(error)
        return when (diag.kind) {
            GitHubCiErrorKind.WORKFLOW_NOT_FOUND -> DispatchRecoveryStep.REGISTER_WORKFLOW_ON_DEFAULT_BRANCH
            GitHubCiErrorKind.MISSING_WORKFLOW_DISPATCH -> DispatchRecoveryStep.INJECT_WORKFLOW_DISPATCH_AND_PUSH
            GitHubCiErrorKind.REF_NOT_FOUND -> DispatchRecoveryStep.PUSH_MISSING_REF_BRANCH
            GitHubCiErrorKind.RATE_LIMITED, GitHubCiErrorKind.TRANSIENT_SERVER -> DispatchRecoveryStep.BACKOFF_AND_RETRY
            else -> DispatchRecoveryStep.SURFACE_TO_USER
        }
    }
}

// ---------------------------------------------------------------------------
// CICD-09: Branch Alignment & Auto-Sync Resolver
// ---------------------------------------------------------------------------
data class BranchAlignmentDecision(
    val codeBranch: String,
    val workflowRegistrationBranch: String,
    val requiresDualBranchSync: Boolean,
    val summary: String,
)

object BranchAlignmentResolver {
    fun resolve(binding: GitHubRepositoryBinding): BranchAlignmentDecision {
        val def = binding.defaultBranch.ifBlank { "main" }
        val act = binding.activeBranch.ifBlank { def }
        val dual = act != def
        return BranchAlignmentDecision(
            codeBranch = act,
            workflowRegistrationBranch = def,
            requiresDualBranchSync = dual,
            summary = if (dual) {
                "Active branch '$act' differs from default branch '$def'. Will push full workspace to '$act' and ensure workflow registration on '$def' so dispatch builds '$act' cleanly."
            } else {
                "Active branch and default branch are aligned on '$def'."
            },
        )
    }
}

// ---------------------------------------------------------------------------
// CICD-10: Pre-Push Gradle Wrapper & Build-File Completeness Guard
// ---------------------------------------------------------------------------
data class GradleCompletenessReport(
    val isAndroidProject: Boolean,
    val hasGradleWrapper: Boolean,
    val hasSettingsGradle: Boolean,
    val hasAppBuildGradle: Boolean,
    val missingItems: List<String>,
    val recommendSetupGradleAction: Boolean,
)

object PrePushGradleCompletenessGuard {
    fun inspect(workspaceFiles: List<String>): GradleCompletenessReport {
        val lowerFiles = workspaceFiles.map { it.replace('\\', '/').lowercase(Locale.US) }
        val hasAppBuild = lowerFiles.any { it.endsWith("app/build.gradle") || it.endsWith("app/build.gradle.kts") }
        val hasSettings = lowerFiles.any { it.endsWith("settings.gradle") || it.endsWith("settings.gradle.kts") }
        val hasManifest = lowerFiles.any { it.endsWith("androidmanifest.xml") }
        val isAndroid = hasAppBuild || hasManifest
        val hasWrapper = lowerFiles.any { it.endsWith("gradlew") } &&
            lowerFiles.any { it.endsWith("gradle-wrapper.properties") }

        val missing = ArrayList<String>()
        if (isAndroid && !hasSettings) missing.add("settings.gradle(.kts)")
        if (isAndroid && !hasAppBuild) missing.add("app/build.gradle(.kts)")
        if (isAndroid && !hasWrapper) missing.add("gradlew / gradle-wrapper.properties (will use gradle/actions/setup-gradle@v4)")

        return GradleCompletenessReport(
            isAndroidProject = isAndroid,
            hasGradleWrapper = hasWrapper,
            hasSettingsGradle = hasSettings,
            hasAppBuildGradle = hasAppBuild,
            missingItems = missing,
            recommendSetupGradleAction = isAndroid && !hasWrapper,
        )
    }
}
