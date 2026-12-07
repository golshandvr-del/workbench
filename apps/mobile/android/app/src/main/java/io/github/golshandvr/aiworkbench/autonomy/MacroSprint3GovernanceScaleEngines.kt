package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.security.MessageDigest
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 3 — GROUP D: Enterprise Governance, Compliance & Scale
// MS3-16: Software Bill of Materials (SBOM) CycloneDX Generator
// MS3-17: Autonomous Release Checklist & Sign-Off Gatekeeper
// MS3-18: Workspace Storage Quota & Artifact Pruner
// MS3-19: Deterministic Audit Trail Hash-Chain Ledger
// MS3-20: Executive Portfolio Health Scorecard Across All Projects
// ============================================================================

/**
 * MS3-16: Software Bill of Materials (SBOM) CycloneDX JSON Generator.
 */
object SbomCycloneDxGeneratorEngine {
    data class SbomComponent(val name: String, val version: String, val ecosystem: String)

    data class SbomResult(val componentCount: Int, val components: List<SbomComponent>, val cycloneDxJson: String)

    private val GRADLE_DEP_RE = Regex("""['"]([A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+):([0-9][A-Za-z0-9_.-]*)['"]""")
    private val PY_PIN_RE = Regex("""^([A-Za-z0-9_.-]+)==([A-Za-z0-9_.-]+)""")

    fun generate(workspaceDir: File, projectName: String): SbomResult {
        val comps = mutableListOf<SbomComponent>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.name in setOf("build.gradle", "build.gradle.kts", "requirements.txt") && !it.path.contains(".git") }
            .forEach { f ->
                val text = runCatching { f.readText() }.getOrDefault("")
                if (f.name.startsWith("build.gradle")) {
                    GRADLE_DEP_RE.findAll(text).forEach { m ->
                        comps.add(SbomComponent(m.groupValues[1], m.groupValues[2], "maven"))
                    }
                } else {
                    text.lines().forEach { l ->
                        PY_PIN_RE.find(l.trim())?.let { m ->
                            comps.add(SbomComponent(m.groupValues[1], m.groupValues[2], "pypi"))
                        }
                    }
                }
            }
        val unique = comps.distinctBy { "${it.ecosystem}:${it.name}:${it.version}" }
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "bomFormat" to "CycloneDX",
                "specVersion" to "1.5",
                "metadata" to linkedMapOf("component" to linkedMapOf("name" to projectName, "type" to "application")),
                "components" to unique.map { c ->
                    linkedMapOf("type" to "library", "name" to c.name, "version" to c.version, "purl" to "pkg:${c.ecosystem}/${c.name}@${c.version}")
                },
            ),
        )
        return SbomResult(unique.size, unique, json)
    }
}

/**
 * MS3-17: Autonomous Release Checklist & Sign-Off Gatekeeper.
 */
object ReleaseSignOffGatekeeper {
    data class SignOffCertificate(
        val approved: Boolean,
        val passedGates: Int,
        val totalGates: Int,
        val blockers: List<String>,
        val markdown: String,
    )

    fun evaluate(workspaceDir: File, testsPassed: Boolean): SignOffCertificate {
        val supply = LicenseAndSupplyChainAuditor.audit(workspaceDir)
        val privacy = PrivacyComplianceScanner.scan(workspaceDir)
        val sql = SqlMigrationAuditorEngine.audit(workspaceDir)
        val layers = LayerBoundaryEnforcerEngine.enforce(workspaceDir)

        val gates = listOf(
            "Unit & Integration Tests" to testsPassed,
            "Supply-Chain Risk (<50)" to (supply.riskScore < 50),
            "Privacy & PII Compliance" to privacy.compliant,
            "SQL Migration Safety" to sql.safeToMigrate,
            "Architecture Layer Boundaries" to layers.compliant,
        )
        val blockers = gates.filterNot { it.second }.map { it.first }
        val passed = gates.count { it.second }
        val approved = blockers.isEmpty()
        val md = buildString {
            appendLine("## Autonomous Release Sign-Off Certificate")
            appendLine("- **Decision:** ${if (approved) "GO — APPROVED FOR RELEASE" else "NO-GO — BLOCKED"}")
            appendLine("- **Gates Passed:** $passed / ${gates.size}")
            gates.forEach { (name, ok) -> appendLine("- [${if (ok) "x" else " "}] $name") }
        }.trim()
        return SignOffCertificate(approved, passed, gates.size, blockers, md)
    }
}

