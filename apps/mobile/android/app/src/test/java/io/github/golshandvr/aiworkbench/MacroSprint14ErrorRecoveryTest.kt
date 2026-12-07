package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.AgentObservabilityStore
import io.github.golshandvr.aiworkbench.autonomy.AgentTemplate
import io.github.golshandvr.aiworkbench.autonomy.AndroidLocalExecutionBackend
import io.github.golshandvr.aiworkbench.autonomy.ApiFormat
import io.github.golshandvr.aiworkbench.autonomy.AutonomousProjectStore
import io.github.golshandvr.aiworkbench.autonomy.AutonomousTask
import io.github.golshandvr.aiworkbench.autonomy.DependencyDeadlockAutoBreaker
import io.github.golshandvr.aiworkbench.autonomy.DeterministicMissionFallbackRepairer
import io.github.golshandvr.aiworkbench.autonomy.ErrorContextDiffExtractor
import io.github.golshandvr.aiworkbench.autonomy.ErrorSignatureFingerprinter
import io.github.golshandvr.aiworkbench.autonomy.ErrorTrajectory
import io.github.golshandvr.aiworkbench.autonomy.ExecutionSupervisor
import io.github.golshandvr.aiworkbench.autonomy.ExplainableHealingTimeline
import io.github.golshandvr.aiworkbench.autonomy.FailureAntiPatternRegistry
import io.github.golshandvr.aiworkbench.autonomy.FailureCategory
import io.github.golshandvr.aiworkbench.autonomy.FlakyApiCircuitRerouter
import io.github.golshandvr.aiworkbench.autonomy.GlobalConfigStore
import io.github.golshandvr.aiworkbench.autonomy.HttpRequestSpec
import io.github.golshandvr.aiworkbench.autonomy.HttpResponseData
import io.github.golshandvr.aiworkbench.autonomy.HttpTransport
import io.github.golshandvr.aiworkbench.autonomy.IdenticalErrorLoopBreaker
import io.github.golshandvr.aiworkbench.autonomy.InMemorySecretStore
import io.github.golshandvr.aiworkbench.autonomy.LlmGateway
import io.github.golshandvr.aiworkbench.autonomy.LocalGitManager
import io.github.golshandvr.aiworkbench.autonomy.LoopBreakVerdict
import io.github.golshandvr.aiworkbench.autonomy.MissionMapPatch
import io.github.golshandvr.aiworkbench.autonomy.MissionMapPatchEngine
import io.github.golshandvr.aiworkbench.autonomy.MissionPatchOperation
import io.github.golshandvr.aiworkbench.autonomy.MissingFilePrerequisiteInjector
import io.github.golshandvr.aiworkbench.autonomy.ModelProfile
import io.github.golshandvr.aiworkbench.autonomy.ModelTierEscalator
import io.github.golshandvr.aiworkbench.autonomy.MultiAttemptTrajectoryAnalyzer
import io.github.golshandvr.aiworkbench.autonomy.PartialProgressSalvager
import io.github.golshandvr.aiworkbench.autonomy.ProjectAutonomousState
import io.github.golshandvr.aiworkbench.autonomy.ProjectManagerEngine
import io.github.golshandvr.aiworkbench.autonomy.ProjectSpec
import io.github.golshandvr.aiworkbench.autonomy.ProviderConnection
import io.github.golshandvr.aiworkbench.autonomy.StuckTaskBudgetWatchdog
import io.github.golshandvr.aiworkbench.autonomy.SupervisorAction
import io.github.golshandvr.aiworkbench.autonomy.TaskFeasibilityPreflightValidator
import io.github.golshandvr.aiworkbench.autonomy.TaskScheduler
import io.github.golshandvr.aiworkbench.autonomy.ToolPermissionAutoNegotiator
import io.github.golshandvr.aiworkbench.autonomy.ValidationCommandAutoSynthesizer
import io.github.golshandvr.aiworkbench.autonomy.WorkerExecutionResult
import io.github.golshandvr.aiworkbench.autonomy.WorkerTaskStatus
import io.github.golshandvr.aiworkbench.autonomy.WorkerWorkspace
import io.github.golshandvr.aiworkbench.autonomy.WorkspaceRegressionGuard
import io.github.golshandvr.aiworkbench.autonomy.ZeroTouchAutoResumeController
import io.github.golshandvr.aiworkbench.core.StrictJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MacroSprint14ErrorRecoveryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun openAiReply(content: String): HttpResponseData {
        val body = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "choices" to listOf(
                    linkedMapOf<String, Any?>(
                        "message" to linkedMapOf<String, Any?>("role" to "assistant", "content" to content),
                        "finish_reason" to "stop",
                    ),
                ),
                "usage" to linkedMapOf<String, Any?>("prompt_tokens" to 80, "completion_tokens" to 40, "total_tokens" to 120),
            ),
        )
        return HttpResponseData(200, body)
    }

    private fun openAiToolCall(toolName: String, argsJson: String): HttpResponseData {
        val body = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "choices" to listOf(
                    linkedMapOf<String, Any?>(
                        "message" to linkedMapOf<String, Any?>(
                            "role" to "assistant",
                            "content" to "",
                            "tool_calls" to listOf(
                                linkedMapOf<String, Any?>(
                                    "id" to "call-1",
                                    "type" to "function",
                                    "function" to linkedMapOf<String, Any?>("name" to toolName, "arguments" to argsJson),
                                ),
                            ),
                        ),
                        "finish_reason" to "tool_calls",
                    ),
                ),
                "usage" to linkedMapOf<String, Any?>("prompt_tokens" to 60, "completion_tokens" to 30, "total_tokens" to 90),
            ),
        )
        return HttpResponseData(200, body)
    }

    @Test
    fun `E2E impossible task triggers Supervisor to PM live replan rewires downstream DAG and completes automatically`() {
        val cfgDir = tmp.newFolder("cfg-e2e")
        val projDir = tmp.newFolder("proj-e2e")
        val cStore = GlobalConfigStore(File(cfgDir, "config.json"))
        val prov = ProviderConnection("prov-1", "MockAI", ApiFormat.OPENAI_COMPATIBLE, "https://api.example.com/v1")
        val prof = ModelProfile("prof-1", "MockModel", "prov-1", "mock-pro")
        cStore.update { cur ->
            cur.copy(
                providers = listOf(prov),
                modelProfiles = listOf(prof),
                defaultManagerProfileId = "prof-1",
            )
        }
        val secrets = InMemorySecretStore().apply { put("prov-1", "sk-test-123456") }
        val pStore = AutonomousProjectStore(projDir, "proj-e2e")
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(projDir, backend)
        val obs = AgentObservabilityStore(projDir)

        // Setup: T1 is an IMPOSSIBLE task (only wants app-debug.apk on Android), T2 depends on T1!
        pStore.update { cur ->
            cur.copy(
                spec = ProjectSpec(title = "Demo", summary = "Demo", approved = true),
                tasks = listOf(
                    AutonomousTask(
                        id = "T1",
                        title = "Compile APK locally on phone",
                        description = "Compile app-debug.apk locally",
                        ownerAgentId = "tpl-developer",
                        status = WorkerTaskStatus.QUEUED,
                        requiredFiles = listOf("app/build/outputs/apk/debug/app-debug.apk"),
                        validationCommand = "./gradlew assembleDebug",
                    ),
                    AutonomousTask(
                        id = "T2",
                        title = "Write README",
                        description = "Create README.md",
                        ownerAgentId = "tpl-developer",
                        status = WorkerTaskStatus.QUEUED,
                        dependsOn = listOf("T1"),
                        requiredFiles = listOf("README.md"),
                        validationCommand = "check-files",
                    ),
                ),
            )
        }

        var pmReplanCalled = false
        var workerStep = 0
        val transport = object : HttpTransport {
            override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                val payload = req.body.orEmpty()
                if (payload.contains("URGENT MISSION MAP REPAIR REQUEST")) {
                    pmReplanCalled = true
                    val patchJson = StrictJson.stringify(
                        linkedMapOf<String, Any?>(
                            "operation" to "skip_and_rewire",
                            "rationale" to "Local APK compilation is impossible on Android; skipping T1 and unblocking T2.",
                            "replacement_tasks" to emptyList<Any>(),
                        ),
                    )
                    return openAiReply(patchJson)
                }
                workerStep++
                return if (workerStep == 1) {
                    openAiToolCall(
                        "write_file",
                        StrictJson.stringify(linkedMapOf<String, Any?>("path" to "README.md", "content" to "# Demo\nBuilt autonomously.")),
                    )
                } else {
                    openAiToolCall(
                        "complete_task",
                        StrictJson.stringify(linkedMapOf<String, Any?>("summary" to "Wrote README.md cleanly.")),
                    )
                }
            }
        }

        val gw = LlmGateway(secrets, transport, sleepFn = {})
        val engine = ProjectManagerEngine(pStore, cStore, gw, backend, git, observabilityStore = obs)

        val summary = engine.runAutonomousCycle()
        val finalState = pStore.load()
        val t1 = finalState.tasks.first { it.id == "T1" }
        val t2 = finalState.tasks.first { it.id == "T2" }

        assertTrue("PM live replan must have been invoked", pmReplanCalled)
        assertEquals(WorkerTaskStatus.CANCELLED, t1.status)
        assertEquals(WorkerTaskStatus.ACCEPTED, t2.status)
        assertTrue("T2 dependsOn must be rewired away from T1", t2.dependsOn.isEmpty())
        assertTrue("T2 must be in completed summary", "T2" in summary.completedTasks)
        assertTrue(
            "PM Chat must contain explainable self-heal report",
            finalState.conversations.any { it.content.contains("Autonomous Self-Heal Report") },
        )
        assertTrue("README.md must be merged into workspace", File(pStore.filesDir, "README.md").exists())
    }

    @Test
    fun `E2E pre-existing FAILED prerequisite auto-recovers via Zero-Touch Controller with deterministic fallback`() {
        val cfgDir = tmp.newFolder("cfg-fallback")
        val projDir = tmp.newFolder("proj-fallback")
        val cStore = GlobalConfigStore(File(cfgDir, "config.json"))
        val prov = ProviderConnection("prov-1", "MockAI", ApiFormat.OPENAI_COMPATIBLE, "https://api.example.com/v1")
        val prof = ModelProfile("prof-1", "MockModel", "prov-1", "mock-pro")
        cStore.update { cur ->
            cur.copy(
                providers = listOf(prov),
                modelProfiles = listOf(prof),
                defaultManagerProfileId = "prof-1",
            )
        }
        val secrets = InMemorySecretStore().apply { put("prov-1", "sk-test-123456") }
        val pStore = AutonomousProjectStore(projDir, "proj-fallback")
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(projDir, backend)

        // T1 is already FAILED from a prior run; T2 depends on T1 and is QUEUED
        pStore.update { cur ->
            cur.copy(
                spec = ProjectSpec(title = "Fallback Demo", summary = "Demo", approved = true),
                tasks = listOf(
                    AutonomousTask(
                        id = "T1",
                        title = "Impossible step",
                        description = "Run ./gradlew",
                        ownerAgentId = "tpl-developer",
                        status = WorkerTaskStatus.FAILED,
                        lastError = "cannot execute './gradlew': not supported on android",
                        requiredFiles = listOf("app-debug.apk"),
                    ),
                    AutonomousTask(
                        id = "T2",
                        title = "Write notes",
                        description = "Create NOTES.md",
                        ownerAgentId = "tpl-developer",
                        status = WorkerTaskStatus.QUEUED,
                        dependsOn = listOf("T1"),
                        requiredFiles = listOf("NOTES.md"),
                        validationCommand = "check-files",
                    ),
                ),
            )
        }

        var workerStep = 0
        val transport = object : HttpTransport {
            override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                val payload = req.body.orEmpty()
                // Simulate PM LLM returning unparseable garbage so ERR-09 deterministic fallback kicks in!
                if (payload.contains("URGENT MISSION MAP REPAIR REQUEST")) {
                    return openAiReply("not valid json at all")
                }
                workerStep++
                return if (workerStep == 1) {
                    openAiToolCall(
                        "write_file",
                        StrictJson.stringify(linkedMapOf<String, Any?>("path" to "NOTES.md", "content" to "Recovered automatically.")),
                    )
                } else {
                    openAiToolCall(
                        "complete_task",
                        StrictJson.stringify(linkedMapOf<String, Any?>("summary" to "Done.")),
                    )
                }
            }
        }

        val engine = ProjectManagerEngine(pStore, cStore, LlmGateway(secrets, transport, sleepFn = {}), backend, git)
        val summary = engine.runAutonomousCycle()
        val finalState = pStore.load()

        assertEquals(WorkerTaskStatus.CANCELLED, finalState.tasks.first { it.id == "T1" }.status)
        assertEquals(WorkerTaskStatus.ACCEPTED, finalState.tasks.first { it.id == "T2" }.status)
        assertTrue("T2" in summary.completedTasks)
    }

    @Test
    fun `ERR-01 ERR-02 ERR-04 ERR-05 fingerprint loop breaker trajectory and diff extraction`() {
        val sig1 = ErrorSignatureFingerprinter.fingerprint("Attempt ATT-12ab34cd failed at src/Main.kt:42:10 at 2026-12-07T10:11:12Z", "validation_failed")
        val sig2 = ErrorSignatureFingerprinter.fingerprint("Attempt ATT-99ff00ee failed at src/Main.kt:88:3 at 2026-12-07T10:15:00Z", "validation_failed")
        assertEquals("Normalized fingerprints must match across line/timestamp noise", sig1.fingerprint, sig2.fingerprint)
        assertEquals("src/Main.kt", sig1.referencedPath)

        val loopDec = IdenticalErrorLoopBreaker.evaluate(
            previousErrors = listOf("Missing file src/Foo.kt at ATT-1111"),
            currentError = "Missing file src/Foo.kt at ATT-2222",
            category = "missing_deliverable",
        )
        assertEquals(LoopBreakVerdict.ESCALATE_TO_PM_REPLAN, loopDec.verdict)

        val oscDec = IdenticalErrorLoopBreaker.evaluate(
            previousErrors = listOf("Error A", "Error B"),
            currentError = "Error A",
            category = "validation_failed",
        )
        assertEquals(LoopBreakVerdict.ESCALATE_TO_PM_REPLAN, oscDec.verdict)
        assertTrue(oscDec.oscillating)

        val stagnant = MultiAttemptTrajectoryAnalyzer.analyze(listOf("Same error"), "Same error", "validation_failed")
        assertEquals(ErrorTrajectory.STAGNANT, stagnant.trajectory)
        assertTrue(stagnant.recommendPmReplan)

        val ctx = ErrorContextDiffExtractor.extract("Syntax error in src/App.kt:3 near 'brokenVal'") {
            "line1\nline2\nval brokenVal =\nline4"
        }
        assertEquals("src/App.kt", ctx.filePath)
        assertEquals(3, ctx.lineNumber)
        assertEquals("brokenVal", ctx.symbolOrToken)
        assertTrue(ctx.surroundingSnippet.contains(">> 3 | val brokenVal ="))
    }

    @Test
    fun `ERR-02 live supervisor breaks identical-error loop into COORDINATE_WITH_PM`() {
        val ws = tmp.newFolder("ws-sup")
        val task = AutonomousTask(
            id = "T5",
            title = "Patch missing engine",
            description = "Modify src/NonExistent.kt",
            ownerAgentId = "tpl-developer",
            attemptCount = 2,
            errorHistory = listOf("File not found: src/NonExistent.kt"),
        )
        val downstream = AutonomousTask(
            id = "T6",
            title = "Test engine",
            description = "Verify engine",
            ownerAgentId = "tpl-developer",
            status = WorkerTaskStatus.QUEUED,
            dependsOn = listOf("T5"),
        )
        val state = ProjectAutonomousState(projectId = "p1", tasks = listOf(task, downstream))
        val res = WorkerExecutionResult(
            taskId = "T5",
            attemptId = "ATT-2",
            expectedRevision = 1,
            status = WorkerTaskStatus.FAILED,
            workspace = WorkerWorkspace("T5", "ATT-2", "aiwb/task-t5", ws, emptyMap()),
            changedFiles = emptyList(),
            diffs = emptyMap(),
            validationResult = null,
            qualityReport = null,
            error = "File not found: src/NonExistent.kt",
            failureCategory = FailureCategory.MISSING_DELIVERABLE,
        )

        val intervention = ExecutionSupervisor.diagnoseAndIntervene(task, res, state, emptyMap(), ws)
        assertEquals(SupervisorAction.COORDINATE_WITH_PM, intervention.action)
        assertNotNull(intervention.pmReplanBrief)
        assertEquals(listOf("T6"), intervention.pmReplanBrief?.transitiveDependents)
    }

    @Test
    fun `ERR-03 ERR-07 ERR-08 ERR-09 ERR-10 preflight split-rewire missing-file injector and zero-touch controller`() {
        val readOnlyReviewer = AgentTemplate("tpl-rev", "Reviewer", "reviewer", systemInstructions = "Review", allowedTools = listOf("read_file", "complete_task"))
        val dev = AgentTemplate("tpl-dev", "Developer", "developer", systemInstructions = "Code")
        val badTask = AutonomousTask(
            id = "T1",
            title = "Update config",
            description = "Edit config.json",
            ownerAgentId = "tpl-rev",
            dependsOn = listOf("T999"),
            requiredFiles = listOf("config.json", "out.apk"),
            validationCommand = "./gradlew test",
        )
        val preflight = TaskFeasibilityPreflightValidator.validateAndPreHeal(
            task = badTask,
            allTasks = listOf(badTask),
            workspaceFiles = listOf("config.json"),
            agents = mapOf(readOnlyReviewer.id to readOnlyReviewer, dev.id to dev),
        )
        assertTrue(preflight.autoFixed)
        assertFalse(preflight.requiresPmReplan)
        assertEquals(listOf("config.json"), preflight.task.requiredFiles)
        assertEquals("validate-json", preflight.task.validationCommand)
        assertEquals("tpl-dev", preflight.task.ownerAgentId)
        assertTrue(preflight.task.dependsOn.isEmpty())

        // ERR-07: SPLIT_AND_REPLACE rewires downstream T2 -> leaf T4 and unblocks PAUSED T2
        val t1 = AutonomousTask(id = "T1", title = "Big", description = "Big", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.FAILED)
        val t2 = AutonomousTask(id = "T2", title = "After", description = "After", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.PAUSED, dependsOn = listOf("T1"), lastError = "Blocked: Prerequisite T1 failed")
        val t3 = AutonomousTask(id = "T3", title = "Part 1", description = "P1", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.QUEUED)
        val t4 = AutonomousTask(id = "T4", title = "Part 2", description = "P2", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.QUEUED, dependsOn = listOf("T3"))
        val patch = MissionMapPatch(MissionPatchOperation.SPLIT_AND_REPLACE, "Split T1", listOf(t3, t4), "pm_llm")
        val applied = MissionMapPatchEngine.applyPatch(listOf(t1, t2), "T1", patch)
        val updatedT2 = applied.updatedTasks.first { it.id == "T2" }
        assertEquals(listOf("T4"), updatedT2.dependsOn)
        assertEquals(WorkerTaskStatus.QUEUED, updatedT2.status)
        assertTrue("T2" in applied.rewiredTaskIds)
        assertTrue("T2" in applied.unblockedTaskIds)

        // ERR-08: Missing-file fuzzy match & prerequisite synthesis
        val fuzzy = MissingFilePrerequisiteInjector.analyzeMissingFile("File not found: src/AppConfig.kt", t1, listOf("app/src/AppConfig.kt"), "T10")
        assertEquals("app/src/AppConfig.kt", fuzzy?.fuzzyMatchedWorkspacePath)
        val synth = MissingFilePrerequisiteInjector.analyzeMissingFile("File not found: src/NewModel.kt", t1, listOf("README.md"), "T10")
        assertEquals("T10", synth?.synthesizedPrerequisiteTask?.id)

        // ERR-09 & ERR-10: Fallback repairer & recoverable blocking failures
        val blockers = ZeroTouchAutoResumeController.findRecoverableBlockingFailures(listOf(t1, t2))
        assertEquals(1, blockers.size)
        assertEquals("T1", blockers.first().failedPrerequisite.id)
        val fb = DeterministicMissionFallbackRepairer.buildFallbackPatch(t1, "File not found: src/NewModel.kt", emptyList(), 10, 2)
        assertEquals(MissionPatchOperation.SPLIT_AND_REPLACE, fb.operation)
    }

    @Test
    fun `ERR-11 through ERR-20 escalation salvage permission validator reroute regression watchdog antipattern deadlock timeline`() {
        // ERR-11: Model-tier escalation on attempt >= 2
        val prov = ProviderConnection("p1", "P1", ApiFormat.OPENAI_COMPATIBLE, "https://api.example.com")
        val mini = ModelProfile("m-mini", "Mini", "p1", "gpt-5-mini", costPer1kOutputUsd = 0.01)
        val pro = ModelProfile("m-pro", "Pro", "p1", "gemini-2.5-pro", costPer1kOutputUsd = 0.20)
        val esc = ModelTierEscalator.selectForAttempt(2, prov to mini, listOf(prov to mini, prov to pro))
        assertTrue(esc.escalated)
        assertEquals("m-pro", esc.selectedCandidate?.second?.id)

        // ERR-12: Partial-progress salvager
        val ws = tmp.newFolder("ws-salvage")
        File(ws, "a.kt").writeText("fun a() = 1")
        val salvage = PartialProgressSalvager.analyze(listOf("a.kt", "b.kt"), listOf("a.kt"), ws)
        assertEquals(listOf("a.kt"), salvage.validCompletedFiles)
        assertEquals(listOf("b.kt"), salvage.missingRequiredFiles)
        assertTrue(salvage.deltaDirective.contains("b.kt"))

        // ERR-13: Tool-permission auto-negotiator
        val dev = AgentTemplate("tpl-dev", "Dev", "developer", systemInstructions = "Dev")
        val tPerm = AutonomousTask("T1", "Edit", "Edit", ownerAgentId = "tpl-rev")
        val neg = ToolPermissionAutoNegotiator.negotiate(tPerm, "Tool 'write_file' is not permitted for agent Reviewer", mapOf(dev.id to dev))
        assertTrue(neg.resolved)
        assertEquals("tpl-dev", neg.targetAgentId)

        // ERR-14: Validation-command auto-synthesizer
        assertEquals("validate-json", ValidationCommandAutoSynthesizer.synthesizeForFiles(listOf("data.json")))
        assertEquals("validate-yaml", ValidationCommandAutoSynthesizer.synthesizeForFiles(listOf(".github/workflows/ci.yml")))
        assertEquals("check-syntax", ValidationCommandAutoSynthesizer.synthesizeForFiles(listOf("Main.kt")))

        // ERR-15: Flaky-API circuit-isolated rerouter
        val reroute = FlakyApiCircuitRerouter.evaluate("HTTP 429 rate limit exceeded", "p1", 2, listOf("p1", "p2"))
        assertTrue(reroute.isTransient)
        assertEquals("p2", reroute.nextProviderId)

        // ERR-16: Workspace regression guard
        val snap = WorkspaceRegressionGuard.captureSnapshot(ws, listOf("a.kt"))
        File(ws, "a.kt").writeText("") // simulate accidental truncation
        val reg = WorkspaceRegressionGuard.detectRegression(snap, ws)
        assertTrue(reg.regressed)
        assertEquals(listOf("a.kt"), reg.corruptedEmptyFiles)

        // ERR-17: Stuck-task budget watchdog
        val wd = StuckTaskBudgetWatchdog.evaluate(elapsedMs = 200_000L, timeoutSeconds = 120, tokensConsumed = 5000, maxTokensPerTask = 32000, repeatedToolCalls = 1)
        assertTrue(wd.shouldAbort)
        assertTrue(wd.recommendPmReplan)

        // ERR-18: Failure anti-pattern registry
        val regAnti = FailureAntiPatternRegistry()
        regAnti.recordFromFailure(tPerm, "Missing app-debug.apk via ./gradlew")
        regAnti.recordFromFailure(tPerm, "Missing app-debug.apk via ./gradlew")
        assertTrue(regAnti.topConstraints(3).first().contains("[Seen 2x]"))

        // ERR-19: Dependency deadlock auto-breaker
        val cycA = AutonomousTask("TA", "A", "A", ownerAgentId = "tpl-dev", priority = 80, dependsOn = listOf("TB"))
        val cycB = AutonomousTask("TB", "B", "B", ownerAgentId = "tpl-dev", priority = 50, dependsOn = listOf("TA", "T_GHOST"))
        val broken = DependencyDeadlockAutoBreaker.breakDeadlocks(listOf(cycA, cycB))
        assertTrue(TaskScheduler.detectCycles(broken.tasks).isEmpty())
        assertEquals(1, broken.removedEdges.size)
        assertEquals(1, broken.repairedDanglingIds.size)

        // ERR-20: Explainable healing timeline
        val narrative = ExplainableHealingTimeline.formatNarrative("T1", "Build APK", "impossible", "Detected loop", "Skipped & rewired", true)
        assertTrue(narrative.contains("1. Error Detected:"))
        assertTrue(narrative.contains("4. Auto-Resume:"))
    }
}
