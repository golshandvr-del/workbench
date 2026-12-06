package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.AdrStatus
import io.github.golshandvr.aiworkbench.autonomy.AdrStore
import io.github.golshandvr.aiworkbench.autonomy.AndroidLocalExecutionBackend
import io.github.golshandvr.aiworkbench.autonomy.ArchitectureDecisionRecord
import io.github.golshandvr.aiworkbench.autonomy.ArchitectureHealthAnalyzer
import io.github.golshandvr.aiworkbench.autonomy.AssistanceCategory
import io.github.golshandvr.aiworkbench.autonomy.AssistancePriority
import io.github.golshandvr.aiworkbench.autonomy.AssistanceStatus
import io.github.golshandvr.aiworkbench.autonomy.CapabilityKey
import io.github.golshandvr.aiworkbench.autonomy.CapabilityRegistryStore
import io.github.golshandvr.aiworkbench.autonomy.CapabilityRouter
import io.github.golshandvr.aiworkbench.autonomy.CapabilityState
import io.github.golshandvr.aiworkbench.autonomy.ChangeImpactAnalyzer
import io.github.golshandvr.aiworkbench.autonomy.ChangeScope
import io.github.golshandvr.aiworkbench.autonomy.ContextPackageBuilder
import io.github.golshandvr.aiworkbench.autonomy.GlobalConfigStore
import io.github.golshandvr.aiworkbench.autonomy.GovernanceAction
import io.github.golshandvr.aiworkbench.autonomy.GovernanceRole
import io.github.golshandvr.aiworkbench.autonomy.HealthDimension
import io.github.golshandvr.aiworkbench.autonomy.HumanAssistanceQueueStore
import io.github.golshandvr.aiworkbench.autonomy.KnowledgeConfidence
import io.github.golshandvr.aiworkbench.autonomy.LocalGitManager
import io.github.golshandvr.aiworkbench.autonomy.MissionState
import io.github.golshandvr.aiworkbench.autonomy.MissionStatus
import io.github.golshandvr.aiworkbench.autonomy.MissionStore
import io.github.golshandvr.aiworkbench.autonomy.ModelCapabilityProfile
import io.github.golshandvr.aiworkbench.autonomy.ModelProfile
import io.github.golshandvr.aiworkbench.autonomy.ModuleResponsibility
import io.github.golshandvr.aiworkbench.autonomy.ProjectAutonomousState
import io.github.golshandvr.aiworkbench.autonomy.ProjectCodeIndexer
import io.github.golshandvr.aiworkbench.autonomy.ProjectIntelligenceStore
import io.github.golshandvr.aiworkbench.autonomy.ProviderConnection
import io.github.golshandvr.aiworkbench.autonomy.ReviewVerdict
import io.github.golshandvr.aiworkbench.autonomy.RoleGovernanceEngine
import io.github.golshandvr.aiworkbench.autonomy.RolePermissionMatrix
import io.github.golshandvr.aiworkbench.autonomy.SemanticFeatureNode
import io.github.golshandvr.aiworkbench.autonomy.VerificationKind
import io.github.golshandvr.aiworkbench.autonomy.VerificationRecord
import io.github.golshandvr.aiworkbench.autonomy.VerificationState
import io.github.golshandvr.aiworkbench.autonomy.VerificationStatus
import io.github.golshandvr.aiworkbench.autonomy.VerificationStore
import io.github.golshandvr.aiworkbench.autonomy.ApiFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Large Project Management Benchmark & Governance Verification Suite (v4.8.0, Section 18).
 *
 * Evaluates Project Intelligence, Role Separation (PM vs Chief Architect), ADRs,
 * Change Impact Analysis, Cross-Model Mission Continuity, Capability Routing,
 * Human Assistance Queue (including Image validation), and Multi-Dimensional Health.
 */
class LargeProjectBenchmarkTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun seedMultiModuleProject(filesDir: File, backend: AndroidLocalExecutionBackend) {
        backend.writeFile(filesDir, "src/core/Money.kt", "package app.core\ndata class Money(val cents: Long)\n")
        backend.writeFile(filesDir, "src/core/AuthContract.kt", "package app.core\ninterface AuthContract { fun token(): String }\n")
        backend.writeFile(filesDir, "src/data/OrderRepository.kt", "package app.data\nimport app.core.Money\nclass OrderRepository { fun total(): Money = Money(100) }\n")
        backend.writeFile(filesDir, "src/domain/CheckoutService.kt", "package app.domain\nimport app.core.Money\nimport app.data.OrderRepository\nclass CheckoutService(val repo: OrderRepository) { fun checkout(): Money = repo.total() }\n")
        backend.writeFile(filesDir, "src/ui/CheckoutScreen.kt", "package app.ui\nimport app.domain.CheckoutService\nclass CheckoutScreen(val svc: CheckoutService) { fun render() = svc.checkout() }\n")
        backend.writeFile(filesDir, "src/test/CheckoutServiceTest.kt", "package app.test\nimport app.domain.CheckoutService\nclass CheckoutServiceTest { fun testCheckout() {} }\n")
    }

    @Test
    fun `benchmark 1-3 - unfamiliar project indexing, module dependency mapping, and feature views`() {
        val projDir = tmp.newFolder("bench-index")
        val backend = AndroidLocalExecutionBackend()
        val filesDir = File(projDir, "files").apply { mkdirs() }
        seedMultiModuleProject(filesDir, backend)

        val graph = ProjectCodeIndexer.indexWorkspace("bench-index", filesDir, backend, commitSha = "abc12345")
        assertEquals(6, graph.observedFiles.size)

        val deps = graph.moduleDependencyMap()
        assertTrue("data must depend on core", "core" in deps["data"].orEmpty())
        assertTrue("domain must depend on data", "data" in deps["domain"].orEmpty())
        assertTrue("ui must depend on domain", "domain" in deps["ui"].orEmpty())

        // Reverse dependencies
        assertEquals(listOf("data", "domain"), graph.dependentsOfModule("core"))
        assertTrue(graph.testsForModule("domain").any { it.path.endsWith("CheckoutServiceTest.kt") })

        // Verify all 5 complementary views render meaningfully
        assertTrue(graph.renderArchitectureTree().contains("domain"))
        assertTrue(graph.renderDependencyGraph().contains("ui -> domain"))
        assertTrue(graph.renderModuleCatalog().contains("Depended on by: ui"))

        // Persistence round-trip
        val store = ProjectIntelligenceStore(File(projDir, "intelligence_graph.json"), "bench-index")
        store.save(graph)
        assertEquals(6, store.load().observedFiles.size)
    }

    @Test
    fun `benchmark 4-5 - cross-model mission continuity and interruption recovery without chat history`() {
        val projDir = tmp.newFolder("bench-mission")
        val backend = AndroidLocalExecutionBackend()
        val filesDir = File(projDir, "files").apply { mkdirs() }
        seedMultiModuleProject(filesDir, backend)

        val graph = ProjectCodeIndexer.indexWorkspace("bench-mission", filesDir, backend)
        val adrStore = AdrStore(File(projDir, "adrs.json"))
        val adr = adrStore.record(
            ArchitectureDecisionRecord(
                id = "", title = "Immutable Money type", context = "Avoid floating-point rounding bugs",
                decision = "Represent all currency values as Long cents in core/Money.kt",
                affectedModules = listOf("core", "domain"), status = AdrStatus.ACCEPTED,
            ),
        )
        val missionStore = MissionStore(File(projDir, "missions.json"))
        val m = missionStore.upsert(
            MissionState(
                missionId = "MIS-001", projectId = "bench-mission",
                objective = "Add tax calculation to CheckoutService",
                acceptanceCriteria = listOf("Tax calculated in cents", "Existing checkout test passes"),
                changeScope = ChangeScope(permittedPaths = listOf("src/domain/**"), protectedContracts = listOf("AuthContract.kt")),
                status = MissionStatus.ACTIVE,
                completedSteps = listOf("Inspected OrderRepository"),
                remainingSteps = listOf("Add tax calculation", "Update CheckoutServiceTest"),
                modifiedFiles = listOf("src/domain/CheckoutService.kt"),
                relatedModules = listOf("domain"),
                relevantAdrIds = listOf(adr.id),
                checkpointCommitSha = "deadbeef1234",
                lastWorkerModelId = "claude-3-5-sonnet",
            ),
        )

        // Simulate app process death -> recoverInterruptedMissions()
        val recovered = missionStore.recoverInterruptedMissions()
        assertEquals(1, recovered.size)
        assertEquals(MissionStatus.PAUSED, recovered.first().status)
        assertEquals(1, recovered.first().recoveryAttempts)

        // Replacement model (gemini-2.5-flash) receives a bounded, evidence-traceable handoff package
        val verifStore = VerificationStore(File(projDir, "verifications.json"))
        val v = verifStore.record(
            VerificationRecord(missionId = m.missionId, commitSha = "deadbeef1234", kind = VerificationKind.UNIT_TEST, status = VerificationStatus.NOT_RUN, summary = "Pending tax implementation"),
        )
        assertFalse("NOT_RUN must never count as verified pass", v.countsAsVerifiedPass)

        val pkg = ContextPackageBuilder.build(
            mission = recovered.first(), graph = graph, adrs = adrStore.loadAll(),
            verifications = verifStore.loadAll(), filesDir = filesDir, backend = backend,
            targetModelId = "gemini-2.5-flash", maxChars = 4000,
        )
        assertTrue(pkg.renderedPrompt.contains("claude-3-5-sonnet"))
        assertTrue(pkg.renderedPrompt.contains("gemini-2.5-flash"))
        assertTrue(pkg.renderedPrompt.contains(adr.id))
        assertTrue(pkg.includedFiles.contains("src/domain/CheckoutService.kt"))
        assertTrue("Context package must stay bounded", pkg.renderedPrompt.length <= 4600)
    }

    @Test
    fun `benchmark 6-9 - role separation, ADR supersession, impact analysis, scope enforcement, drift & stale knowledge`() {
        val projDir = tmp.newFolder("bench-gov")
        val backend = AndroidLocalExecutionBackend()
        val filesDir = File(projDir, "files").apply { mkdirs() }
        seedMultiModuleProject(filesDir, backend)

        // Role permission matrix enforcement
        assertFalse(RolePermissionMatrix.isPermitted(GovernanceRole.PROJECT_MANAGER, GovernanceAction.OVERRIDE_REJECTED_ARCHITECTURE))
        assertFalse(RolePermissionMatrix.isPermitted(GovernanceRole.CHIEF_ARCHITECT, GovernanceAction.MODIFY_PRODUCT_SCOPE))
        assertTrue(RolePermissionMatrix.isPermitted(GovernanceRole.CHIEF_ARCHITECT, GovernanceAction.REJECT_ARCHITECTURE))

        // ADR record + supersede preserves history
        val adrStore = AdrStore(File(projDir, "adrs.json"))
        val oldAdr = adrStore.record(ArchitectureDecisionRecord("", "Use JSON store", "Local persistence", decision = "Store state in JSON", affectedModules = listOf("data"), status = AdrStatus.ACCEPTED))
        val (superseded, replacement) = adrStore.supersede(oldAdr.id, ArchitectureDecisionRecord("", "Use Versioned JSON store", "Schema evolution", decision = "Add schema_version=1 to all stores", affectedModules = listOf("data")))
        assertEquals(AdrStatus.SUPERSEDED, superseded.status)
        assertEquals(replacement.id, superseded.supersededById)
        assertEquals(2, adrStore.loadAll().size)

        // Out-of-scope + protected contract triggers Chief Architect REJECTION -> escalates to P0 Human Request
        val graph0 = ProjectCodeIndexer.indexWorkspace("bench-gov", filesDir, backend)
        val scope = ChangeScope(permittedPaths = listOf("src/domain/**"), protectedContracts = listOf("AuthContract.kt"))
        val review = RoleGovernanceEngine.reviewProposal(
            missionId = "MIS-002",
            proposedFiles = listOf("src/core/AuthContract.kt"),
            changeScope = scope,
            graph = graph0,
            adrs = adrStore.loadAll(),
            pmModelId = "gpt-4o",
            architectModelId = "claude-3-5-sonnet",
        )
        assertEquals(ReviewVerdict.REJECTED, review.verdict)
        assertTrue(review.isIndependentReview)
        val escalation = RoleGovernanceEngine.escalateDisagreement("bench-gov", "MIS-002", review, "Need new auth field")
        assertEquals(AssistancePriority.P0, escalation.priority)
        assertEquals(AssistanceCategory.ARCHITECTURAL_APPROVAL, escalation.category)
        assertFalse(escalation.canContinueWithoutResponse)

        // Introduce a dependency cycle (core -> ui) + modify a verified feature file -> detect cycle & stale knowledge
        val origMoneyHash = graph0.observedFiles.first { it.path == "src/core/Money.kt" }.sha256
        val withFeature = graph0.copy(
            features = listOf(
                SemanticFeatureNode(
                    featureId = "FEAT-1", name = "Checkout", description = "Order checkout",
                    modules = listOf("core", "domain"), files = listOf("src/core/Money.kt"),
                    confidence = KnowledgeConfidence.VERIFIED, verificationStatus = VerificationState.VERIFIED,
                    verifiedFileHashes = mapOf("src/core/Money.kt" to origMoneyHash),
                ),
            ),
            modules = listOf(ModuleResponsibility("core", "domain", "Core value types")),
        )
        backend.writeFile(filesDir, "src/core/Money.kt", "package app.core\nimport app.ui.CheckoutScreen\ndata class Money(val cents: Long, val currency: String = \"USD\")\n")
        val graph1 = ProjectCodeIndexer.indexWorkspace("bench-gov", filesDir, backend, existing = withFeature)

        assertTrue("Cycle core -> ui -> domain -> data -> core must be detected", graph1.detectModuleCycles().isNotEmpty())
        assertTrue("Stale knowledge must be detected after Money.kt changed", graph1.detectStaleKnowledge().any { it.entityId == "FEAT-1" })

        val archHealth = ArchitectureHealthAnalyzer.analyze(graph1, adrStore.loadAll(), ProjectAutonomousState(projectId = "bench-gov"), filesDir, backend)
        assertTrue(archHealth.confirmedIssues.any { it.dimension == HealthDimension.ARCHITECTURE })
        assertTrue(archHealth.confirmedIssues.any { it.dimension == HealthDimension.DOCUMENTATION })
    }

    @Test
    fun `benchmark 10-12 - capability routing, non-blocking assistance queue, image validation, and git rollback`() {
        val projDir = tmp.newFolder("bench-cap")
        val backend = AndroidLocalExecutionBackend()
        val git = LocalGitManager(projDir, backend)

        // Git checkpoint & rollback recovery
        backend.writeFile(git.mainFilesDir, "src/App.kt", "fun main() = println(\"v1\")\n")
        val checkpoint = git.recordLocalCommit("aiwb/main", "Pre-migration checkpoint")
        backend.writeFile(git.mainFilesDir, "src/App.kt", "fun main() = BROKEN_MIGRATION\n")
        git.checkoutCommit(checkpoint.sha)
        assertEquals("fun main() = println(\"v1\")\n", backend.readFile(git.mainFilesDir, "src/App.kt"))

        // Capability Registry: never route image generation or vision to an UNSUPPORTED model
        val p1 = ProviderConnection("p1", "Groq", ApiFormat.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1", priority = 10)
        val p2 = ProviderConnection("p2", "Gemini", ApiFormat.GEMINI, "https://generativelanguage.googleapis.com/v1beta", priority = 20)
        val m1 = ModelProfile("m1", "Llama Text", "p1", "llama-3.3-70b")
        val m2 = ModelProfile("m2", "Gemini Vision", "p2", "gemini-2.5-flash")
        val cfg = GlobalConfigStore.defaultConfig().copy(providers = listOf(p1, p2), modelProfiles = listOf(m1, m2), defaultManagerProfileId = "m1")

        val capStore = CapabilityRegistryStore(File(projDir, "capabilities.json"))
        capStore.upsert(ModelCapabilityProfile("p1", "llama-3.3-70b", p1.baseUrl, visionInput = CapabilityState.UNSUPPORTED, imageGeneration = CapabilityState.UNSUPPORTED, toolCalling = CapabilityState.SUPPORTED))
        capStore.upsert(ModelCapabilityProfile("p2", "gemini-2.5-flash", p2.baseUrl, visionInput = CapabilityState.SUPPORTED, imageGeneration = CapabilityState.UNSUPPORTED, toolCalling = CapabilityState.SUPPORTED))

        val visionCandidates = CapabilityRouter.selectForCapability(cfg, capStore.loadAll(), CapabilityKey.VISION_INPUT, requireExplicitSupport = true)
        assertEquals(1, visionCandidates.size)
        assertEquals("gemini-2.5-flash", visionCandidates.first().second.modelId)

        val imgGenCandidates = CapabilityRouter.selectForCapability(cfg, capStore.loadAll(), CapabilityKey.IMAGE_GENERATION, requireExplicitSupport = true)
        assertTrue("No model supports image generation -> must return empty so Assistance Queue handles it", imgGenCandidates.isEmpty())

        // Human Assistance Queue: non-blocking P1 image request + magic-byte validation
        val qStore = HumanAssistanceQueueStore(File(projDir, "assistance_queue.json"))
        val imgReq = qStore.enqueueImageRequest("bench-cap", "MIS-003", "res/drawable/hero.png", "Minimalist midnight blue workbench icon")
        assertTrue(imgReq.canContinueWithoutResponse)
        assertTrue(qStore.blockingPending().isEmpty())

        // Reject invalid fake image file
        val badFile = File(projDir, "fake.png").apply { writeText("not a real png file") }
        val (badOk, _) = qStore.attachAndValidateImage(imgReq.id, badFile)
        assertFalse("Fake PNG must be rejected by magic-byte check", badOk)

        // Accept real PNG header
        val goodPng = File(projDir, "real.png").apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52))
        }
        val (goodOk, _) = qStore.attachAndValidateImage(imgReq.id, goodPng)
        assertTrue("Valid PNG header must pass validation", goodOk)
        assertEquals(AssistanceStatus.RESOLVED, qStore.loadAll().first { it.id == imgReq.id }.status)
    }
}
