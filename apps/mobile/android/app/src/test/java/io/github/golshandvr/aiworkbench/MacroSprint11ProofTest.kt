package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MacroSprint11ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== 20 MACRO-SPRINT 11 PROOF TESTS ====================

    @Test
    fun ms11_01_roundRobinFairSchedulerInterleavesAcrossOwners() {
        val tasks = listOf(
            AutonomousTask(id = "a1", title = "A1", description = "d", ownerAgentId = "agentA", priority = 90),
            AutonomousTask(id = "a2", title = "A2", description = "d", ownerAgentId = "agentA", priority = 80),
            AutonomousTask(id = "b1", title = "B1", description = "d", ownerAgentId = "agentB", priority = 50),
        )
        val batch = RoundRobinFairScheduler.scheduleBatch(tasks, maxBatch = 2)
        assertEquals(listOf("a1", "b1"), batch.map { it.id })
    }

    @Test
    fun ms11_02_healStrategySelectorReturnsAutoRecoverablePlaybooks() {
        val p1 = HealStrategySelectorEngine.select("HTTP 429 rate limit exceeded")
        assertTrue(p1.autoRecoverable)
        assertEquals("RATE_LIMIT", p1.errorClass)
        val p2 = HealStrategySelectorEngine.select("Call requires API level 26 [NewApi]")
        assertEquals("LINT_NEWAPI", p2.errorClass)
    }

    @Test
    fun ms11_03_memoryFreshnessScorerDecaysOldAndBoostsReused() {
        val fresh = MemoryFreshnessScorerEngine.score(ageDays = 1.0, reuseCount = 3)
        val stale = MemoryFreshnessScorerEngine.score(ageDays = 120.0, reuseCount = 0)
        assertTrue(fresh > stale)
    }

    @Test
    fun ms11_04_checkpointResumeTracksCompletedAndRemaining() {
        val tasks = listOf(
            AutonomousTask(id = "t1", title = "Done", description = "d", ownerAgentId = "d", status = WorkerTaskStatus.ACCEPTED),
            AutonomousTask(id = "t2", title = "Next", description = "d", ownerAgentId = "d", status = WorkerTaskStatus.QUEUED),
        )
        val cp = CheckpointResumeEngine.createCheckpoint("s11", tasks)
        assertEquals(setOf("t1"), cp.completedTaskIds)
        assertEquals(listOf("t2"), cp.remainingTaskIds)
    }

    @Test
    fun ms11_05_writeConflictArbitratorDetectsOverlappingFiles() {
        val tasks = listOf(
            AutonomousTask(id = "t1", title = "A", description = "d", ownerAgentId = "d", requiredFiles = listOf("App.kt", "Ui.kt")),
            AutonomousTask(id = "t2", title = "B", description = "d", ownerAgentId = "d", requiredFiles = listOf("Ui.kt", "Net.kt")),
        )
        val conflicts = WriteConflictArbitratorEngine.detectOverlaps(tasks)
        assertEquals(1, conflicts.size)
        assertEquals(listOf("Ui.kt"), conflicts.first().overlappingFiles)
    }

    @Test
    fun ms11_06_unusedParamHintScannerFlagsSingleOccurrenceLocalVal() {
        val dir = tempDir("ms11_06")
        try {
            File(dir, "Sample.kt").writeText("fun f() {\n  val deadLocal = 42\n  val liveLocal = 7\n  println(liveLocal)\n}\n")
            val hints = UnusedParamHintScanner.scan(dir)
            assertEquals(1, hints.size)
            assertEquals("deadLocal", hints.first().variableName)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms11_07_graphHubRankerFindsHighestDegreeNode() {
        val hubs = GraphHubRankerEngine.rank(listOf("ui" to "core", "autonomy" to "core", "test" to "core"))
        assertEquals("core", hubs.first().node)
        assertEquals(3, hubs.first().fanIn)
    }

    @Test
    fun ms11_08_duplicateStringAdvisorFlagsRepeatedLiterals() {
        val dir = tempDir("ms11_08")
        try {
            File(dir, "Msgs.kt").writeText("val a = \"Network timeout occurred\"\nval b = \"Network timeout occurred\"\nval c = \"Network timeout occurred\"\n")
            val dups = DuplicateStringAdvisorEngine.scan(dir, minOccurrences = 3)
            assertEquals(1, dups.size)
            assertEquals(3, dups.first().occurrences)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms11_09_testAssertionDensityFlagsHollowTests() {
        val dir = tempDir("ms11_09")
        try {
            File(dir, "HollowTest.kt").writeText("@Test fun smoke() { println(\"hi\") }\n")
            File(dir, "RealTest.kt").writeText("@Test fun real() { assertEquals(2, 1 + 1) }\n")
            val rep = TestAssertionDensityMeter.measure(dir)
            assertEquals(2, rep.totalTests)
            assertEquals(1, rep.totalAssertions)
            assertEquals(listOf("HollowTest.kt"), rep.hollowTestFiles)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms11_10_platformParityMatrixComputesSharedAndGaps() {
        val rep = PlatformParityMatrixEngine.compare(setOf("chat", "audit", "mobile_qr"), setOf("chat", "audit", "desktop_tray"))
        assertEquals(listOf("audit", "chat"), rep.shared)
        assertEquals(50.0, rep.parityPercent, 0.01)
    }

    @Test
    fun ms11_11_apiKeyProviderDetectorRecognizesPrefixes() {
        assertEquals("Anthropic", ApiKeyProviderDetector.detectProvider("sk-ant-api03-xxxx"))
        assertEquals("Google Gemini", ApiKeyProviderDetector.detectProvider("AIzaSyDummyKey"))
        assertEquals("Groq", ApiKeyProviderDetector.detectProvider("gsk_dummy123"))
    }

    @Test
    fun ms11_12_secureNonceGeneratorProducesValidHex() {
        val n1 = SecureNonceGeneratorEngine.generateHexNonce(16)
        val n2 = SecureNonceGeneratorEngine.generateHexNonce(16)
        assertTrue(n1.matches(Regex("^[0-9a-f]{32}$")))
        assertNotEquals(n1, n2)
    }

    @Test
    fun ms11_13_gitignoreSecurityAuditorChecksSensitiveExclusions() {
        val dir = tempDir("ms11_13")
        try {
            File(dir, ".gitignore").writeText(".env\nlocal.properties\n")
            val rep = GitignoreSecurityAuditor.audit(dir)
            assertFalse(rep.secure)
            assertTrue("*.keystore" in rep.missingPatterns)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms11_14_tlsPinningConfigValidatorRequiresBackupPin() {
        val pin = "sha256/" + "A".repeat(43) + "="
        assertFalse(TlsPinningConfigValidator.validate(listOf(pin)).valid)
        assertTrue(TlsPinningConfigValidator.validate(listOf(pin, pin)).valid)
    }

    @Test
    fun ms11_15_permissionEscalationWatcherFlagsDangerousAdded() {
        val diff = PermissionEscalationWatcher.compare(
            setOf("android.permission.INTERNET"),
            setOf("android.permission.INTERNET", "android.permission.CAMERA"),
        )
        assertTrue(diff.requiresSecurityReview)
        assertEquals(listOf("android.permission.CAMERA"), diff.dangerousAdded)
    }

    @Test
    fun ms11_16_relativeTimeHumanizerFormatsPersianAndEnglish() {
        val lbl = RelativeTimeHumanizerEngine.format(185L)
        assertEquals("3m ago", lbl.en)
        assertEquals("3 دقیقه پیش", lbl.fa)
    }

    @Test
    fun ms11_17_progressStepperFormatterRendersAsciiBar() {
        assertEquals("[#####-----] 50% (5/10)", ProgressStepperFormatter.renderBar(5, 10, 10))
    }

    @Test
    fun ms11_18_providerEfficiencyRankerOrdersBestFirst() {
        val ranked = ProviderEfficiencyRanker.rank(
            listOf(
                ProviderEfficiencyRanker.ProviderMetric("SlowExpensive", 0.80, 4000L, 0.018),
                ProviderEfficiencyRanker.ProviderMetric("FastFree", 0.98, 400L, 0.0),
            ),
        )
        assertEquals("FastFree", ranked.first().providerName)
    }

    @Test
    fun ms11_19_searchSynonymExpanderAddsRelatedTerms() {
        val terms = SearchSynonymExpanderEngine.expand("auth perf")
        assertTrue("oauth" in terms && "latency" in terms)
    }

    @Test
    fun ms11_20_executiveReadinessJsonExporterProducesValidJson() {
        val json = ExecutiveReadinessJsonExporter.exportJson("aiwb", 426, 0, true, 220)
        assertTrue(json.contains("\"tests_passed\": 426") || json.contains("\"tests_passed\":426"))
        assertTrue(json.contains("\"total_ideas\": 220") || json.contains("\"total_ideas\":220"))
    }
}
