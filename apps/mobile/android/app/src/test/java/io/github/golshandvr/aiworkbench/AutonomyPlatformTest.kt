package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.StrictJson
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Comprehensive unit, integration, regression, and end-to-end acceptance tests
 * for the Autonomous, Local-First, Multi-Agent Android Development Platform (v4.0.0 / ADR-010).
 */
class AutonomyPlatformTest {
    @get:Rule
    val tmp = TemporaryFolder()

    // ------------------------------------------------------------------ 1. API Layer & Security

    @Test
    fun `secret store and log redactor never leak api keys`() {
        val secrets = InMemorySecretStore()
        secrets.put("prov-1", "sk-supersecretkey1234567890")
        secrets.put("prov-2", "AIzaSySecretGeminiKey9876543210")
        assertTrue(secrets.has("prov-1"))
        assertEquals("sk-supersecretkey1234567890", secrets.get("prov-1"))

        val raw = "Error calling Bearer sk-supersecretkey1234567890 and AIzaSySecretGeminiKey9876543210"
        val safe = LogRedactor.redact(raw, secrets.allSecretValues())
        assertFalse(safe.contains("supersecretkey"))
        assertFalse(safe.contains("SecretGeminiKey"))
        assertTrue(safe.contains("[REDACTED_KEY]"))
    }

    @Test
    fun `openai streaming, anthropic, and gemini adapters parse correctly`() {
        val secrets = InMemorySecretStore().apply {
            put("p-oai", "sk-testkey1234567890")
            put("p-ant", "sk-ant-testkey1234567890")
            put("p-gem", "AIzaSyTestKey123456789012345")
        }

        // OpenAI SSE streaming
        val sseLines = listOf(
            """data: {"choices":[{"delta":{"content":"Hello "}}]}""",
            """data: {"choices":[{"delta":{"content":"world!"}}]}""",
            """data: {"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":10,"completion_tokens":4}}""",
            "data: [DONE]",
        )
        val oaiGateway = LlmGateway(secrets, object : HttpTransport {
            override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                assertTrue(req.url.endsWith("/chat/completions"))
                assertTrue(req.headers["Authorization"]!!.startsWith("Bearer "))
                sseLines.forEach { onStreamLine?.invoke(it) }
                return HttpResponseData(200, sseLines.joinToString("\n"), sseLines)
            }
        })
        val chunks = ArrayList<String>()
        val oaiProv = ProviderConnection("p-oai", "OpenAI", ApiFormat.OPENAI_COMPATIBLE, "https://api.openai.com/v1")
        val oaiProf = ModelProfile("m-oai", "GPT", "p-oai", "gpt-4o-mini", costPer1kInputUsd = 0.001, costPer1kOutputUsd = 0.002)
        val oaiResp = oaiGateway.complete(oaiProv, oaiProf, LlmRequest("proj", messages = listOf(LlmMessage("user", "hi")), stream = true)) { chunks.add(it) }
        assertEquals("Hello world!", oaiResp.content)
        assertEquals(listOf("Hello ", "world!"), chunks)
        assertEquals(10, oaiResp.inputTokens)
        assertEquals(4, oaiResp.outputTokens)
        assertNotNull(oaiResp.usageRecord)

