package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.AgentSpecializationLoadBalancer
import io.github.golshandvr.aiworkbench.autonomy.AgentTemplate
import io.github.golshandvr.aiworkbench.autonomy.AndroidLocalExecutionBackend
import io.github.golshandvr.aiworkbench.autonomy.AndroidManifestConsistencyAuditor
import io.github.golshandvr.aiworkbench.autonomy.ApiCompatibilityDiffGuard
import io.github.golshandvr.aiworkbench.autonomy.AutonomousHealthCardBuilder
import io.github.golshandvr.aiworkbench.autonomy.AutonomousProjectStore
import io.github.golshandvr.aiworkbench.autonomy.AutonomousTask
import io.github.golshandvr.aiworkbench.autonomy.BatteryThermalParallelismThrottler
import io.github.golshandvr.aiworkbench.autonomy.BilingualStringParityVerifier
import io.github.golshandvr.aiworkbench.autonomy.CacheEntryMeta
import io.github.golshandvr.aiworkbench.autonomy.CostToCompletionForecaster
import io.github.golshandvr.aiworkbench.autonomy.CrossTaskArtifactContractVerifier
import io.github.golshandvr.aiworkbench.autonomy.DeadImportDetector
import io.github.golshandvr.aiworkbench.autonomy.DeepLinkRouteValidator
import io.github.golshandvr.aiworkbench.autonomy.DeferredSyncIntent
import io.github.golshandvr.aiworkbench.autonomy.DeviceHealthSignals
import io.github.golshandvr.aiworkbench.autonomy.FailureRootCauseExplainer
import io.github.golshandvr.aiworkbench.autonomy.GlobalConfigStore
import io.github.golshandvr.aiworkbench.autonomy.HardcodedSecretScanner
import io.github.golshandvr.aiworkbench.autonomy.InMemorySecretStore
import io.github.golshandvr.aiworkbench.autonomy.IncrementalZipDeltaPackager
import io.github.golshandvr.aiworkbench.autonomy.LlmGateway
import io.github.golshandvr.aiworkbench.autonomy.LocalGitManager
import io.github.golshandvr.aiworkbench.autonomy.MissionCheckpointPlanner
import io.github.golshandvr.aiworkbench.autonomy.OfflineDeferredSyncOrchestrator
import io.github.golshandvr.aiworkbench.autonomy.ProjectAutonomousState
import io.github.golshandvr.aiworkbench.autonomy.ProjectManagerEngine
import io.github.golshandvr.aiworkbench.autonomy.ProjectSpec
import io.github.golshandvr.aiworkbench.autonomy.SmartContextWindowAllocator
import io.github.golshandvr.aiworkbench.autonomy.SmartPromptRefinementCoach
import io.github.golshandvr.aiworkbench.autonomy.StakeholderDigestGenerator
import io.github.golshandvr.aiworkbench.autonomy.StorageCacheEvictionPlanner
import io.github.golshandvr.aiworkbench.autonomy.TestCoverageGapFinder
import io.github.golshandvr.aiworkbench.autonomy.WorkerTaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MacroSprint15ProofTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `BugAudit15 regression retryFailedTasks resets errorHistory and pmReplanCount and LocalGitManager respects expectedPaths`() {
        val cfgDir = tmp.newFolder("cfg-ba15")
        val projDir = tmp.newFolder("proj-ba15")
        val cStore = GlobalConfigStore(File(cfgDir, "config.json"))
        val pStore = AutonomousProjectStore(projDir, "proj-ba15")
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(projDir, backend)
        val gw = LlmGateway(InMemorySecretStore(), sleepFn = {})
        val engine = ProjectManagerEngine(pStore, cStore, gw, backend, git)

        pStore.update { cur ->
            cur.copy(
                tasks = listOf(
                    AutonomousTask(
                        id = "T1",
                        title = "Retryable",
                        description = "Test",
                        ownerAgentId = "tpl-developer",
                        status = WorkerTaskStatus.FAILED,
                        attemptCount = 3,
                        lastError = "Old error",
                        errorHistory = listOf("Old error", "Old error"),
                        pmReplanCount = 2,
                    ),
                ),
            )
        }
        val retried = engine.retryFailedTasks()
        val t1 = retried.tasks.first()
        assertEquals(WorkerTaskStatus.QUEUED, t1.status)
        assertEquals(0, t1.attemptCount)
        assertEquals(0, t1.pmReplanCount)
        assertTrue(t1.errorHistory.isEmpty())

        // LocalGitManager expectedPaths guard: unexpected file must NOT be merged into mainFilesDir
        val ws = git.createWorkerWorkspace("T1", "ATT-1")
        File(ws.rootDir, "expected.txt").writeText("ok")
        File(ws.rootDir, "unexpected.txt").writeText("should-not-merge")
        val merge = git.mergeWorkspace(ws, "Scoped merge", expectedPaths = listOf("expected.txt"))
        assertTrue(merge.ok)
        assertTrue(File(pStore.filesDir, "expected.txt").exists())
        assertFalse(File(pStore.filesDir, "unexpected.txt").exists())
    }

    @Test
    fun `MS15-01 through MS15-05 collaboration contract allocator load balancer checkpoint and digest`() {
        val ws = tmp.newFolder("ws-ms15")
        File(ws, "App.kt").writeText("fun main() {}")
        val t1 = AutonomousTask("T1", "Build core", "Write App.kt", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.ACCEPTED, requiredFiles = listOf("App.kt"))
        val t2 = AutonomousTask("T2", "Write QA tests", "Add unit tests", ownerAgentId = "tpl-qa", status = WorkerTaskStatus.QUEUED, dependsOn = listOf("T1"))

        val ver = CrossTaskArtifactContractVerifier.verifyUpstreamOutputs(t1, ws)
        assertTrue(ver.satisfied)

        val alloc = SmartContextWindowAllocator.allocate(maxContextTokens = 32_000, hasErrors = true, skillCount = 2)
        assertTrue(alloc.errorHistoryChars > 0)
        assertTrue(alloc.totalAllocatedChars > 0)

        val dev = AgentTemplate("tpl-dev", "Dev", "developer", systemInstructions = "Code")
        val qa = AgentTemplate("tpl-qa", "QA", "qa_tester", systemInstructions = "Test")
        val best = AgentSpecializationLoadBalancer.selectBestAgent(t2, listOf(dev, qa), mapOf("tpl-dev" to 2, "tpl-qa" to 0), mapOf("tpl-qa" to 0.95))
        assertEquals("tpl-qa", best?.agentId)

        val state = ProjectAutonomousState(projectId = "p15", spec = ProjectSpec(title = "Demo15", approved = true), tasks = listOf(t1, t2))
        val cp = MissionCheckpointPlanner.createCheckpoint(state)
        assertEquals(1, cp.acceptedCount)
        assertEquals(listOf("T2"), cp.pendingFrontierIds)
        assertEquals(50, cp.estimatedProgressPct)

        val digest = StakeholderDigestGenerator.buildDigest(state)
        assertTrue(digest.contains("Demo15"))
        assertTrue(digest.contains("1/2"))
    }

    @Test
    fun `MS15-06 through MS15-10 manifest dead-import secret-scan api-diff and coverage-gap`() {
        val man = AndroidManifestConsistencyAuditor.audit("<manifest><application android:usesCleartextTraffic=\"true\"><activity android:name=\".Main\"/></application></manifest>", usesNetworkClient = true)
        assertFalse(man.ok)
        assertEquals(3, man.warnings.size)

        val dead = DeadImportDetector.scanKotlinSource("import java.io.File\nimport java.util.UUID\nclass A { val f = File(\"x\") }")
        assertEquals(listOf("java.util.UUID"), dead.unusedImports)

        val secrets = HardcodedSecretScanner.scanFiles(mapOf("Config.kt" to "val key = \"ghp_1234567890abcdefghijklmnop\""))
        assertEquals(1, secrets.size)
        assertEquals("GITHUB_PAT", secrets.first().ruleName)

        val diff = ApiCompatibilityDiffGuard.compareKotlinApi("fun stable(a: Int) = a\nfun removed() = 1", "fun stable(a: Int) = a\nfun added() = 2")
        assertFalse(diff.compatible)
        assertEquals(listOf("removed()"), diff.removedSignatures)
        assertEquals(listOf("added()"), diff.addedSignatures)

        val cov = TestCoverageGapFinder.analyze(listOf("src/Engine.kt", "src/Router.kt"), listOf("test/EngineTest.kt"))
        assertEquals(listOf("Router"), cov.uncoveredModules)
        assertEquals(50, cov.coveragePercent)
    }

    @Test
    fun `MS15-11 through MS15-15 thermal throttle offline sync delta zip cache eviction and deep-link`() {
        val thr = BatteryThermalParallelismThrottler.recommend(4, DeviceHealthSignals(batteryPercent = 12, isCharging = false, thermalStatusSevere = false, isMeteredNetwork = false))
        assertEquals(1, thr.recommendedParallelWorkers)
        assertTrue(thr.pauseBackgroundSync)

        val plan = OfflineDeferredSyncOrchestrator.buildReplayPlan(
            listOf(
                DeferredSyncIntent("1", "push_branch", "main", 100L),
                DeferredSyncIntent("2", "push_branch", "main", 200L),
                DeferredSyncIntent("3", "trigger_ci", "build.yml", 300L),
            ),
        )
        assertEquals(2, plan.deduplicatedIntents.size)
        assertEquals(1, plan.droppedDuplicates)

        val delta = IncrementalZipDeltaPackager.computeDelta(mapOf("a.kt" to "h1", "b.kt" to "h2_new"), mapOf("a.kt" to "h1", "b.kt" to "h2_old"))
        assertEquals(listOf("b.kt"), delta.changedFiles)
        assertEquals(50, delta.savingsPercent)

        val evict = StorageCacheEvictionPlanner.planEviction(
            listOf(
                CacheEntryMeta("old.bak", 500L, ageHours = 72, isProtected = false),
                CacheEntryMeta("active.kt", 500L, ageHours = 1, isProtected = true),
            ),
            maxCacheBytes = 600L,
        )
        assertEquals(listOf("old.bak"), evict.evictPaths)
        assertEquals(500L, evict.reclaimableBytes)

        assertTrue(DeepLinkRouteValidator.validate("aiwb://workspace/proj-1").valid)
        assertFalse(DeepLinkRouteValidator.validate("aiwb://workspace/../secret").valid)
    }

    @Test
    fun `MS15-16 through MS15-20 failure explainer cost forecast bilingual parity prompt coach and health card`() {
        val exp = FailureRootCauseExplainer.explain("HTTP 429 rate limit exceeded")
        assertEquals("Provider Rate Limit", exp.categoryLabel)

        val state = ProjectAutonomousState(
            projectId = "p15",
            spec = ProjectSpec(title = "Demo", approved = true),
            tasks = listOf(
                AutonomousTask("T1", "A", "A", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.ACCEPTED),
                AutonomousTask("T2", "B", "B", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.QUEUED),
            ),
        )
        val forecast = CostToCompletionForecaster.forecast(state)
        assertEquals(1, forecast.remainingTasks)
        assertFalse(forecast.exceedsBudget)

        val parity = BilingualStringParityVerifier.verify(
            "<resources><string name=\"hi\">Hello %s</string></resources>",
            "<resources><string name=\"hi\">سلام %s</string></resources>",
        )
        assertTrue(parity.ok)

        val advice = SmartPromptRefinementCoach.evaluatePrompt("Make an app")
        assertTrue(advice.clarityScore < 60)
        assertTrue(advice.suggestedQuestions.isNotEmpty())

        val card = AutonomousHealthCardBuilder.build(state, secretHits = 0, coveragePercent = 90)
        assertTrue(card.score >= 70)
        assertTrue(card.summary.contains("Health"))
    }
}
