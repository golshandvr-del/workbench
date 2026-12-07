package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

class MacroSprint4ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== STAGE 1 BUG AUDIT #4 REGRESSION TEST ====================

    @Test
    fun bugfix4_turkishLocaleWireEnumAndAdrStatusSafety() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            assertEquals(AgentMessageType.TASK_ASSIGNMENT, AgentMessageType.parse("TASK_ASSIGNMENT"))
            assertEquals(AgentMessageType.ESCALATION, AgentMessageType.parse("ESCALATION"))
            assertEquals(AdrStatus.ACCEPTED, AdrStatus.parse("ACCEPTED"))
        } finally {
            Locale.setDefault(prev)
        }
    }

    // ==================== 20 MACRO-SPRINT 4 PROOF TESTS ====================

    @Test
    fun ms4_01_codeCloneDetectorFindsDuplicatedBlocks() {
        val dir = tempDir("ms4_01")
        try {
            val block = "val x1 = computeAlpha(input)\nval x2 = computeBeta(x1)\nval x3 = computeGamma(x2)\nval x4 = computeDelta(x3)\nval x5 = finalizeResult(x4)\n"
            File(dir, "A.kt").writeText(block)
            File(dir, "B.kt").writeText(block)
            val rep = CodeCloneDetectorEngine.detect(dir, windowLines = 5)
            assertTrue(rep.duplicateGroups.isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_02_magicNumberDetectorFindsUnexplainedLiterals() {
        val dir = tempDir("ms4_02")
        try {
            File(dir, "Calc.kt").writeText("fun calc(x: Int) = x * 7391 + 42\nconst val SAFE = 9999\n")
            val hits = MagicNumberDetectorEngine.scan(dir)
            assertTrue(hits.any { it.literal == "7391" })
            assertFalse(hits.any { it.literal == "9999" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_03_nestingDepthAnalyzerFlagsArrowCode() {
        val dir = tempDir("ms4_03")
        try {
            File(dir, "Deep.kt").writeText("fun f() { if (a) { if (b) { if (c) { if (d) { println(1) } } } } }\n")
            val deep = NestingDepthAnalyzerEngine.analyze(dir, thresholdDepth = 5)
            assertEquals(1, deep.size)
            assertEquals(5, deep.first().maxDepth)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_04_apiBreakingChangeDetectorCatchesRemovedPublicFun() {
        val oldCode = "fun load(id: String)\nfun save(id: String, data: String)\n"
        val newCode = "fun load(id: String)\nfun save(id: String)\n"
        val diff = ApiBreakingChangeDetector.compare(oldCode, newCode)
        assertTrue(diff.hasBreakingChanges)
        assertTrue(diff.removedSignatures.any { it.contains("save(id: String, data: String)") })
    }

    @Test
    fun ms4_05_importHygieneAuditorFlagsWildcardAndDuplicate() {
        val dir = tempDir("ms4_05")
        try {
            File(dir, "Imp.kt").writeText("import java.util.*\nimport java.io.File\nimport java.io.File\n")
            val issues = ImportHygieneAuditorEngine.audit(dir)
            assertTrue(issues.any { it.kind == "WILDCARD_IMPORT" })
            assertTrue(issues.any { it.kind == "DUPLICATE_IMPORT" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_06_logQualityAuditorCatchesSecretLogging() {
        val dir = tempDir("ms4_06")
        try {
            File(dir, "Auth.kt").writeText("fun login(apiKey: String) { println(\"Key=\" + apiKey) }\n")
            val issues = LogQualityAuditorEngine.scan(dir)
            assertEquals(1, issues.size)
            assertEquals("HIGH", issues.first().severity)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_07_sloErrorBudgetCalculatesAvailabilityAndBudget() {
        val ok = SloErrorBudgetEngine.evaluate(totalRequests = 1000, failedRequests = 5, targetSloPercent = 99.0)
        assertTrue(ok.healthy)
        assertEquals(50.0, ok.remainingErrorBudgetPercent, 0.1)
        val bad = SloErrorBudgetEngine.evaluate(totalRequests = 100, failedRequests = 5, targetSloPercent = 99.0)
        assertFalse(bad.healthy)
    }

    @Test
    fun ms4_08_resourceLeakScannerFlagsUnclosedStream() {
        val dir = tempDir("ms4_08")
        try {
            File(dir, "Io.kt").writeText("fun read(p: String) {\n  val s = FileInputStream(p)\n  s.read()\n}\n")
            val hints = ResourceLeakScannerEngine.scan(dir)
            assertEquals(1, hints.size)
            assertEquals("FileInputStream", hints.first().resourceType)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_09_mainThreadBlockingDetectorFlagsSleepInActivity() {
        val dir = tempDir("ms4_09")
        try {
            File(dir, "HomeActivity.kt").writeText("class HomeActivity {\n  fun onCreate() {\n    Thread.sleep(200)\n  }\n}\n")
            val hits = MainThreadBlockingDetector.scan(dir)
            assertEquals(1, hits.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_10_canaryRolloutDecisionPromotesHoldsAndRollbacks() {
        val rb = CanaryRolloutDecisionEngine.evaluate(0.2, 1.8, 100.0, 105.0, 100, 200)
        assertEquals(CanaryRolloutDecisionEngine.Decision.ROLLBACK, rb.decision)
        val hold = CanaryRolloutDecisionEngine.evaluate(0.2, 0.2, 100.0, 140.0, 100, 200)
        assertEquals(CanaryRolloutDecisionEngine.Decision.HOLD, hold.decision)
        val ok = CanaryRolloutDecisionEngine.evaluate(0.2, 0.2, 100.0, 105.0, 100, 200)
        assertEquals(CanaryRolloutDecisionEngine.Decision.PROMOTE, ok.decision)
    }

    @Test
    fun ms4_11_weakCryptoAuditorDetectsMd5AndAesEcb() {
        val dir = tempDir("ms4_11")
        try {
            File(dir, "Crypto.kt").writeText("val d = MessageDigest.getInstance(\"MD5\")\nval c = Cipher.getInstance(\"AES/ECB/PKCS5Padding\")\n")
            val rep = WeakCryptoAuditorEngine.audit(dir)
            assertFalse(rep.clean)
            assertEquals(2, rep.findings.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_12_pathTraversalAuditorFlagsUnguardedZipInputStream() {
        val dir = tempDir("ms4_12")
        try {
            File(dir, "Unzip.kt").writeText("fun u(z: ZipInputStream) { z.nextEntry }\n")
            val warns = PathTraversalAuditorEngine.scan(dir)
            assertEquals(1, warns.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_13_httpSecurityHeaderAuditorScoresHeaders() {
        val res = HttpSecurityHeaderAuditor.evaluate(mapOf("Strict-Transport-Security" to "max-age=31536000", "X-Frame-Options" to "DENY"))
        assertEquals(50, res.score)
        assertEquals(2, res.missingHeaders.size)
    }

    @Test
    fun ms4_14_licenseHeaderAuditorDetectsMissingSpdx() {
        val dir = tempDir("ms4_14")
        try {
            File(dir, "Good.kt").writeText("// SPDX-License-Identifier: MIT\nclass Good\n")
            File(dir, "Missing.kt").writeText("class Missing\n")
            val rep = LicenseHeaderAuditorEngine.audit(dir)
            assertEquals(2, rep.totalFiles)
            assertEquals(1, rep.filesWithHeader)
            assertEquals(listOf("Missing.kt"), rep.missingFiles)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_15_lockfileIntegrityCheckerDetectsMissingNpmLock() {
        val dir = tempDir("ms4_15")
        try {
            File(dir, "package.json").writeText("{}")
            val rep = LockfileIntegrityChecker.check(dir)
            assertFalse(rep.reproducible)
            assertTrue(rep.missingLockfiles.any { it.contains("package-lock.json") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms4_16_sprintCapacityEstimatorComputesPointsAndCycles() {
        val tasks = listOf(
            AutonomousTask(id = "t1", title = "Small", description = "fix", ownerAgentId = "d"),
            AutonomousTask(id = "t2", title = "Big", description = "big", ownerAgentId = "d", requiredFiles = listOf("1", "2", "3", "4", "5")),
        )
        val est = SprintCapacityEstimatorEngine.estimate(tasks, pointsPerCycle = 4)
        assertEquals(6, est.totalStoryPoints)
        assertEquals(2, est.estimatedCycles)
    }

    @Test
    fun ms4_17_adrDrafterFormatsMadrMarkdown() {
        val md = AdrDrafterEngine.draft(7, "Use Pure Kotlin Base64", "Need API 24 support", "Implement RFC 4648 helper", listOf("Zero NewApi lint errors"))
        assertTrue(md.contains("# ADR-0007: Use Pure Kotlin Base64"))
        assertTrue(md.contains("## Consequences"))
    }

    @Test
    fun ms4_18_executiveReleaseBriefGeneratesBilingualSummary() {
        val tasks = listOf(AutonomousTask(id = "t1", title = "Harden security", description = "d", ownerAgentId = "d", status = WorkerTaskStatus.ACCEPTED))
        val brief = ExecutiveReleaseBriefEngine.generate("AI Workbench", "6.1.0", tasks)
        assertTrue(brief.contains("English Summary"))
        assertTrue(brief.contains("خلاصه مدیریتی فارسی"))
    }

    @Test
    fun ms4_19_workspaceHealthTrendComparesSnapshots() {
        val prev = WorkspaceHealthTrendEngine.HealthSnapshot("v1", 72, mapOf("security" to 70, "tests" to 80))
        val cur = WorkspaceHealthTrendEngine.HealthSnapshot("v2", 88, mapOf("security" to 92, "tests" to 78))
        val trend = WorkspaceHealthTrendEngine.compare(prev, cur)
        assertEquals(16, trend.overallDelta)
        assertEquals("IMPROVED", trend.direction)
        assertTrue(trend.improvedDimensions.any { it.startsWith("security") })
        assertTrue(trend.regressedDimensions.any { it.startsWith("tests") })
    }

    @Test
    fun ms4_20_agentHandoffValidatorRejectsSelfHandoffAndBlockers() {
        val bad = AgentHandoffValidatorEngine.HandoffPayload("dev1", "dev1", "t1", "short", emptyList(), listOf("Missing API key"))
        val res = AgentHandoffValidatorEngine.validate(bad)
        assertFalse(res.valid)
        assertTrue(res.errors.size >= 3)
        val good = AgentHandoffValidatorEngine.HandoffPayload("dev1", "sup1", "t1", "Completed auth refactor with tests", listOf("Auth.kt"))
        assertTrue(AgentHandoffValidatorEngine.validate(good).valid)
    }
}
