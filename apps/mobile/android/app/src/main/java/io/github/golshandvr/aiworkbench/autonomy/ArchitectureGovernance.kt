package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.util.UUID

/**
 * Architecture Governance, Chief Architect Role, Persistent ADRs, Change Impact Analysis,
 * Explicit Change Scope & Multi-Dimensional Architecture Health (v4.8.0).
 *
 * Enforces clear separation between:
 * - [GovernanceRole.PROJECT_MANAGER]: product scope, goals, planning, coordination, escalation.
 * - [GovernanceRole.CHIEF_ARCHITECT]: technical integrity, ADRs, impact analysis, architecture review.
 * - [GovernanceRole.WORKER]: scoped implementation inside approved ChangeScope.
 */
enum class GovernanceRole(val wire: String, val displayName: String) {
    PROJECT_MANAGER("project_manager", "Project Manager"),
    CHIEF_ARCHITECT("chief_architect", "Chief Architect"),
    WORKER("worker", "Worker"),
    HUMAN_OWNER("human_owner", "Project Owner"),
}

enum class GovernanceAction(val wire: String) {
    MODIFY_PRODUCT_SCOPE("modify_product_scope"),
    DECOMPOSE_TASKS("decompose_tasks"),
    APPROVE_ARCHITECTURE("approve_architecture"),
    REJECT_ARCHITECTURE("reject_architecture"),
    RECORD_ADR("record_adr"),
    OVERRIDE_REJECTED_ARCHITECTURE("override_rejected_architecture"),
    EXPAND_CHANGE_SCOPE("expand_change_scope"),
    EXECUTE_CODE_WRITE("execute_code_write"),
}

/** Deterministic responsibility & permission matrix between PM, Chief Architect, Worker, and Human Owner. */
object RolePermissionMatrix {
    private val allowed: Map<GovernanceRole, Set<GovernanceAction>> = mapOf(
        GovernanceRole.PROJECT_MANAGER to setOf(
            GovernanceAction.MODIFY_PRODUCT_SCOPE,
            GovernanceAction.DECOMPOSE_TASKS,
        ),
        GovernanceRole.CHIEF_ARCHITECT to setOf(
            GovernanceAction.APPROVE_ARCHITECTURE,
            GovernanceAction.REJECT_ARCHITECTURE,
            GovernanceAction.RECORD_ADR,
            GovernanceAction.EXPAND_CHANGE_SCOPE,
        ),
        GovernanceRole.WORKER to setOf(
            GovernanceAction.EXECUTE_CODE_WRITE,
        ),
        GovernanceRole.HUMAN_OWNER to GovernanceAction.entries.toSet(),
    )

    fun isPermitted(role: GovernanceRole, action: GovernanceAction): Boolean =
        action in allowed[role].orEmpty()

    fun explainDenial(role: GovernanceRole, action: GovernanceAction): String = when {
        role == GovernanceRole.PROJECT_MANAGER && action == GovernanceAction.OVERRIDE_REJECTED_ARCHITECTURE ->
            "Project Manager cannot silently override a Chief Architect rejection. Escalate to the Project Owner via a Human Assistance Request."
        role == GovernanceRole.CHIEF_ARCHITECT && action == GovernanceAction.MODIFY_PRODUCT_SCOPE ->
            "Chief Architect cannot independently expand product scope or change user requirements."
        else -> "${role.displayName} is not permitted to perform '${action.wire}'."
    }
}

enum class AdrStatus(val wire: String) {
    PROPOSED("proposed"),
    ACCEPTED("accepted"),
    REJECTED("rejected"),
    SUPERSEDED("superseded"),
    ;

    companion object {
        fun parse(raw: String): AdrStatus = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: PROPOSED
    }
}

