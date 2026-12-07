package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MacroSprint10ProofTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    // ==================== 20 MACRO-SPRINT 10 PROOF TESTS ====================

    @Test
    fun ms10_01_rootCauseTreeRanksMostLikelyCauseFirst() {
        val tree = RootCauseTreeEngine.build("Android Lint NewApi error on Base64")
        assertTrue(tree.hypotheses.isNotEmpty())
        assertTrue(tree.hypotheses.first().cause.contains("minSdk 24"))
    }

    @Test
    fun ms10_02_tfIdfFileRankerFindsMostRelevantFile() {
        val dir = tempDir("ms10_02")
        try {
            File(dir, "Vault.kt").writeText("keystore crypto aes gcm secret vault encrypt decrypt")
            File(dir, "Notes.md").writeText("shopping list apples bananas oranges")
            val ranked = TfIdfFileRankerEngine.rank(dir, "keystore secret encrypt")
            assertEquals("Vault.kt", ranked.first().path)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms10_03_patchIntegrityValidatorChecksUnifiedDiffHeaders() {
        val good = "--- a/App.kt\n+++ b/App.kt\n@@ -1,2 +1,2 @@\n-old\n+new\n"
        assertTrue(PatchIntegrityValidator.validate(good).valid)
        assertFalse(PatchIntegrityValidator.validate("random text").valid)
    }

    @Test
    fun ms10_04_escalationSeverityClassifierGradesPriorities() {
        assertEquals(EscalationSeverityClassifier.Severity.P0_CRITICAL, EscalationSeverityClassifier.classify("Hardcoded secret credential detected"))
        assertEquals(EscalationSeverityClassifier.Severity.P1_HIGH, EscalationSeverityClassifier.classify("Gradle build failed with deadlock"))
        assertEquals(EscalationSeverityClassifier.Severity.P2_MEDIUM, EscalationSeverityClassifier.classify("Upstream socket timeout"))
    }

    @Test
    fun ms10_05_promptCostSimulatorRanksCheapestModelFirst() {
        val profiles = listOf(
            ModelProfile(id = "pro", providerId = "p", modelId = "pro", displayName = "Pro", enabled = true, costPer1kInputUsd = 0.01, costPer1kOutputUsd = 0.03),
            ModelProfile(id = "free", providerId = "p", modelId = "free", displayName = "Free", enabled = true, costPer1kInputUsd = 0.0, costPer1kOutputUsd = 0.0),
        )
        val sim = PromptCostSimulatorEngine.simulate(profiles, 2000, 1000)
        assertEquals("free", sim.first().profileId)
        assertEquals(0.05, sim.last().estimatedUsd, 0.001)
    }

    @Test
    fun ms10_06_cohesionCouplingMetricsComputesInstability() {
        val deps = mapOf("ui" to setOf("core", "autonomy"), "autonomy" to setOf("core"), "core" to emptySet())
        val metrics = CohesionCouplingMetricsEngine.compute(deps).associateBy { it.packageName }
        assertEquals(0.0, metrics["core"]?.instability ?: -1.0, 0.01)
        assertEquals(1.0, metrics["ui"]?.instability ?: -1.0, 0.01)
    }

    @Test
    fun ms10_07_immutabilityAuditorDetectsMutableVarInDataClass() {
        val dir = tempDir("ms10_07")
        try {
            File(dir, "State.kt").writeText("data class BadState(\n  var count: Int = 0,\n)\n")
            val hits = ImmutabilityAuditorEngine.scan(dir)
            assertEquals(1, hits.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms10_08_eventTopicInventoryFindsOrphanEmittedTopics() {
        val audit = EventTopicInventoryEngine.audit(setOf("task_done", "orphan_ping"), setOf("task_done"))
        assertEquals(listOf("orphan_ping"), audit.orphanEmitted)
    }

    @Test
    fun ms10_09_multiProjectQuotaAllocatorDividesByWeight() {
        val alloc = MultiProjectQuotaAllocator.allocateRequests(mapOf("alpha" to 3, "beta" to 1), 100)
        assertEquals(75, alloc["alpha"])
        assertEquals(25, alloc["beta"])
    }

    @Test
    fun ms10_10_directoryStructureAuditorDetectsCrowdedFolders() {
        val dir = tempDir("ms10_10")
        try {
            repeat(5) { File(dir, "f$it.txt").writeText("x") }
            val health = DirectoryStructureAuditor.audit(dir, maxFilesPerFolder = 3)
            assertEquals(1, health.crowdedFolders.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms10_11_ssrfUrlGuardBlocksPrivateAndMetadataIps() {
        assertFalse(SsrfUrlGuardEngine.checkUrl("http://169.254.169.254/latest/meta-data/").allowed)
        assertFalse(SsrfUrlGuardEngine.checkUrl("http://127.0.0.1:8080/admin").allowed)
        assertFalse(SsrfUrlGuardEngine.checkUrl("http://192.168.1.1/").allowed)
        assertTrue(SsrfUrlGuardEngine.checkUrl("https://api.openai.com/v1/models").allowed)
    }

    @Test
    fun ms10_12_fileIntegrityTripwireDetectsTamperingAndDeletion() {
        val dir = tempDir("ms10_12")
        try {
            val f1 = File(dir, "Manifest.xml").apply { writeText("<manifest/>") }
            val f2 = File(dir, "Config.json").apply { writeText("{}") }
            val base = FileIntegrityTripwireEngine.baseline(dir, listOf("Manifest.xml", "Config.json"))
            assertTrue(FileIntegrityTripwireEngine.detectChanges(dir, base).isEmpty())
            f1.writeText("<manifest hacked='true'/>")
            f2.delete()
            val alerts = FileIntegrityTripwireEngine.detectChanges(dir, base)
            assertEquals(2, alerts.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ms10_13_payloadDosGuardBlocksDeepJsonNesting() {
        val deep = "[".repeat(40) + "]".repeat(40)
        assertFalse(PayloadDosGuardEngine.checkJsonPayload(deep, maxNesting = 32).safe)
        assertTrue(PayloadDosGuardEngine.checkJsonPayload("{\"ok\":true}", maxNesting = 32).safe)
    }

    @Test
    fun ms10_14_toolScopeMinimizerRestrictsReviewerToReadOnly() {
        val rev = ToolScopeMinimizerEngine.minimalToolsForRole("reviewer")
        assertFalse("write_file" in rev)
        assertTrue("read_file" in rev)
    }

    @Test
    fun ms10_15_complianceEvidencePackagerRendersCertificate() {
        val cert = ComplianceEvidencePackager.buildCertificate("AI Workbench", 406, 0, true, 18, "deadbeef")
        assertTrue(cert.contains("Unit Tests Passed:** 406"))
        assertTrue(cert.contains("deadbeef"))
    }

    @Test
    fun ms10_16_toolDiscoverySearchFindsMatchingTools() {
        val hits = ToolDiscoverySearchEngine.search("ssrf")
        assertEquals(1, hits.size)
        assertEquals("ssrf", hits.first().id)
    }

    @Test
    fun ms10_17_semVerCompatCheckerClassifiesUpgrades() {
        assertEquals(SemVerCompatCheckerEngine.CompatLevel.PATCH_SAFE, SemVerCompatCheckerEngine.compare("6.0.0", "6.0.1"))
        assertEquals(SemVerCompatCheckerEngine.CompatLevel.MINOR_COMPATIBLE, SemVerCompatCheckerEngine.compare("6.0.0", "6.1.0"))
        assertEquals(SemVerCompatCheckerEngine.CompatLevel.MAJOR_BREAKING, SemVerCompatCheckerEngine.compare("6.0.0", "7.0.0"))
    }

    @Test
    fun ms10_18_cumulativeImpactLedgerSummarizesTenSprints() {
        val recs = (1..10).map { CumulativeImpactLedgerEngine.SprintRecord(it, 1, 20, 406, 0) }
        val md = CumulativeImpactLedgerEngine.summarizeMarkdown(recs)
        assertTrue(md.contains("Total Sprints:** 10"))
        assertTrue(md.contains("Total Ideas Delivered:** 200"))
    }

    @Test
    fun ms10_19_notificationActionMapperRoutesProblemCategories() {
        assertEquals("providers_settings", NotificationActionMapper.mapCategory("RATE_LIMIT").routeTarget)
        assertEquals("release_readiness", NotificationActionMapper.mapCategory("SECRET_LEAK").routeTarget)
    }

    @Test
    fun ms10_20_offlineSelfTestRunnerPassesAllLocalHealthChecks() {
        val dir = tempDir("ms10_20")
        try {
            val rep = OfflineSelfTestRunnerEngine.run(dir)
            assertTrue(rep.allHealthy)
            assertEquals(rep.totalChecks, rep.checksPassed)
        } finally {
            dir.deleteRecursively()
        }
    }
}
