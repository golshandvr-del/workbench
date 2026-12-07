package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.AgentMessage
import io.github.golshandvr.aiworkbench.autonomy.AgentMessageType
import io.github.golshandvr.aiworkbench.autonomy.AgentObservabilityStore
import io.github.golshandvr.aiworkbench.autonomy.AutonomousProjectStore
import io.github.golshandvr.aiworkbench.autonomy.AutonomousTask
import io.github.golshandvr.aiworkbench.autonomy.AutonomyLevel
import io.github.golshandvr.aiworkbench.autonomy.AutonomyPolicy
import io.github.golshandvr.aiworkbench.autonomy.PermissionDecision
import io.github.golshandvr.aiworkbench.autonomy.PermissionEngine
import io.github.golshandvr.aiworkbench.autonomy.ProviderQuotaStatus
import io.github.golshandvr.aiworkbench.autonomy.CiWorkflowGenerator
import io.github.golshandvr.aiworkbench.autonomy.GlobalAutonomyConfig
import io.github.golshandvr.aiworkbench.autonomy.ModelTelemetryAggregator
import io.github.golshandvr.aiworkbench.autonomy.ProjectStack
import io.github.golshandvr.aiworkbench.autonomy.QuotaParser
import io.github.golshandvr.aiworkbench.autonomy.TaskScheduler
import io.github.golshandvr.aiworkbench.autonomy.GlobalActivityFilter
import io.github.golshandvr.aiworkbench.autonomy.ReleaseReadinessAuditor
import io.github.golshandvr.aiworkbench.autonomy.UsageRecord
import io.github.golshandvr.aiworkbench.autonomy.WorkspaceAnalyticsEngine
import io.github.golshandvr.aiworkbench.autonomy.DiagnosticLogFilter
import io.github.golshandvr.aiworkbench.autonomy.ExecutionEvent
import io.github.golshandvr.aiworkbench.autonomy.ProjectArchiveManager
import io.github.golshandvr.aiworkbench.autonomy.ProjectDiagnosticLogBuilder
import io.github.golshandvr.aiworkbench.autonomy.WorkerTaskStatus
import io.github.golshandvr.aiworkbench.autonomy.WorkerWorkspace
import io.github.golshandvr.aiworkbench.autonomy.WorkerExecutionResult
import io.github.golshandvr.aiworkbench.autonomy.SupervisorAction
import io.github.golshandvr.aiworkbench.autonomy.ProjectAutonomousState
import io.github.golshandvr.aiworkbench.autonomy.FailureCategory
import io.github.golshandvr.aiworkbench.autonomy.ExecutionSupervisor
import io.github.golshandvr.aiworkbench.autonomy.AgentTemplate
import io.github.golshandvr.aiworkbench.autonomy.ApiFormat
import io.github.golshandvr.aiworkbench.autonomy.GeminiAdapter
import io.github.golshandvr.aiworkbench.autonomy.HttpResponseData
import io.github.golshandvr.aiworkbench.autonomy.HttpRequestSpec
import io.github.golshandvr.aiworkbench.autonomy.HttpTransport
import io.github.golshandvr.aiworkbench.autonomy.InMemorySecretStore
import io.github.golshandvr.aiworkbench.autonomy.LlmGateway
import io.github.golshandvr.aiworkbench.autonomy.AndroidLocalExecutionBackend
import io.github.golshandvr.aiworkbench.autonomy.AnthropicAdapter
import io.github.golshandvr.aiworkbench.autonomy.GitHubBindingStore
import io.github.golshandvr.aiworkbench.autonomy.GitHubRepositoryBinding
import io.github.golshandvr.aiworkbench.autonomy.GlobalConfigStore
import io.github.golshandvr.aiworkbench.autonomy.LlmImageAttachment
import io.github.golshandvr.aiworkbench.autonomy.LocalGitManager
import io.github.golshandvr.aiworkbench.autonomy.OpenAiCompatibleAdapter
import io.github.golshandvr.aiworkbench.autonomy.ProjectManagerEngine
import io.github.golshandvr.aiworkbench.autonomy.LlmMessage
import io.github.golshandvr.aiworkbench.autonomy.LlmRequest
import io.github.golshandvr.aiworkbench.autonomy.LlmToolCall
import io.github.golshandvr.aiworkbench.autonomy.ModelProfile
import io.github.golshandvr.aiworkbench.autonomy.ProviderConnection
import io.github.golshandvr.aiworkbench.autonomy.QualityGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ProjectArchiveLogsAndAutoRecoveryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun exportImportRenameDeleteRoundTrip() {
        val projectsRoot = tmp.newFolder("projects")
        val projDir = File(projectsRoot, "calc").apply { mkdirs() }
        val store = AutonomousProjectStore(projDir, "calc")
        store.update { cur ->
            cur.copy(
                spec = cur.spec.copy(summary = "Offline calculator app"),
                projectInstructions = "Use Kotlin and clean architecture",
                tasks = listOf(AutonomousTask(id = "T1", title = "Engine", description = "Build engine", ownerAgentId = "tpl-developer", status = WorkerTaskStatus.ACCEPTED)),
            )
        }
        val srcFile = File(store.filesDir, "src/Calc.kt").apply { parentFile?.mkdirs() }
        srcFile.writeText("class Calc { fun add(a: Int, b: Int) = a + b }")

        val out = ByteArrayOutputStream()
        val exp = ProjectArchiveManager.exportProjectZip(projDir, "calc", out, "5.1.0")
        assertEquals("calc", exp.projectId)
        assertTrue(exp.fileCount >= 3)

        // Import into same root -> collision-safe ID "calc-2"
        val imp = ProjectArchiveManager.importProject(projectsRoot, ByteArrayInputStream(out.toByteArray()))
        assertEquals("calc-2", imp.projectId)
        val restoredFile = File(projectsRoot, "calc-2/files/src/Calc.kt")
        assertTrue(restoredFile.isFile)
        assertTrue(restoredFile.readText().contains("fun add"))
        val restoredState = AutonomousProjectStore(File(projectsRoot, "calc-2"), "calc-2").load()
        assertEquals("Offline calculator app", restoredState.spec.summary)

        // Rename calc-2 -> calc-pro
        val renamed = ProjectArchiveManager.renameProject(projectsRoot, "calc-2", "calc-pro")
        assertEquals("calc-pro", renamed)
        assertTrue(File(projectsRoot, "calc-pro/files/src/Calc.kt").isFile)
        assertFalse(File(projectsRoot, "calc-2").exists())

        // Delete calc-pro
        assertTrue(ProjectArchiveManager.deleteProject(projectsRoot, "calc-pro"))
        assertFalse(File(projectsRoot, "calc-pro").exists())
    }

    @Test(expected = SecurityException::class)
    fun importRejectsZipSlipTraversal() {
        val projectsRoot = tmp.newFolder("projects_slip")
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("../../evil.txt"))
            zos.write("pwned".toByteArray())
            zos.closeEntry()
        }
        ProjectArchiveManager.importProject(projectsRoot, ByteArrayInputStream(baos.toByteArray()))
    }

    @Test
    fun diagnosticLogFiltersAndRedactsSecrets() {
        val projDir = tmp.newFolder("diag_proj")
        val store = AutonomousProjectStore(projDir, "diag")
        val state = store.update { cur ->
            cur.copy(
                tasks = listOf(
                    AutonomousTask(id = "T1", title = "Setup", description = "d", ownerAgentId = "tpl-developer", status = WorkerTaskStatus.FAILED, lastError = "HTTP 429 with key sk-secret1234567890abcdef"),
                ),
                events = listOf(
                    ExecutionEvent(id = "E1", projectId = "diag", taskId = "T1", agentId = "dev", type = "tool_started", message = "Tool read_file (Main.kt)"),
                    ExecutionEvent(id = "E2", projectId = "diag", taskId = "T1", agentId = "dev", type = "tool_completed", message = "Completed run_validation (exit 0)"),
                    ExecutionEvent(id = "E3", projectId = "diag", taskId = "T1", agentId = "dev", type = "error", message = "Provider error: ghp_abcdefghijklmnopqrstuvwxyz123456"),
                ),
            )
        }
        val obs = AgentObservabilityStore(File(projDir, "agent_comms.json"))
        obs.record(AgentMessage(
            missionId = "diag",
            taskId = "T1",
            senderAgentId = "Project Manager",
            receiverAgentId = "Developer",
            senderRole = "manager",
            messageType = AgentMessageType.TASK_ASSIGNMENT,
            payload = "Assigned T1",
        ))

        val report = ProjectDiagnosticLogBuilder.build(state, obs.loadAll())
        assertTrue(report.errorCount >= 2)
        assertTrue(report.toolCallCount >= 1)
        assertTrue(report.commandCount >= 1)

        val formatted = report.formatText(DiagnosticLogFilter.ALL)
        assertFalse(formatted.contains("sk-secret1234567890abcdef"))
        assertFalse(formatted.contains("ghp_abcdefghijklmnopqrstuvwxyz123456"))
        assertTrue(formatted.contains("[REDACTED]"))
        assertTrue(report.filtered(DiagnosticLogFilter.ERRORS).all { it.level == "ERROR" || it.level == "WARN" })
    }

    @Test
    fun defaultPolicyHasResilientAutoRetryLimits() {
        val pol = AutonomyPolicy()
        assertTrue(pol.maxRetriesPerTask >= 3)
        assertTrue(pol.circuitBreakerFailures >= 5)
    }

    @Test
    fun qualityGateSupportsGlobsAndReadOnlyReviewer() {
        val ws = tmp.newFolder("ws_glob")
        File(ws, "app/src/main/java/com/example/calculator/MainActivity.kt").apply { parentFile?.mkdirs(); writeText("class MainActivity") }
        File(ws, "app/src/main/res/layout/activity_main.xml").apply { parentFile?.mkdirs(); writeText("<FrameLayout/>") }

        val task = AutonomousTask(
            id = "T13",
            title = "Final code review",
            description = "Review all files",
            ownerAgentId = "tpl-reviewer",
            requiredFiles = listOf("app/src/main/java/com/example/calculator/**/*.kt", "app/src/main/res/layout/*.xml"),
        )
        val report = QualityGate.evaluate(task, ws, changedFiles = emptyList(), validationResult = null, readOnlyAgent = true)
        assertTrue("Expected read-only reviewer with glob deliverables to pass: ${report.summary}", report.passed)
    }

    @Test
    fun geminiAdapterPreservesThoughtSignatureAndAddsFallbackOnFailover() {
        val adapter = GeminiAdapter()
        val rawResp = """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"inspect_structure","args":{}},"thoughtSignature":"sig_abc_123"}]},"finishReason":"STOP"}]}"""
        val parsed = adapter.parseResponse(HttpResponseData(200, rawResp), streaming = false)
        assertEquals(1, parsed.toolCalls.size)
        assertEquals("sig_abc_123", parsed.toolCalls[0].thoughtSignature)

        val provider = ProviderConnection("p1", "Gemini", ApiFormat.GEMINI, "https://generativelanguage.googleapis.com/v1beta")
        val profile = ModelProfile("m1", "Gemini 2.5", "p1", "gemini-2.5-flash")
        val req = LlmRequest(
            projectId = "p",
            messages = listOf(
                LlmMessage("user", "inspect"),
                LlmMessage("assistant", "", toolCalls = listOf(
                    parsed.toolCalls[0],
                    LlmToolCall("call_2", "read_file", "{\"path\":\"a.kt\"}", thoughtSignature = null),
                )),
            ),
        )
        val httpReq = adapter.buildRequest(provider, profile, "key", req)
        assertTrue(httpReq.body!!.contains("\"thoughtSignature\":\"sig_abc_123\""))
        assertTrue(httpReq.body!!.contains("\"thoughtSignature\":\"skip_thought_signature_validator\""))
    }

    @Test
    fun llmGatewayFailsOverOnHttp403And404ToHealthyBackup() {
        val vault = InMemorySecretStore().apply { put("p1", "k1"); put("p2", "k2"); put("p3", "k3") }
        val p1 = ProviderConnection("p1", "BadKey", ApiFormat.OPENAI_COMPATIBLE, "https://p1.example/v1")
        val p2 = ProviderConnection("p2", "BadModel", ApiFormat.OPENAI_COMPATIBLE, "https://p2.example/v1")
        val p3 = ProviderConnection("p3", "Healthy", ApiFormat.OPENAI_COMPATIBLE, "https://p3.example/v1")
        val m1 = ModelProfile("m1", "M1", "p1", "model-1")
        val m2 = ModelProfile("m2", "M2", "p2", "model-404")
        val m3 = ModelProfile("m3", "M3", "p3", "model-ok")

        val transport = object : HttpTransport {
            override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData = when {
                req.url.contains("p1.example") -> HttpResponseData(403, "Forbidden")
                req.url.contains("p2.example") -> HttpResponseData(404, "Model not found")
                else -> HttpResponseData(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}")
            }
        }
        val gw = LlmGateway(secrets = vault, transport = transport, maxRetries = 0, sleepFn = {})
        val hops = ArrayList<String>()
        val (resp, used) = gw.completeWithFailover(
            candidates = listOf(p1 to m1, p2 to m2, p3 to m3),
            request = LlmRequest(projectId = "p", messages = listOf(LlmMessage("user", "hi"))),
            onFailover = { from, to, _ -> hops.add("${from.id}->${to.id}") },
        )
        assertEquals("ok", resp.content)
        assertEquals("p3", used.first.id)
        assertEquals(listOf("p1->p2", "p2->p3"), hops)
    }

    @Test
    fun multimodalImageAttachmentEncodesAcrossAllThreeAdapters() {
        val img = LlmImageAttachment("image/jpeg", "YWJjMTIz", "shot.jpg")
        val req = LlmRequest("p", messages = listOf(LlmMessage("user", "Check this UI", images = listOf(img))))

        val oaiBody = OpenAiCompatibleAdapter().buildRequest(
            ProviderConnection("p1", "OAI", ApiFormat.OPENAI_COMPATIBLE, "https://api.openai.com/v1"),
            ModelProfile("m1", "GPT", "p1", "gpt-4o"), "k", req,
        ).body!!
        assertTrue(oaiBody.contains("data:image/jpeg;base64,YWJjMTIz"))

        val anthBody = AnthropicAdapter().buildRequest(
            ProviderConnection("p2", "Anth", ApiFormat.ANTHROPIC, "https://api.anthropic.com/v1"),
            ModelProfile("m2", "Claude", "p2", "claude-sonnet-4"), "k", req,
        ).body!!
        assertTrue(anthBody.contains("\"media_type\":\"image/jpeg\"") && anthBody.contains("\"data\":\"YWJjMTIz\""))

        val gemBody = GeminiAdapter().buildRequest(
            ProviderConnection("p3", "Gem", ApiFormat.GEMINI, "https://generativelanguage.googleapis.com/v1beta"),
            ModelProfile("m3", "Gemini", "p3", "gemini-2.5-flash"), "k", req,
        ).body!!
        assertTrue(gemBody.contains("\"inlineData\"") && gemBody.contains("\"mimeType\":\"image/jpeg\"") && gemBody.contains("\"data\":\"YWJjMTIz\""))
    }

    @Test
    fun projectManagerLiveSnapshotReportsExactTaskCountsNoLocalApkAndGitHubUrl() {
        val dir = tmp.newFolder("pm_snap")
        val store = AutonomousProjectStore(dir, "demo")
        val tasks = (1..18).map { i ->
            AutonomousTask(
                id = "T$i",
                title = "Task $i",
                description = "d",
                ownerAgentId = "tpl-developer",
                status = if (i <= 17) WorkerTaskStatus.ACCEPTED else WorkerTaskStatus.QUEUED,
            )
        }
        val state = store.update { it.copy(tasks = tasks) }
        val ghStore = GitHubBindingStore(File(dir, "github_binding.json"), "demo")
        ghStore.update {
            GitHubRepositoryBinding(
                projectId = "demo",
                repositoryId = 999L,
                owner = "golshandvr-del",
                repoName = "demo",
                htmlUrl = "https://github.com/golshandvr-del/demo",
            )
        }
        val cfgStore = GlobalConfigStore(File(dir, "cfg.json"))
        val backend = AndroidLocalExecutionBackend()
        val engine = ProjectManagerEngine(
            projectStore = store,
            configStore = cfgStore,
            gateway = LlmGateway(InMemorySecretStore()),
            backend = backend,
            gitManager = LocalGitManager(dir, backend),
            githubBindingStore = ghStore,
        )
        val snap = engine.buildLiveStatusSnapshot(state)
        assertTrue(snap.contains("17/18 ACCEPTED"))
        assertTrue(snap.contains("https://github.com/golshandvr-del/demo"))
        assertTrue(snap.contains("NONE (Android phone cannot run local Gradle builds"))
    }

    @Test
    fun executionSupervisorHealsImpossibleLocalApkAndReassignsDeniedReviewer() {
        val wsDir = tmp.newFolder("sup_ws")
        File(wsDir, ".github/workflows/build.yml").apply { parentFile?.mkdirs(); writeText("name: Build\non: push\n") }
        val ws = WorkerWorkspace("T19", "ATT-1", "aiwb/t19", wsDir, emptyMap())
        val dev = AgentTemplate("tpl-dev", "Developer", "developer", systemInstructions = "dev", allowedTools = listOf("read_file", "write_file", "apply_patch", "run_validation", "complete_task"))
        val rev = AgentTemplate("tpl-rev", "Code Reviewer", "reviewer", systemInstructions = "rev", allowedTools = listOf("read_file", "list_files", "complete_task"))
        val agents = mapOf(dev.id to dev, rev.id to rev)
        val state = ProjectAutonomousState(projectId = "p1")

        // Case 1: Worker updated build.yml but failed ONLY because impossible app-debug.apk was in requiredFiles -> ACCEPT_AFTER_HEAL
        val apkTask = AutonomousTask(
            id = "T19",
            title = "Copy debug APK",
            description = "Build APK",
            ownerAgentId = dev.id,
            requiredFiles = listOf("app/build/outputs/apk/debug/app-debug.apk"),
            attemptCount = 1,
        )
        val apkRes = WorkerExecutionResult(
            taskId = "T19", attemptId = "ATT-1", expectedRevision = 1, status = WorkerTaskStatus.FAILED,
            workspace = ws, changedFiles = listOf(".github/workflows/build.yml"), diffs = emptyMap(),
            validationResult = null, qualityReport = null,
            error = "Quality gate failed [missing_deliverable]: Missing or empty required file: 'app/build/outputs/apk/debug/app-debug.apk'",
            failureCategory = FailureCategory.MISSING_DELIVERABLE,
        )
        val heal = ExecutionSupervisor.diagnoseAndIntervene(apkTask, apkRes, state, agents, wsDir)
        assertEquals(SupervisorAction.ACCEPT_AFTER_HEAL, heal.action)
        assertTrue(heal.shouldAcceptWorkspace)
        assertTrue(heal.updatedTask.requiredFiles.isEmpty())

        // Case 2: Read-only Code Reviewer hit PERMISSION_DENIED -> REASSIGN_AND_RETRY to Developer
        val revTask = AutonomousTask(id = "T13", title = "Fix build", description = "Fix", ownerAgentId = rev.id, attemptCount = 1)
        val revRes = WorkerExecutionResult(
            taskId = "T13", attemptId = "ATT-2", expectedRevision = 1, status = WorkerTaskStatus.FAILED,
            workspace = ws, changedFiles = emptyList(), diffs = emptyMap(), validationResult = null, qualityReport = null,
            error = "Tool 'write_file' is not permitted for agent 'Code Reviewer'",
            failureCategory = FailureCategory.PERMISSION_DENIED,
        )
        val reassign = ExecutionSupervisor.diagnoseAndIntervene(revTask, revRes, state, agents, wsDir)
        assertEquals(SupervisorAction.REASSIGN_AND_RETRY, reassign.action)
        assertEquals(dev.id, reassign.updatedTask.ownerAgentId)
        assertEquals(WorkerTaskStatus.QUEUED, reassign.updatedTask.status)

        // Case 3: Built-in validate-yaml succeeds on valid workflow YAML
        val backend = AndroidLocalExecutionBackend()
        val yamlRes = backend.runCommand(wsDir, "validate-yaml .github/workflows/build.yml")
        assertTrue(yamlRes.ok)
        assertTrue(yamlRes.supported)
    }

    @Test
    fun openAiAdapterOmitsResponseFormatWhenImagesAttached() {
        val prov = ProviderConnection("p1", "OAI", ApiFormat.OPENAI_COMPATIBLE, "https://api.openai.com/v1")
        val prof = ModelProfile("m1", "GPT", "p1", "gpt-4o")
        val textOnly = LlmRequest(
            projectId = "p1",
            messages = listOf(LlmMessage("user", "Return JSON")),
            jsonMode = true,
        )
        val textBody = OpenAiCompatibleAdapter().buildRequest(prov, prof, "k", textOnly).body!!
        assertTrue(textBody.contains("\"response_format\""))

        val withImage = LlmRequest(
            projectId = "p1",
            messages = listOf(LlmMessage("user", "Inspect screenshot", images = listOf(LlmImageAttachment("image/jpeg", "YWJj", "s.jpg")))),
            jsonMode = true,
        )
        val imgBody = OpenAiCompatibleAdapter().buildRequest(prov, prof, "k", withImage).body!!
        assertFalse(imgBody.contains("\"response_format\""))
        assertTrue(imgBody.contains("data:image/jpeg;base64,YWJj"))
    }

    @Test
    fun backendApplyPatchRejectsEmptyFindAndCheckoutRemovesOrphanFiles() {
        val dir = tmp.newFolder("audit_532")
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(dir, backend)
        backend.writeFile(git.mainFilesDir, "a.txt", "hello")
        assertFalse(backend.applyPatch(git.mainFilesDir, "a.txt", "", "PREFIX"))
        assertEquals("hello", backend.readFile(git.mainFilesDir, "a.txt"))

        val c1 = git.recordLocalCommit("aiwb/main", "initial")
        backend.writeFile(git.mainFilesDir, "orphan.txt", "should-be-removed")
        assertTrue(File(git.mainFilesDir, "orphan.txt").isFile)

        git.checkoutCommit(c1.sha)
        assertFalse(File(git.mainFilesDir, "orphan.txt").exists())
        assertEquals("hello", backend.readFile(git.mainFilesDir, "a.txt"))
    }

    @Test
    fun audit540PermissionIntersectionIsoResetAndNoOpRecovery() {
        val pe = PermissionEngine(AutonomyPolicy(level = AutonomyLevel.AUTONOMOUS))
        val restrictedAgent = AgentTemplate(
            id = "tpl-docs", name = "Docs", role = "doc_writer",
            systemInstructions = "docs", allowedPaths = listOf("docs/"),
            allowedTools = listOf("write_file"),
        )
        val srcTask = AutonomousTask(
            id = "T1", title = "Edit src", description = "d",
            ownerAgentId = "tpl-docs", allowedPaths = listOf("src/"),
            allowedTools = listOf("write_file"),
        )
        val decision = pe.evaluateToolCall(restrictedAgent, srcTask, "write_file", targetPath = "src/Main.kt")
        assertTrue(decision is PermissionDecision.Deny)

        val q = QuotaParser.mergeFromResponse(
            prev = ProviderQuotaStatus(),
            httpHeaders = mapOf("anthropic-ratelimit-requests-reset" to "2026-12-06T20:00:00Z"),
            rawBody = "",
            statusCode = 429,
            nowMs = 1_796_580_000_000L,
        )
        assertTrue(q.resetAtEpochMs > 1_796_580_000_000L)

        val dir = tmp.newFolder("noop_rec")
        val store = AutonomousProjectStore(dir, "demo")
        val s1 = store.update { it.copy(tasks = listOf(AutonomousTask(id = "T1", title = "Done", description = "d", ownerAgentId = "tpl-developer", status = WorkerTaskStatus.ACCEPTED))) }
        val s2 = store.recoverInterruptedTasks()
        assertEquals(s1.stateRevision, s2.stateRevision)
    }

    @Test
    fun evolution550DagDeadlockDetectionCiGeneratorAndModelTelemetry() {
        val t1 = AutonomousTask(id = "T1", title = "Base", description = "d", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.FAILED)
        val t2 = AutonomousTask(id = "T2", title = "Mid", description = "d", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.QUEUED, dependsOn = listOf("T1"))
        val t3 = AutonomousTask(id = "T3", title = "Top", description = "d", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.QUEUED, dependsOn = listOf("T2"))
        val t4 = AutonomousTask(id = "T4", title = "Missing", description = "d", ownerAgentId = "tpl-dev", status = WorkerTaskStatus.QUEUED, dependsOn = listOf("T99"))
        val blocked = TaskScheduler.findBlockedByDependencies(listOf(t1, t2, t3, t4))
        assertTrue("T2" in blocked && blocked["T2"]!!.contains("T1"))
        assertTrue("T3" in blocked && blocked["T3"]!!.contains("T2"))
        assertTrue("T4" in blocked && blocked["T4"]!!.contains("T99"))

        val gen = CiWorkflowGenerator.generate(listOf("app/build.gradle.kts", "gradlew", "app/src/main/AndroidManifest.xml"), "CalcApp")
        assertEquals(ProjectStack.ANDROID_GRADLE, gen.stack)
        assertTrue(gen.yamlContent.contains("assembleDebug") && gen.yamlContent.contains("upload-artifact"))
        val dir = tmp.newFolder("ci_gen_550")
        val backend = AndroidLocalExecutionBackend()
        backend.writeFile(dir, gen.relativePath, gen.yamlContent)
        val yamlCheck = backend.runCommand(dir, "validate-yaml ${gen.relativePath}")
        assertTrue(yamlCheck.ok)

        val p1 = ProviderConnection("p1", "Groq", ApiFormat.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1")
        val m1 = ModelProfile("m1", "Llama 3.3", "p1", "llama-3.3-70b")
        val m2 = ModelProfile("m2", "Backup", "p1", "backup-model")
        val cfg = GlobalAutonomyConfig(providers = listOf(p1), modelProfiles = listOf(m1, m2))
        val usage = listOf(
            UsageRecord("u1", "2026-12-06T00:00:00Z", "proj", "T1", "dev", "att", "p1", "m1", 100, 50, 0.001, 400L, true),
            UsageRecord("u2", "2026-12-06T00:01:00Z", "proj", "T2", "dev", "att", "p1", "m1", 200, 100, 0.002, 600L, true),
            UsageRecord("u3", "2026-12-06T00:02:00Z", "proj", "T3", "dev", "att", "p1", "m2", 100, 0, 0.0, 1200L, false, "RATE_LIMITED"),
        )
        val agg = ModelTelemetryAggregator.aggregate(cfg, usage, emptyList())
        assertEquals("m1", agg.first().profileId)
        assertEquals(100, agg.first().successRatePct)
        assertEquals(500L, agg.first().avgLatencyMs)
        assertEquals(450L, agg.first().totalTokens)
        assertEquals(0, agg[1].successRatePct)
    }

    @Test
    fun evolution560WorkspaceAnalyticsDuplicateProjectAndReleaseReadiness() {
        // EVO-01: Cross-project analytics aggregation
        val stA = ProjectAutonomousState(
            projectId = "alpha",
            tasks = listOf(AutonomousTask(id = "T1", title = "A", description = "d", ownerAgentId = "dev", status = WorkerTaskStatus.ACCEPTED)),
            events = listOf(ExecutionEvent("e1", "2026-12-06T10:00:00Z", "alpha", "T1", "sup", "", "supervisor", "Healed T1")),
            usage = listOf(UsageRecord("u1", "2026-12-06T10:00:00Z", "alpha", "T1", "dev", "a1", "p1", "m1", 300, 200, 0.005, 500L, true)),
        )
        val stB = ProjectAutonomousState(
            projectId = "beta",
            tasks = listOf(AutonomousTask(id = "T1", title = "B", description = "d", ownerAgentId = "dev", status = WorkerTaskStatus.FAILED)),
            events = listOf(ExecutionEvent("e2", "2026-12-06T11:00:00Z", "beta", "T1", "dev", "", "error", "Failed")),
        )
        val port = WorkspaceAnalyticsEngine.summarize(listOf(stA, stB))
        assertEquals(2, port.projectCount)
        assertEquals(1, port.acceptedTasks)
        assertEquals(1, port.failedTasks)
        assertEquals(500L, port.totalTokens)
        assertEquals(1, port.supervisorInterventions)
        assertEquals(1, port.filteredFeed(GlobalActivityFilter.SUPERVISOR).size)
        assertEquals(1, port.filteredFeed(GlobalActivityFilter.ERRORS).size)

        // EVO-02: ProjectArchiveManager.duplicateProject clones files cleanly
        val rootDir = tmp.newFolder("dup_root")
        val srcDir = File(rootDir, "alpha").apply { mkdirs() }
        val backend = AndroidLocalExecutionBackend()
        backend.writeFile(File(srcDir, "files"), "README.md", "# Alpha")
        backend.writeFile(File(srcDir, "files"), "src/Main.kt", "fun main() {}")
        val clonedId = ProjectArchiveManager.duplicateProject(rootDir, "alpha", "alpha-v2")
        assertEquals("alpha-v2", clonedId)
        assertEquals("# Alpha", backend.readFile(File(rootDir, "alpha-v2/files"), "README.md"))

        // EVO-03: ReleaseReadinessAuditor passes clean project & blocks hardcoded secrets
        val wf = CiWorkflowGenerator.generate(listOf("src/Main.kt"), "alpha")
        backend.writeFile(File(srcDir, "files"), wf.relativePath, wf.yamlContent)
        val cleanReport = ReleaseReadinessAuditor.evaluate(stA, File(srcDir, "files"), backend)
        assertTrue(cleanReport.readyToShip)
        assertTrue(cleanReport.score >= 90)

        val fakeTok = "ghp_" + "1234567890abcdef1234567890"
        backend.writeFile(File(srcDir, "files"), "src/Leak.kt", "val tok = $fakeTok")
        val leakReport = ReleaseReadinessAuditor.evaluate(stA, File(srcDir, "files"), backend)
        assertFalse(leakReport.readyToShip)
        assertEquals("F", leakReport.grade)
    }
}