data class ArchitectureDecisionRecord(
    val id: String,
    val title: String,
    val context: String,
    val alternativesConsidered: List<String> = emptyList(),
    val decision: String,
    val reasons: List<String> = emptyList(),
    val consequences: List<String> = emptyList(),
    val affectedModules: List<String> = emptyList(),
    val relatedContracts: List<String> = emptyList(),
    val authorRole: String = GovernanceRole.CHIEF_ARCHITECT.wire,
    val status: AdrStatus = AdrStatus.PROPOSED,
    val supersededById: String = "",
    val createdAt: String = State.nowUtc(),
    val updatedAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "title" to title,
        "context" to context,
        "alternatives_considered" to alternativesConsidered,
        "decision" to decision,
        "reasons" to reasons,
        "consequences" to consequences,
        "affected_modules" to affectedModules,
        "related_contracts" to relatedContracts,
        "author_role" to authorRole,
        "status" to status.wire,
        "superseded_by_id" to supersededById,
        "created_at" to createdAt,
        "updated_at" to updatedAt,
    )

    companion object {
        fun fromMap(m: Obj): ArchitectureDecisionRecord = ArchitectureDecisionRecord(
            id = Json.str(m["id"]),
            title = Json.str(m["title"]),
            context = Json.str(m["context"]),
            alternativesConsidered = Json.strs(m["alternatives_considered"]),
            decision = Json.str(m["decision"]),
            reasons = Json.strs(m["reasons"]),
            consequences = Json.strs(m["consequences"]),
            affectedModules = Json.strs(m["affected_modules"]),
            relatedContracts = Json.strs(m["related_contracts"]),
            authorRole = Json.str(m["author_role"]).ifEmpty { GovernanceRole.CHIEF_ARCHITECT.wire },
            status = AdrStatus.parse(Json.str(m["status"])),
            supersededById = Json.str(m["superseded_by_id"]),
            createdAt = Json.str(m["created_at"]),
            updatedAt = Json.str(m["updated_at"]),
        )
    }
}

class AdrStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<ArchitectureDecisionRecord> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["adrs"]).map { ArchitectureDecisionRecord.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    private fun saveAll(adrs: List<ArchitectureDecisionRecord>) {
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "adrs" to adrs.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
    }

    /** Appends a new ADR; never deletes existing history. */
    fun record(adr: ArchitectureDecisionRecord): ArchitectureDecisionRecord = synchronized(lock) {
        val current = loadAll()
        val id = adr.id.ifBlank { String.format(Locale.US, "ADR-%04d", current.size + 1) }
        val finalAdr = adr.copy(id = id, updatedAt = State.nowUtc())
        saveAll(current + finalAdr)
        finalAdr
    }

    /** Supersedes an existing ADR while preserving the original record intact. */
    fun supersede(oldAdrId: String, replacement: ArchitectureDecisionRecord): Pair<ArchitectureDecisionRecord, ArchitectureDecisionRecord> = synchronized(lock) {
        val current = loadAll()
        val old = current.firstOrNull { it.id == oldAdrId }
            ?: throw IllegalArgumentException("ADR '$oldAdrId' not found")
        val newId = replacement.id.ifBlank { String.format(Locale.US, "ADR-%04d", current.size + 1) }
        val newAdr = replacement.copy(id = newId, status = AdrStatus.ACCEPTED, updatedAt = State.nowUtc())
        val updatedOld = old.copy(status = AdrStatus.SUPERSEDED, supersededById = newId, updatedAt = State.nowUtc())
        val next = current.map { if (it.id == oldAdrId) updatedOld else it } + newAdr
        saveAll(next)
        updatedOld to newAdr
    }

    fun renderHistoryMarkdown(): String = buildString {
        val adrs = loadAll()
        appendLine("# Architecture Decision History (${adrs.size})")
        if (adrs.isEmpty()) {
            appendLine("- No Architecture Decision Records recorded yet.")
            return@buildString
        }
        for (a in adrs.reversed()) {
            appendLine()
            appendLine("## ${a.id}: ${a.title} [${a.status.wire.uppercase(Locale.US)}]")
            appendLine("- Author: ${a.authorRole} · Date: ${a.createdAt.take(10)}")
            if (a.affectedModules.isNotEmpty()) appendLine("- Modules: ${a.affectedModules.joinToString(", ")}")
            appendLine("- Context: ${a.context}")
            appendLine("- Decision: ${a.decision}")
            if (a.supersededById.isNotBlank()) appendLine("- Superseded by: ${a.supersededById}")
        }
    }
}

