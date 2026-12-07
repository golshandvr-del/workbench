package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MacroSprint6ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== STAGE 1 BUG AUDIT #6 REGRESSION TEST ====================

    @Test
    fun bugfix6_releaseReadinessAuditNullSafeWithoutGithubBinding() {
        val dir = tempDir("ms6_bugfix")
        try {
            File(dir, "README.md").writeText("# Clean\n")
            val state = ProjectAutonomousState(projectId = "nullsafe_demo")
            val rep = ReleaseReadinessAuditor.evaluate(state, dir, AndroidLocalExecutionBackend(), null)
            val gh = rep.checks.first { it.id == "github" }
            assertFalse(gh.passed)
            assertTrue(gh.detail.contains("Local-only"))
        } finally {
            dir.deleteRecursively()
        }
    }

    // ==================== 20 MACRO-SPRINT 6 PROOF TESTS ====================

    @Test
    fun ms6_01_conversationCompressorRetainsRecentAndSummarizesOld() {
        val msgs = (1..10).map { ChatMessage(id = "m$it", role = "user", content = "Message number $it") }
        val comp = ConversationCompressorEngine.compress(msgs, keepRecent = 3)
        assertEquals(7, comp.compressedCount)
        assertEquals(3, comp.retainedRecent.size)
        assertTrue(comp.summaryHeader.contains("Compressed 7"))
    }

    @Test
    fun ms6_02_toolCallValidatorCatchesMissingArgs() {
        val schema = ToolCallValidatorEngine.ToolSchema("write_file", setOf("path", "content"))
        val bad = ToolCallValidatorEngine.validate(schema, mapOf("path" to "a.kt", "content" to "  "))
        assertFalse(bad.valid)
        assertEquals(1, bad.errors.size)
        val ok = ToolCallValidatorEngine.validate(schema, mapOf("path" to "a.kt", "content" to "val x = 1"))
        assertTrue(ok.valid)
    }

    @Test
    fun ms6_03_criticalPathCalculatorFindsLongestDagChain() {
        val tasks = listOf(
            AutonomousTask(id = "t1", title = "A", description = "d", ownerAgentId = "d"),
            AutonomousTask(id = "t2", title = "B", description = "d", ownerAgentId = "d", dependsOn = listOf("t1")),
            AutonomousTask(id = "t3", title = "C", description = "d", ownerAgentId = "d", dependsOn = listOf("t2")),
            AutonomousTask(id = "t4", title = "Side", description = "d", ownerAgentId = "d"),
        )
        val cp = CriticalPathCalculatorEngine.compute(tasks)
        assertEquals(listOf("t1", "t2", "t3"), cp.pathTaskIds)
        assertEquals(3, cp.length)
    }

    @Test
    fun ms6_04_agentRoleMatcherPicksSecurityReviewer() {
        val templates = listOf(
            AgentTemplate(id = "dev", name = "Dev", role = "developer", systemInstructions = "code"),
            AgentTemplate(id = "rev", name = "SecRev", role = "reviewer", systemInstructions = "audit"),
        )
        val task = AutonomousTask(id = "t1", title = "Security audit of vault", description = "review crypto", ownerAgentId = "dev")
        val picked = AgentRoleMatcherEngine.recommend(task, templates)
        assertEquals("rev", picked?.id)
    }

    @Test
    fun ms6_05_promptTemplateInterpolatorExpandsAndFlagsMissing() {
        val res = PromptTemplateInterpolator.render("Build {{project}} on {{branch}}", mapOf("project" to "AIWB"))
        assertEquals("Build AIWB on {{branch}}", res.rendered)
        assertEquals(listOf("branch"), res.missingKeys)
    }

    @Test
    fun ms6_06_fileChurnHotspotRanksMostEditedFiles() {
        val commits = listOf(
            GitCommitRecord("1", "main", "c1", "t1", listOf("A.kt", "B.kt"), "2026-12-07"),
            GitCommitRecord("2", "main", "c2", "t2", listOf("A.kt"), "2026-12-07"),
        )
        val hot = FileChurnHotspotEngine.analyze(commits)
        assertEquals("A.kt", hot.first().path)
        assertEquals(2, hot.first().commitCount)
    }

    @Test
    fun ms6_07_functionSignatureSmellDetectorFlagsLongParamLists() {
        val dir = tempDir("ms6_07")
        try {
            File(dir, "Smell.kt").writeText("fun overload(a: Int, b: Int, c: Int, d: Int, e: Int, f: Int) {}\n")
            val smells = FunctionSignatureSmellDetector.scan(dir, maxParams = 5)
            assertEquals(1, smells.size)
            assertEquals(6, smells.first().paramCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms6_08_hardcodedUrlScannerFindsHttpAndHttpsUrls() {
        val dir = tempDir("ms6_08")
        try {
            File(dir, "Api.kt").writeText("val u1 = \"https://api.openai.com/v1\"\nval u2 = \"http://legacy.local/x\"\n")
            val hits = HardcodedUrlScannerEngine.scan(dir)
            assertEquals(2, hits.size)
            assertTrue(hits.any { it.isPlainHttp })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms6_09_markdownLinkValidatorDetectsBrokenLocalLinks() {
        val dir = tempDir("ms6_09")
        try {
            File(dir, "EXISTS.md").writeText("ok")
            File(dir, "README.md").writeText("[good](EXISTS.md) and [bad](MISSING.md)")
            val broken = MarkdownLinkValidatorEngine.validate(dir)
            assertEquals(1, broken.size)
            assertEquals("MISSING.md", broken.first().targetPath)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms6_10_codebaseLocProfilerCountsFilesAndLines() {
        val dir = tempDir("ms6_10")
        try {
            File(dir, "A.kt").writeText("line1\n\nline2\n")
            File(dir, "b.py").writeText("x = 1\n")
            val prof = CodebaseLocProfilerEngine.profile(dir)
            assertEquals(2, prof.totalFiles)
            assertEquals(3, prof.totalNonBlankLines)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms6_11_versionConsistencyCheckerDetectsDrift() {
        assertTrue(VersionConsistencyChecker.check(mapOf("gradle" to "6.0.0", "readme" to "v6.0.0")).consistent)
        assertFalse(VersionConsistencyChecker.check(mapOf("gradle" to "6.0.0", "manifest" to "5.9.0")).consistent)
    }

    @Test
    fun ms6_12_releaseNotesFormatterSupportsBothAudiences() {
        val commits = listOf(GitCommitRecord("abc1234", "main", "feat(ui): add dark mode", "t1", listOf("Ui.kt"), "2026-12-07"))
        val userNotes = ReleaseNotesFormatterEngine.format("6.1.0", commits, ReleaseNotesFormatterEngine.Audience.END_USER)
        val devNotes = ReleaseNotesFormatterEngine.format("6.1.0", commits, ReleaseNotesFormatterEngine.Audience.DEVELOPER)
        assertTrue(userNotes.contains("Add dark mode"))
        assertTrue(devNotes.contains("abc1234"))
    }

    @Test
    fun ms6_13_artifactSizeRegressionGuardFlagsExcessGrowth() {
        val bad = ArtifactSizeRegressionGuard.evaluate(1_000_000L, 1_120_000L, maxGrowthPercent = 5.0)
        assertTrue(bad.regressed)
        val ok = ArtifactSizeRegressionGuard.evaluate(1_000_000L, 1_020_000L, maxGrowthPercent = 5.0)
        assertFalse(ok.regressed)
    }

    @Test
    fun ms6_14_rollbackRunbookGeneratorProducesSteps() {
        val rb = RollbackRunbookGenerator.generate("AI Workbench", "mobile-v6.0.0", "Android")
        assertTrue(rb.contains("mobile-v6.0.0"))
        assertTrue(rb.contains("SHA256SUMS"))
    }

    @Test
    fun ms6_15_envParityDiffComparesDevAndProdKeys() {
        val diff = EnvParityDiffEngine.compareKeys(setOf("A", "B"), setOf("B", "C"))
        assertFalse(diff.inParity)
        assertEquals(listOf("A"), diff.onlyInDev)
        assertEquals(listOf("C"), diff.onlyInProd)
    }

    @Test
    fun ms6_16_taskPriorityRankerBoostsBottleneckTasks() {
        val tasks = listOf(
            AutonomousTask(id = "base", title = "Base", description = "d", ownerAgentId = "d", priority = 50),
            AutonomousTask(id = "c1", title = "C1", description = "d", ownerAgentId = "d", priority = 60, dependsOn = listOf("base")),
            AutonomousTask(id = "c2", title = "C2", description = "d", ownerAgentId = "d", priority = 60, dependsOn = listOf("base")),
        )
        val ranked = TaskPriorityRankerEngine.rank(tasks)
        assertEquals("base", ranked.first().taskId)
    }

    @Test
    fun ms6_17_workspaceQuickStatsSummarizesState() {
        val st = ProjectAutonomousState(
            projectId = "demo",
            tasks = listOf(AutonomousTask(id = "t1", title = "A", description = "d", ownerAgentId = "d", status = WorkerTaskStatus.ACCEPTED)),
        )
        val qs = WorkspaceQuickStatsEngine.summarize(st)
        assertEquals(1, qs.tasksAccepted)
        assertTrue(qs.summaryLine.contains("1/1 tasks"))
    }

    @Test
    fun ms6_18_bilingualGlossaryTranslatesEngineeringTerms() {
        assertTrue(BilingualGlossaryEngine.translateTerm("Sandbox").contains("سندباکس"))
        assertTrue(BilingualGlossaryEngine.translateTerm("rollback").contains("Rollback"))
    }

    @Test
    fun ms6_19_runbookChecklistTrackerComputesProgressAndNextStep() {
        val md = "- [x] Audit code\n- [ ] Run Gradle\n- [ ] Export report\n"
        val p = RunbookChecklistTracker.parse(md)
        assertEquals(3, p.totalItems)
        assertEquals(1, p.completedItems)
        assertEquals("Run Gradle", p.nextUncheckedItem)
    }

    @Test
    fun ms6_20_sessionHtmlReportExporterEscapesXss() {
        val st = ProjectAutonomousState(
            projectId = "<script>alert(1)</script>",
            tasks = listOf(AutonomousTask(id = "t1", title = "Fix <b>UI</b>", description = "d", ownerAgentId = "d")),
        )
        val html = SessionHtmlReportExporter.exportHtml(st)
        assertFalse(html.contains("<script>"))
        assertTrue(html.contains("&lt;script&gt;"))
        assertTrue(html.contains("<!DOCTYPE html>"))
    }
}