        // Anthropic adapter
        val antGateway = LlmGateway(secrets, object : HttpTransport {
            override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                assertEquals("2023-06-01", req.headers["anthropic-version"])
                return HttpResponseData(200, """{"content":[{"type":"text","text":"Anthropic OK"},{"type":"tool_use","id":"tu1","name":"list_files","input":{}}],"stop_reason":"tool_use","usage":{"input_tokens":12,"output_tokens":8}}""")
            }
        })
        val antResp = antGateway.complete(
            ProviderConnection("p-ant", "Anthropic", ApiFormat.ANTHROPIC, "https://api.anthropic.com/v1"),
            ModelProfile("m-ant", "Claude", "p-ant", "claude-3-5-sonnet"),
            LlmRequest("proj", messages = listOf(LlmMessage("user", "check"))),
        )
        assertEquals("Anthropic OK", antResp.content)
        assertEquals(1, antResp.toolCalls.size)
        assertEquals("list_files", antResp.toolCalls[0].name)

        // Gemini adapter
        val gemGateway = LlmGateway(secrets, object : HttpTransport {
            override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                assertTrue(req.url.contains(":generateContent"))
                return HttpResponseData(200, """{"candidates":[{"content":{"parts":[{"text":"Gemini OK"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":9,"candidatesTokenCount":3}}""")
            }
        })
        val gemResp = gemGateway.complete(
            ProviderConnection("p-gem", "Gemini", ApiFormat.GEMINI, "https://generativelanguage.googleapis.com/v1beta"),
            ModelProfile("m-gem", "Gemini Flash", "p-gem", "gemini-2.5-flash"),
            LlmRequest("proj", messages = listOf(LlmMessage("user", "hi"))),
        )
        assertEquals("Gemini OK", gemResp.content)
        assertEquals(9, gemResp.inputTokens)
    }

    @Test
    fun `llm gateway handles auth failure, rate limit retry, and connection test`() {
        val secrets = InMemorySecretStore().apply { put("p1", "sk-badkey1234567890") }
        val prov = ProviderConnection("p1", "Test", ApiFormat.OPENAI_COMPATIBLE, "https://example.invalid/v1")
        val prof = ModelProfile("m1", "M1", "p1", "gpt-test")

        // 401 should NOT retry
        val calls401 = AtomicInteger(0)
        val gw401 = LlmGateway(secrets, object : HttpTransport {
            override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                calls401.incrementAndGet()
                return HttpResponseData(401, """{"error":"invalid api key sk-badkey1234567890"}""")
            }
        }, maxRetries = 2, sleepFn = {})
        try {
            gw401.complete(prov, prof, LlmRequest("p", messages = listOf(LlmMessage("user", "hi"))))
            fail("Expected AUTH_FAILED")
        } catch (e: LlmException) {
            assertEquals(LlmErrorKind.AUTH_FAILED, e.kind)
            assertFalse(e.message!!.contains("sk-badkey"))
            assertEquals(1, calls401.get())
        }

        // 429 retries and succeeds on 2nd attempt
        val calls429 = AtomicInteger(0)
        val gw429 = LlmGateway(secrets, object : HttpTransport {
            override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                return if (calls429.incrementAndGet() == 1) HttpResponseData(429, "rate limit")
                else HttpResponseData(200, """{"choices":[{"message":{"content":"recovered"}}]}""")
            }
        }, maxRetries = 2, sleepFn = {})
        val okResp = gw429.complete(prov, prof, LlmRequest("p", messages = listOf(LlmMessage("user", "hi"))))
        assertEquals("recovered", okResp.content)
        assertEquals(2, calls429.get())

        // Connection test discovers models
        val gwModels = LlmGateway(secrets, object : HttpTransport {
            override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData =
                HttpResponseData(200, """{"data":[{"id":"gpt-4o"},{"id":"gpt-4o-mini"}]}""")
        })
        val testRes = gwModels.testConnection(prov)
        assertTrue(testRes.ok)
        assertEquals(listOf("gpt-4o", "gpt-4o-mini"), testRes.discoveredModels)
    }

    // ------------------------------------------------------------------ 2. Security, Permissions & Local Backend

    @Test
    fun `permission engine blocks path traversal, dangerous commands, and budget overrun`() {
        val agent = GlobalConfigStore.defaultAgentTemplates().first { it.role == "developer" }
        val task = AutonomousTask("T1", "Test", "Desc", ownerAgentId = agent.id, allowedPaths = listOf("src/"))
        val engine = PermissionEngine(AutonomyPolicy(level = AutonomyLevel.SUPERVISED, maxBudgetUsd = 1.0))

        // Path traversal blocked
        assertTrue(engine.evaluateToolCall(agent, task, "write_file", targetPath = "../secret.txt") is PermissionDecision.Deny)
        // Read-only tools can read any safe workspace file (e.g. PROJECT_SPEC.md) even under narrow write scope
        assertTrue(engine.evaluateToolCall(agent, task, "read_file", targetPath = "PROJECT_SPEC.md") is PermissionDecision.Allow)
        assertTrue(engine.evaluateToolCall(agent, task, "list_files", targetPath = ".") is PermissionDecision.Allow)
        // Path traversal on read_file is still strictly blocked
        assertTrue(engine.evaluateToolCall(agent, task, "read_file", targetPath = "../secret.txt") is PermissionDecision.Deny)
        // Outside allowedPaths blocked
        assertTrue(engine.evaluateToolCall(agent, task, "write_file", targetPath = "README.md") is PermissionDecision.Deny)
        // Inside allowedPaths allowed in supervised mode
        assertTrue(engine.evaluateToolCall(agent, task, "write_file", targetPath = "src/App.kt") is PermissionDecision.Allow)
        // File delete requires approval in supervised mode
        assertTrue(engine.evaluateToolCall(agent, task, "delete_file", targetPath = "src/App.kt") is PermissionDecision.RequireApproval)
        // Dangerous shell command denied
        assertTrue(engine.evaluateToolCall(agent, task, "run_validation", command = "rm -rf /") is PermissionDecision.Deny)
        // Budget exceeded requires approval
        assertTrue(engine.evaluateToolCall(agent, task, "write_file", targetPath = "src/App.kt", currentCostUsd = 1.5) is PermissionDecision.RequireApproval)
    }

    @Test
    fun `local execution backend validates files, catches syntax errors, and reports unsupported binaries honestly`() {
        val root = tmp.newFolder("ws")
        val backend = AndroidLocalExecutionBackend()

        backend.writeFile(root, "src/Main.kt", "fun main() { println(\"ok\") }\n")
        backend.writeFile(root, "config.json", """{"ok": true}""")
        assertEquals(listOf("config.json", "src/Main.kt"), backend.listFiles(root))
        assertTrue(backend.runCommand(root, "check-syntax").ok)
        assertTrue(backend.runCommand(root, "validate-json").ok)

        // Comments with apostrophes, block comments with braces, and raw strings must NOT trigger false syntax errors
        backend.writeFile(
            root,
            "src/CalculatorEngine.kt",
            "// Don't divide by zero! { example brace in comment }\n" +
                "/* Multi-line comment with 'apostrophe' and { unclosed brace */\n" +
                "class CalculatorEngine {\n" +
                "    fun divide(a: Double, b: Double): Double {\n" +
                "        if (b == 0.0) throw IllegalArgumentException(\"Can't divide by zero\")\n" +
                "        return a / b\n" +
                "    }\n" +
                "}\n",
        )
        assertTrue("Valid Kotlin with comments/apostrophes must pass check-syntax", backend.runCommand(root, "check-syntax").ok)

        // Broken syntax is caught
        backend.writeFile(root, "src/Broken.kt", "fun broken() { val x = (1 + 2 }\n")
        val bad = backend.runCommand(root, "check-syntax")
        assertFalse(bad.ok)
        assertTrue(bad.stderr.contains("Broken.kt"))

        // Unsupported binary is honestly reported (never faked as success)
        val unsupported = backend.runCommand(root, "cargo test")
        assertFalse(unsupported.supported)
        assertFalse(unsupported.ok)
        assertTrue(unsupported.stderr.contains("UNSUPPORTED_ON_DEVICE"))

        // Patch & search work
        assertTrue(backend.applyPatch(root, "src/Main.kt", "println(\"ok\")", "println(\"patched\")"))
        assertEquals(1, backend.searchContent(root, "patched").size)
    }

    // ------------------------------------------------------------------ 3. Git Workspace Isolation, Conflicts & Recovery

    @Test
    fun `local git manager isolates workers, detects merge conflicts, and restores backups`() {
        val projDir = tmp.newFolder("git-proj")
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(projDir, backend)

        backend.writeFile(git.mainFilesDir, "app.txt", "v1\n")

        val wsA = git.createWorkerWorkspace("T1", "ATT-1")
        val wsB = git.createWorkerWorkspace("T2", "ATT-2")
        backend.writeFile(wsA.rootDir, "app.txt", "v2-from-A\n")
        backend.writeFile(wsB.rootDir, "app.txt", "v2-from-B\n")

        // First merge succeeds and creates backup + commit
        val m1 = git.mergeWorkspace(wsA, "Task T1")
        assertTrue(m1.ok)
        assertNotNull(m1.backupDir)
        assertNotNull(m1.commit)
        assertEquals("v2-from-A\n", backend.readFile(git.mainFilesDir, "app.txt"))

        // Second merge detects conflict against base SHA
        val m2 = git.mergeWorkspace(wsB, "Task T2")
        assertFalse(m2.ok)
        assertEquals(listOf("app.txt"), m2.conflicts)
        assertEquals("v2-from-A\n", backend.readFile(git.mainFilesDir, "app.txt"))

        // Backup restore reverts main back to v1
        git.restoreBackup(m1.backupDir!!)
        assertEquals("v1\n", backend.readFile(git.mainFilesDir, "app.txt"))
    }

    @Test
    fun `scheduler detects cycles, enforces stale attempt guards, and crash recovery pauses interrupted tasks`() {
        val t1 = AutonomousTask("T1", "A", "d", ownerAgentId = "tpl-developer", dependsOn = listOf("T2"))
        val t2 = AutonomousTask("T2", "B", "d", ownerAgentId = "tpl-developer", dependsOn = listOf("T1"))
        assertEquals(listOf("T1", "T2"), TaskScheduler.detectCycles(listOf(t1, t2)))

        // Stale attempt guard
        val current = AutonomousTask("T3", "C", "d", ownerAgentId = "tpl-developer", status = WorkerTaskStatus.RUNNING, attemptId = "ATT-2", revision = 3)
        assertFalse(TaskScheduler.isAttemptCurrent(current, "ATT-1", 3))
        assertFalse(TaskScheduler.isAttemptCurrent(current, "ATT-2", 2))
        assertTrue(TaskScheduler.isAttemptCurrent(current, "ATT-2", 3))

        // Crash / restart recovery
        val projDir = tmp.newFolder("crash-proj")
        val store = AutonomousProjectStore(projDir, "crash-proj")
        store.update { it.copy(tasks = listOf(current)) }
        val recovered = store.recoverInterruptedTasks()
        assertEquals(WorkerTaskStatus.PAUSED, recovered.tasks.first().status)
        assertTrue(recovered.events.any { it.type == "recovery" })
    }

    // ------------------------------------------------------------------ 4. MANDATORY END-TO-END ACCEPTANCE SCENARIO (Section 19)

    @Test
    fun `mandatory end-to-end scenario with two providers, clarification, approval, real worker files, validation, and restart persistence`() {
        val baseDir = tmp.newFolder("e2e-app")
        val configStore = GlobalConfigStore(File(baseDir, "autonomy/config.json"))
        val projectRoot = File(baseDir, "projects/todo-cli").apply { mkdirs() }
        val projectStore = AutonomousProjectStore(projectRoot, "todo-cli")
        val secrets = InMemorySecretStore()
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(projectRoot, backend)

        // Step 2 & 3: Configure TWO distinct API connections with encrypted secrets
        val pmProvider = ProviderConnection("prov-pm", "Primary OpenAI-Compatible", ApiFormat.OPENAI_COMPATIBLE, "https://pm.mock.local/v1")
        val devProvider = ProviderConnection("prov-dev", "Secondary Anthropic", ApiFormat.ANTHROPIC, "https://dev.mock.local/v1")
        secrets.put(pmProvider.id, "sk-pm-secret-1234567890")
        secrets.put(devProvider.id, "sk-dev-secret-9876543210")

        // Step 4 & 5: Assign Model Profile 1 to Project Manager, Model Profile 2 to Developer Worker
        val pmProfile = ModelProfile("prof-pm", "PM Model", pmProvider.id, "pm-model-v1", costPer1kInputUsd = 0.002, costPer1kOutputUsd = 0.004)
        val devProfile = ModelProfile("prof-dev", "Dev Model", devProvider.id, "dev-model-v1", costPer1kInputUsd = 0.001, costPer1kOutputUsd = 0.002)

        configStore.update { cfg ->
            cfg.copy(
                providers = listOf(pmProvider, devProvider),
                modelProfiles = listOf(pmProfile, devProfile),
                defaultManagerProfileId = pmProfile.id,
                agentTemplates = cfg.agentTemplates.map { a ->
                    if (a.role == "developer") a.copy(modelProfileId = devProfile.id) else a
                },
            )
        }
        projectStore.update { it.copy(managerModelProfileId = pmProfile.id, autonomyPolicy = AutonomyPolicy(AutonomyLevel.SUPERVISED, maxParallelWorkers = 2)) }

        // Scripted multi-provider transport verifying BOTH providers are actually called
        val pmCalls = AtomicInteger(0)
        val devCalls = AtomicInteger(0)
        val transport = object : HttpTransport {
            override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                return when {
                    req.url.startsWith("https://pm.mock.local") -> {
                        val n = pmCalls.incrementAndGet()
                        when (n) {
                            // Step 8: Manager asks clarification questions instead of jumping to code
                            1 -> HttpResponseData(200, openAiContent(StrictJson.stringify(linkedMapOf<String, Any?>(
                                "reply" to "Before I draft the specification, please clarify two details.",
                                "clarification_questions" to listOf("Should tasks be stored in JSON?", "Do you want CLI commands add/list/done?"),
                                "spec_ready_for_approval" to false,
                                "spec" to linkedMapOf("title" to "Todo CLI", "summary" to "Lightweight todo utility"),
                            ))))
                            // Step 10: Manager builds structured specification after user answers
                            2 -> HttpResponseData(200, openAiContent(StrictJson.stringify(linkedMapOf<String, Any?>(
                                "reply" to "Thanks! I have prepared the structured project specification for your approval.",
                                "clarification_questions" to emptyList<String>(),
                                "spec_ready_for_approval" to true,
                                "spec" to linkedMapOf(
                                    "title" to "Todo CLI",
                                    "summary" to "Local JSON-backed Todo CLI with add, list, and done commands.",
                                    "goals" to listOf("Manage personal tasks offline"),
                                    "functional_requirements" to listOf("add/list/done commands", "JSON persistence"),
                                    "technical_constraints" to listOf("Pure Kotlin / JSON"),
                                    "architecture_overview" to "Single-module TodoStore + CLI entry point",
                                    "acceptance_criteria" to listOf("src/TodoApp.kt exists and passes syntax validation", "tasks_schema.json is valid JSON"),
                                ),
                            ))))
                            // Step 12 & 13: Manager generates DAG plan assigning Developer Worker
                            else -> HttpResponseData(200, openAiContent(StrictJson.stringify(linkedMapOf<String, Any?>(
                                "tasks" to listOf(
                                    linkedMapOf<String, Any?>(
                                        "id" to "T1",
                                        "title" to "Implement TodoApp and JSON schema",
                                        "description" to "Create src/TodoApp.kt and tasks_schema.json, then run check-syntax.",
                                        "expected_output" to "Working TodoApp source and valid JSON schema",
                                        "owner_agent_id" to "tpl-developer",
                                        "priority" to 90L,
                                        "depends_on" to emptyList<String>(),
                                        "acceptance_criteria" to listOf("Files exist", "Syntax valid"),
                                        "required_files" to listOf("src/TodoApp.kt", "tasks_schema.json"),
                                        "allowed_paths" to listOf("*"),
                                        "attached_skill_ids" to listOf("skill-safe-edits", "skill-testing"),
                                        "validation_command" to "check-syntax",
                                    ),
                                ),
                            ))))
                        }
                    }

                    req.url.startsWith("https://dev.mock.local") -> {
                        val n = devCalls.incrementAndGet()
                        // Verify Task Brief contains skills, constraints, and NEVER contains API keys!
                        assertFalse(req.body!!.contains("sk-dev-secret"))
                        assertFalse(req.body.contains("sk-pm-secret"))
                        when (n) {
                            // Step 15 & 16: Developer Worker creates real files in local workspace
                            1 -> HttpResponseData(200, """{
                                "content": [
                                  {"type":"text","text":"Creating TodoApp.kt and tasks_schema.json."},
                                  {"type":"tool_use","id":"c1","name":"write_file","input":{"path":"src/TodoApp.kt","content":"data class TodoItem(val id: Int, val title: String, val done: Boolean = false)\nfun formatTodo(t: TodoItem): String = (if (t.done) \"[x] \" else \"[ ] \") + t.title\n"}},
                                  {"type":"tool_use","id":"c2","name":"write_file","input":{"path":"tasks_schema.json","content":"{\"version\": 1, \"items\": []}\n"}}
                                ],
                                "stop_reason":"tool_use",
                                "usage":{"input_tokens":120,"output_tokens":60}
                            }""")
                            // Step 17: Developer Worker runs real validation command
                            2 -> HttpResponseData(200, """{
                                "content": [
                                  {"type":"tool_use","id":"c3","name":"run_validation","input":{"command":"check-syntax"}}
                                ],
                                "stop_reason":"tool_use",
                                "usage":{"input_tokens":80,"output_tokens":20}
                            }""")
                            // Complete task
                            else -> HttpResponseData(200, """{
                                "content": [
                                  {"type":"tool_use","id":"c4","name":"complete_task","input":{"summary":"Created TodoApp.kt and tasks_schema.json; syntax check passed."}}
                                ],
                                "stop_reason":"tool_use",
                                "usage":{"input_tokens":60,"output_tokens":25}
                            }""")
                        }
                    }

                    else -> error("Unexpected URL: ${req.url}")
                }
            }
        }

        val gateway = LlmGateway(secrets, transport)
        val engine = ProjectManagerEngine(projectStore, configStore, gateway, backend, git)

        // Step 6 & 7 & 8: User describes project -> Manager asks clarification questions
        val turn1 = engine.sendUserMessage("Build me a small offline todo app")
        assertEquals(2, turn1.clarificationQuestions.size)
        assertFalse(turn1.specReadyForApproval)

        // Step 9 & 10: User answers -> Manager produces structured spec
        val turn2 = engine.sendUserMessage("Yes, store in JSON and support add, list, and done.")
        assertTrue(turn2.specReadyForApproval)
        assertTrue(File(projectStore.filesDir, "PROJECT_SPEC.md").isFile)

        // Step 11: User approves specification
        val approvedState = engine.approveSpecification()
        assertTrue(approvedState.spec.approved)

        // Step 12 & 13: Manager generates DAG plan
        val tasks = engine.generateDevelopmentPlan()
        assertEquals(1, tasks.size)
        assertEquals("tpl-developer", tasks[0].ownerAgentId)

        // Step 14-19: Worker runs in isolated workspace, writes real files, validates, QualityGate accepts & merges
        val summary = engine.runAutonomousCycle(cancelFlag = AtomicBoolean(false))
        assertEquals(listOf("T1"), summary.completedTasks)
        assertTrue(summary.failedTasks.isEmpty())
        assertTrue("src/TodoApp.kt" in summary.mergedFiles)
        assertTrue("tasks_schema.json" in summary.mergedFiles)

        // Verify both distinct providers were actually invoked
        assertEquals(3, pmCalls.get())
        assertEquals(3, devCalls.get())

        // Step 20 & 21: Simulate full app close & reopen (brand new store instance)
        val reopenedStore = AutonomousProjectStore(projectRoot, "todo-cli")
        val reloaded = reopenedStore.load()
        assertTrue(reloaded.spec.approved)
        assertEquals(WorkerTaskStatus.ACCEPTED, reloaded.tasks.first().status)
        assertTrue(reloaded.events.any { it.type == "file_changed" })
        assertTrue(reloaded.events.any { it.type == "task_completed" })
        assertTrue(reloaded.commits.isNotEmpty())
        assertTrue("Worker usage records must be persisted", reloaded.usage.any { it.agentId == "tpl-developer" && it.inputTokens > 0 })
        assertTrue("Manager posts automatic completion summary to PM Chat", reloaded.conversations.last().content.contains("Completed 1 task(s)"))
        assertTrue(File(reopenedStore.filesDir, "src/TodoApp.kt").isFile)
        assertTrue(File(reopenedStore.filesDir, "tasks_schema.json").isFile)
        assertTrue(File(reopenedStore.filesDir, "TASKS.md").isFile)
        assertTrue(File(reopenedStore.filesDir, "CHANGELOG.md").isFile)
    }


    @Test
    fun `anthropic and gemini adapters format multi-turn tool results and mission bridge maps workers`() {
        val secrets = InMemorySecretStore().apply {
            put("p-ant", "sk-ant-123456789012345")
            put("p-gem", "AIzaSyTest1234567890123456789")
        }
        val history = listOf(
            LlmMessage("user", "Inspect files"),
            LlmMessage("assistant", "", toolCalls = listOf(LlmToolCall("tc_1", "list_files", "{}"))),
            LlmMessage("tool", "src/App.kt", toolCallId = "tc_1", toolName = "list_files"),
        )
        val antReq = AnthropicAdapter().buildRequest(
            ProviderConnection("p-ant", "Anthropic", ApiFormat.ANTHROPIC, "https://api.anthropic.com/v1"),
            ModelProfile("m-ant", "Claude", "p-ant", "claude-3-5-sonnet"),
            secrets.get("p-ant")!!,
            LlmRequest("proj", messages = history),
        )
        assertTrue(antReq.body!!.contains("tool_use"))
        assertTrue(antReq.body.contains("tool_result"))
        assertTrue(antReq.body.contains("tc_1"))

        val gemReq = GeminiAdapter().buildRequest(
            ProviderConnection("p-gem", "Gemini", ApiFormat.GEMINI, "https://generativelanguage.googleapis.com/v1beta"),
            ModelProfile("m-gem", "Gemini", "p-gem", "gemini-2.5-flash"),
            secrets.get("p-gem")!!,
            LlmRequest("proj", messages = history),
        )
        assertTrue(gemReq.body!!.contains("functionCall"))
        assertTrue(gemReq.body.contains("functionResponse"))
        assertTrue(gemReq.body.contains("list_files"))

        val cfg = GlobalConfigStore.defaultConfig()
        val st = ProjectAutonomousState(
            projectId = "demo",
            spec = ProjectSpec(title = "Demo", summary = "Demo app", approved = true),
            tasks = listOf(
                AutonomousTask("T1", "Design", "d", ownerAgentId = "tpl-architect", status = WorkerTaskStatus.ACCEPTED),
                AutonomousTask("T2", "Build", "d", ownerAgentId = "tpl-developer", status = WorkerTaskStatus.RUNNING, dependsOn = listOf("T1")),
            ),
        )
        val model = AutonomyMissionBridge.buildMissionModel(st, cfg)
        assertEquals(2, Json.list(model["lanes"]).size)
        assertEquals("1.0", Json.str(Json.obj(Json.list(model["columns"]).first())["label"]))
    }

    @Test
    fun `local git manager checks out prior snapshot commit cleanly`() {
        val projDir = tmp.newFolder("checkout-proj")
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(projDir, backend)
        backend.writeFile(git.mainFilesDir, "main.kt", "val v = 1\n")
        val c1 = git.recordLocalCommit("aiwb/main", "initial")
        backend.writeFile(git.mainFilesDir, "main.kt", "val v = 2\n")
        git.recordLocalCommit("aiwb/main", "second")
        assertEquals("val v = 2\n", backend.readFile(git.mainFilesDir, "main.kt"))
        git.checkoutCommit(c1.sha)
        assertEquals("val v = 1\n", backend.readFile(git.mainFilesDir, "main.kt"))
    }

    @Test
    fun `project health audit, diff against commit, and starter blueprints work accurately`() {
        assertTrue(ProjectBlueprints.ALL.size >= 4)
        val projDir = tmp.newFolder("health-proj")
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(projDir, backend)
        backend.writeFile(git.mainFilesDir, "src/App.kt", "fun main() { println(\"v1\") }\n")
        val c1 = git.recordLocalCommit("aiwb/main", "initial")

        backend.writeFile(git.mainFilesDir, "src/App.kt", "fun main() { println(\"v2\") }\n")
        val diff = git.diffAgainstCommit(c1.sha)
        assertTrue(diff.contains("-fun main() { println(\"v1\") }"))
        assertTrue(diff.contains("+fun main() { println(\"v2\") }"))

        val st = ProjectAutonomousState(
            projectId = "health-proj",
            spec = ProjectSpec(title = "Health", summary = "Test", approved = true),
            tasks = listOf(AutonomousTask("T1", "Build", "d", ownerAgentId = "tpl-developer", status = WorkerTaskStatus.ACCEPTED)),
            commits = listOf(c1),
        )
        val report = ProjectHealthAudit.analyze(st, git.mainFilesDir, backend)
        assertEquals(100, report.score)
        assertEquals("HEALTHY", report.grade)
        assertTrue(report.syntaxOk)
    }

    @Test
    fun `quota parser handles openrouter 429 metadata and gateway auto-fails over to backup provider`() {
        val futureReset = System.currentTimeMillis() + 3_600_000L
        val or429Body = """{"error":{"message":"Rate limit exceeded: free-models-per-day.","code":429,"metadata":{"headers":{"X-RateLimit-Limit":"50","X-RateLimit-Remaining":"0","X-RateLimit-Reset":"$futureReset"}}}}"""
        assertTrue(QuotaParser.isDailyOrHardQuota429(or429Body))

        val q = QuotaParser.mergeFromResponse(ProviderQuotaStatus(), emptyMap(), or429Body, 429)
        assertEquals(50, q.limitRequests)
        assertEquals(0, q.remainingRequests)
        assertTrue(q.isInCooldown())

        val qCred = QuotaParser.mergeFromOpenRouterKey(q, """{"data":{"limit_remaining":9.42,"usage":0.58,"is_free_tier":false}}""")
        assertEquals(9.42, qCred.creditsRemainingUsd!!, 0.001)
        assertEquals(false, qCred.isFreeTier)

        // Test live automatic failover from Provider A (429) -> Provider B (200 OK)
        val secrets = InMemorySecretStore().apply {
            put("p-primary", "sk-primary-1234567890")
            put("p-backup", "sk-backup-9876543210")
        }
        val pA = ProviderConnection("p-primary", "OpenRouter", ApiFormat.OPENAI_COMPATIBLE, "https://primary.local/v1", priority = 10)
        val pB = ProviderConnection("p-backup", "Groq", ApiFormat.OPENAI_COMPATIBLE, "https://backup.local/v1", priority = 20)
        val mA = ModelProfile("m-primary", "OR Free", pA.id, "free-model")
        val mB = ModelProfile("m-backup", "Groq Llama", pB.id, "llama-3.3-70b")

        val updatedQuotas = LinkedHashMap<String, ProviderQuotaStatus>()
        var failoverLogged = false
        val gw = LlmGateway(
            secrets = secrets,
            transport = object : HttpTransport {
                override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
                    return if (req.url.startsWith("https://primary.local")) {
                        HttpResponseData(429, or429Body)
                    } else {
                        HttpResponseData(200, openAiContent("Success from Groq backup!"), headers = mapOf("x-ratelimit-limit-requests" to "1000", "x-ratelimit-remaining-requests" to "999"))
                    }
                }
            },
            sleepFn = {},
            onQuotaUpdated = { id, status -> updatedQuotas[id] = status },
        )

        val (resp, usedPair) = gw.completeWithFailover(
            candidates = listOf(pA to mA, pB to mB),
            request = LlmRequest("proj", messages = listOf(LlmMessage("user", "hi"))),
            onFailover = { from, to, _ ->
                if (from.id == pA.id && to.id == pB.id) failoverLogged = true
            },
        )
        assertTrue(failoverLogged)
        assertEquals("Success from Groq backup!", resp.content)
        assertEquals(pB.id, usedPair.first.id)
        assertTrue(updatedQuotas[pA.id]!!.isInCooldown())
        assertEquals(999, updatedQuotas[pB.id]!!.remainingRequests)

        // ProviderRouter skips pA while it is in cooldown
        val cfg = GlobalAutonomyConfig(
            providers = listOf(pA.copy(quota = updatedQuotas[pA.id]!!), pB.copy(quota = updatedQuotas[pB.id]!!)),
            modelProfiles = listOf(mA, mB),
            autoFailover = true,
        )
        val nextCandidates = ProviderRouter.buildCandidates(cfg, mA.id)
        assertEquals(pB.id, nextCandidates.first().first.id)
    }

    private fun openAiContent(content: String): String = StrictJson.stringify(
        linkedMapOf<String, Any?>(
            "choices" to listOf(linkedMapOf("message" to linkedMapOf("role" to "assistant", "content" to content), "finish_reason" to "stop")),
            "usage" to linkedMapOf("prompt_tokens" to 100L, "completion_tokens" to 50L),
        ),
    )
}