data class ChangeScope(
    val intendedModifications: List<String> = emptyList(),
    val permittedPaths: List<String> = listOf("*"),
    val protectedContracts: List<String> = emptyList(),
    val requiredTests: List<String> = emptyList(),
    val acceptanceCriteria: List<String> = emptyList(),
    val expectedSideEffects: List<String> = emptyList(),
) {
    fun toMap(): Obj = linkedMapOf(
        "intended_modifications" to intendedModifications,
        "permitted_paths" to permittedPaths,
        "protected_contracts" to protectedContracts,
        "required_tests" to requiredTests,
        "acceptance_criteria" to acceptanceCriteria,
        "expected_side_effects" to expectedSideEffects,
    )

    companion object {
        fun fromMap(m: Obj): ChangeScope = ChangeScope(
            intendedModifications = Json.strs(m["intended_modifications"]),
            permittedPaths = Json.strs(m["permitted_paths"]).ifEmpty { listOf("*") },
            protectedContracts = Json.strs(m["protected_contracts"]),
            requiredTests = Json.strs(m["required_tests"]),
            acceptanceCriteria = Json.strs(m["acceptance_criteria"]),
            expectedSideEffects = Json.strs(m["expected_side_effects"]),
        )
    }
}

data class ScopeExtensionRequest(
    val id: String = "SCX-${UUID.randomUUID().toString().take(8)}",
    val missionId: String,
    val taskId: String,
    val requestedPaths: List<String>,
    val explanation: String,
    val approved: Boolean? = null,
    val reviewedByRole: String = "",
    val reviewNote: String = "",
)

data class ChangeImpactReport(
    val proposedFiles: List<String>,
    val affectedModules: List<String>,
    val affectedFeatures: List<String>,
    val dependentModules: List<String>,
    val relevantTests: List<String>,
    val relevantAdrIds: List<String>,
    val protectedContractsTouched: List<String>,
    val risks: List<String>,
    val requiresChiefArchitectReview: Boolean,
)

enum class ReviewVerdict(val wire: String) {
    APPROVED("approved"),
    REVISION_REQUESTED("revision_requested"),
    REJECTED("rejected"),
}

data class ArchitectureReview(
    val reviewId: String = "REV-${UUID.randomUUID().toString().take(8)}",
    val missionId: String,
    val verdict: ReviewVerdict,
    val reviewerModelId: String,
    val pmModelId: String,
    val independentVerification: Boolean,
    val summary: String,
    val blockingConcerns: List<String> = emptyList(),
    val recommendations: List<String> = emptyList(),
    val impactReport: ChangeImpactReport? = null,
    val timestamp: String = State.nowUtc(),
) {
    /** True ONLY if reviewer used a different model OR deterministic automated checks verified the review. */
    val isIndependentReview: Boolean get() = independentVerification || (reviewerModelId.isNotBlank() && reviewerModelId != pmModelId)
}

object ChangeImpactAnalyzer {
    fun analyze(
        proposedFiles: List<String>,
        graph: ProjectKnowledgeGraph,
        adrs: List<ArchitectureDecisionRecord>,
        protectedContracts: List<String> = emptyList(),
    ): ChangeImpactReport {
        val factMap = graph.observedFiles.associateBy { it.path }
        val affectedMods = proposedFiles.mapNotNull { fp ->
            factMap[fp]?.moduleName ?: fp.split('/').dropLast(1).firstOrNull { it !in setOf("src", "main", "java", "kotlin") }
        }.distinct().sorted()

        val dependentMods = affectedMods.flatMap { graph.dependentsOfModule(it) }
            .filter { it !in affectedMods }.distinct().sorted()

        val affectedFeatures = graph.features.filter { feat ->
            feat.files.any { it in proposedFiles } || feat.modules.any { it in affectedMods }
        }.map { "${it.featureId}: ${it.name}" }

        val relevantTests = (affectedMods + dependentMods).flatMap { graph.testsForModule(it) }
            .map { it.path }.distinct().sorted()

        val relevantAdrs = adrs.filter { adr ->
            adr.status == AdrStatus.ACCEPTED && (
                adr.affectedModules.any { it in affectedMods || it in dependentMods } ||
                    adr.relatedContracts.any { c -> proposedFiles.any { it.contains(c, ignoreCase = true) } }
            )
        }.map { it.id }

        val touchedContracts = protectedContracts.filter { c ->
            proposedFiles.any { fp -> fp == c || fp.endsWith("/$c") || fp.contains(c, ignoreCase = true) }
        }

        val risks = ArrayList<String>()
        if (dependentMods.isNotEmpty()) {
            risks.add("High fan-out: modifying ${affectedMods.joinToString(", ")} affects dependent module(s): ${dependentMods.joinToString(", ")}.")
        }
        if (touchedContracts.isNotEmpty()) {
            risks.add("Protected contract(s) touched: ${touchedContracts.joinToString(", ")} — verify backward compatibility.")
        }
        if (relevantTests.isEmpty() && proposedFiles.isNotEmpty()) {
            risks.add("No automated tests linked to affected module(s) — add regression coverage.")
        }
        if (proposedFiles.any { it.contains("migration", true) || it.contains("schema", true) || it.contains("store", true) }) {
            risks.add("Persistence/schema path touched — verify data migration and rollback safety.")
        }

        val needsReview = affectedMods.size > 1 || dependentMods.isNotEmpty() || touchedContracts.isNotEmpty() || relevantAdrs.isNotEmpty()

        return ChangeImpactReport(
            proposedFiles = proposedFiles,
            affectedModules = affectedMods,
            affectedFeatures = affectedFeatures,
            dependentModules = dependentMods,
            relevantTests = relevantTests,
            relevantAdrIds = relevantAdrs,
            protectedContractsTouched = touchedContracts,
            risks = risks,
            requiresChiefArchitectReview = needsReview,
        )
    }
}

