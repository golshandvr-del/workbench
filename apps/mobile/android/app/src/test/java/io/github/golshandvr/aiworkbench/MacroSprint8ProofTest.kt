package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MacroSprint8ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== 20 MACRO-SPRINT 8 PROOF TESTS ====================

    @Test
    fun ms8_01_taskLeaseManagerPreventsDoubleClaimAndExpires() {
        val mgr = TaskLeaseManagerEngine()
        assertTrue(mgr.acquire("t1", "w1", nowMs = 100L, ttlMs = 500L))
        assertFalse(mgr.acquire("t1", "w2", nowMs = 200L, ttlMs = 500L))
        assertEquals(listOf("t1"), mgr.expiredTaskIds(nowMs = 700L))
        assertTrue(mgr.acquire("t1", "w2", nowMs = 700L, ttlMs = 500L))
    }

    @Test
    fun ms8_02_promptDeduplicatorDetectsNearDuplicates() {
        assertTrue(PromptDeduplicatorEngine.isNearDuplicate("Fix login crash on Android dark mode", "Fix Android login crash dark mode"))
        assertFalse(PromptDeduplicatorEngine.isNearDuplicate("Refactor SQL database schema", "Update README badges"))
    }

    @Test
    fun ms8_03_streamingThroughputComputesTtftAndTps() {
        val m = StreamingThroughputEngine.compute(startedAtMs = 1000L, firstTokenAtMs = 1250L, completedAtMs = 3250L, outputTokens = 100)
        assertEquals(250L, m.ttftMs)
        assertEquals(50.0, m.tokensPerSecond, 0.1)
    }

    @Test
    fun ms8_04_outputSchemaCoercerNormalizesStringBooleansAndNumbers() {
        val coerced = OutputSchemaCoercerEngine.coerce(mapOf("ok" to "true", "count" to "42", "name" to "demo"))
        assertEquals(true, coerced["ok"])
        assertEquals(42L, coerced["count"])
        assertEquals("demo", coerced["name"])
    }

    @Test
    fun ms8_05_goalDecomposerProducesFourOrderedPhases() {
        val phases = GoalDecomposerEngine.decompose("Add offline encrypted sync")
        assertEquals(4, phases.size)
        assertEquals("Audit & Baseline", phases.first().name)
    }

    @Test
    fun ms8_06_fileModularizationAdvisorFlagsOversizedFiles() {
        val dir = tempDir("ms8_06")
        try {
            val content = "class Alpha\nclass Beta\n" + "// line\n".repeat(420)
            File(dir, "Big.kt").writeText(content)
            val res = FileModularizationAdvisor.analyze(dir, maxLines = 400)
            assertEquals(1, res.size)
            assertTrue("Alpha" in res.first().topLevelTypes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms8_07_hardcodedIpScannerDetectsLanIpAndIgnoresLoopback() {
        val dir = tempDir("ms8_07")
        try {
            File(dir, "Net.kt").writeText("val a = \"192.168.1.50\"\nval b = \"127.0.0.1\"\n")
            val hits = HardcodedIpScannerEngine.scan(dir)
            assertEquals(1, hits.size)
            assertEquals("192.168.1.50", hits.first().ip)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms8_08_swallowedExceptionDetectorFlagsEmptyCatch() {
        val dir = tempDir("ms8_08")
        try {
            File(dir, "Risk.kt").writeText("fun f() { try { work() } catch (e: Exception) { } }\n")
            val hits = SwallowedExceptionDetector.scan(dir)
            assertEquals(1, hits.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms8_09_commentedCodeDetectorFindsContiguousCodeComments() {
        val dir = tempDir("ms8_09")
        try {
            File(dir, "Old.kt").writeText("// val a = 1\n// val b = 2\n// val c = 3\n// val d = 4\n// return a + b\n")
            val blocks = CommentedCodeDetectorEngine.scan(dir, minConsecutive = 5)
            assertEquals(1, blocks.size)
            assertEquals(5, blocks.first().lineCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms8_10_lineEndingConsistencyCheckerDetectsMixedCrlfAndTrailingSpace() {
        val dir = tempDir("ms8_10")
        try {
            File(dir, "Mix.kt").writeText("val a = 1   \r\nval b = 2\n")
            val rep = LineEndingConsistencyChecker.check(dir)
            assertEquals(1, rep.mixedCrlfFiles.size)
            assertEquals(1, rep.trailingSpaceLines)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms8_11_sqlInjectionPatternScannerCatchesInterpolatedSql() {
        val dir = tempDir("ms8_11")
        try {
            File(dir, "Dao.kt").writeText("val q = \"SELECT * FROM users WHERE id = \$userId\"\n")
            val hits = SqlInjectionPatternScanner.scan(dir)
            assertEquals(1, hits.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms8_12_webViewSecurityAuditorDetectsUnsafeSettings() {
        val dir = tempDir("ms8_12")
        try {
            File(dir, "Web.kt").writeText("webView.settings.javaScriptEnabled = true\nwebView.settings.allowFileAccess = true\n")
            val risks = WebViewSecurityAuditorEngine.audit(dir)
            assertEquals(1, risks.size)
            assertEquals("WEBVIEW_JS_AND_FILE_ACCESS", risks.first().rule)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms8_13_domainAllowlistPolicyBlocksUnlistedHosts() {
        val allowed = setOf("api.openai.com", "github.com")
        assertTrue(DomainAllowlistPolicyEngine.check("https://api.openai.com/v1/chat", allowed).allowed)
        assertFalse(DomainAllowlistPolicyEngine.check("https://evil.example.net/steal", allowed).allowed)
    }

    @Test
    fun ms8_14_jwtExpiryInspectorDetectsAlgNoneAndExpiry() {
        // Header: {"alg":"none"}, Payload: {"exp":1000}
        val jwt = "eyJhbGciOiJub25lIn0.eyJleHAiOjEwMDB9.sig"
        val rep = JwtExpiryInspectorEngine.inspect(jwt, nowEpochSeconds = 2000L)
        assertTrue(rep.wellFormed)
        assertTrue(rep.algNoneHazard)
        assertTrue(rep.expired)
    }

    @Test
    fun ms8_15_zipBombRatioGuardBlocksExtremeCompressionRatio() {
        val bad = ZipBombRatioGuardEngine.evaluate(compressedBytes = 1000L, uncompressedBytes = 500_000L, entryCount = 5)
        assertFalse(bad.safe)
        val ok = ZipBombRatioGuardEngine.evaluate(compressedBytes = 10_000L, uncompressedBytes = 50_000L, entryCount = 5)
        assertTrue(ok.safe)
    }

    @Test
    fun ms8_16_roiTimeSavedEstimatorComputesHoursAndNetValue() {
        val st = ProjectAutonomousState(
            projectId = "roi_demo",
            tasks = listOf(
                AutonomousTask(id = "t1", title = "A", description = "d", ownerAgentId = "d", status = WorkerTaskStatus.ACCEPTED),
                AutonomousTask(id = "t2", title = "B", description = "d", ownerAgentId = "d", status = WorkerTaskStatus.ACCEPTED),
            ),
        )
        val rep = RoiTimeSavedEstimatorEngine.estimate(st, hourlyEngineerRateUsd = 60.0)
        assertEquals(1.5, rep.estimatedHoursSaved, 0.01)
        assertTrue(rep.netValueUsd > 80.0)
    }

    @Test
    fun ms8_17_issueAutoTaggerAssignsExpectedLabels() {
        val labels = IssueAutoTaggerEngine.suggestLabels("Crash on OAuth login button", "NullPointerException in UI auth")
        assertTrue("bug" in labels)
        assertTrue("security" in labels)
        assertTrue("ui" in labels)
    }

    @Test
    fun ms8_18_migrationGuideGeneratorListsBreakingSignatures() {
        val md = MigrationGuideGeneratorEngine.generate("6.0.0", "7.0.0", listOf("save(id: String, old: Int)"))
        assertTrue(md.contains("Breaking API Changes (1)"))
        assertTrue(md.contains("save(id: String, old: Int)"))
    }

    @Test
    fun ms8_19_dependencyCycleMermaidRendersDirectedCycle() {
        val m = DependencyCycleMermaidEngine.renderCycle(listOf("core", "autonomy", "ui"))
        assertTrue(m.contains("core[\"core\"] --> autonomy[\"autonomy\"]"))
        assertTrue(m.contains("ui[\"ui\"] --> core[\"core\"]"))
    }

    @Test
    fun ms8_20_auditCsvExporterEscapesCommasAndQuotes() {
        val csv = AuditCsvExporterEngine.exportRows(
            listOf("File", "Message"),
            listOf(listOf("App.kt", "Error, \"quoted\" detail")),
        )
        assertTrue(csv.contains("\"Error, \"\"quoted\"\" detail\""))
    }
}
