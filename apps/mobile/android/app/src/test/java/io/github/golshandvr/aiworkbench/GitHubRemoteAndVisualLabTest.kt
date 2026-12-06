package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.AndroidTestProfiles
import io.github.golshandvr.aiworkbench.autonomy.ApiFormat
import io.github.golshandvr.aiworkbench.autonomy.ArchitectureReview
import io.github.golshandvr.aiworkbench.autonomy.ArtifactIntegrityValidator
import io.github.golshandvr.aiworkbench.autonomy.CapabilityKey
import io.github.golshandvr.aiworkbench.autonomy.CapabilityState
import io.github.golshandvr.aiworkbench.autonomy.ExecutionBudgetPolicy
import io.github.golshandvr.aiworkbench.autonomy.GitHubActionsBackend
import io.github.golshandvr.aiworkbench.autonomy.GitHubBindingStore
import io.github.golshandvr.aiworkbench.autonomy.GitHubLifecycleClient
import io.github.golshandvr.aiworkbench.autonomy.GitHubPkceHelper
import io.github.golshandvr.aiworkbench.autonomy.GlobalConfigStore
import io.github.golshandvr.aiworkbench.autonomy.ModelCapabilityProfile
import io.github.golshandvr.aiworkbench.autonomy.ModelProfile
import io.github.golshandvr.aiworkbench.autonomy.OfflineSyncOperation
import io.github.golshandvr.aiworkbench.autonomy.OptionalModuleManager
import io.github.golshandvr.aiworkbench.autonomy.ProviderConnection
import io.github.golshandvr.aiworkbench.autonomy.RemoteExecutionRequest
import io.github.golshandvr.aiworkbench.autonomy.RemoteExecutionStore
import io.github.golshandvr.aiworkbench.autonomy.RemoteRunState
import io.github.golshandvr.aiworkbench.autonomy.RepoSyncState
import io.github.golshandvr.aiworkbench.autonomy.ReviewVerdict
import io.github.golshandvr.aiworkbench.autonomy.ScreenshotRecord
import io.github.golshandvr.aiworkbench.autonomy.VisualReviewCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * End-to-End verification suite for Workbench v5.0.0 (Scenarios A–I):
 * - GitHub PKCE auth helper, idempotent private repo creation, stable numeric repo ID, offline queue
 * - Governed Pull Request merge (Chief Architect rejection blocks merge)
 * - Remote Execution Engine (GitHub Actions dispatch, exact commit SHA mismatch guard, zip-slip defense, process-death recovery, budget cap)
 * - Optional Declarative Visual Test Lab module lifecycle (install, verify, update, rollback, uninstall, reject non-declarative)
 * - Vision model routing enforcement & Human-Assisted Device Testing build-identity verification
 */
class GitHubRemoteAndVisualLabTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `scenarios A-D - PKCE auth, idempotent repo creation, offline queue, Issues, and Architect-governed PR merge`() {
        val pkce = GitHubPkceHelper.generate()
        assertTrue(pkce.verifier.length >= 32)
        val url = GitHubPkceHelper.buildAuthorizeUrl("Iv1.test", "aiwb://oauth", pkce)
        assertTrue(url.contains("code_challenge_method=S256"))

        var createCalls = 0
        var repoCreated = false
        val fakeGitHub: (String, String, Map<String, String>, String?) -> Pair<Int, String> = { method, reqUrl, _, _ ->
            when {
                method == "GET" && reqUrl.endsWith("/user") ->
                    200 to """{"login":"alice","id":42,"avatar_url":"https://avatars.example/42"}"""
                method == "GET" && reqUrl.endsWith("/repos/alice/my-app") ->
                    if (repoCreated) 200 to """{"id":9991,"name":"my-app","owner":{"login":"alice"},"private":true,"default_branch":"main","html_url":"https://github.com/alice/my-app"}"""
                    else 404 to """{"message":"Not Found"}"""
                method == "POST" && reqUrl.endsWith("/user/repos") -> {
                    createCalls++; repoCreated = true
                    201 to """{"id":9991,"name":"my-app","owner":{"login":"alice"},"private":true,"default_branch":"main","html_url":"https://github.com/alice/my-app"}"""
                }
                method == "POST" && reqUrl.endsWith("/repos/alice/my-app/issues") ->
                    201 to """{"number":7,"title":"Add login","state":"open","html_url":"https://github.com/alice/my-app/issues/7"}"""
                method == "POST" && reqUrl.endsWith("/repos/alice/my-app/pulls") ->
                    201 to """{"number":12,"title":"feat: login","state":"open","draft":false,"head":{"ref":"agent/dev/t1","sha":"abc123"},"base":{"ref":"main"},"html_url":"https://github.com/alice/my-app/pull/12"}"""
                method == "PUT" && reqUrl.endsWith("/repos/alice/my-app/pulls/12/merge") ->
                    200 to """{"merged":true,"message":"Pull Request successfully merged"}"""
                else -> 200 to "{}"
            }
        }

