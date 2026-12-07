package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Exhaustive Proof Test Suite for AI Workbench v6.0.0 — verifies EVERY SINGLE ONE
 * of the 20+ Autonomous Evolution capabilities (#0A, #0B, and #1 through #20).
 */
class V6EvolutionSuiteTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun idea0A_and_01_liveGitHubActionsLogStreamAndCiAutoHeal() {
        val fakeLog = """
            > Task :app:compileDebugKotlin FAILED
            e: file:///repo/app/src/main/java/Main.kt:42:12 Unresolved reference 'foo'.
            FAILURE: Build failed with an exception.
        """.trimIndent()
        val streamed = ArrayList<String>()
        val diag = GitHubActionsLogStreamer.fetchAndStreamJobLog(
            token = "tok", owner = "o", repo = "r", jobId = 777L, jobName = "android-build",
            transport = { _, _, _, _ -> 200 to fakeLog },
            onLine = { streamed.add(it) },
        )
        assertEquals(3, streamed.size)
        assertTrue(diag.errorLines.any { it.contains("Unresolved reference") })
        assertTrue(diag.suspectFiles.any { it.endsWith("Main.kt") })

        val healTask = CiAutoHealEngine.buildAutoHealTask(ProjectAutonomousState(projectId = "demo"), diag)
        assertEquals("tpl-debugger", healTask.ownerAgentId)
        assertTrue(healTask.title.contains("CI Auto-Heal"))
        assertTrue(healTask.description.contains("Unresolved reference"))
    }

    @Test
    fun idea0B_and_02_visionEmulatorEvaluationAndVisualDiffTimeline() {
        val req = VisionEmulatorEvaluator.buildVisionAuditRequest(
            projectId = "demo",
            screenName = "HomeScreen",
            screenshots = listOf(LlmImageAttachment("image/jpeg", "YWJj", "home.jpg")),
        )
        assertEquals(1, req.messages.last().images.size)
        assertEquals("REGRESSION", VisionEmulatorEvaluator.parseVerdict("VERDICT: REGRESSION\n- Button clipped"))
        assertEquals("PASS", VisionEmulatorEvaluator.parseVerdict("VERDICT: PASS\n- Layout clean"))

        val store = VisualDiffTimelineStore(File(tmp.newFolder("vis"), "visual_timeline.json"))
        store.record(VisualSnapshotRecord(commitSha = "aaaa1111", screenName = "Home", theme = "midnight", widthPx = 1080, heightPx = 2400, sha256 = "hash1", verdict = "PASS"))
        store.record(VisualSnapshotRecord(commitSha = "bbbb2222", screenName = "Home", theme = "midnight", widthPx = 1080, heightPx = 2400, sha256 = "hash2", verdict = "REGRESSION"))
        val cmp = store.compareLatest("Home")
        assertNotNull(cmp)
        assertTrue(cmp!!.pixelHashChanged)
        assertFalse(cmp.resolutionChanged)
    }

    @Test
    fun idea03_dualModelAdversarialReviewEnforcesIndependentModel() {
        val p1 = ProviderConnection("p1", "OpenAI", ApiFormat.OPENAI_COMPATIBLE, "https://api.openai.com/v1")
        val p2 = ProviderConnection("p2", "Gemini", ApiFormat.GEMINI, "https://generativelanguage.googleapis.com/v1beta")
        val m1 = ModelProfile("m1", "GPT-4o", "p1", "gpt-4o")
        val m2 = ModelProfile("m2", "Gemini 2.5", "p2", "gemini-2.5-flash")
        val cfg = GlobalAutonomyConfig(providers = listOf(p1, p2), modelProfiles = listOf(m1, m2))
        val plan = DualModelReviewCoordinator.buildReviewPlan(cfg, authorModelId = "gpt-4o", diffs = mapOf("App.kt" to "+fun x() {}"))
        assertNotNull(plan)
        assertTrue(plan!!.independentModelVerified)
        assertEquals("gemini-2.5-flash", plan.reviewerProfile.modelId)
    }

    @Test
    fun idea04_tapToFixFromScreenshotMapsUiFiles() {
        val task = ScreenshotToFixEngine.buildUiFixTask(
            state = ProjectAutonomousState(projectId = "calc"),
            userCaption = "Equals button overlaps display",
            screenshotName = "bug.jpg",
            workspaceFiles = listOf("app/src/main/res/layout/activity_main.xml", "app/src/main/java/MainActivity.kt", "README.md"),
        )
        assertTrue(task.allowedPaths.contains("app/src/main/res/layout/activity_main.xml"))
        assertFalse(task.allowedPaths.contains("README.md"))
    }

    @Test
    fun idea05_onDeviceSymbolGraphFindsDefinitionsUsagesAndFocusedContext() {
        val dir = tmp.newFolder("sym")
        val backend = AndroidLocalExecutionBackend()
        backend.writeFile(dir, "Engine.kt", "class CalculatorEngine {\n    fun evaluate(x: Int): Int = x * 2\n}\n")
        backend.writeFile(dir, "Main.kt", "fun main() { val e = CalculatorEngine(); e.evaluate(5) }\n")

        val idx = OnDeviceSymbolGraph.indexWorkspace(dir, backend)
        assertTrue(idx.findDefinition("CalculatorEngine").isNotEmpty())
        assertTrue(idx.findDefinition("evaluate").isNotEmpty())
        val usages = OnDeviceSymbolGraph.findUsages(dir, backend, "CalculatorEngine")
        assertEquals(2, usages.size)
        val ctx = OnDeviceSymbolGraph.buildFocusedContext(dir, backend, listOf("CalculatorEngine"))
        assertTrue(ctx.contains("DEF class CalculatorEngine"))
    }

    @Test
    fun idea06_costAwareDynamicModelRoutingRoutesByComplexity() {
        val p1 = ProviderConnection("p1", "Free", ApiFormat.OPENAI_COMPATIBLE, "https://free.test/v1", priority = 20)
        val p2 = ProviderConnection("p2", "Pro", ApiFormat.OPENAI_COMPATIBLE, "https://pro.test/v1", priority = 10, status = "ok")
        val cheap = ModelProfile("m-free", "Free Small", "p1", "free-7b", maxTokens = 4096, costPer1kInputUsd = 0.0, costPer1kOutputUsd = 0.0)
        val strong = ModelProfile("m-pro", "Pro Large", "p2", "pro-70b", maxTokens = 16384, costPer1kInputUsd = 0.01, costPer1kOutputUsd = 0.03)
        val cfg = GlobalAutonomyConfig(providers = listOf(p1, p2), modelProfiles = listOf(cheap, strong))

        val lowTask = AutonomousTask(id = "T1", title = "Update README", description = "Add changelog", ownerAgentId = "tpl-docs")
        val highTask = AutonomousTask(id = "T2", title = "Fix concurrency security bug", description = "Fix race", ownerAgentId = "tpl-debugger")
        assertEquals("m-free", DynamicCostRouter.selectModel(cfg, lowTask, "doc_writer").selected?.second?.id)
        assertEquals("m-pro", DynamicCostRouter.selectModel(cfg, highTask, "debugger").selected?.second?.id)
    }

    @Test
    fun idea07_modelArenaComparesTwoCandidatesObjectively() {
        val a = ArenaCandidateOutcome("m1", "FastModel", gatePassed = true, changedFileCount = 2, latencyMs = 800, totalTokens = 600, estimatedCostUsd = 0.001, summary = "ok")
        val b = ArenaCandidateOutcome("m2", "BrokenModel", gatePassed = false, changedFileCount = 1, latencyMs = 500, totalTokens = 400, estimatedCostUsd = 0.0, summary = "failed")
        val report = ModelArenaEngine.compare("T5", a, b)
        assertEquals("m1", report.winnerProfileId)
        assertTrue(report.toMarkdown().contains("FastModel"))
    }

    @Test
    fun idea08_missionReplayTimelineAndTimeTravelRollback() {
        val dir = tmp.newFolder("replay")
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(dir, backend)
        backend.writeFile(git.mainFilesDir, "v.txt", "v1")
        val c1 = git.recordLocalCommit("aiwb/main", "initial v1")
        backend.writeFile(git.mainFilesDir, "v.txt", "v2")
        val st = ProjectAutonomousState(projectId = "p", commits = listOf(c1), events = listOf(ExecutionEvent("e1", "2026-12-06T00:00:00Z", "p", "T1", "dev", "", "progress", "step 1")))
        val frames = MissionReplayEngine.buildTimeline(st)
        assertEquals(2, frames.size)
        MissionReplayEngine.timeTravelRollback(git, c1.sha)
        assertEquals("v1", backend.readFile(git.mainFilesDir, "v.txt"))
    }

    @Test
    fun idea09_hybridCompanionOffloadProtocol() {
        val req = CompanionOffloadRequest("demo", "./gradlew testDebugUnitTest", 90)
        assertTrue(req.toPayloadJson().contains("run_validation"))
        val res = HybridCompanionOffload.parseOffloadResponse(req.command, """{"exit_code":0,"stdout":"BUILD SUCCESSFUL","stderr":"","supported":true}""", 3200L)
        assertTrue(res.ok)
        assertEquals("BUILD SUCCESSFUL", res.stdout)
    }

    @Test
    fun idea10_shareableAgentSkillPackRoundTripAndInstall() {
        val pack = AgentSkillPackManager.BUILT_IN_PACKS.first()
        val parsed = AgentSkillPack.fromJson(pack.toJson())
        assertEquals(pack.packId, parsed.packId)
        val merged = AgentSkillPackManager.installPackIntoConfig(GlobalAutonomyConfig(), parsed)
        assertTrue(merged.agentTemplates.any { it.id == "tpl-android-ui" })
        assertTrue(merged.skills.any { it.id == "skill-android-lifecycle" })
    }

    @Test
    fun idea11_overnightAutonomousSprintConstraintsAndBriefing() {
        val store = OvernightPolicyStore(File(tmp.newFolder("night"), "overnight.json"))
        val pol = store.save(OvernightSprintPolicy(enabled = true, requireWifi = true, requireCharging = true, maxNightlyBudgetUsd = 2.0))
        assertFalse(OvernightSprintPlanner.evaluateConstraints(pol, isWifi = false, isCharging = true, currentProjectCostUsd = 0.1).first)
        assertTrue(OvernightSprintPlanner.evaluateConstraints(pol, isWifi = true, isCharging = true, currentProjectCostUsd = 0.5).first)
        val briefing = OvernightSprintPlanner.buildMorningBriefing(ProjectAutonomousState(projectId = "night-app"), pol)
        assertTrue(briefing.contains("Morning Executive Sprint Briefing"))
    }

    @Test
    fun idea12_crossProjectEngineeringMemoryRecordsAndRecallsLessons() {
        val mem = CrossProjectMemoryStore(File(tmp.newFolder("mem"), "engineering_memory.json"))
        mem.recordLesson(EngineeringLesson(stack = "android", errorPattern = "thought_signature missing HTTP 400", rootCause = "Gemini requires thoughtSignature", provenFix = "Echo thoughtSignature back on functionCall parts", sourceProjectId = "proj-a"))
        val recalled = mem.recallLessonsFor("Getting HTTP 400 thought_signature error on android Gemini")
        assertEquals(1, recalled.size)
        assertTrue(recalled.first().provenFix.contains("thoughtSignature"))
    }

    @Test
    fun idea13_chaosAndResilienceTestGenerator() {
        val task = ChaosTestGenerator.buildChaosTask(ProjectAutonomousState(projectId = "p"), listOf("app/build.gradle.kts"))
        assertEquals("tpl-qa", task.ownerAgentId)
        assertTrue(task.description.contains("CH-05"))
    }

    @Test
    fun idea14_legacyCodebaseModernizationEngine() {
        val dir = tmp.newFolder("legacy")
        val backend = AndroidLocalExecutionBackend()
        backend.writeFile(dir, "app/build.gradle", "plugins {}")
        backend.writeFile(dir, "app/src/Main.java", "class Main extends AsyncTask {}")
        val plan = LegacyModernizationEngine.analyze(dir, backend)
        assertTrue(plan.findings.any { it.category.contains("AsyncTask") })
        assertTrue(plan.findings.any { it.category.contains("Missing Characterization Tests") })
        assertEquals(3, plan.phases.size)
    }

    @Test
    fun idea15_deepSecurityThreatModelAuditorDetectsRisks() {
        val dir = tmp.newFolder("sec")
        val backend = AndroidLocalExecutionBackend()
        backend.writeFile(dir, "Web.kt", "fun init() { webView.settings.setJavaScriptEnabled(true); db.rawQuery(\"SELECT * FROM u WHERE id=\" + id, null) }")
        val report = DeepSecurityThreatAuditor.audit("sec-app", dir, backend)
        assertTrue(report.findings.any { it.title.contains("WebView JavaScript") })
        assertTrue(report.findings.any { it.title.contains("SQL Injection") })
    }

    @Test
    fun idea16_autonomousReleaseAndStoreKitStudio() {
        val dir = tmp.newFolder("relkit")
        val backend = AndroidLocalExecutionBackend()
        backend.writeFile(dir, "AndroidManifest.xml", """<manifest><uses-permission android:name="android.permission.INTERNET" /></manifest>""")
        val st = ProjectAutonomousState(projectId = "demo", tasks = listOf(AutonomousTask(id = "T1", title = "Build UI", description = "d", ownerAgentId = "dev", status = WorkerTaskStatus.ACCEPTED)))
        val kit = ReleaseStoreKitGenerator.generate(st, dir, backend, "v6.0.0")
        assertTrue(kit.releaseNotesMd.contains("English Release Notes"))
        assertTrue(kit.releaseNotesMd.contains("یادداشت انتشار"))
        assertTrue(kit.detectedPermissions.contains("INTERNET"))
    }

    @Test
    fun idea17_parallelArchitectureExplorerComparesBranches() {
        val dirA = tmp.newFolder("archA")
        val dirB = tmp.newFolder("archB")
        val backend = AndroidLocalExecutionBackend()
        backend.writeFile(dirA, "Store.kt", "class Store")
        backend.writeFile(dirA, "StoreTest.kt", "class StoreTest")
        backend.writeFile(dirB, "Store.kt", "class Store")
        val mA = ParallelArchitectureExplorer.evaluateDirectory("Room DB", "aiwb/arch-a", dirA, backend)
        val mB = ParallelArchitectureExplorer.evaluateDirectory("JSON Store", "aiwb/arch-b", dirB, backend)
        val cmp = ParallelArchitectureExplorer.compare("Persistence", mA, mB)
        assertTrue(cmp.recommendation.contains("Room DB"))
    }

    @Test
    fun idea18_handsFreeVoiceCommandRouterPersianAndEnglish() {
        assertEquals(VoiceIntentKind.STATUS_BRIEFING, VoiceCommandRouter.parse("وضعیت بیلد رو بگو").kind)
        assertEquals(VoiceIntentKind.START_BUILD, VoiceCommandRouter.parse("شروع بیلد").kind)
        assertEquals(VoiceIntentKind.CREATE_DEBUG_TASK, VoiceCommandRouter.parse("باگ صفحه لاگین رو بده دیباگر").kind)
        assertEquals(VoiceIntentKind.OPEN_GITHUB, VoiceCommandRouter.parse("open github release").kind)
        val spoken = VoiceCommandRouter.buildSpokenBriefing(ProjectAutonomousState(projectId = "calc"), isRunning = true)
        assertTrue(spoken.contains("running now"))
    }

    @Test
    fun idea19_crashToPrFeedbackLoopMapsStacktraceAndBuildsPr() {
        val trace = """
            java.lang.NullPointerException: Attempt to invoke virtual method on null
                at com.demo.LoginActivity.onClick(LoginActivity.kt:88)
        """.trimIndent()
        val plan = CrashToPrEngine.triageCrash(
            state = ProjectAutonomousState(projectId = "demo"),
            rawStacktrace = trace,
            workspaceFiles = listOf("app/src/main/java/com/demo/LoginActivity.kt", "README.md"),
            issueNumber = 42,
        )
        assertEquals(listOf("app/src/main/java/com/demo/LoginActivity.kt"), plan.matchedWorkspaceFiles)
        assertTrue(plan.suggestedPrTitle.contains("Closes #42"))
        assertTrue(plan.suggestedPrBody.contains("LoginActivity.kt"))
    }

    @Test
    fun idea20_declarativePluginMarketplaceInstallsWithShaVerification() {
        val mgr = OptionalModuleManager(File(tmp.newFolder("mkt"), "modules.json"))
        assertTrue(DeclarativePluginMarketplace.CATALOG.size >= 5)
        val playwright = DeclarativePluginMarketplace.CATALOG.first { it.moduleId == "playwright-web-e2e" }
        val (ok, _) = mgr.installOrUpdate(playwright, playwright.packageSha256)
        assertTrue(ok)
        assertTrue(mgr.isInstalledAndEnabled("playwright-web-e2e"))
    }

    @Test
    fun sprint1_crossProjectMemoryIntegratesWithProjectManagerEngine() {
        val dir = tmp.newFolder("pm_mem_s1")
        val mem = CrossProjectMemoryStore(File(dir, "engineering_memory.json"))
        mem.recordLesson(
            EngineeringLesson(
                stack = "Android (Gradle)",
                errorPattern = "validate-yaml tab indentation",
                rootCause = "YAML forbids tab characters",
                provenFix = "Replace tabs with 2 spaces before calling validate-yaml",
                sourceProjectId = "previous-app",
            ),
        )
        val recalled = mem.recallLessonsFor("Fix validate-yaml tab indentation in workflow")
        assertEquals(1, recalled.size)
        assertTrue(recalled.first().provenFix.contains("2 spaces"))
    }
}
