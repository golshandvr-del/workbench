package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 12 — GROUP D: Developer UX, Insights & Export
// MS12-16: Smart File-Extension Icon & Category Mapper
// MS12-17: Compact Table-of-Contents (TOC) Markdown Generator
// MS12-18: Multi-Sprint Test-Growth & Quality Velocity Chart Data
// MS12-19: Interactive Quick-Fix Action Suggester for Audit Findings
// MS12-20: Complete Sandbox-to-Release Readiness Pre-Flight Packager
// ============================================================================

/**
 * MS12-16: Smart File-Extension Icon & Category Mapper.
 */
object FileCategoryMapperEngine {
    fun categoryOf(path: String): String = when (path.substringAfterLast('.', "").lowercase(Locale.US)) {
        "kt", "java" -> "Android / JVM"
        "py" -> "Python"
        "ts", "tsx", "js", "jsx" -> "Web / TypeScript"
        "yml", "yaml" -> "CI / YAML"
        "json", "toml", "properties" -> "Config"
        "md", "txt" -> "Docs"
        "png", "jpg", "jpeg", "webp", "svg" -> "Assets"
        else -> "Other"
    }
}

/**
 * MS12-17: Compact Table-of-Contents (TOC) Markdown Generator.
 */
object MarkdownTocGeneratorEngine {
    fun generateToc(markdown: String): String = buildString {
        markdown.lines().forEach { line ->
            val t = line.trim()
            val (indent, heading) = when {
                t.startsWith("### ") -> "  - " to t.removePrefix("### ").trim()
                t.startsWith("## ") -> "- " to t.removePrefix("## ").trim()
                else -> return@forEach
            }
            val anchor = heading.lowercase(Locale.US)
                .replace(Regex("""[^a-z0-9\s-]"""), "")
                .replace(Regex("""\s+"""), "-")
            appendLine("$indent[$heading](#$anchor)")
        }
    }.trim()
}

/**
 * MS12-18: Multi-Sprint Test-Growth & Quality Velocity Chart Data.
 */
object TestGrowthSeriesEngine {
    data class GrowthSummary(val startTests: Int, val endTests: Int, val netAdded: Int, val growthPercent: Double)

    fun compute(sprintTestCounts: List<Int>): GrowthSummary {
        if (sprintTestCounts.isEmpty()) return GrowthSummary(0, 0, 0, 0.0)
        val first = sprintTestCounts.first()
        val last = sprintTestCounts.last()
        val delta = last - first
        val pct = if (first <= 0) 0.0 else (delta.toDouble() / first.toDouble()) * 100.0
        return GrowthSummary(first, last, delta, pct)
    }
}

/**
 * MS12-19: Interactive Quick-Fix Action Suggester for Audit Findings.
 */
object AuditQuickFixSuggester {
    fun suggestFix(ruleId: String): String = when (ruleId.trim().uppercase(Locale.US)) {
        "UNPINNED_DYNAMIC_VERSION" -> "Replace '+' with an explicit pinned version (e.g. '4.12.0')."
        "MISSING_PERMISSIONS_BLOCK" -> "Add top-level 'permissions: { contents: read }' to the workflow YAML."
        "TAB_INDENTATION" -> "Replace tab characters with 2-space indentation in YAML."
        "ROOT_CONTAINER_USER" -> "Add 'USER nonroot' before ENTRYPOINT/CMD in Dockerfile."
        "INSECURE_REGISTRY_HTTP" -> "Upgrade repository URL from 'http://' to 'https://'."
        else -> "Review finding context and add a targeted regression unit test."
    }
}

/**
 * MS12-20: Complete Sandbox-to-Release Readiness Pre-Flight Packager (read-only generator).
 */
object ReleasePreflightPackager {
    data class PreflightPacket(val readyForApproval: Boolean, val markdown: String)

    fun buildPacket(
        projectName: String,
        targetVersion: String,
        testsPassed: Int,
        lintErrors: Int,
        compilerWarnings: Int,
        ideasImplemented: Int,
    ): PreflightPacket {
        val ready = testsPassed > 0 && lintErrors == 0 && compilerWarnings == 0
        val md = buildString {
            appendLine("# Release Pre-Flight Packet — $projectName v$targetVersion")
            appendLine("- **Status:** ${if (ready) "READY FOR USER APPROVAL" else "HOLD"}")
            appendLine("- **JVM Unit Tests:** $testsPassed Passed")
            appendLine("- **Android Lint Errors:** $lintErrors | **Compiler Warnings:** $compilerWarnings")
            appendLine("- **Cumulative Sandbox Ideas Delivered:** $ideasImplemented")
            appendLine("- **GitHub Write State:** Sandbox-only (awaiting explicit user approval to commit/push).")
        }.trim()
        return PreflightPacket(ready, md)
    }
}