        val client = GitHubLifecycleClient("fake-token", fakeGitHub)
        // First call creates private repo; retry is idempotent and does NOT call POST /user/repos a second time!
        val b1 = client.createOrBindRepositoryIdempotent("proj-1", "my-app", isPrivate = true)
        val b2 = client.createOrBindRepositoryIdempotent("proj-1", "my-app", isPrivate = true)
        assertEquals(1, createCalls)
        assertEquals(9991L, b1.repositoryId)
        assertEquals(b1.repositoryId, b2.repositoryId)
        assertTrue(b1.isPrivate)

        // Persist binding + offline queued operation survives restart
        val store = GitHubBindingStore(File(tmp.root, "github_binding.json"), "proj-1")
        store.update {
            b1.copy(
                syncState = RepoSyncState.OFFLINE_QUEUED,
                queuedOperations = listOf(OfflineSyncOperation(kind = "PUSH_BRANCH", branch = "agent/dev/t1", commitSha = "abc123")),
            )
        }
        val reloaded = GitHubBindingStore(File(tmp.root, "github_binding.json"), "proj-1").load()
        assertEquals(9991L, reloaded.repositoryId)
        assertEquals(1, reloaded.queuedOperations.size)

        // Issue & PR lifecycle + Chief Architect rejection blocks merge
        val issue = client.createIssue(b1, "Add login", "Implement login flow")
        assertEquals(7, issue.number)
        val pr = client.createPullRequest(b1, "feat: login", "Closes #7", "agent/dev/t1")
        assertEquals(12, pr.number)

        val rejectedReview = ArchitectureReview(
            missionId = "MIS-1", verdict = ReviewVerdict.REJECTED, reviewerModelId = "claude",
            pmModelId = "gpt", independentVerification = true, summary = "Rejected",
            blockingConcerns = listOf("Breaks AuthContract"),
        )
        val (blockedOk, blockedMsg) = client.mergePullRequestGoverned(b1, 12, "abc123", rejectedReview)
        assertFalse("Chief Architect rejection must block PR merge", blockedOk)
        assertTrue(blockedMsg.contains("Chief Architect rejected"))

