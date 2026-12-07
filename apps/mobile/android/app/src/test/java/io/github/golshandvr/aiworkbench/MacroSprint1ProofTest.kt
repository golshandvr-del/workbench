package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import io.github.golshandvr.aiworkbench.core.StrictJson
import io.github.golshandvr.aiworkbench.core.Tokens5
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

class MacroSprint1ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    private fun sampleConfig(dynamicCost: Boolean = true, adversarial: Boolean = true): GlobalAutonomyConfig {
        val provA = ProviderConnection(id = "p_free", name = "Groq Free", format = ApiFormat.OPENAI_COMPATIBLE, baseUrl = "https://api.groq.com/openai/v1")
        val profA = ModelProfile(id = "m_fast", providerId = "p_free", modelId = "llama-3.1-8b", displayName = "Llama 8B Fast", enabled = true, costPer1kInputUsd = 0.0, costPer1kOutputUsd = 0.0)
        val provB = ProviderConnection(id = "p_pro", name = "Anthropic Pro", format = ApiFormat.ANTHROPIC, baseUrl = "https://api.anthropic.com/v1")
        val profB = ModelProfile(id = "m_pro", providerId = "p_pro", modelId = "claude-3-7-sonnet", displayName = "Claude Sonnet Pro", enabled = true, costPer1kInputUsd = 0.003, costPer1kOutputUsd = 0.015)
        return GlobalAutonomyConfig(
            providers = listOf(provB, provA),
            modelProfiles = listOf(profB, profA),
            dynamicCostRouting = dynamicCost,
            adversarialReviewEnabled = adversarial,
        )
    }

    private fun sampleCandidates(cfg: GlobalAutonomyConfig): List<Pair<ProviderConnection, ModelProfile>> {
        val provs = cfg.providers.associateBy { it.id }
        return cfg.modelProfiles.map { provs.getValue(it.providerId) to it }
    }

    // ==================== STAGE 1 BUG FIX REGRESSION TESTS ====================

    @Test
    fun bugfix_persianLocaleStrictJsonAndHexSafety() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale("fa", "IR"))
            val json = StrictJson.stringify(mapOf("ctrl" to "a\u0007b"))
            assertTrue("Expected ASCII \\u0007 escape under fa_IR locale, got: $json", json.contains("\\u0007"))
            val hex = Tokens5.hex(0x001A2B3C)
            assertEquals("#1a2b3c", hex)
            val cache = LlmResponseCacheEngine()
            val key = cache.cacheKey("m", "s", "u")
            assertTrue("SHA-256 hex must be ASCII hex under fa_IR", key.matches(Regex("^[0-9a-f]{64}$")))
        } finally {
            Locale.setDefault(prev)
        }
    }

    @Test
    fun bugfix_releaseReadinessAuditChecksAllWorkflows() {
        val dir = tempDir("audit_multi_wf")
        try {
            val wfDir = File(dir, ".github/workflows").apply { mkdirs() }
            File(wfDir, "a_valid.yml").writeText("name: CI\non: [push]\njobs:\n  build:\n    runs-on: ubuntu-latest\n")
            File(wfDir, "b_broken.yml").writeText("name: Broken\n\tinvalid_tab_indent: [unclosed\n")
            File(dir, "README.md").writeText("# Demo\n")
            val state = ProjectAutonomousState(projectId = "demo")
            val report = ReleaseReadinessAuditor.evaluate(state, dir, AndroidLocalExecutionBackend(), null)
            val ciCheck = report.checks.first { it.id == "ci" }
            assertFalse("Audit must fail when 2nd workflow YAML is invalid", ciCheck.passed)
            assertTrue(ciCheck.detail.contains("b_broken.yml"))
        } finally {
            dir.deleteRecursively()
        }
    }

    // ==================== 20 MACRO-SPRINT 1 PROOF TESTS ====================

    @Test
    fun ms1_01_liveCostRoutingCoordinatorRoutesSimpleTasksToCheapModel() {
        val cfg = sampleConfig(dynamicCost = true)
        val candidates = sampleCandidates(cfg)
        val task = AutonomousTask(id = "t1", title = "Update README typo", description = "Fix minor readme doc typo", ownerAgentId = "doc1", priority = 20)
        val choice = LiveCostRoutingCoordinator.selectCandidate(cfg, task, "doc_writer", candidates, currentProjectCostUsd = 0.05)
        assertEquals("m_fast", choice.profile.id)
        assertTrue(choice.rerouted)
    }

    @Test
    fun ms1_02_liveAdversarialReviewGateTriggersOnSecurityTask() {
        val cfg = sampleConfig(adversarial = true)
        val task = AutonomousTask(id = "t_sec", title = "Harden OAuth token vault", description = "Update keystore crypto", ownerAgentId = "dev1", priority = 90)
        val gate = LiveAdversarialReviewGate.evaluateForTask(cfg, task, authorModelId = "claude-3-7-sonnet")
        assertTrue(gate.triggered)
        assertEquals("m_fast", gate.reviewerProfileId)
    }

    @Test
    fun ms1_03_promptContextCompactorTrimsToTokenBudget() {
        val chunks = listOf(
            PromptContextCompactor.ContextChunk("hi", "Core Spec", "Critical requirement ".repeat(40), priority = 10),
            PromptContextCompactor.ContextChunk("lo", "Verbose Log", "Noise line\n".repeat(300), priority = 1),
        )
        val res = PromptContextCompactor.compact(chunks, maxTokens = 250)
        assertTrue(res.finalEstimatedTokens <= 280)
        assertTrue("hi" in res.includedIds)
        assertTrue("lo" in res.droppedIds)
        assertTrue(res.savedPercent > 30.0)
    }

    @Test
    fun ms1_04_taskAutoSplitterSplitsOversizedDeliverables() {
        val bigTask = AutonomousTask(
            id = "t_big",
            title = "Build Full Module",
            description = "Implement models, store, ui, tests, docs, and migration.",
            ownerAgentId = "dev1",
            requiredFiles = listOf("a.kt", "b.kt", "c.kt", "d.kt", "e.kt", "f.kt"),
        )
        val plan = TaskAutoSplitterEngine.analyzeAndSplit(bigTask, maxDeliverablesPerTask = 2)
        assertTrue(plan.shouldSplit)
        assertEquals(3, plan.subtasks.size)
        assertEquals(listOf("t_big_p1"), plan.subtasks[1].dependsOn)
        assertEquals(listOf("t_big_p2"), plan.subtasks[2].dependsOn)
    }

    @Test
    fun ms1_05_licenseAndSupplyChainAuditorDetectsUnpinnedAndHttp() {
        val dir = tempDir("supply_chain")
        try {
            File(dir, "build.gradle").writeText("repositories { maven { url 'http://insecure.repo/m2' } }\ndependencies { implementation 'com.foo:bar:+' }\n")
            File(dir, "requirements.txt").writeText("requests\nflask==3.0.0\n")
            val report = LicenseAndSupplyChainAuditor.audit(dir)
            assertEquals(2, report.scannedManifests)
            assertTrue(report.findings.any { it.rule == "INSECURE_REGISTRY_HTTP" })
            assertTrue(report.findings.any { it.rule == "UNPINNED_DYNAMIC_VERSION" })
            assertTrue(report.findings.any { it.rule == "UNPINNED_PYTHON_REQ" })
            assertTrue(report.riskScore >= 50)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms1_06_techDebtRadarEngineFlagsComplexityAndTodos() {
        val dir = tempDir("tech_debt")
        try {
            val big = buildString {
                repeat(320) { appendLine("if (x > $it) { println($it) } // TODO fix") }
            }
            File(dir, "LegacyManager.kt").writeText(big)
            val report = TechDebtRadarEngine.scan(dir)
            assertEquals(1, report.filesAnalyzed)
            assertTrue(report.hotspots.isNotEmpty())
            assertTrue(report.hotspots.first().debtScore >= 50)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms1_07_semanticCodeSearchEngineRanksSymbolDefinitionsFirst() {
        val dir = tempDir("sem_search")
        try {
            File(dir, "BillingService.kt").writeText("class BillingService {\n  fun calculateInvoice() = 42\n}\n")
            File(dir, "Notes.txt").writeText("remember calculateInvoice later\n")
            val hits = SemanticCodeSearchEngine.search(dir, "calculateInvoice")
            assertTrue(hits.size >= 2)
            assertEquals("BillingService.kt", hits.first().path)
            assertEquals("calculateInvoice", hits.first().symbolHint)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms1_08_apiContractExtractorGeneratesOpenApiYaml() {
        val dir = tempDir("openapi_ext")
        try {
            File(dir, "Routes.kt").writeText("@GetMapping(\"/api/v1/projects\")\nfun list() {}\n@PostMapping(\"/api/v1/projects\")\nfun create() {}\n")
            val eps = ApiContractExtractorEngine.extractEndpoints(dir)
            assertEquals(2, eps.size)
            val yaml = ApiContractExtractorEngine.generateOpenApiYaml("Demo API", "1.0.0", eps)
            assertTrue(yaml.contains("openapi: 3.0.3"))
            assertTrue(yaml.contains("\"/api/v1/projects\""))
            assertTrue(yaml.contains("post:"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms1_09_deadCodeDetectorFindsUnreferencedHelper() {
        val dir = tempDir("dead_code")
        try {
            File(dir, "Main.kt").writeText("fun main() { ActiveHelper.run() }\n")
            File(dir, "ActiveHelper.kt").writeText("object ActiveHelper { fun run() {} }\n")
            File(dir, "OrphanLegacy.kt").writeText("object OrphanLegacy { fun old() {} }\n")
            val unused = DeadCodeDetectorEngine.findUnusedFiles(dir)
            assertEquals(1, unused.size)
            assertEquals("OrphanLegacy.kt", unused.first().path)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms1_10_semanticReleaseEngineBumpsVersionAndGeneratesChangelog() {
        val commits = listOf(
            GitCommitRecord("abc1234", "main", "feat(ui): add live model arena", "t1", emptyList(), "2026-12-06T00:00:00Z"),
            GitCommitRecord("def5678", "main", "fix(core): persian locale json escape", "t2", emptyList(), "2026-12-06T00:01:00Z"),
        )
        val plan = SemanticReleaseEngine.computeNextRelease("6.0.0", commits)
        assertEquals("MINOR", plan.bumpKind)
        assertEquals("6.1.0", plan.nextVersion)
        assertTrue(plan.changelogMarkdown.contains("### Features"))
        assertTrue(plan.changelogMarkdown.contains("### Fixes"))
    }

    @Test
    fun ms1_11_snapshotRollbackGuardRestoresCorruptedFile() {
        val dir = tempDir("snap_rb")
        try {
            val f = File(dir, "App.kt").apply { writeText("val v = 1\n") }
            val snap = SnapshotRollbackGuard.capture(dir)
            f.writeText("BROKEN CONTENT")
            File(dir, "TempJunk.kt").writeText("junk")
            val res = SnapshotRollbackGuard.rollback(dir, snap, deleteNewFiles = true)
            assertEquals("val v = 1\n", f.readText())
            assertTrue("App.kt" in res.restoredFiles)
            assertTrue("TempJunk.kt" in res.deletedExtraFiles)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms1_12_privacyComplianceScannerDetectsEmailAndCard() {
        val dir = tempDir("pii_scan")
        try {
            File(dir, "Seed.kt").writeText("val userEmail = \"alice@realcorp.io\"\nval card = \"4111-2222-3333-4444\"\n")
            val report = PrivacyComplianceScanner.scan(dir)
            assertFalse(report.compliant)
            assertTrue(report.findings.any { it.category == "PAYMENT_CARD_PAN" })
            assertTrue(report.findings.any { it.category == "PERSONAL_EMAIL" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms1_13_performanceBudgetEngineFlagsOversizedAsset() {
        val dir = tempDir("perf_budget")
        try {
            File(dir, "hero.png").writeBytes(ByteArray(600 * 1024))
            val report = PerformanceBudgetEngine.evaluate(dir, budgetKb = 500L, singleAssetLimitKb = 500L)
            assertFalse(report.withinBudget)
            assertEquals(1, report.oversizedAssets.size)
            assertTrue(report.oversizedAssets.first().recommendation.contains("WebP"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms1_14_llmResponseCacheEngineRespectsTtlAndLru() {
        val cache = LlmResponseCacheEngine(maxEntries = 2, ttlMs = 1000L)
        val k1 = cache.cacheKey("m", "sys", "p1")
        val k2 = cache.cacheKey("m", "sys", "p2")
        val k3 = cache.cacheKey("m", "sys", "p3")
        cache.put(k1, "r1", nowMs = 100L)
        cache.put(k2, "r2", nowMs = 100L)
        assertEquals("r1", cache.get(k1, nowMs = 200L))
        cache.put(k3, "r3", nowMs = 250L) // evicts k2 (LRU)
        assertNull(cache.get(k2, nowMs = 300L))
        assertNull(cache.get(k1, nowMs = 2000L)) // expired TTL
    }

    @Test
    fun ms1_15_i18nRtlAuditorDetectsMissingKeysAndLeftRightAttrs() {
        val dir = tempDir("i18n_rtl")
        try {
            File(dir, "res/values").mkdirs()
            File(dir, "res/values-fa").mkdirs()
            File(dir, "res/layout").mkdirs()
            File(dir, "res/values/strings.xml").writeText("<resources><string name=\"a\">A</string><string name=\"b\">B</string></resources>")
            File(dir, "res/values-fa/strings.xml").writeText("<resources><string name=\"a\">الف</string></resources>")
            File(dir, "res/layout/main.xml").writeText("<LinearLayout android:paddingLeft=\"8dp\" />")
            val report = I18nRtlAuditorEngine.audit(dir)
            assertEquals(2, report.defaultKeysCount)
            assertEquals(listOf("b"), report.missingTranslations["values-fa"])
            assertEquals(1, report.rtlLayoutWarnings.size)
            assertTrue(report.score < 100)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms1_16_missionReplayControllerBuildsAndFiltersTranscript() {
        val state = ProjectAutonomousState(
            projectId = "proj_r",
            events = listOf(
                ExecutionEvent(id = "e1", timestamp = "2026-12-06T10:00:00Z", projectId = "proj_r", taskId = "t1", agentId = "dev1", type = "task_started", message = "Started build"),
                ExecutionEvent(id = "e2", timestamp = "2026-12-06T10:01:00Z", projectId = "proj_r", taskId = "t1", type = "recovery", message = "Supervisor healed syntax error"),
            ),
        )
        val session = MissionReplayController.buildSession(state)
        assertEquals(2, session.totalSteps)
        assertEquals("Supervisor", session.frameAt(1)?.actor)
        assertEquals(1, session.filterByActor("Supervisor").size)
        assertTrue(session.toTranscriptMarkdown().contains("Supervisor healed syntax error"))
    }

    @Test
    fun ms1_17_projectVelocityDigestEngineComputesMetrics() {
        val state = ProjectAutonomousState(
            projectId = "proj_v",
            tasks = listOf(
                AutonomousTask(id = "t1", title = "A", description = "d", ownerAgentId = "dev1", status = WorkerTaskStatus.ACCEPTED),
                AutonomousTask(id = "t2", title = "B", description = "d", ownerAgentId = "dev1", status = WorkerTaskStatus.FAILED),
            ),
            events = listOf(ExecutionEvent(id = "e1", projectId = "proj_v", type = "recovery", message = "Supervisor auto-heal succeeded")),
        )
        val digest = ProjectVelocityDigestEngine.generate(state)
        assertEquals(2, digest.totalTasks)
        assertEquals(1, digest.acceptedTasks)
        assertEquals(1, digest.supervisorHeals)
        assertEquals(50.0, digest.completionPercent, 0.01)
    }

    @Test
    fun ms1_18_agentPersonaStudioCreatesAndValidatesCustomPersonas() {
        val presets = AgentPersonaStudio.builtInPresets()
        assertTrue(presets.size >= 2)
        presets.forEach { assertTrue(AgentPersonaStudio.validate(it).valid) }
        val bad = AgentPersonaStudio.createPersona("x", "A", "dev", "short", allowedPaths = listOf("../etc"))
        val v = AgentPersonaStudio.validate(bad)
        assertFalse(v.valid)
        assertTrue(v.errors.size >= 2)
    }

    @Test
    fun ms1_19_architectureDiagramEngineGeneratesMermaidGraph() {
        val dir = tempDir("arch_diag")
        try {
            File(dir, "Ui.kt").writeText("package com.demo.ui\nimport com.demo.core.Repo\nclass Ui\n")
            File(dir, "Repo.kt").writeText("package com.demo.core\nclass Repo\n")
            val res = ArchitectureDiagramEngine.generateMermaid(dir)
            assertEquals(2, res.moduleCount)
            assertEquals(1, res.edgeCount)
            assertTrue(res.mermaidCode.contains("ui --> core"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms1_20_encryptedBackupBundleEngineRoundTripsAndDetectsTampering() {
        val payload = "{\"project\":\"aiworkbench\",\"tasks\":20}"
        val env = EncryptedBackupBundleEngine.encryptPayload(payload, "SuperSecretPass2026!")
        val decrypted = EncryptedBackupBundleEngine.decryptPayload(env, "SuperSecretPass2026!")
        assertEquals(payload, decrypted)
        var failed = false
        try {
            EncryptedBackupBundleEngine.decryptPayload(env, "WrongPassphrase!")
        } catch (_: Exception) {
            failed = true
        }
        assertTrue("Wrong passphrase must fail AES-GCM decryption", failed)
    }
}
