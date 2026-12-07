package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MacroSprint9ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== 20 MACRO-SPRINT 9 PROOF TESTS ====================

    @Test
    fun ms9_01_outputGroundingVerifierCatchesUngroundedUrls() {
        val out = "See https://docs.example.com/a and https://hallucinated.invalid/x."
        val corpus = "Official reference: https://docs.example.com/a"
        val rep = OutputGroundingVerifierEngine.verifyUrls(out, corpus)
        assertFalse(rep.fullyGrounded)
        assertEquals(listOf("https://docs.example.com/a"), rep.verifiedUrls)
        assertEquals(listOf("https://hallucinated.invalid/x"), rep.ungroundedUrls)
    }

    @Test
    fun ms9_02_tokenBudgetAllocatorDistributesProportionally() {
        val tasks = listOf(
            AutonomousTask(id = "t1", title = "A", description = "d", ownerAgentId = "d", priority = 80, requiredFiles = listOf("a", "b")),
            AutonomousTask(id = "t2", title = "B", description = "d", ownerAgentId = "d", priority = 20),
        )
        val alloc = TokenBudgetAllocatorEngine.allocate(tasks, 10_000)
        assertTrue((alloc["t1"] ?: 0) > (alloc["t2"] ?: 0))
    }

    @Test
    fun ms9_03_latencyPercentileCalculatorComputesP50P95P99() {
        val samples = (1L..100L).toList()
        val stats = LatencyPercentileCalculator.compute(samples)
        assertEquals(50L, stats.p50Ms)
        assertEquals(95L, stats.p95Ms)
        assertEquals(99L, stats.p99Ms)
    }

    @Test
    fun ms9_04_answerRubricEvaluatorChecksRequiredAndForbiddenTerms() {
        val rubric = AnswerRubricEvaluatorEngine.Rubric(
            requiredTerms = listOf("sandbox", "tests"),
            forbiddenTerms = listOf("pushed to github"),
            minLength = 20,
        )
        val ok = AnswerRubricEvaluatorEngine.evaluate("All tests passed locally in Sandbox.", rubric)
        assertTrue(ok.passed)
        val bad = AnswerRubricEvaluatorEngine.evaluate("Pushed to GitHub already.", rubric)
        assertFalse(bad.passed)
    }

    @Test
    fun ms9_05_markdownSanitizerBalancesUnclosedCodeFence() {
        val broken = "```kotlin\nval x = 1"
        val fixed = MarkdownSanitizerEngine.balanceCodeFences(broken)
        assertTrue(fixed.endsWith("```"))
        assertEquals(2, fixed.lines().count { it.trimStart().startsWith("```") })
    }

    @Test
    fun ms9_06_gradleMemoryConfigAuditorVerifiesMetaspaceAndCache() {
        val dir = tempDir("ms9_06")
        try {
            val bad = File(dir, "bad.properties").apply { writeText("org.gradle.jvmargs=-Xmx512m -XX:MaxMetaspaceSize=256m\n") }
            assertFalse(GradleMemoryConfigAuditor.audit(bad).optimal)
            val good = File(dir, "good.properties").apply { writeText("org.gradle.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=768m\norg.gradle.caching=true\n") }
            assertTrue(GradleMemoryConfigAuditor.audit(good).optimal)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms9_07_ciFlakeRateTrackerDetectsFlakyFlipFlopRuns() {
        val flaky = CiFlakeRateTrackerEngine.analyze(listOf(true, false, true, false, true, false))
        assertTrue(flaky.flaky)
        val stable = CiFlakeRateTrackerEngine.analyze(listOf(true, true, true, true))
        assertFalse(stable.flaky)
    }

    @Test
    fun ms9_08_ciPathFilterAdvisorMapsMonorepoTargets() {
        val mob = CiPathFilterAdvisorEngine.affectedTargets(listOf("apps/mobile/android/Main.kt"))
        assertEquals(setOf("mobile-android"), mob)
        val shared = CiPathFilterAdvisorEngine.affectedTargets(listOf("packages/contracts/schema.json"))
        assertTrue("contracts" in shared && "mobile-android" in shared && "desktop-python" in shared)
    }

    @Test
    fun ms9_09_testTimeBudgeterFlagsSlowTests() {
        val slow = TestTimeBudgeterEngine.findSlowTests(mapOf("FastTest" to 50L, "HeavyE2ETest" to 2500L), slaMs = 1000L)
        assertEquals(1, slow.size)
        assertEquals("HeavyE2ETest", slow.first().testName)
    }

    @Test
    fun ms9_10_staleBranchDetectorProtectsMainAndFlagsMergedOrOld() {
        val branches = listOf(
            StaleBranchDetectorEngine.BranchInfo("main", 100, false),
            StaleBranchDetectorEngine.BranchInfo("feat/old", 45, false),
            StaleBranchDetectorEngine.BranchInfo("fix/done", 2, true),
        )
        val stale = StaleBranchDetectorEngine.findStale(branches, maxAgeDays = 30)
        assertEquals(setOf("feat/old", "fix/done"), stale.map { it.name }.toSet())
    }

    @Test
    fun ms9_11_constantTimeCompareMatchesAndRejects() {
        assertTrue(ConstantTimeCompareEngine.equalsConstantTime("token_abc123", "token_abc123"))
        assertFalse(ConstantTimeCompareEngine.equalsConstantTime("token_abc123", "token_abc124"))
    }

    @Test
    fun ms9_12_passphraseStrengthEstimatorRatesWeakAndStrong() {
        assertEquals("WEAK", PassphraseStrengthEstimator.evaluate("12345").rating)
        assertEquals("STRONG", PassphraseStrengthEstimator.evaluate("Workbench#2026!Secure").rating)
    }

    @Test
    fun ms9_13_cspHeaderBuilderOmitsUnsafeDirectives() {
        val csp = CspHeaderBuilderEngine.buildStrict(scriptNonce = "abc123", connectOrigins = listOf("https://api.openai.com"))
        assertTrue(csp.contains("'nonce-abc123'"))
        assertFalse(csp.contains("unsafe-inline"))
        assertFalse(csp.contains("unsafe-eval"))
    }

    @Test
    fun ms9_14_pathBoundaryGuardBlocksParentTraversal() {
        val dir = tempDir("ms9_14")
        try {
            assertNotNull(PathBoundaryGuardEngine.resolveSafely(dir, "src/App.kt"))
            assertNull(PathBoundaryGuardEngine.resolveSafely(dir, "../../etc/passwd"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms9_15_advisoryMatcherDetectsAffectedPackages() {
        val matched = AdvisoryMatcherEngine.match(
            installed = mapOf("okhttp" to "4.9.0", "junit" to "4.13.2"),
            advisories = listOf(AdvisoryMatcherEngine.Advisory("CVE-2026-0001", "okhttp", "4.9.0", "HIGH")),
        )
        assertEquals(1, matched.size)
        assertEquals("CVE-2026-0001", matched.first().cveId)
    }

    @Test
    fun ms9_16_taskEtaPredictorComputesRemainingMinutes() {
        val eta = TaskEtaPredictorEngine.predict(remainingTasks = 6, avgMinutesPerTask = 4.0, activeWorkers = 2)
        assertEquals(12.0, eta.estimatedMinutes, 0.01)
    }

    @Test
    fun ms9_17_releaseBadgeBarFormatsCompactStatusStrip() {
        val bar = ReleaseBadgeBarEngine.renderBar(testsPassed = 386, lintErrors = 0, securityClean = true, sbomComponents = 14)
        assertTrue(bar.contains("386 OK"))
        assertTrue(bar.contains("0 errors"))
        assertTrue(bar.contains("PASS"))
    }

    @Test
    fun ms9_18_codeReviewTimeEstimatorClassifiesPrSize() {
        val est = CodeReviewTimeEstimator.estimate(addedLines = 200, removedLines = 100, filesTouched = 5)
        assertEquals("L", est.sizeLabel)
        assertEquals(30, est.estimatedMinutes)
    }

    @Test
    fun ms9_19_bilingualDigitNormalizerConvertsPersianAndArabicDigits() {
        assertEquals("8080", BilingualDigitNormalizer.normalize("۸۰۸۰"))
        assertEquals("12.50", BilingualDigitNormalizer.normalize("١٢٫٥٠"))
    }

    @Test
    fun ms9_20_workspaceIndexBuilderIndexesFilesSorted() {
        val dir = tempDir("ms9_20")
        try {
            File(dir, "b.kt").writeText("val b = 1")
            File(dir, "a.md").writeText("# A")
            val idx = WorkspaceIndexBuilderEngine.buildIndex(dir)
            assertEquals(2, idx.size)
            assertEquals("a.md", idx.first().path)
        } finally {
            dir.deleteRecursively()
        }
    }
}