        val approvedReview = rejectedReview.copy(verdict = ReviewVerdict.APPROVED, blockingConcerns = emptyList())
        val (mergedOk, _) = client.mergePullRequestGoverned(b1, 12, "abc123", approvedReview)
        assertTrue(mergedOk)
    }

    @Test
    fun `scenarios E & I - remote execution dispatch, commit SHA mismatch guard, budget limit, zip-slip defense, and restart recovery`() {
        var remoteSha = "deadbeef1111"
        val fakeActions: (String, String, Map<String, String>, String?) -> Pair<Int, String> = { method, reqUrl, _, _ ->
            when {
                method == "POST" && reqUrl.contains("/dispatches") -> 204 to ""
                method == "GET" && reqUrl.contains("/workflows/visual-test-android.yml/runs") ->
                    200 to """{"workflow_runs":[{"id":555,"status":"in_progress","conclusion":null,"head_sha":"$remoteSha","html_url":"https://github.com/alice/my-app/actions/runs/555"}]}"""
                method == "GET" && reqUrl.endsWith("/actions/runs/555") ->
                    200 to """{"id":555,"status":"completed","conclusion":"success","head_sha":"$remoteSha","html_url":"https://github.com/alice/my-app/actions/runs/555"}"""
                method == "GET" && reqUrl.endsWith("/actions/runs/555/jobs") ->
                    200 to """{"jobs":[{"id":1,"name":"Build & Test","status":"completed","conclusion":"success"}]}"""
                method == "GET" && reqUrl.endsWith("/actions/runs/555/artifacts") ->
                    200 to """{"artifacts":[{"id":77,"name":"visual-test-result","size_in_bytes":2048,"expired":false}]}"""
                else -> 200 to "{}"
            }
        }

        val backend = GitHubActionsBackend("fake-token", fakeActions)
        val req = RemoteExecutionRequest(
            projectId = "proj-1", repositoryId = 9991L, owner = "alice", repoName = "my-app",
            missionId = "MIS-1", workflowFile = "visual-test-android.yml", ref = "main",
            commitSha = "deadbeef1111", estimatedMinutes = 8,
        )

        // 1. Budget cap blocks excessive runs
        val overBudget = backend.dispatch(req.copy(estimatedMinutes = 40), ExecutionBudgetPolicy(maxMinutesPerRun = 20))
        assertEquals(RemoteRunState.NEEDS_ATTENTION, overBudget.state)
        assertTrue(overBudget.errorSummary.contains("budget"))

        // 2. Normal dispatch + persist + recover active run after process death + poll to verified success
        val runStore = RemoteExecutionStore(File(tmp.root, "remote_runs.json"))
        val dispatched = runStore.upsert(backend.dispatch(req))
        assertEquals(555L, dispatched.remoteRunId)
        assertEquals(RemoteRunState.IN_PROGRESS, dispatched.state)
        assertEquals(1, RemoteExecutionStore(File(tmp.root, "remote_runs.json")).activeRunsToRecover().size)

        val completed = runStore.upsert(backend.poll(dispatched))
        assertTrue(completed.isVerifiedSuccess)
        assertEquals(1, completed.artifacts.size)

        // 3. Commit SHA mismatch is rejected loudly (stale run cannot validate newer commit)
        remoteSha = "older0000000"
        val mismatch = backend.poll(dispatched)
        assertEquals(RemoteRunState.NEEDS_ATTENTION, mismatch.state)
        assertFalse(mismatch.isVerifiedSuccess)
        assertTrue(mismatch.errorSummary.contains("Commit SHA mismatch"))

        // 4. ArtifactIntegrityValidator blocks zip-slip path traversal
        val evilZip = File(tmp.root, "evil.zip")
        ZipOutputStream(evilZip.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("../../etc/passwd"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        var blockedZipSlip = false
        try {
            ArtifactIntegrityValidator.extractSafely(evilZip, tmp.newFolder("extract-evil"))
        } catch (_: SecurityException) {
            blockedZipSlip = true
        }
        assertTrue("Zip-slip archive must be blocked", blockedZipSlip)
    }

    @Test
    fun `scenarios F-H - optional declarative Visual Test Lab lifecycle, Vision routing, and Human-Assisted build verification`() {
        val modFile = File(tmp.root, "modules.json")
        val mgr = OptionalModuleManager(modFile)
        val v1 = OptionalModuleManager.builtInVisualTestLabManifest("1.0.0")

        // Reject bad SHA-256 & reject non-declarative executable payload
        assertFalse(mgr.installOrUpdate(v1, "wrong-hash").first)
        assertFalse(mgr.installOrUpdate(v1.copy(declarativeOnly = false), v1.packageSha256).first)

        // Install v1 -> update to v2 -> rollback to v1 -> uninstall cleanly
        assertTrue(mgr.installOrUpdate(v1, v1.packageSha256).first)
        assertTrue(mgr.isInstalledAndEnabled(OptionalModuleManager.VISUAL_TEST_LAB_ID))

        val v2 = OptionalModuleManager.builtInVisualTestLabManifest("1.1.0")
        assertTrue(mgr.installOrUpdate(v2, v2.packageSha256).first)
        assertEquals("1.1.0", mgr.loadAll().first().manifest.version)

        assertTrue(mgr.rollback(OptionalModuleManager.VISUAL_TEST_LAB_ID).first)
        assertEquals("1.0.0", mgr.loadAll().first().manifest.version)

        assertTrue(mgr.uninstall(OptionalModuleManager.VISUAL_TEST_LAB_ID))
        assertFalse(mgr.isInstalledAndEnabled(OptionalModuleManager.VISUAL_TEST_LAB_ID))
        assertTrue(AndroidTestProfiles.PREDEFINED.size >= 3)

        // Vision routing refuses non-vision model
        val p1 = ProviderConnection("p1", "TextOnly", ApiFormat.OPENAI_COMPATIBLE, "https://api.test/v1")
        val m1 = ModelProfile("m1", "Text Model", "p1", "text-only")
        val cfg = GlobalConfigStore.defaultConfig().copy(providers = listOf(p1), modelProfiles = listOf(m1))
        val caps = listOf(ModelCapabilityProfile("p1", "text-only", p1.baseUrl, visionInput = CapabilityState.UNSUPPORTED))
        assertNull("Non-vision model must never be selected for visual review", VisualReviewCoordinator.selectVisionReviewer(cfg, caps))

        // Human-assisted screenshot request & build-identity check
        val humanReq = VisualReviewCoordinator.createHumanDeviceTestRequest(
            "proj-1", "MIS-1", "abc12345", "sha256apk", "https://github.com/r/app.apk",
            "Open Settings -> Providers", "Free filter visible", "Requires physical device VPN",
        )
        assertTrue(humanReq.preparedInstructions.contains("https://github.com/r/app.apk"))
        assertFalse(VisualReviewCoordinator.verifyHumanScreenshotSubmission("abc12345", "sha256apk", "wrong999", "sha256apk").first)
        assertTrue(VisualReviewCoordinator.verifyHumanScreenshotSubmission("abc12345", "sha256apk", "abc12345", "sha256apk").first)

        // Screenshot provenance round-trip
        val scr = ScreenshotRecord(
            projectId = "proj-1", missionId = "MIS-1", commitSha = "abc12345", apkSha256 = "sha256apk",
            scenarioId = "smoke", stepId = "home", apiLevel = 34, deviceProfile = "pixel_7",
            screenshotPath = "screenshots/home.png", screenshotSha256 = "imgsha", isEmulator = true,
        )
        val scrRt = ScreenshotRecord.fromMap(scr.toMap())
        assertEquals("sha256apk", scrRt.apkSha256)
        assertTrue(scrRt.isEmulator)
    }
}