/**
 * MS3-18: Workspace Storage Quota & Artifact Pruner.
 */
object ArtifactPrunerEngine {
    data class PrunePlan(
        val candidatePaths: List<String>,
        val reclaimableKb: Long,
    )

    private val PRUNE_EXTS = setOf("tmp", "log", "bak", "old")

    fun planPrune(workspaceDir: File): PrunePlan {
        val paths = mutableListOf<String>()
        var bytes = 0L
        workspaceDir.walkTopDown()
            .filter { it.isFile && !it.path.contains(".git") }
            .forEach { f ->
                if (f.extension.lowercase(Locale.US) in PRUNE_EXTS || f.name.endsWith(".apk.tmp")) {
                    paths.add(f.relativeTo(workspaceDir).path.replace('\\', '/'))
                    bytes += f.length()
                }
            }
        return PrunePlan(paths.sorted(), bytes / 1024L)
    }
}

/**
 * MS3-19: Deterministic Audit Trail Hash-Chain Ledger.
 */
class AuditHashChainLedger {
    data class AuditBlock(
        val index: Int,
        val action: String,
        val actor: String,
        val prevHash: String,
        val hash: String,
    )

    private val chain = mutableListOf<AuditBlock>()

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { String.format(Locale.US, "%02x", it) }

    fun append(action: String, actor: String): AuditBlock {
        val prev = chain.lastOrNull()?.hash ?: "GENESIS"
        val idx = chain.size
        val h = sha256("$idx|$action|$actor|$prev")
        val block = AuditBlock(idx, action, actor, prev, h)
        chain.add(block)
        return block
    }

    fun verifyIntegrity(blocks: List<AuditBlock> = chain): Boolean {
        var expectedPrev = "GENESIS"
        blocks.forEachIndexed { idx, b ->
            if (b.index != idx || b.prevHash != expectedPrev) return false
            val recomputed = sha256("${b.index}|${b.action}|${b.actor}|${b.prevHash}")
            if (b.hash != recomputed) return false
            expectedPrev = b.hash
        }
        return true
    }

    fun snapshot(): List<AuditBlock> = chain.toList()
}

/**
 * MS3-20: Executive Portfolio Health Scorecard Across All Projects.
 */
object PortfolioHealthScorecardEngine {
    data class PortfolioScorecard(
        val projectCount: Int,
        val totalTasks: Int,
        val acceptedTasks: Int,
        val failedTasks: Int,
        val totalSpendUsd: Double,
        val grade: String,
        val markdown: String,
    )

    fun evaluate(projects: List<ProjectAutonomousState>): PortfolioScorecard {
        val totalTasks = projects.sumOf { it.tasks.size }
        val accepted = projects.sumOf { p -> p.tasks.count { it.status == WorkerTaskStatus.ACCEPTED } }
        val failed = projects.sumOf { p -> p.tasks.count { it.status == WorkerTaskStatus.FAILED } }
        val spend = projects.sumOf { it.totalCostUsd() }
        val ratio = if (totalTasks == 0) 1.0 else accepted.toDouble() / totalTasks.toDouble()
        val grade = when {
            failed == 0 && ratio >= 0.9 -> "A+"
            ratio >= 0.75 && failed <= 1 -> "A"
            ratio >= 0.5 -> "B"
            ratio >= 0.25 -> "C"
            else -> "D"
        }
        val md = buildString {
            appendLine("## Executive Portfolio Health Scorecard")
            appendLine("- **Projects:** ${projects.size} | **Grade:** $grade")
            appendLine("- **Tasks:** $accepted / $totalTasks accepted ($failed failed)")
            appendLine("- **Total Spend:** \$${String.format(Locale.US, "%.4f", spend)}")
        }.trim()
        return PortfolioScorecard(projects.size, totalTasks, accepted, failed, spend, grade, md)
    }
}
