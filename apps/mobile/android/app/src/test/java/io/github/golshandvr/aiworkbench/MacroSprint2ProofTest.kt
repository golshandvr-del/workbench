package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MacroSprint2ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== STAGE 1 BUG AUDIT #2 REGRESSION TESTS ====================

    @Test
    fun bugfix2_encryptedBackupRejectsMalformedBase64Gracefully() {
        val badEnv = EncryptedBackupBundleEngine.EncryptedEnvelope(
            formatVersion = 1,
            ivBase64 = "NOT_VALID_LEN",
            ciphertextBase64 = "AAAA",
            plaintextSha256 = "0".repeat(64),
        )
        var threwIllegalArg = false
        try {
            EncryptedBackupBundleEngine.decryptPayload(badEnv, "StrongPass123!")
        } catch (e: IllegalArgumentException) {
            threwIllegalArg = true
        }
        assertTrue("Malformed Base64 must throw IllegalArgumentException instead of IndexOutOfBounds", threwIllegalArg)
    }

    // ==================== 20 MACRO-SPRINT 2 PROOF TESTS ====================

    @Test
    fun ms2_01_smartTestGeneratorCreatesKotlinAndPythonSkeletons() {
        val dir = tempDir("ms2_01")
        try {
            val kt = File(dir, "Calculator.kt").apply { writeText("class Calculator {\n  fun add(a: Int, b: Int) = a + b\n}\n") }
            val py = File(dir, "parser.py").apply { writeText("def parse_line(s):\n    return s.strip()\n") }
            val ktStub = SmartTestGeneratorEngine.generateForFile(kt, dir)
            val pyStub = SmartTestGeneratorEngine.generateForFile(py, dir)
            assertEquals(1, ktStub.methodCount)
            assertTrue(ktStub.code.contains("fun add_verifiesExpectedBehavior"))
            assertEquals(1, pyStub.methodCount)
            assertTrue(pyStub.code.contains("def test_parse_line_happy_path"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_02_mutationTestProbeFindsConditionalSites() {
        val dir = tempDir("ms2_02")
        try {
            File(dir, "Guard.kt").writeText("fun check(a: Int, b: Int) = a >= 0 && b == 1\n")
            val report = MutationTestProbeEngine.probe(dir)
            assertEquals(1, report.filesScanned)
            assertTrue(report.totalSites >= 1)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_03_flakyTestDetectorFlagsSleepAndLiveUrls() {
        val dir = tempDir("ms2_03")
        try {
            File(dir, "NetworkTest.kt").writeText("fun t() { Thread.sleep(500); val u = \"https://api.example.org/x\" }\n")
            val findings = FlakyTestDetectorEngine.scan(dir)
            assertTrue(findings.any { it.pattern == "THREAD_SLEEP" })
            assertTrue(findings.any { it.pattern == "LIVE_NETWORK_URL" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_04_sqlMigrationAuditorBlocksDestructiveStatements() {
        val dir = tempDir("ms2_04")
        try {
            File(dir, "002_drop.sql").writeText("DROP TABLE users;\nALTER TABLE orders ADD COLUMN code TEXT NOT NULL;\n")
            val report = SqlMigrationAuditorEngine.audit(dir)
            assertFalse(report.safeToMigrate)
            assertTrue(report.risks.any { it.rule == "DESTRUCTIVE_DROP" })
            assertTrue(report.risks.any { it.rule == "NOT_NULL_WITHOUT_DEFAULT" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_05_jsonSchemaDriftCheckerDetectsMissingAndUnexpectedKeys() {
        val report = JsonSchemaDriftChecker.check(
            expectedRequiredKeys = setOf("id", "version"),
            allowedOptionalKeys = setOf("notes"),
            actualPayload = mapOf("id" to "p1", "legacy_extra" to 123),
        )
        assertFalse(report.compliant)
        assertEquals(listOf("version"), report.missingRequiredKeys)
        assertEquals(listOf("legacy_extra"), report.unexpectedKeys)
    }

    @Test
    fun ms2_06_entropySecretScannerDetectsHighEntropyToken() {
        val dir = tempDir("ms2_06")
        try {
            File(dir, "Cfg.kt").writeText("val k = \"sk-9xK2mP7qR4vT8wZ1bN5cF3hJ6yL0dG9aE\"\n")
            val report = EntropySecretScannerEngine.scan(dir)
            assertTrue(report.hits.isNotEmpty())
            assertTrue(report.hits.first().entropyBits >= 4.3)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_07_envConfigValidatorFindsUndocumentedAndUnusedVars() {
        val dir = tempDir("ms2_07")
        try {
            File(dir, ".env.example").writeText("API_BASE=https://api.local\nUNUSED_FLAG=1\n")
            File(dir, "App.kt").writeText("val a = System.getenv(\"API_BASE\")\nval b = System.getenv(\"SECRET_WEBHOOK_KEY\")\n")
            val report = EnvConfigValidatorEngine.validate(dir)
            assertEquals(listOf("SECRET_WEBHOOK_KEY"), report.undocumentedVars)
            assertEquals(listOf("UNUSED_FLAG"), report.unusedExampleVars)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_08_regexRedosScannerFlagsNestedQuantifiers() {
        val dir = tempDir("ms2_08")
        try {
            File(dir, "Validator.kt").writeText("val evil = Regex(\"(a+)+\")\n")
            val hits = RegexRedosScannerEngine.scan(dir)
            assertEquals(1, hits.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_09_androidManifestSecurityAuditorDetectsInsecureFlags() {
        val dir = tempDir("ms2_09")
        try {
            val mf = File(dir, "AndroidManifest.xml").apply {
                writeText("<manifest><application android:debuggable=\"true\" android:allowBackup=\"true\" android:usesCleartextTraffic=\"true\"/></manifest>")
            }
            val report = AndroidManifestSecurityAuditor.audit(mf)
            assertTrue(report.foundManifest)
            assertEquals(3, report.issues.size)
            assertTrue(report.score <= 20)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_10_dependencyFreshnessRadarFlagsOutdatedSdk() {
        val dir = tempDir("ms2_10")
        try {
            File(dir, "build.gradle").writeText("android { defaultConfig { minSdk 21\n targetSdk 31 } }\n")
            val outdated = DependencyFreshnessRadar.scan(dir)
            assertEquals(2, outdated.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_11_costForecastEngineProjectsTotalAndBudgetRisk() {
        val state = ProjectAutonomousState(
            projectId = "proj_cost",
            autonomyPolicy = AutonomyPolicy(maxBudgetUsd = 0.05),
            tasks = listOf(
                AutonomousTask(id = "t1", title = "A", description = "d", ownerAgentId = "dev1", status = WorkerTaskStatus.ACCEPTED),
                AutonomousTask(id = "t2", title = "B", description = "d", ownerAgentId = "dev1", status = WorkerTaskStatus.QUEUED),
                AutonomousTask(id = "t3", title = "C", description = "d", ownerAgentId = "dev1", status = WorkerTaskStatus.QUEUED),
            ),
            usage = listOf(
                UsageRecord(id = "u1", projectId = "proj_cost", taskId = "t1", providerId = "p1", modelProfileId = "m1", estimatedCostUsd = 0.03),
            ),
        )
        val fc = CostForecastEngine.forecast(state)
        assertEquals(0.09, fc.projectedTotalUsd, 0.001)
        assertTrue(fc.willExceedBudget)
    }

    @Test
    fun ms2_12_multiRepoOrchestratorOrdersDependenciesAndDetectsCycles() {
        val ok = MultiRepoOrchestratorEngine.computeExecutionOrder(
            listOf(
                MultiRepoOrchestratorEngine.RepoNode("mobile", listOf("core")),
                MultiRepoOrchestratorEngine.RepoNode("desktop", listOf("core")),
                MultiRepoOrchestratorEngine.RepoNode("core", emptyList()),
            ),
        )
        assertFalse(ok.hasCycle)
        assertEquals("core", ok.orderedRepoIds.first())

        val cyc = MultiRepoOrchestratorEngine.computeExecutionOrder(
            listOf(
                MultiRepoOrchestratorEngine.RepoNode("a", listOf("b")),
                MultiRepoOrchestratorEngine.RepoNode("b", listOf("a")),
            ),
        )
        assertTrue(cyc.hasCycle)
        assertEquals(2, cyc.cycleMembers.size)
    }

    @Test
    fun ms2_13_incidentPostMortemGeneratorSummarizesFailures() {
        val state = ProjectAutonomousState(
            projectId = "inc_demo",
            tasks = listOf(AutonomousTask(id = "t9", title = "Deploy", description = "d", ownerAgentId = "dev1", status = WorkerTaskStatus.FAILED, lastError = "HTTP 502")),
            events = listOf(ExecutionEvent(id = "e1", projectId = "inc_demo", type = "error", message = "Upstream gateway timeout")),
        )
        val md = IncidentPostMortemEngine.generate(state)
        assertTrue(md.contains("Blameless Incident Post-Mortem"))
        assertTrue(md.contains("HTTP 502"))
        assertTrue(md.contains("Upstream gateway timeout"))
    }

    @Test
    fun ms2_14_workerLoadBalancerCapsConcurrencyInEconomyMode() {
        val eco = WorkerLoadBalancerEngine.advise(readyTaskCount = 6, healthyProviders = 3, economyMode = true, maxConfiguredWorkers = 6)
        assertEquals(2, eco.recommendedWorkers)
        val fast = WorkerLoadBalancerEngine.advise(readyTaskCount = 6, healthyProviders = 3, economyMode = false, maxConfiguredWorkers = 6)
        assertEquals(6, fast.recommendedWorkers)
    }

    @Test
    fun ms2_15_offlineSyncQueueResolvesThreeWayConflicts() {
        val items = listOf(
            OfflineSyncQueueEngine.SyncItem("clean.kt", "h0", "h1", "h0"),
            OfflineSyncQueueEngine.SyncItem("remote.kt", "h0", "h0", "h2"),
            OfflineSyncQueueEngine.SyncItem("clash.kt", "h0", "h1", "h2"),
        )
        val res = OfflineSyncQueueEngine.resolve(items, OfflineSyncQueueEngine.ConflictPolicy.MANUAL_REVIEW)
        assertEquals("PUSH_LOCAL", res[0].action)
        assertEquals("PULL_REMOTE", res[1].action)
        assertEquals("CONFLICT_MANUAL", res[2].action)
    }

    @Test
    fun ms2_16_refactoringImpactAnalyzerFindsDependents() {
        val dir = tempDir("ms2_16")
        try {
            File(dir, "TokenVault.kt").writeText("object TokenVault\n")
            File(dir, "A.kt").writeText("val x = TokenVault\n")
            File(dir, "B.kt").writeText("val y = TokenVault\n")
            val report = RefactoringImpactAnalyzer.analyze(dir, "TokenVault")
            assertEquals(listOf("A.kt", "B.kt"), report.directDependents)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_17_prDescriptionComposerFormatsSummaryAndChecklist() {
        val tasks = listOf(AutonomousTask(id = "t1", title = "Add Cost Forecast", description = "Predict burn rate", ownerAgentId = "dev1", status = WorkerTaskStatus.ACCEPTED))
        val pr = PrDescriptionComposerEngine.compose("workbench", listOf("CostForecastEngine.kt"), tasks)
        assertTrue(pr.contains("feat(workbench): Add Cost Forecast"))
        assertTrue(pr.contains("## Verification Checklist"))
    }

    @Test
    fun ms2_18_onboardingGuideGeneratorDetectsStacks() {
        val dir = tempDir("ms2_18")
        try {
            File(dir, "build.gradle").writeText("")
            File(dir, "requirements.txt").writeText("")
            val md = OnboardingGuideGeneratorEngine.generate(dir, "AI Workbench")
            assertTrue(md.contains("Android / Gradle"))
            assertTrue(md.contains("Python"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_19_docCoverageMeterMeasuresKDocRatio() {
        val dir = tempDir("ms2_19")
        try {
            File(dir, "Sample.kt").writeText("/** Doc */\nclass Documented\nclass Undocumented\n")
            val report = DocCoverageMeterEngine.measure(dir)
            assertEquals(2, report.totalPublicDeclarations)
            assertEquals(1, report.documentedDeclarations)
            assertEquals(50.0, report.coveragePercent, 0.01)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms2_20_diffHunkRiskClassifierFlagsSensitiveAndLargeDeletes() {
        val diff = buildString {
            repeat(30) { appendLine("-old line $it") }
            appendLine("+new line")
        }
        val risk = DiffHunkRiskClassifier.classify("apps/mobile/AndroidSecretVault.kt", diff)
        assertEquals("HIGH", risk.riskLevel)
        assertEquals(30, risk.removedLines)
        assertEquals(1, risk.addedLines)
    }
}
