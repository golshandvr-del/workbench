package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MacroSprint7ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== STAGE 1 BUG AUDIT #7 REGRESSION TEST ====================

    @Test
    fun bugfix7_releaseReadinessAuditBoundRepositoryDetail() {
        val dir = tempDir("ms7_bugfix")
        try {
            File(dir, "README.md").writeText("# Bound Repo\n")
            val state = ProjectAutonomousState(projectId = "bound_demo")
            val binding = GitHubRepositoryBinding(
                projectId = "bound_demo",
                repositoryId = 12345L,
                owner = "golshandvr-del",
                repoName = "workbench",
                activeBranch = "main",
            )
            val rep = ReleaseReadinessAuditor.evaluate(state, dir, AndroidLocalExecutionBackend(), binding)
            val gh = rep.checks.first { it.id == "github" }
            assertTrue(gh.passed)
            assertTrue(gh.detail.contains("golshandvr-del/workbench"))
        } finally {
            dir.deleteRecursively()
        }
    }

    // ==================== 20 MACRO-SPRINT 7 PROOF TESTS ====================

    @Test
    fun ms7_01_tokenBucketRateLimiterEnforcesBurstAndRefill() {
        val rl = TokenBucketRateLimiter(capacity = 2.0, refillPerSecond = 1.0, initialNowMs = 0L)
        assertTrue(rl.tryAcquire(1.0, 0L))
        assertTrue(rl.tryAcquire(1.0, 0L))
        assertFalse(rl.tryAcquire(1.0, 100L))
        assertTrue(rl.tryAcquire(1.0, 1200L))
    }

    @Test
    fun ms7_02_idempotencyKeyLedgerDeduplicatesWithinTtl() {
        val ledger = IdempotencyKeyLedger(ttlMs = 1000L)
        assertTrue(ledger.claim("push:t1", 100L))
        assertFalse(ledger.claim("push:t1", 500L))
        assertTrue(ledger.claim("push:t1", 1500L))
    }

    @Test
    fun ms7_03_heartbeatStallDetectorFlagsExpiredWorkers() {
        val beats = listOf(
            HeartbeatStallDetectorEngine.WorkerHeartbeat("w1", "t1", 1000L),
            HeartbeatStallDetectorEngine.WorkerHeartbeat("w2", "t2", 190_000L),
        )
        val stalled = HeartbeatStallDetectorEngine.findStalled(beats, nowMs = 200_000L, stallThresholdMs = 60_000L)
        assertEquals(1, stalled.size)
        assertEquals("w1", stalled.first().workerId)
    }

    @Test
    fun ms7_04_gracefulDegradationSelectsAppropriateMode() {
        assertEquals(GracefulDegradationEngine.Mode.OFFLINE_READONLY, GracefulDegradationEngine.selectMode(false, 2, 5.0).mode)
        assertEquals(GracefulDegradationEngine.Mode.ECONOMY, GracefulDegradationEngine.selectMode(true, 1, 5.0).mode)
        assertEquals(GracefulDegradationEngine.Mode.FULL, GracefulDegradationEngine.selectMode(true, 2, 5.0).mode)
    }

    @Test
    fun ms7_05_taskDeadLetterQueueQuarantinesAndReplays() {
        val dlq = TaskDeadLetterQueueEngine()
        val task = AutonomousTask(id = "t99", title = "Broken", description = "d", ownerAgentId = "d", lastError = "OOM", attemptCount = 3)
        dlq.quarantine(task)
        assertEquals(1, dlq.listAll().size)
        val replayed = dlq.replay("t99")
        assertEquals("OOM", replayed?.lastError)
        assertTrue(dlq.listAll().isEmpty())
    }

    @Test
    fun ms7_06_csvIntegrityValidatorDetectsJaggedRowsAndDupHeaders() {
        val bad = CsvIntegrityValidatorEngine.validate("a,a\n1,2,3\n")
        assertFalse(bad.valid)
        assertEquals(2, bad.issues.size)
        val good = CsvIntegrityValidatorEngine.validate("id,name\n1,Alice\n2,Bob\n")
        assertTrue(good.valid)
        assertEquals(2, good.rowCount)
    }

    @Test
    fun ms7_07_yamlDuplicateKeyLinterDetectsTabsAndDuplicates() {
        val issues = YamlDuplicateKeyLinter.lint("name: CI\n\tbad: 1\nname: Dup\n")
        assertTrue(issues.any { it.rule == "TAB_INDENTATION" })
        assertTrue(issues.any { it.rule == "DUPLICATE_TOP_KEY" })
    }

    @Test
    fun ms7_08_jsonConfigDiffEngineReportsAddedRemovedChanged() {
        val d = JsonConfigDiffEngine.diff(mapOf("a" to 1, "b" to 2), mapOf("b" to 3, "c" to 4))
        assertEquals(listOf("c"), d.added)
        assertEquals(listOf("a"), d.removed)
        assertEquals(listOf("b"), d.changed)
    }

    @Test
    fun ms7_09_cronExpressionValidatorValidatesFiveFields() {
        assertTrue(CronExpressionValidator.validate("0 * * * *").valid)
        assertFalse(CronExpressionValidator.validate("0 * *").valid)
    }

    @Test
    fun ms7_10_bidiTrojanSourceScannerCatchesInvisibleOverrides() {
        val dir = tempDir("ms7_10")
        try {
            File(dir, "Evil.kt").writeText("val x = \"safe\u202Eevil\"\n")
            val rep = BidiTrojanSourceScanner.scan(dir)
            assertFalse(rep.clean)
            assertEquals("U+202E", rep.hits.first().codePointHex)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms7_11_batterySprintThrottlerPausesOnLowBatteryOrThermal() {
        assertFalse(BatterySprintThrottlerEngine.evaluate(15, isCharging = false, thermalHigh = false).allowBackgroundSprint)
        assertFalse(BatterySprintThrottlerEngine.evaluate(90, isCharging = true, thermalHigh = true).allowBackgroundSprint)
        assertEquals(3, BatterySprintThrottlerEngine.evaluate(80, isCharging = true, thermalHigh = false).maxWorkers)
    }

    @Test
    fun ms7_12_memoryPressureAdvisorClassifiesHeapUsage() {
        assertEquals(MemoryPressureAdvisorEngine.TrimLevel.TRIM_CRITICAL, MemoryPressureAdvisorEngine.advise(900, 1000).trimLevel)
        assertEquals(MemoryPressureAdvisorEngine.TrimLevel.NONE, MemoryPressureAdvisorEngine.advise(300, 1000).trimLevel)
    }

    @Test
    fun ms7_13_imageResolutionAuditorFlagsHeavyImages() {
        val dir = tempDir("ms7_13")
        try {
            File(dir, "huge.png").writeBytes(ByteArray(400 * 1024))
            val hits = ImageResolutionAuditorEngine.scan(dir, maxKb = 300L)
            assertEquals(1, hits.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms7_14_startupBudgetCheckerIdentifiesSlowestPhase() {
        val audit = StartupBudgetCheckerEngine.evaluate(mapOf("keystore" to 120L, "ui_inflate" to 420L), budgetMs = 500L)
        assertFalse(audit.withinBudget)
        assertEquals("ui_inflate", audit.slowestPhase)
    }

    @Test
    fun ms7_15_payloadCompressionEstimatorComputesGzipSavings() {
        val stats = PayloadCompressionEstimator.estimate("{\"repeat\":\"aiworkbench\"}\n".repeat(100))
        assertTrue(stats.compressedBytes < stats.rawBytes)
        assertTrue(stats.savingsPercent > 70.0)
    }

    @Test
    fun ms7_16_codeOwnersAssignerResolvesReviewers() {
        val rules = CodeOwnersAssignerEngine.parseRules("* @core-team\n/apps/mobile/ @android-lead\n")
        val reviewers = CodeOwnersAssignerEngine.assignReviewers(rules, listOf("apps/mobile/Main.kt", "README.md"))
        assertTrue("@android-lead" in reviewers)
        assertTrue("@core-team" in reviewers)
    }

    @Test
    fun ms7_17_riskTestMatrixRanksHighestRiskFirst() {
        val matrix = RiskTestMatrixEngine.buildMatrix(mapOf("ui" to 30, "vault" to 90))
        assertEquals("vault", matrix.first().module)
        assertTrue(matrix.first().requiredTier.contains("SECURITY_REVIEW"))
    }

    @Test
    fun ms7_18_sprintRetroSynthesizerSummarizesOutcomes() {
        val st = ProjectAutonomousState(
            projectId = "retro_demo",
            tasks = listOf(AutonomousTask(id = "t1", title = "A", description = "d", ownerAgentId = "d", status = WorkerTaskStatus.ACCEPTED)),
        )
        val md = SprintRetroSynthesizerEngine.synthesize(st)
        assertTrue(md.contains("What Went Well"))
        assertTrue(md.contains("Action Items"))
    }

    @Test
    fun ms7_19_slaEscalationTrackerFindsOverdueTickets() {
        val tickets = listOf(
            SlaEscalationTrackerEngine.EscalationTicket("esc1", 0L, 15L),
            SlaEscalationTrackerEngine.EscalationTicket("esc2", 1_000_000L, 60L),
        )
        val overdue = SlaEscalationTrackerEngine.findOverdue(tickets, nowMs = 1_200_000L)
        assertEquals(listOf("esc1"), overdue.map { it.id })
    }

    @Test
    fun ms7_20_healthBadgeSvgGeneratorRendersEscapedSvg() {
        val svg = HealthBadgeSvgGenerator.generateSvg("Health", 94)
        assertTrue(svg.startsWith("<svg"))
        assertTrue(svg.contains("94/100"))
        assertTrue(svg.contains("#2ea043"))
    }
}
