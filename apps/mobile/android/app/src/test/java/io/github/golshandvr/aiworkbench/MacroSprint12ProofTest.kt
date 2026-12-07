package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MacroSprint12ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== 20 MACRO-SPRINT 12 PROOF TESTS ====================

    @Test
    fun ms12_01_dagWavePlannerGroupsParallelTasksIntoWaves() {
        val tasks = listOf(
            AutonomousTask(id = "t1", title = "A", description = "d", ownerAgentId = "d"),
            AutonomousTask(id = "t2", title = "B", description = "d", ownerAgentId = "d"),
            AutonomousTask(id = "t3", title = "C", description = "d", ownerAgentId = "d", dependsOn = listOf("t1", "t2")),
        )
        val waves = DagWavePlannerEngine.planWaves(tasks)
        assertEquals(2, waves.size)
        assertEquals(2, waves[0].taskIds.size)
        assertEquals(listOf("t3"), waves[1].taskIds)
    }

    @Test
    fun ms12_02_promptPiiPreSendGuardRedactsEmailAndCard() {
        val res = PromptPiiPreSendGuard.redact("Contact bob@company.com card 4111-2222-3333-4444")
        assertEquals(2, res.redactedCount)
        assertFalse(res.sanitizedPrompt.contains("bob@company.com"))
        assertTrue(res.sanitizedPrompt.contains("[REDACTED_CARD]"))
    }

    @Test
    fun ms12_03_responseTruncationDetectorFlagsUnclosedBraceAndFence() {
        val bad = ResponseTruncationDetector.check("```kotlin\nfun main() {\n  println(1)")
        assertTrue(bad.likelyTruncated)
        assertEquals(2, bad.reasons.size)
        assertFalse(ResponseTruncationDetector.check("```kotlin\nfun main() {}\n```").likelyTruncated)
    }

    @Test
    fun ms12_04_fallbackChainValidatorDetectsSingleProviderAndOrphans() {
        val cfg = GlobalAutonomyConfig(
            providers = listOf(ProviderConnection(id = "p1", name = "One", baseUrl = "https://x.io", enabled = true)),
            modelProfiles = listOf(ModelProfile(id = "m1", providerId = "p_missing", modelId = "x", displayName = "X", enabled = true)),
        )
        val audit = FallbackChainValidatorEngine.validate(cfg)
        assertFalse(audit.healthy)
        assertEquals(2, audit.warnings.size)
    }

    @Test
    fun ms12_05_promptExperimentBucketerIsDeterministic() {
        val b1 = PromptExperimentBucketer.assign("exp_v1", "project_alpha", 50)
        val b2 = PromptExperimentBucketer.assign("exp_v1", "project_alpha", 50)
        assertEquals(b1, b2)
    }

    @Test
    fun ms12_06_genericCatchAuditorFlagsThrowableCatch() {
        val dir = tempDir("ms12_06")
        try {
            File(dir, "Catch.kt").writeText("fun f() { try { x() } catch (e: Throwable) { println(e) } }\n")
            assertEquals(1, GenericCatchAuditorEngine.scan(dir).size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms12_07_fileNamingConventionAuditorChecksKotlinAndPython() {
        val dir = tempDir("ms12_07")
        try {
            File(dir, "bad_name.kt").writeText("")
            File(dir, "BadPyName.py").writeText("")
            File(dir, "GoodName.kt").writeText("")
            val v = FileNamingConventionAuditor.audit(dir)
            assertEquals(2, v.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms12_08_xmlResourceHygieneAuditorCatchesDuplicatesAndEmpties() {
        val xml = "<resources><string name=\"a\">Hi</string><string name=\"a\">Dup</string><string name=\"b\"></string></resources>"
        val issues = XmlResourceHygieneAuditor.auditStringsXml(xml)
        assertTrue(issues.any { it.rule == "DUPLICATE_STRING_KEY" && it.key == "a" })
        assertTrue(issues.any { it.rule == "EMPTY_STRING_VALUE" && it.key == "b" })
    }

    @Test
    fun ms12_09_cognitiveComplexityWeightsNestedControlFlowHigher() {
        val flat = "if (a) { x() }\nif (b) { y() }\n"
        val nested = "if (a) {\n  if (b) {\n    for (i in 1..3) { z() }\n  }\n}\n"
        assertTrue(CognitiveComplexityEngine.scoreCode(nested) > CognitiveComplexityEngine.scoreCode(flat))
    }

    @Test
    fun ms12_10_enumWireIntegrityCheckerRejectsInvalidAndDuplicateWires() {
        assertTrue(EnumWireIntegrityChecker.validateWires(listOf("task_done", "in_progress")).valid)
        assertFalse(EnumWireIntegrityChecker.validateWires(listOf("BadCase", "ok", "ok")).valid)
    }

    @Test
    fun ms12_11_httpsDowngradeGuardBlocksHttpRedirect() {
        assertFalse(HttpsDowngradeGuardEngine.isSafeRedirect("https://api.example.com", "http://api.example.com"))
        assertTrue(HttpsDowngradeGuardEngine.isSafeRedirect("https://api.example.com", "https://cdn.example.com"))
    }

    @Test
    fun ms12_12_sensitiveFileLocationAuditorFlagsKeystoreInAssets() {
        val dir = tempDir("ms12_12")
        try {
            val assets = File(dir, "assets").apply { mkdirs() }
            File(assets, "release.keystore").writeText("secret")
            assertEquals(1, SensitiveFileLocationAuditor.scanPublicDirs(dir).size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms12_13_burstSpendGuardBlocksExcessiveCycleCost() {
        assertFalse(BurstSpendGuardEngine.evaluate(1.25, maxPerCycleUsd = 0.50).allowed)
        assertTrue(BurstSpendGuardEngine.evaluate(0.15, maxPerCycleUsd = 0.50).allowed)
    }

    @Test
    fun ms12_14_backupRetentionPlannerKeepsLatestAndPrunesOldest() {
        val plan = BackupRetentionPlanner.plan(listOf("b1", "b2", "b3", "b4", "b5"), keepLatestCount = 2)
        assertEquals(listOf("b4", "b5"), plan.keepIds)
        assertEquals(listOf("b1", "b2", "b3"), plan.pruneIds)
    }

    @Test
    fun ms12_15_webhookHmacVerifierSignsAndVerifiesConstantTime() {
        val sig = WebhookHmacVerifierEngine.signSha256("{\"event\":\"push\"}", "top_secret")
        assertTrue(sig.startsWith("sha256="))
        assertTrue(WebhookHmacVerifierEngine.verify("{\"event\":\"push\"}", "top_secret", sig))
        assertFalse(WebhookHmacVerifierEngine.verify("{\"event\":\"tampered\"}", "top_secret", sig))
    }

    @Test
    fun ms12_16_fileCategoryMapperCategorizesExtensions() {
        assertEquals("Android / JVM", FileCategoryMapperEngine.categoryOf("MainActivity.kt"))
        assertEquals("Python", FileCategoryMapperEngine.categoryOf("runner.py"))
        assertEquals("CI / YAML", FileCategoryMapperEngine.categoryOf("ci.yml"))
    }

    @Test
    fun ms12_17_markdownTocGeneratorBuildsAnchorLinks() {
        val toc = MarkdownTocGeneratorEngine.generateToc("## Architecture Overview\n### Core Layer\n")
        assertTrue(toc.contains("- [Architecture Overview](#architecture-overview)"))
        assertTrue(toc.contains("  - [Core Layer](#core-layer)"))
    }

    @Test
    fun ms12_18_testGrowthSeriesComputesNetAndPercentGrowth() {
        val g = TestGrowthSeriesEngine.compute(listOf(200, 300, 446))
        assertEquals(246, g.netAdded)
        assertEquals(123.0, g.growthPercent, 0.1)
    }

    @Test
    fun ms12_19_auditQuickFixSuggesterMapsKnownRules() {
        assertTrue(AuditQuickFixSuggester.suggestFix("ROOT_CONTAINER_USER").contains("USER nonroot"))
    }

    @Test
    fun ms12_20_releasePreflightPackagerBuildsReadyPacket() {
        val pkt = ReleasePreflightPackager.buildPacket("AI Workbench", "7.0.0", 446, 0, 0, 240)
        assertTrue(pkt.readyForApproval)
        assertTrue(pkt.markdown.contains("READY FOR USER APPROVAL"))
        assertTrue(pkt.markdown.contains("240"))
    }
}