object RoleGovernanceEngine {
    /**
     * Chief Architect deterministic review of a proposed change against the Knowledge Graph,
     * accepted ADRs, protected contracts, and module cycle rules.
     */
    fun reviewProposal(
        missionId: String,
        proposedFiles: List<String>,
        changeScope: ChangeScope,
        graph: ProjectKnowledgeGraph,
        adrs: List<ArchitectureDecisionRecord>,
        pmModelId: String,
        architectModelId: String,
    ): ArchitectureReview {
        val impact = ChangeImpactAnalyzer.analyze(proposedFiles, graph, adrs, changeScope.protectedContracts)
        val blockers = ArrayList<String>()
        val recs = ArrayList<String>()

        // 1. Check module cycles
        val cycles = graph.detectModuleCycles()
        if (cycles.isNotEmpty()) {
            blockers.add("Existing module dependency cycle(s) must be resolved: ${cycles.joinToString("; ") { it.joinToString(" -> ") }}")
        }

        // 2. Check protected contracts
        if (impact.protectedContractsTouched.isNotEmpty()) {
            blockers.add("Proposal modifies protected contract(s): ${impact.protectedContractsTouched.joinToString(", ")} without an approved ADR update.")
        }

        // 3. Check out-of-scope files
        val outOfScope = proposedFiles.filter { fp ->
            !io.github.golshandvr.aiworkbench.core.Diagnose.inScope(fp, changeScope.permittedPaths)
        }
        if (outOfScope.isNotEmpty()) {
            blockers.add("File(s) outside approved ChangeScope: ${outOfScope.joinToString(", ")}. Request a formal ScopeExtensionRequest.")
        }

        if (impact.relevantTests.isEmpty() && proposedFiles.isNotEmpty()) {
            recs.add("Add unit/regression tests covering ${impact.affectedModules.joinToString(", ").ifEmpty { "changed files" }}.")
        }
        if (impact.relevantAdrIds.isNotEmpty()) {
            recs.add("Review accepted ADR(s) before refactoring: ${impact.relevantAdrIds.joinToString(", ")}.")
        }

        val verdict = when {
            blockers.isNotEmpty() -> ReviewVerdict.REJECTED
            recs.isNotEmpty() && impact.requiresChiefArchitectReview -> ReviewVerdict.APPROVED
            else -> ReviewVerdict.APPROVED
        }
        val summary = when (verdict) {
            ReviewVerdict.APPROVED -> "Chief Architect approved proposal (${impact.affectedModules.size} module(s), ${impact.dependentModules.size} dependent(s))."
            ReviewVerdict.REVISION_REQUESTED -> "Chief Architect requested revisions: ${blockers.joinToString("; ")}"
            ReviewVerdict.REJECTED -> "Chief Architect rejected proposal: ${blockers.joinToString("; ")}"
        }

        return ArchitectureReview(
            missionId = missionId,
            verdict = verdict,
            reviewerModelId = architectModelId,
            pmModelId = pmModelId,
            independentVerification = true, // backed by deterministic analyzer
            summary = summary,
            blockingConcerns = blockers,
            recommendations = recs,
            impactReport = impact,
        )
    }

