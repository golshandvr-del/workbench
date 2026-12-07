package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

class MacroSprint5ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== STAGE 1 BUG AUDIT #5 REGRESSION TEST ====================

    @Test
    fun bugfix5_turkishLocaleCaseSafetyAcrossRateLimitAndSanitizer() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            val rl = RateLimitHeaderParserEngine.parse(mapOf("RETRY-AFTER" to "45", "X-RATELIMIT-REMAINING" to "12"))
            assertEquals(45L, rl.retryAfterSeconds)
            assertEquals(12, rl.remainingRequests)
        } finally {
            Locale.setDefault(prev)
        }
    }

    // ==================== 20 MACRO-SPRINT 5 PROOF TESTS ====================

    @Test
    fun ms5_01_featureCostAttributionBreaksDownByCategory() {
        val state = ProjectAutonomousState(
            projectId = "p_attr",
            tasks = listOf(
                AutonomousTask(id = "t1", title = "Add UI layout", description = "d", ownerAgentId = "d"),
                AutonomousTask(id = "t2", title = "Harden auth security", description = "d", ownerAgentId = "d"),
            ),
            usage = listOf(
                UsageRecord(id = "u1", projectId = "p_attr", taskId = "t1", providerId = "p", modelProfileId = "m", estimatedCostUsd = 0.30),
                UsageRecord(id = "u2", projectId = "p_attr", taskId = "t2", providerId = "p", modelProfileId = "m", estimatedCostUsd = 0.70),
            ),
        )
        val rep = FeatureCostAttributionEngine.analyze(state)
        assertEquals(1.0, rep.totalUsd, 0.001)
        assertEquals("Security", rep.breakdown.first().category)
        assertEquals(70.0, rep.breakdown.first().sharePercent, 0.1)
    }

    @Test
    fun ms5_02_promptQualityScorerPenalizesVagueShortPrompts() {
        val bad = PromptQualityScorerEngine.score("fix it")
        assertTrue(bad.score < 50)
        assertEquals("D", bad.grade)
        val good = PromptQualityScorerEngine.score("Refactor LoginActivity.kt to validate email format and add unit tests.")
        assertEquals("A", good.grade)
    }

    @Test
    fun ms5_03_hallucinationFileGuardCatchesNonExistentPaths() {
        val dir = tempDir("ms5_03")
        try {
            File(dir, "Real.kt").writeText("class Real")
            val res = HallucinationFileGuardEngine.verifyClaimedPaths(dir, listOf("Real.kt", "Ghost.kt", "../etc/passwd"))
            assertFalse(res.allVerified)
            assertEquals(listOf("Real.kt"), res.verifiedPaths)
            assertEquals(2, res.hallucinatedPaths.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms5_04_jsonOutputRepairEngineStripsFencesAndTrailingCommas() {
        val raw = "Sure! Here is JSON:\n```json\n{\"ok\": true, \"items\": [1, 2,],}\n```\n"
        val repaired = JsonOutputRepairEngine.repair(raw)
        assertEquals("{\"ok\": true, \"items\": [1, 2]}", repaired)
    }

    @Test
    fun ms5_05_contextWindowFitEngineDetectsOverflow() {
        val small = ContextWindowFitEngine.evaluate("hello world", contextLimitTokens = 8192, reservedOutputTokens = 1024)
        assertTrue(small.fits)
        val huge = ContextWindowFitEngine.evaluate("x".repeat(40_000), contextLimitTokens = 8192, reservedOutputTokens = 1024)
        assertFalse(huge.fits)
    }

    @Test
    fun ms5_06_goldenSnapshotDiffEngineDetectsLineMismatch() {
        assertTrue(GoldenSnapshotDiffEngine.diff("a\nb", "a\nb").matches)
        val d = GoldenSnapshotDiffEngine.diff("a\nb", "a\nc")
        assertFalse(d.matches)
        assertTrue(d.diffLines.any { it.contains("- L2: b") })
        assertTrue(d.diffLines.any { it.contains("+ L2: c") })
    }

    @Test
    fun ms5_07_testCoverageGapPrioritizerRanksUntestedFiles() {
        val dir = tempDir("ms5_07")
        try {
            File(dir, "Covered.kt").writeText("class Covered\n")
            File(dir, "CoveredTest.kt").writeText("class CoveredTest { val c = Covered() }\n")
            File(dir, "UntestedBig.kt").writeText("val x = 1\n".repeat(220))
            val rep = TestCoverageGapPrioritizer.analyze(dir)
            assertEquals(2, rep.productionFiles)
            assertEquals(1, rep.gaps.size)
            assertEquals("HIGH", rep.gaps.first().priority)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms5_08_regexTestbenchSimulatesPositiveAndNegativeCases() {
        val rep = RegexTestbenchEngine.run("""^\d{3}-\d{4}$""", listOf("123-4567"), listOf("abc-1234", "12-345"))
        assertTrue(rep.validRegex)
        assertEquals(1, rep.passedPositive)
        assertEquals(2, rep.passedNegative)
    }

    @Test
    fun ms5_09_mockHttpFixtureGeneratorBuildsValidJsonMock() {
        val eps = listOf(ApiContractExtractorEngine.DiscoveredEndpoint("GET", "/v1/health", "App.kt", 10))
        val json = MockHttpFixtureGenerator.generateMockJson(eps)
        assertTrue(json.contains("\"GET /v1/health\""))
        assertTrue(json.contains("\"status\": 200"))
    }

    @Test
    fun ms5_10_conventionalCommitLinterValidatesHeaders() {
        assertTrue(ConventionalCommitLinter.lint("feat(mobile): add offline backup").valid)
        assertFalse(ConventionalCommitLinter.lint("Updated stuff.").valid)
    }

    @Test
    fun ms5_11_dockerfileSecurityAuditorFlagsLatestRootAndCurlPipe() {
        val dir = tempDir("ms5_11")
        try {
            File(dir, "Dockerfile").writeText("FROM python:latest\nRUN curl -s https://x.io/i.sh | sh\n")
            val findings = DockerfileSecurityAuditor.audit(dir)
            assertTrue(findings.any { it.rule == "LATEST_BASE_TAG" })
            assertTrue(findings.any { it.rule == "ROOT_CONTAINER_USER" })
            assertTrue(findings.any { it.rule == "CURL_PIPE_SHELL" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms5_12_githubActionsSecurityAuditorFlagsUnpinnedAndMissingPermissions() {
        val dir = tempDir("ms5_12")
        try {
            val wf = File(dir, ".github/workflows").apply { mkdirs() }
            File(wf, "ci.yml").writeText("on: [pull_request_target]\njobs:\n  b:\n    steps:\n      - uses: some/action@main\n")
            val rep = GithubActionsSecurityAuditor.audit(dir)
            assertEquals(1, rep.workflowsScanned)
            assertTrue(rep.issues.any { it.rule == "MISSING_PERMISSIONS_BLOCK" })
            assertTrue(rep.issues.any { it.rule == "PULL_REQUEST_TARGET" })
            assertTrue(rep.issues.any { it.rule == "UNPINNED_ACTION_REF" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms5_13_rateLimitHeaderParserExtractsValues() {
        val info = RateLimitHeaderParserEngine.parse(mapOf("Retry-After" to "30", "X-RateLimit-Remaining-Requests" to "5"))
        assertEquals(30L, info.retryAfterSeconds)
        assertEquals(5, info.remainingRequests)
    }

    @Test
    fun ms5_14_networkResiliencePolicyValidatorRejectsUnboundedRetries() {
        assertTrue(NetworkResiliencePolicyValidator.validate(10_000L, 30_000L, 3, 8_000L).valid)
        val bad = NetworkResiliencePolicyValidator.validate(0L, 500L, 20, 100L)
        assertFalse(bad.valid)
        assertEquals(4, bad.issues.size)
    }

    @Test
    fun ms5_15_secretRedactionPipelineMasksTokens() {
        val raw = "Authorization: Bearer abcdef1234567890 key=sk-1234567890abcdef12 gh=ghp_1234567890abcdef1234"
        val clean = SecretRedactionPipeline.sanitize(raw)
        assertFalse(clean.contains("abcdef1234567890"))
        assertTrue(clean.contains("Bearer [REDACTED]"))
        assertTrue(clean.contains("[REDACTED_API_KEY]"))
        assertTrue(clean.contains("[REDACTED_GH_TOKEN]"))
    }

    @Test
    fun ms5_16_onboardingReadinessScorerCalculatesRepoScore() {
        val dir = tempDir("ms5_16")
        try {
            File(dir, "README.md").writeText("# Hi")
            File(dir, "LICENSE").writeText("MIT")
            val res = OnboardingReadinessScorer.score(dir)
            assertEquals(40, res.score)
            assertTrue("README.md" in res.presentItems)
            assertTrue("CONTRIBUTING.md" in res.missingItems)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms5_17_toolUsageAnalyticsIdentifiesTopAndUnusedTools() {
        val sum = ToolUsageAnalyticsEngine.summarize(setOf("audit", "sbom", "clone"), listOf("audit", "audit", "sbom"))
        assertEquals(3, sum.totalInvocations)
        assertEquals("audit", sum.topTools.first().first)
        assertEquals(listOf("clone"), sum.unusedTools)
    }

    @Test
    fun ms5_18_dailyStandupComposerFormatsSections() {
        val st = ProjectAutonomousState(
            projectId = "wb",
            tasks = listOf(
                AutonomousTask(id = "t1", title = "Done Task", description = "d", ownerAgentId = "d", status = WorkerTaskStatus.ACCEPTED),
                AutonomousTask(id = "t2", title = "Next Task", description = "d", ownerAgentId = "d", status = WorkerTaskStatus.QUEUED),
                AutonomousTask(id = "t3", title = "Blocked Task", description = "d", ownerAgentId = "d", status = WorkerTaskStatus.FAILED, lastError = "Timeout"),
            ),
        )
        val md = DailyStandupComposerEngine.compose(st)
        assertTrue(md.contains("Done Task"))
        assertTrue(md.contains("Next Task"))
        assertTrue(md.contains("Blocked Task"))
    }

    @Test
    fun ms5_19_milestoneRoadmapTrackerComputesOverallProgress() {
        val sum = MilestoneRoadmapTrackerEngine.summarize(
            listOf(
                MilestoneRoadmapTrackerEngine.Milestone("m1", "Sprint 1", 20, 20),
                MilestoneRoadmapTrackerEngine.Milestone("m2", "Sprint 2", 20, 10),
            ),
        )
        assertEquals(2, sum.totalMilestones)
        assertEquals(1, sum.completedMilestones)
        assertEquals(75.0, sum.overallPercent, 0.01)
    }

    @Test
    fun ms5_20_exportChecksumVerifierDetectsTampering() {
        val dir = tempDir("ms5_20")
        try {
            val f = File(dir, "data.json").apply { writeText("{\"v\":1}") }
            val manifest = ExportChecksumVerifierEngine.generateManifest(dir)
            assertTrue(ExportChecksumVerifierEngine.verifyManifest(dir, manifest).isEmpty())
            f.writeText("{\"v\":2}")
            val mismatches = ExportChecksumVerifierEngine.verifyManifest(dir, manifest)
            assertEquals(1, mismatches.size)
            assertTrue(mismatches.first().startsWith("MODIFIED:"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
