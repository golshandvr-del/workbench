package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.AdaptiveCiPollingScheduler
import io.github.golshandvr.aiworkbench.autonomy.AndroidApkWorkflowSynthesizer
import io.github.golshandvr.aiworkbench.autonomy.ApkArtifactReadinessInspector
import io.github.golshandvr.aiworkbench.autonomy.AutonomousApkDeliveryOrchestrator
import io.github.golshandvr.aiworkbench.autonomy.BranchAlignmentResolver
import io.github.golshandvr.aiworkbench.autonomy.CiAntiPatternMemory
import io.github.golshandvr.aiworkbench.autonomy.CiConcurrencyStormGuard
import io.github.golshandvr.aiworkbench.autonomy.DefaultBranchWorkflowRegistrationPlanner
import io.github.golshandvr.aiworkbench.autonomy.DeprecatedGitHubActionUpgrader
import io.github.golshandvr.aiworkbench.autonomy.DispatchRecoveryStep
import io.github.golshandvr.aiworkbench.autonomy.ExplainableCiTimeline
import io.github.golshandvr.aiworkbench.autonomy.GitHubCiErrorKind
import io.github.golshandvr.aiworkbench.autonomy.GitHubErrorForensicClassifier
import io.github.golshandvr.aiworkbench.autonomy.GitHubPatScopeVerifier
import io.github.golshandvr.aiworkbench.autonomy.GitHubRepositoryBinding
import io.github.golshandvr.aiworkbench.autonomy.PmChatActionIntentDetector
import io.github.golshandvr.aiworkbench.autonomy.PreDispatchReadinessChecklist
import io.github.golshandvr.aiworkbench.autonomy.PrePushGradleCompletenessGuard
import io.github.golshandvr.aiworkbench.autonomy.ProblemClassifier
import io.github.golshandvr.aiworkbench.autonomy.RemoteArtifactRef
import io.github.golshandvr.aiworkbench.autonomy.RemoteExecutionRequest
import io.github.golshandvr.aiworkbench.autonomy.RemoteExecutionRun
import io.github.golshandvr.aiworkbench.autonomy.RemoteRunState
import io.github.golshandvr.aiworkbench.autonomy.RemoteCiLogToPmBridge
import io.github.golshandvr.aiworkbench.autonomy.SelfHealingDispatchStateMachine
import io.github.golshandvr.aiworkbench.autonomy.WorkflowDiscoveryResolver
import io.github.golshandvr.aiworkbench.autonomy.WorkflowDispatchAutoInjector
import io.github.golshandvr.aiworkbench.autonomy.WorkflowYamlPreflightLinter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroSprint16CiCdSelfHealTest {

    @Test
    fun `CICD-01 through CICD-05 workflow discovery dispatch injection synthesis default-branch registration and YAML lint`() {
        // CICD-01: Must prioritize build.yml / android-apk.yml instead of falling back to non-existent ci.yml
        val sel = WorkflowDiscoveryResolver.selectBestWorkflow(
            remoteWorkflows = listOf("lint.yml", "build.yml"),
            localWorkspaceFiles = emptyList(),
            preferApkBuild = true,
        )
        assertEquals("build.yml", sel.selectedWorkflow)

        val localSel = WorkflowDiscoveryResolver.selectBestWorkflow(
            remoteWorkflows = emptyList(),
            localWorkspaceFiles = listOf(".github/workflows/android-apk.yml", "app/build.gradle"),
        )
        assertEquals("android-apk.yml", localSel.selectedWorkflow)
        assertEquals("local_workspace", localSel.source)

        // CICD-02: Inject workflow_dispatch into on: [push] and multiline on:
        val p1 = WorkflowDispatchAutoInjector.ensureWorkflowDispatch("name: Build\non: [push]\njobs:\n  b:\n    runs-on: ubuntu-latest")
        assertTrue(p1.modified)
        assertTrue(p1.patchedYaml.contains("workflow_dispatch"))

        val p2 = WorkflowDispatchAutoInjector.ensureWorkflowDispatch("name: Build\non:\n  push:\n    branches: [main]\njobs:\n  b:\n    runs-on: ubuntu-latest")
        assertTrue(p2.modified)
        assertTrue(p2.patchedYaml.contains("workflow_dispatch:"))

        // CICD-03: Synthesize modern Android APK workflow with @v4 actions and wrapper fallback
        val (path, yaml) = AndroidApkWorkflowSynthesizer.synthesizeAndroidBuildWorkflow(listOf("settings.gradle.kts", "app/build.gradle.kts"))
        assertEquals(".github/workflows/build.yml", path)
        assertTrue(yaml.contains("workflow_dispatch:"))
        assertTrue(yaml.contains("actions/upload-artifact@v4"))
        assertTrue(yaml.contains("gradle/actions/setup-gradle@v4"))

        // CICD-04: Default-branch registration when activeBranch = aiwb/main != main
        val regPlan = DefaultBranchWorkflowRegistrationPlanner.plan("build.yml", "aiwb/main", "main", emptyList())
        assertTrue(regPlan.mustRegisterOnDefaultBranch)
        assertEquals("aiwb/main", regPlan.dispatchRef)

        // CICD-05: Static YAML preflight linter catches tabs, missing workflow_dispatch, and deprecated v3 upload-artifact
        val lint = WorkflowYamlPreflightLinter.lint("name: Bad\non: push\njobs:\n\tb:\n    runs-on: ubuntu-latest\n    steps:\n      - uses: actions/upload-artifact@v3")
        assertFalse(lint.ok)
        assertTrue(lint.issues.any { it.code == "MISSING_WORKFLOW_DISPATCH" })
        assertTrue(lint.issues.any { it.code == "DEPRECATED_ACTION" })
        assertTrue(lint.issues.any { it.code == "YAML_TAB_INDENT" })
    }

    @Test
    fun `CICD-06 through CICD-10 forensic GitHub error classification PAT scope dispatch state machine branch align and Gradle guard`() {
        // CICD-06 + ProblemClassifier integration: NEVER returns generic UNEXPECTED_ERROR for GitHub 404/422/403!
        val p422 = ProblemClassifier.fromThrowable(
            RuntimeException("GitHub API 422: Workflow does not have 'workflow_dispatch' trigger"),
            attemptedAction = "Dispatching GitHub Actions workflow…",
        )
        assertNotEquals("UNEXPECTED_ERROR", p422.code)
        assertEquals("GH_MISSING_WORKFLOW_DISPATCH", p422.code)

        val p404 = ProblemClassifier.fromThrowable(
            RuntimeException("GitHub API 404 Not Found on /actions/workflows/ci.yml/dispatches"),
            attemptedAction = "Dispatching GitHub Actions workflow…",
        )
        assertEquals("GH_WORKFLOW_NOT_FOUND", p404.code)

        val p403 = GitHubErrorForensicClassifier.classify("403 refusing to allow a Personal Access Token to create or update workflow")
        assertEquals(GitHubCiErrorKind.MISSING_WORKFLOW_SCOPE, p403.kind)
        assertFalse(p403.autoRecoverable)

        // CICD-07: PAT scope verifier
        val fine = GitHubPatScopeVerifier.analyzeToken("github_pat_1234567890")
        assertEquals("fine_grained_pat", fine.tokenKind)
        assertTrue(fine.requiredPermissions.any { it.contains("Workflows") })

        // CICD-08: Self-healing dispatch retry state machine
        assertEquals(DispatchRecoveryStep.REGISTER_WORKFLOW_ON_DEFAULT_BRANCH, SelfHealingDispatchStateMachine.nextRecoveryStep("404 /actions/workflows/build.yml/dispatches", 1))
        assertEquals(DispatchRecoveryStep.INJECT_WORKFLOW_DISPATCH_AND_PUSH, SelfHealingDispatchStateMachine.nextRecoveryStep("422 workflow does not have 'workflow_dispatch'", 1))

        // CICD-09: Branch alignment resolver
        val binding = GitHubRepositoryBinding(projectId = "p1", repositoryId = 42L, owner = "u", repoName = "r", defaultBranch = "main", activeBranch = "aiwb/main")
        val align = BranchAlignmentResolver.resolve(binding)
        assertTrue(align.requiresDualBranchSync)
        assertEquals("aiwb/main", align.codeBranch)
        assertEquals("main", align.workflowRegistrationBranch)

        // CICD-10: Pre-push Gradle completeness guard
        val gradle = PrePushGradleCompletenessGuard.inspect(listOf("settings.gradle", "app/build.gradle", "app/src/main/AndroidManifest.xml"))
        assertTrue(gradle.isAndroidProject)
        assertFalse(gradle.hasGradleWrapper)
        assertTrue(gradle.recommendSetupGradleAction)
    }

    @Test
    fun `CICD-11 through CICD-20 orchestrator polling CI-to-PM bridge APK inspector chat intent upgrader storm guard checklist and timeline`() {
        // CICD-11 + CICD-16: Full orchestrator auto-upgrades v3 -> v4 AND injects workflow_dispatch!
        val legacyYaml = "name: Build\non: [push]\njobs:\n  build:\n    runs-on: ubuntu-latest\n    steps:\n      - uses: actions/checkout@v3\n      - uses: actions/upload-artifact@v3"
        val prep = AutonomousApkDeliveryOrchestrator.prepareWorkflowForDispatch(
            workspaceFiles = mapOf(".github/workflows/build.yml" to legacyYaml),
            remoteWorkflows = emptyList(),
        )
        assertTrue(prep.wasPatched)
        assertTrue(prep.workflowYaml.contains("workflow_dispatch"))
        assertTrue(prep.workflowYaml.contains("actions/upload-artifact@v4"))
        assertTrue(prep.workflowYaml.contains("actions/checkout@v4"))

        // CICD-12: Adaptive polling cadence
        assertEquals(5_000L, AdaptiveCiPollingScheduler.nextPollIntervalMs(RemoteRunState.QUEUED, 10))
        assertEquals(0L, AdaptiveCiPollingScheduler.nextPollIntervalMs(RemoteRunState.COMPLETED, 90))

        // CICD-13: CI log to PM auto-heal bridge
        val brief = RemoteCiLogToPmBridge.buildHealBrief("e: file:///src/Main.kt:12:5 Unresolved reference: foo", "build.yml")
        assertEquals("KOTLIN_COMPILE_ERROR", brief.failureKind)

        // CICD-14: APK artifact readiness inspector
        val req = RemoteExecutionRequest(projectId = "p1", repositoryId = 1L, owner = "u", repoName = "r", workflowFile = "build.yml", ref = "aiwb/main", commitSha = "abc")
        val okRun = RemoteExecutionRun(
            request = req,
            remoteRunId = 99L,
            htmlUrl = "https://github.com/u/r/actions/runs/99",
            state = RemoteRunState.COMPLETED,
            conclusion = "success",
            observedHeadSha = "abc",
            artifacts = listOf(RemoteArtifactRef(1L, "app-debug-apk", 3_500_000L)),
        )
        val artCheck = ApkArtifactReadinessInspector.inspect(okRun)
        assertTrue(artCheck.readyToInstall)
        assertNotNull(artCheck.matchedArtifact)

        // CICD-15: PM chat action intent detector (Persian + English)
        val intent = PmChatActionIntentDetector.detect("خودت نمیتونی انجامش بدی؟", "برای دریافت APK باید workflow در GitHub Actions اجرا شود")
        assertEquals("build_apk_remote", intent.actionId)

        // CICD-16: Standalone action upgrader
        val up = DeprecatedGitHubActionUpgrader.upgrade("uses: actions/setup-java@v3\nuses: actions/upload-artifact@v2")
        assertEquals(2, up.upgradedCount)

        // CICD-17: Concurrency storm guard
        val activeRun = okRun.copy(state = RemoteRunState.IN_PROGRESS, conclusion = "")
        val storm = CiConcurrencyStormGuard.check(listOf(activeRun), "build.yml", "aiwb/main")
        assertFalse(storm.allowNewDispatch)

        // CICD-18: CI anti-pattern memory
        val mem = CiAntiPatternMemory()
        mem.recordCiFailure("422 workflow does not have 'workflow_dispatch'")
        assertTrue(mem.activePreventionRules(3).first().contains("missing_workflow_dispatch"))

        // CICD-19: 6-point pre-dispatch checklist
        val binding = GitHubRepositoryBinding(projectId = "p1", repositoryId = 42L, owner = "u", repoName = "r", defaultBranch = "main", activeBranch = "aiwb/main")
        val checklist = PreDispatchReadinessChecklist.evaluate(true, binding, prep.workflowYaml, listOf("settings.gradle", "app/build.gradle"))
        assertTrue(checklist.allPassed)

        // CICD-20: Explainable CI timeline
        val timeline = ExplainableCiTimeline.formatStatus("u/r", "build.yml", "aiwb/main", prep.notes, okRun)
        assertTrue(timeline.contains("APK Ready: app-debug-apk"))
    }
}
