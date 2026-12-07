package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Cipher

// ============================================================================
// MACRO-SPRINT 10 — GROUP D: Platform Ecosystem, UX & Release Excellence
// MS10-16: Interactive Tool-Discovery Search Engine
// MS10-17: Semantic Version Compatibility Matrix Checker
// MS10-18: Multi-Sprint Velocity & Cumulative Impact Ledger
// MS10-19: Smart Notification Action-Button Mapper
// MS10-20: Offline Self-Test & Health Diagnostics Runner
// ============================================================================

/**
 * MS10-16: Interactive Tool-Discovery Search Engine.
 */
object ToolDiscoverySearchEngine {
    data class ToolEntry(val id: String, val title: String, val category: String, val keywords: List<String>)

    val CATALOG = listOf(
        ToolEntry("tech_debt", "Tech Debt Radar", "Quality", listOf("complexity", "todo", "refactor")),
        ToolEntry("sbom", "CycloneDX SBOM Generator", "Security", listOf("dependencies", "compliance", "audit")),
        ToolEntry("ssrf", "SSRF URL Guard", "Security", listOf("network", "ip", "metadata")),
        ToolEntry("roi", "Autonomous ROI Estimator", "Analytics", listOf("cost", "hours", "savings")),
        ToolEntry("self_test", "Offline Self-Test Runner", "Diagnostics", listOf("health", "crypto", "disk")),
    )

    fun search(query: String, catalog: List<ToolEntry> = CATALOG): List<ToolEntry> {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return catalog
        return catalog.filter { e ->
            e.title.lowercase(Locale.US).contains(q) ||
                e.category.lowercase(Locale.US).contains(q) ||
                e.keywords.any { it.lowercase(Locale.US).contains(q) }
        }
    }
}

/**
 * MS10-17: Semantic Version Compatibility Matrix Checker.
 */
object SemVerCompatCheckerEngine {
    enum class CompatLevel { IDENTICAL, PATCH_SAFE, MINOR_COMPATIBLE, MAJOR_BREAKING, INVALID }

    private fun parse(v: String): Triple<Int, Int, Int>? {
        val parts = v.trim().removePrefix("v").split(".")
        if (parts.size < 3) return null
        val maj = parts[0].toIntOrNull() ?: return null
        val min = parts[1].toIntOrNull() ?: return null
        val pat = parts[2].substringBefore("-").toIntOrNull() ?: return null
        return Triple(maj, min, pat)
    }

    fun compare(fromVersion: String, toVersion: String): CompatLevel {
        val a = parse(fromVersion) ?: return CompatLevel.INVALID
        val b = parse(toVersion) ?: return CompatLevel.INVALID
        return when {
            a == b -> CompatLevel.IDENTICAL
            a.first != b.first -> CompatLevel.MAJOR_BREAKING
            a.second != b.second -> CompatLevel.MINOR_COMPATIBLE
            else -> CompatLevel.PATCH_SAFE
        }
    }
}

/**
 * MS10-18: Multi-Sprint Velocity & Cumulative Impact Ledger.
 */
object CumulativeImpactLedgerEngine {
    data class SprintRecord(val sprintNumber: Int, val bugAudits: Int, val ideasDelivered: Int, val totalJvmTests: Int, val lintErrors: Int)

    fun summarizeMarkdown(records: List<SprintRecord>): String = buildString {
        appendLine("## Cumulative Autonomous Evolution Impact Ledger")
        appendLine("- **Total Sprints:** ${records.size}")
        appendLine("- **Total Bug Audits:** ${records.sumOf { it.bugAudits }}")
        appendLine("- **Total Ideas Delivered:** ${records.sumOf { it.ideasDelivered }}")
        appendLine("- **Latest JVM Test Suite:** ${records.lastOrNull()?.totalJvmTests ?: 0} tests (${records.lastOrNull()?.lintErrors ?: 0} Lint errors)")
    }.trim()
}

/**
 * MS10-19: Smart Notification Action-Button Mapper.
 */
object NotificationActionMapper {
    data class ActionButton(val label: String, val routeTarget: String)

    fun mapCategory(problemCategory: String): ActionButton = when (problemCategory.trim().uppercase(Locale.US)) {
        "RATE_LIMIT" -> ActionButton("Open API Failover", "providers_settings")
        "SECRET_LEAK" -> ActionButton("Open Security Audit", "release_readiness")
        "NEEDS_APPROVAL" -> ActionButton("Review & Approve", "ai_team_approvals")
        "BUILD_FAIL" -> ActionButton("View Diagnostic Log", "diagnostics_log")
        else -> ActionButton("Open Project Workspace", "project_workspace")
    }
}

/**
 * MS10-20: Offline Self-Test & Health Diagnostics Runner.
 */
object OfflineSelfTestRunnerEngine {
    data class SelfTestReport(val checksPassed: Int, val totalChecks: Int, val allHealthy: Boolean, val details: List<String>) {
        fun toMarkdown(): String = buildString {
            appendLine("## Offline Self-Test & Health Diagnostics")
            appendLine("- **Result:** ${if (allHealthy) "ALL HEALTHY" else "ISSUES DETECTED"} ($checksPassed / $totalChecks)")
            details.forEach { appendLine("- $it") }
        }
    }

    fun run(workspaceDir: File): SelfTestReport {
        val checks = listOf(
            "Workspace Readable" to (workspaceDir.exists() && workspaceDir.canRead()),
            "SHA-256 Digest Ready" to runCatching { MessageDigest.getInstance("SHA-256") != null }.getOrDefault(false),
            "AES-GCM Cipher Ready" to runCatching { Cipher.getInstance("AES/GCM/NoPadding") != null }.getOrDefault(false),
            "StrictJson Round-Trip" to runCatching {
                val s = StrictJson.stringify(mapOf("ok" to true))
                s.contains("\"ok\":true") || s.contains("\"ok\": true")
            }.getOrDefault(false),
        )
        val passed = checks.count { it.second }
        val details = checks.map { (name, ok) -> "[${if (ok) "PASS" else "FAIL"}] $name" }
        return SelfTestReport(passed, checks.size, passed == checks.size, details)
    }
}