    /**
     * Enforces that PM cannot silently override a Chief Architect rejection.
     * Produces a structured P0 Human Assistance Request for the Project Owner.
     */
    fun escalateDisagreement(
        projectId: String,
        missionId: String,
        review: ArchitectureReview,
        pmRationale: String,
    ): HumanAssistanceRequest {
        require(!RolePermissionMatrix.isPermitted(GovernanceRole.PROJECT_MANAGER, GovernanceAction.OVERRIDE_REJECTED_ARCHITECTURE))
        return HumanAssistanceRequest(
            projectId = projectId,
            missionId = missionId,
            category = AssistanceCategory.ARCHITECTURAL_APPROVAL,
            priority = AssistancePriority.P0,
            title = "Architectural decision needed for mission $missionId",
            description = "Chief Architect rejected a proposed change (${review.blockingConcerns.joinToString("; ")}). PM rationale: $pmRationale",
            preparedInstructions = "Review the blocking architectural concerns and choose whether to accept the PM override, require revision, or record a superseding ADR.",
            canContinueWithoutResponse = false,
            suggestedFallback = "Pause this mission and continue unrelated missions until approved.",
            expectedImpactOfDelay = "Mission $missionId remains blocked until resolved.",
        )
    }
}

// --- Multi-Dimensional Architecture & Project Health ---

enum class HealthDimension(val label: String) {
    BUILD_SYNTAX("Build & Syntax Health"),
    TEST_HEALTH("Test Health"),
    ARCHITECTURE("Architecture Health"),
    DEPENDENCY("Dependency Health"),
    DOCUMENTATION("Documentation Consistency"),
    SECURITY("Security Health"),
    MAINTAINABILITY("Maintainability & Technical Debt"),
    FEATURE_INTEGRITY("Feature Integrity"),
}

data class DimensionalHealthFinding(
    val dimension: HealthDimension,
    val title: String,
    val evidence: String,
    val severity: ProblemSeverity,
    val confidence: KnowledgeConfidence,
    val confirmed: Boolean,
    val affectedModules: List<String> = emptyList(),
    val recommendedAction: String,
)

data class ArchitectureHealthReport(
    val dimensionsEvaluated: Int,
    val findings: List<DimensionalHealthFinding>,
) {
    val confirmedIssues: List<DimensionalHealthFinding> get() = findings.filter { it.confirmed }
    val potentialRisks: List<DimensionalHealthFinding> get() = findings.filter { !it.confirmed }

    fun toMarkdown(): String = buildString {
        appendLine("# Multi-Dimensional Architecture & Project Health")
        appendLine("- Dimensions evaluated: $dimensionsEvaluated · Confirmed issues: ${confirmedIssues.size} · Potential risks: ${potentialRisks.size}")
        if (findings.isEmpty()) {
            appendLine()
            appendLine("No confirmed issues or risks found across evaluated dimensions.")
            return@buildString
        }
        for ((dim, items) in findings.groupBy { it.dimension }) {
            appendLine()
            appendLine("## ${dim.label} (${items.size})")
            for (f in items) {
                val tag = if (f.confirmed) "CONFIRMED" else "POTENTIAL RISK"
                appendLine("- [$tag · ${f.severity.label}] ${f.title}")
                appendLine("  Evidence: ${f.evidence}")
                if (f.affectedModules.isNotEmpty()) appendLine("  Modules: ${f.affectedModules.joinToString(", ")}")
                appendLine("  Recommended action: ${f.recommendedAction}")
            }
        }
    }
}

object ArchitectureHealthAnalyzer {
    private val secretPatterns = listOf(
        Regex("""ghp_[A-Za-z0-9]{20,}"""),
        Regex("""sk-[A-Za-z0-9]{20,}"""),
        Regex("""AIza[0-9A-Za-z\-_]{30,}"""),
    )

