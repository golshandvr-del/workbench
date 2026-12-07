package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MacroSprint13ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== 20 MACRO-SPRINT 13 PROOF TESTS ====================

    @Test
    fun ms13_01_pinnedContextWindowKeepsPinnedAndRotatesTransient() {
        val ctx = PinnedContextWindowEngine(maxTransientItems = 2)
        ctx.pin("spec", "Core spec")
        ctx.pushTransient("l1", "old log")
        ctx.pushTransient("l2", "mid log")
        ctx.pushTransient("l3", "new log")
        val rendered = ctx.renderContext()
        assertTrue(rendered.contains("[PINNED:spec] Core spec"))
        assertFalse(rendered.contains("old log"))
        assertTrue(rendered.contains("new log"))
    }

    @Test
    fun ms13_02_paretoModelSelectorDropsDominatedModels() {
        val frontier = ParetoModelSelectorEngine.paretoFrontier(
            listOf(
                ParetoModelSelectorEngine.ModelPoint("fast_cheap", 0.85, 0.001, 300L),
                ParetoModelSelectorEngine.ModelPoint("dominated", 0.70, 0.005, 900L),
                ParetoModelSelectorEngine.ModelPoint("flagship", 0.98, 0.015, 1200L),
            ),
        )
        assertEquals(setOf("fast_cheap", "flagship"), frontier.map { it.id }.toSet())
    }

    @Test
    fun ms13_03_toolOutputTruncatorPreservesHeadAndTail() {
        val raw = (1..100).joinToString("\n") { "line_$it" }
        val trunc = ToolOutputTruncatorEngine.truncate(raw, maxLines = 10)
        assertTrue(trunc.contains("line_1"))
        assertTrue(trunc.contains("line_100"))
        assertTrue(trunc.contains("90 line(s) omitted"))
    }

    @Test
    fun ms13_04_dependencyAutoInferrerFindsMentionedTaskIds() {
        val tasks = listOf(
            AutonomousTask(id = "task_auth", title = "Auth", description = "Build auth", ownerAgentId = "d"),
            AutonomousTask(id = "task_ui", title = "UI", description = "Depends on task_auth output", ownerAgentId = "d"),
        )
        val inferred = DependencyAutoInferrerEngine.inferMissingDeps(tasks)
        assertEquals(listOf("task_auth"), inferred["task_ui"])
    }

    @Test
    fun ms13_05_outputStabilityScorerMeasuresConsistency() {
        assertEquals(0.75, OutputStabilityScorerEngine.consistencyRatio(listOf("OK", "OK", "OK", "ERR")), 0.01)
    }

    @Test
    fun ms13_06_layoutHierarchyDepthAuditorFlagsDeepXml() {
        val dir = tempDir("ms13_06")
        try {
            val lDir = File(dir, "res/layout").apply { mkdirs() }
            File(lDir, "deep.xml").writeText("<A>\n<B>\n<C>\n<D>\n<E>\n<F>\n</F>\n</E>\n</D>\n</C>\n</B>\n</A>\n")
            val hits = LayoutHierarchyDepthAuditor.scan(dir, maxAllowedDepth = 5)
            assertEquals(1, hits.size)
            assertEquals(6, hits.first().maxDepth)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms13_07_timezoneHazardScannerDetectsLocaleFreeSimpleDateFormat() {
        val dir = tempDir("ms13_07")
        try {
            File(dir, "Dates.kt").writeText("val f = SimpleDateFormat(\"yyyy-MM-dd\")\n")
            assertEquals(1, TimezoneHazardScannerEngine.scan(dir).size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms13_08_concurrencyAntipatternScannerFlagsGlobalScope() {
        val dir = tempDir("ms13_08")
        try {
            File(dir, "Bg.kt").writeText("fun run() { GlobalScope.launch { work() } }\n")
            assertEquals(1, ConcurrencyAntipatternScanner.scan(dir).size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms13_09_unusedDependencyHintFindsUnimportedLib() {
        val unused = UnusedDependencyHintEngine.findUnused(
            mapOf("okhttp" to "okhttp3.", "gson" to "com.google.gson"),
            "import okhttp3.OkHttpClient",
        )
        assertEquals(listOf("gson"), unused)
    }

    @Test
    fun ms13_10_utf8BomDetectorFindsBomHeaderBytes() {
        val dir = tempDir("ms13_10")
        try {
            File(dir, "bom.yml").writeBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 'a'.code.toByte()))
            File(dir, "clean.yml").writeText("a: 1\n")
            assertEquals(listOf("bom.yml"), Utf8BomDetectorEngine.findFilesWithBom(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms13_11_shellInjectionGuardBlocksMetacharacters() {
        assertFalse(ShellInjectionGuardEngine.checkArgument("file.txt; rm -rf /").safe)
        assertFalse(ShellInjectionGuardEngine.checkArgument("\$(whoami)").safe)
        assertTrue(ShellInjectionGuardEngine.checkArgument("apps/mobile/build.gradle").safe)
    }

    @Test
    fun ms13_12_oauthScopeAuditorFlagsOverbroadScopes() {
        val rep = OAuthScopeAuditorEngine.audit(setOf("repo", "delete_repo", "admin:org"))
        assertFalse(rep.leastPrivilege)
        assertEquals(listOf("admin:org", "delete_repo"), rep.overbroadScopes)
    }

    @Test
    fun ms13_13_secretRotationTrackerFindsExpiredSecrets() {
        val due = SecretRotationTrackerEngine.findDueForRotation(
            listOf(
                SecretRotationTrackerEngine.SecretMeta("OLD_KEY", 100L),
                SecretRotationTrackerEngine.SecretMeta("NEW_KEY", 190L),
            ),
            todayEpochDays = 200L,
            maxAgeDays = 90L,
        )
        assertEquals(listOf("OLD_KEY"), due.map { it.name })
    }

    @Test
    fun ms13_14_redactedCrashPackagerStripsTokensAndEmails() {
        val pkg = RedactedCrashPackagerEngine.packageCrash("6.0.0", "Error for bob@corp.io with sk-1234567890abcdef1234")
        assertFalse(pkg.contains("bob@corp.io"))
        assertFalse(pkg.contains("sk-1234567890"))
        assertTrue(pkg.contains("[REDACTED_API_KEY]"))
    }

    @Test
    fun ms13_15_configDiffApprovalGateTriggersOnSensitiveKeys() {
        assertTrue(ConfigDiffApprovalGate.requiresHumanApproval(setOf("theme", "max_budget_usd")))
        assertFalse(ConfigDiffApprovalGate.requiresHumanApproval(setOf("theme", "font_size")))
    }

    @Test
    fun ms13_16_velocityMovingAverageComputesWindowMean() {
        assertEquals(20.0, VelocityMovingAverageEngine.movingAverage(listOf(10, 15, 20, 20, 20), window = 3), 0.01)
    }

    @Test
    fun ms13_17_healthRadarChartNormalizesFiveAxes() {
        val r = HealthRadarChartEngine.build(100, 95, 90, 85, 100)
        assertEquals(5, r.axes.size)
        assertEquals(94.0, r.overallAverage, 0.01)
    }

    @Test
    fun ms13_18_errorParetoAnalyzerRanksTopCauseFirst() {
        val buckets = ErrorParetoAnalyzerEngine.analyze(listOf("429", "429", "429", "TIMEOUT"))
        assertEquals("429", buckets.first().category)
        assertEquals(75.0, buckets.first().sharePercent, 0.01)
    }

    @Test
    fun ms13_19_bilingualStatusCardFormatsEnAndFa() {
        val card = BilingualStatusCardEngine.format(466, 0, 260, true)
        assertTrue(card.contains("**EN:**"))
        assertTrue(card.contains("**FA:**"))
        assertTrue(card.contains("260"))
    }

    @Test
    fun ms13_20_scoreDeltaExplainerSummarizesImprovedAndRegressedChecks() {
        val msg = ScoreDeltaExplainerEngine.explain(
            mapOf("ci" to false, "docs" to true),
            mapOf("ci" to true, "docs" to false),
        )
        assertTrue(msg.contains("Improved (now PASS): ci"))
        assertTrue(msg.contains("Regressed (now FAIL): docs"))
    }
}
