package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.AgentTemplate
import io.github.golshandvr.aiworkbench.autonomy.AndroidLocalExecutionBackend
import io.github.golshandvr.aiworkbench.autonomy.ApiFormat
import io.github.golshandvr.aiworkbench.autonomy.AutonomousProjectStore
import io.github.golshandvr.aiworkbench.autonomy.AutonomousTask
import io.github.golshandvr.aiworkbench.autonomy.ExecutionEvent
import io.github.golshandvr.aiworkbench.autonomy.FailureCategory
import io.github.golshandvr.aiworkbench.autonomy.GlobalAutonomyConfig
import io.github.golshandvr.aiworkbench.autonomy.GlobalConfigStore
import io.github.golshandvr.aiworkbench.autonomy.HttpRequestSpec
import io.github.golshandvr.aiworkbench.autonomy.HttpResponseData
import io.github.golshandvr.aiworkbench.autonomy.HttpTransport
import io.github.golshandvr.aiworkbench.autonomy.InMemorySecretStore
import io.github.golshandvr.aiworkbench.autonomy.LlmErrorKind
import io.github.golshandvr.aiworkbench.autonomy.LlmException
import io.github.golshandvr.aiworkbench.autonomy.LlmGateway
import io.github.golshandvr.aiworkbench.autonomy.LocalGitManager
import io.github.golshandvr.aiworkbench.autonomy.ModelProfile
import io.github.golshandvr.aiworkbench.autonomy.ProblemClassifier
import io.github.golshandvr.aiworkbench.autonomy.ProblemSeverity
import io.github.golshandvr.aiworkbench.autonomy.ProjectAutonomousState
import io.github.golshandvr.aiworkbench.autonomy.ProjectHealthAudit
import io.github.golshandvr.aiworkbench.autonomy.ProjectManagerEngine
import io.github.golshandvr.aiworkbench.autonomy.ProjectReadinessCheck
import io.github.golshandvr.aiworkbench.autonomy.ProjectSpec
import io.github.golshandvr.aiworkbench.autonomy.ProviderConnection
import io.github.golshandvr.aiworkbench.autonomy.ProviderQuotaStatus
import io.github.golshandvr.aiworkbench.autonomy.RecoveryActionId
import io.github.golshandvr.aiworkbench.autonomy.SmartNextActionEngine
import io.github.golshandvr.aiworkbench.autonomy.WorkerRuntime
import io.github.golshandvr.aiworkbench.autonomy.WorkerTaskStatus
import io.github.golshandvr.aiworkbench.core.StrictJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * Dedicated error-recovery, readiness, smart-next-action, watchdog, failover-in-planning,
 * actionable health audit, and bounded-history test suite (v4.7.0).
 */
class ProblemRecoveryAndAutomationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `invalid api key is non-retryable and directs user to settings instead of retry`() {
        val err = LlmException(LlmErrorKind.AUTH_FAILED, "Invalid API key provided", httpCode = 401, retryable = false)
        val prob = ProblemClassifier.fromThrowable(err, "Send PM chat", "demo")
        assertEquals("API_AUTH_FAILED", prob.code)
        assertFalse("Invalid API key must not be marked retryable", prob.retryable)
        assertEquals(RecoveryActionId.OPEN_PROVIDER_SETTINGS, prob.primaryAction.id)
        assertTrue(prob.dataSafetyNote.contains("safe", ignoreCase = true))
        assertTrue(prob.diagnosticId.startsWith("DIAG-"))
    }

    @Test
    fun `rate limit, credits, tool unsupported, scope violation, conflict, and storage full classify accurately`() {
        val futureReset = System.currentTimeMillis() + 15 * 60_000L
        val rl = ProblemClassifier.fromThrowable(
            LlmException(LlmErrorKind.RATE_LIMITED, "429 limit", httpCode = 429),
            quotaResetMs = futureReset,
        )
        assertEquals("API_RATE_LIMITED", rl.code)
        assertTrue(rl.explanation.contains("reset in about"))
        assertEquals(RecoveryActionId.OPEN_PROVIDER_SETTINGS, rl.primaryAction.id)

        val noCredits = ProblemClassifier.fromThrowable(LlmException(LlmErrorKind.INSUFFICIENT_CREDITS, "402 credits", httpCode = 402))
        assertEquals("API_NO_CREDITS", noCredits.code)
        assertFalse(noCredits.retryable)

        val noTools = ProblemClassifier.fromThrowable(LlmException(LlmErrorKind.INVALID_RESPONSE, "Model does not support tool calling"))
        assertEquals("API_TOOLS_UNSUPPORTED", noTools.code)
        assertFalse(noTools.retryable)

        val scopeTask = AutonomousTask(
            id = "T2", title = "Edit core", description = "d",
            ownerAgentId = "tpl-developer", status = WorkerTaskStatus.FAILED,
            failureCategory = FailureCategory.SCOPE_VIOLATION.wire,
            lastError = "Path 'README.md' is outside allowed write scope",
            allowedPaths = listOf("src/**"),
        )
        val scopeProb = ProblemClassifier.fromTaskFailure(scopeTask, "demo")
        assertEquals("TASK_PERMISSION_SCOPE", scopeProb.code)
        assertFalse(scopeProb.retryable)
        assertEquals(RecoveryActionId.OPEN_TEAM_TAB, scopeProb.primaryAction.id)

        val conflictTask = scopeTask.copy(failureCategory = FailureCategory.CONFLICT.wire, lastError = "Merge conflict in App.kt")
        val conflictProb = ProblemClassifier.fromTaskFailure(conflictTask, "demo")
        assertEquals("GIT_MERGE_CONFLICT", conflictProb.code)
        assertTrue(conflictProb.retryable)

        val diskFull = ProblemClassifier.fromThrowable(IOException("write failed: ENOSPC (No space left on device)"))
        assertEquals("DEV_STORAGE_FULL", diskFull.code)
        assertFalse(diskFull.retryable)
        assertEquals(ProblemSeverity.BLOCKING_ERROR, diskFull.severity)
    }

    @Test
    fun `readiness check and smart next action engine detect missing keys, cooldown, and interrupted tasks`() {
        val p1 = ProviderConnection("p1", "OpenRouter", ApiFormat.OPENAI_COMPATIBLE, "https://openrouter.ai/api/v1")
        val m1 = ModelProfile("m1", "OR Free", "p1", "llama-free")
        val cfg = GlobalConfigStore.defaultConfig().copy(providers = listOf(p1), modelProfiles = listOf(m1))
        val st = ProjectAutonomousState(projectId = "proj-1", spec = ProjectSpec(title = "Demo", summary = "S", approved = true))

        // 1. Missing API key blocks readiness
        val rNoKey = ProjectReadinessCheck.evaluate(st, cfg, tmp.root, hasApiKey = { false })
        assertFalse(rNoKey.ready)
        assertEquals("READY_MISSING_API_KEY", rNoKey.blockers.first().code)

        // 2. All providers in cooldown blocks readiness
        val cooledCfg = cfg.copy(
            providers = listOf(p1.copy(quota = ProviderQuotaStatus(cooldownUntilEpochMs = System.currentTimeMillis() + 120_000L))),
        )
        val rCooled = ProjectReadinessCheck.evaluate(st, cooledCfg, tmp.root, hasApiKey = { true })
        assertFalse(rCooled.ready)
        assertEquals("READY_ALL_PROVIDERS_COOLDOWN", rCooled.blockers.first().code)

        // 3. Interrupted RUNNING task while !isRunning surfaces recovery action
        val interruptedState = st.copy(
            tasks = listOf(AutonomousTask("T1", "Build UI", "d", ownerAgentId = "tpl-developer", status = WorkerTaskStatus.RUNNING)),
        )
        val rec = SmartNextActionEngine.evaluate(
            projectId = "proj-1",
            state = interruptedState,
            config = cfg,
            isRunning = false,
            hasApiKey = { true },
        )
        assertEquals(RecoveryActionId.RESUME_INTERRUPTED_TASKS, rec.primaryAction.id)
        assertNotNull(rec.activeProblem)
        assertEquals("LIFECYCLE_INTERRUPTED", rec.activeProblem!!.code)
    }

    @Test
    fun `health audit never claims healthy on empty workspace and produces actionable findings`() {
        val dir = tmp.newFolder("empty-health")
        val backend = AndroidLocalExecutionBackend()
        val st = ProjectAutonomousState(projectId = "empty")

        val emptyReport = ProjectHealthAudit.analyze(st, dir, backend)
        assertEquals("NOT_VERIFIED", emptyReport.grade)
        assertFalse(emptyReport.syntaxOk)
        assertTrue(emptyReport.unknownConditions.isNotEmpty())

        // Write invalid JSON and verify it shows under verifiedFailures with a direct fix action
        backend.writeFile(dir, "broken.json", "{ bad json ")
        val brokenReport = ProjectHealthAudit.analyze(st, dir, backend)
        assertEquals("NEEDS_ATTENTION", brokenReport.grade)
        assertTrue(brokenReport.verifiedFailures.any { it.id == "H-JSON" && it.recoveryAction != null })
    }

    @Test
    fun `worker watchdog stops repeated identical tool call loops instead of burning all 12 turns`() {
        val projDir = tmp.newFolder("watchdog-proj")
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(projDir, backend)
        val secrets = InMemorySecretStore().apply { put("p1", "sk-test-1234567890") }
        val prov = ProviderConnection("p1", "Test", ApiFormat.OPENAI_COMPATIBLE, "https://mock.local/v1")
        val prof = ModelProfile("m1", "Mock", "p1", "mock-model")

        var apiCalls = 0
        val gw = LlmGateway(
            secrets = secrets,
            transport = object : HttpTransport {
                override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                    apiCalls++
                    val body = StrictJson.stringify(
                        linkedMapOf<String, Any?>(
                            "choices" to listOf(
                                linkedMapOf(
                                    "message" to linkedMapOf(
                                        "role" to "assistant",
                                        "content" to "",
                                        "tool_calls" to listOf(
                                            linkedMapOf(
                                                "id" to "call_$apiCalls",
                                                "type" to "function",
                                                "function" to linkedMapOf("name" to "list_files", "arguments" to """{"path":"."}"""),
                                            ),
                                        ),
                                    ),
                                    "finish_reason" to "tool_calls",
                                ),
                            ),
                        ),
                    )
                    return HttpResponseData(200, body)
                }
            },
            sleepFn = {},
        )

        val runtime = WorkerRuntime(gw, backend, git, maxToolTurns = 12)
        val st = ProjectAutonomousState(projectId = "watchdog-proj")
        val task = AutonomousTask("T1", "Looping task", "d", ownerAgentId = "tpl-developer", requiredFiles = listOf("a.kt"))
        val agent = GlobalConfigStore.defaultAgentTemplates().first { it.id == "tpl-developer" }

        val res = runtime.executeTask(st, task, agent, prov, prof, emptyList())
        assertEquals(WorkerTaskStatus.FAILED, res.status)
        assertTrue("Watchdog should stop loop well before 12 turns (got $apiCalls)", apiCalls <= 3)
        assertTrue(res.error.contains("Watchdog", ignoreCase = true))
    }

    @Test
    fun `generateDevelopmentPlan automatically fails over to backup provider on HTTP 429`() {
        val projDir = tmp.newFolder("plan-failover")
        val cfgFile = File(tmp.root, "cfg-failover.json")
        val pStore = AutonomousProjectStore(projDir, "plan-failover")
        val cStore = GlobalConfigStore(cfgFile)
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(projDir, backend)
        val secrets = InMemorySecretStore().apply {
            put("p-a", "sk-a-1234567890")
            put("p-b", "sk-b-9876543210")
        }
        val pA = ProviderConnection("p-a", "Primary", ApiFormat.OPENAI_COMPATIBLE, "https://primary.local/v1", priority = 10)
        val pB = ProviderConnection("p-b", "Backup", ApiFormat.OPENAI_COMPATIBLE, "https://backup.local/v1", priority = 20)
        val mA = ModelProfile("m-a", "Model A", "p-a", "mod-a")
        val mB = ModelProfile("m-b", "Model B", "p-b", "mod-b")
        cStore.update { it.copy(providers = listOf(pA, pB), modelProfiles = listOf(mA, mB), defaultManagerProfileId = "m-a", autoFailover = true) }
        pStore.update { it.copy(spec = ProjectSpec(title = "Calc", summary = "Offline calculator", approved = true)) }

        val gw = LlmGateway(
            secrets = secrets,
            transport = object : HttpTransport {
                override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                    if (req.url.startsWith("https://primary.local")) {
                        return HttpResponseData(429, """{"error":{"message":"free-models-per-day exceeded"}}""")
                    }
                    val planJson = """{"tasks":[{"id":"T1","title":"Create Calc","description":"Build Calc","owner_agent_id":"tpl-developer","required_files":["src/Calc.kt"],"allowed_paths":["*"]}]}"""
                    val body = StrictJson.stringify(
                        linkedMapOf<String, Any?>(
                            "choices" to listOf(linkedMapOf("message" to linkedMapOf("role" to "assistant", "content" to planJson), "finish_reason" to "stop")),
                        ),
                    )
                    return HttpResponseData(200, body)
                }
            },
            sleepFn = {},
        )

        val engine = ProjectManagerEngine(pStore, cStore, gw, backend, git)
        val tasks = engine.generateDevelopmentPlan()
        assertEquals(1, tasks.size)
        assertEquals("T1", tasks.first().id)
    }

    @Test
    fun `project store bounds event history to MAX_EVENTS and health audit scales on 50 files`() {
        val projDir = tmp.newFolder("perf-proj")
        val store = AutonomousProjectStore(projDir, "perf-proj")
        val manyEvents = (1..360).map { i ->
            ExecutionEvent("EVT-$i", "2026-12-05T00:00:00Z", "perf-proj", type = "progress", message = "Event $i")
        }
        val saved = store.update { it.copy(events = manyEvents) }
        assertEquals(AutonomousProjectStore.MAX_EVENTS, saved.events.size)
        assertEquals("EVT-360", saved.events.last().id)

        val backend = AndroidLocalExecutionBackend()
        for (i in 1..50) {
            backend.writeFile(store.filesDir, "src/File$i.kt", "class File$i { fun run(): Int = $i }\n")
        }
        val t0 = System.nanoTime()
        val report = ProjectHealthAudit.analyze(saved, store.filesDir, backend)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertTrue(report.syntaxOk)
        assertEquals(50, report.fileCount)
        assertTrue("50-file health audit should finish well under 2000ms (took ${elapsedMs}ms)", elapsedMs < 2000L)
    }
}