    fun analyze(
        graph: ProjectKnowledgeGraph,
        adrs: List<ArchitectureDecisionRecord>,
        state: ProjectAutonomousState,
        filesDir: File,
        backend: ExecutionBackend,
    ): ArchitectureHealthReport {
        val findings = ArrayList<DimensionalHealthFinding>()

        // 1. Build / Syntax
        if (graph.observedFiles.isNotEmpty()) {
            val syn = backend.runCommand(filesDir, "check-syntax")
            if (!syn.ok) {
                findings.add(
                    DimensionalHealthFinding(
                        HealthDimension.BUILD_SYNTAX, "Syntax errors in workspace",
                        syn.stderr.ifBlank { syn.stdout }.take(200),
                        ProblemSeverity.BLOCKING_ERROR, KnowledgeConfidence.VERIFIED, true,
                        recommendedAction = "Fix syntax errors before merging or releasing.",
                    ),
                )
            }
        }

        // 2. Test Health
        val testFiles = graph.observedFiles.filter { it.isTestFile }
        val sourceFiles = graph.observedFiles.filter { !it.isTestFile && it.language in setOf("kotlin", "java", "python", "javascript", "typescript") }
        if (sourceFiles.isNotEmpty() && testFiles.isEmpty()) {
            findings.add(
                DimensionalHealthFinding(
                    HealthDimension.TEST_HEALTH, "No automated test files detected",
                    "${sourceFiles.size} source file(s), 0 test files",
                    ProblemSeverity.WARNING, KnowledgeConfidence.VERIFIED, true,
                    affectedModules = sourceFiles.map { it.moduleName }.distinct(),
                    recommendedAction = "Add unit tests for core domain modules.",
                ),
            )
        }

        // 3. Architecture Health (cycles + stale knowledge)
        val cycles = graph.detectModuleCycles()
        for (c in cycles) {
            findings.add(
                DimensionalHealthFinding(
                    HealthDimension.ARCHITECTURE, "Module dependency cycle detected",
                    c.joinToString(" -> "),
                    ProblemSeverity.BLOCKING_ERROR, KnowledgeConfidence.VERIFIED, true,
                    affectedModules = c.distinct(),
                    recommendedAction = "Break the cycle by extracting a shared interface or inverting the dependency.",
                ),
            )
        }

        // 4. Documentation Consistency (stale knowledge)
        val stale = graph.detectStaleKnowledge()
        for (s in stale) {
            findings.add(
                DimensionalHealthFinding(
                    HealthDimension.DOCUMENTATION, "Stale project knowledge: ${s.title}",
                    s.reason,
                    ProblemSeverity.WARNING, KnowledgeConfidence.VERIFIED, true,
                    recommendedAction = "Re-index and re-verify ${s.entityId} against current code.",
                ),
            )
        }

        // 5. Security Health (hardcoded secret scan)
        for (f in graph.observedFiles) {
            val content = runCatching { backend.readFile(filesDir, f.path) }.getOrDefault("")
            if (secretPatterns.any { it.containsMatchIn(content) }) {
                findings.add(
                    DimensionalHealthFinding(
                        HealthDimension.SECURITY, "Potential hardcoded credential detected",
                        "Pattern matched in ${f.path}",
                        ProblemSeverity.CRITICAL, KnowledgeConfidence.HIGH, true,
                        affectedModules = listOf(f.moduleName),
                        recommendedAction = "Remove the secret from source code and load it from Android Keystore / environment.",
                    ),
                )
            }
        }

        // 6. Maintainability & Technical Debt
        for (d in graph.technicalDebt.filter { !it.resolved }) {
            findings.add(
                DimensionalHealthFinding(
                    HealthDimension.MAINTAINABILITY, d.title,
                    d.evidence,
                    d.severity, KnowledgeConfidence.VERIFIED, true,
                    affectedModules = listOf(d.moduleName),
                    recommendedAction = "Refactor oversized module into cohesive smaller components.",
                ),
            )
        }

        // 7. Feature Integrity
        val unverifiedFeatures = graph.features.filter { it.verificationStatus != VerificationState.VERIFIED }
        if (unverifiedFeatures.isNotEmpty()) {
            findings.add(
                DimensionalHealthFinding(
                    HealthDimension.FEATURE_INTEGRITY, "${unverifiedFeatures.size} feature(s) not yet verified",
                    unverifiedFeatures.take(4).joinToString(", ") { "${it.featureId} (${it.verificationStatus.wire})" },
                    ProblemSeverity.INFO, KnowledgeConfidence.HIGH, false,
                    recommendedAction = "Run tests and record verification evidence for these features.",
                ),
            )
        }

        return ArchitectureHealthReport(
            dimensionsEvaluated = HealthDimension.entries.size,
            findings = findings,
        )
    }
}
