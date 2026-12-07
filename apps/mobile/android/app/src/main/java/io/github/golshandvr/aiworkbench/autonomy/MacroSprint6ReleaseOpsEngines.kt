package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 6 — GROUP C: Release Engineering & Operations
// MS6-11: Version Consistency Checker Across Build & Manifests
// MS6-12: Release Notes Audience Formatter (User vs. Developer)
// MS6-13: Artifact Size Trend & Regression Guard
// MS6-14: Rollback Runbook Auto-Generator
// MS6-15: Environment Parity Diff Checker (Dev vs. Prod Config)
// ============================================================================

/**
 * MS6-11: Version Consistency Checker Across Build & Manifests.
 */
object VersionConsistencyChecker {
    data class ConsistencyReport(val consistent: Boolean, val versionsBySource: Map<String, String>, val mismatchDetail: String)

    fun check(versionsBySource: Map<String, String>): ConsistencyReport {
        val unique = versionsBySource.values.map { it.trim().removePrefix("v") }.filter { it.isNotEmpty() }.distinct()
        val ok = unique.size <= 1
        val detail = if (ok) {
            "All ${versionsBySource.size} source(s) agree on version ${unique.firstOrNull() ?: "none"}."
        } else {
            "Version mismatch detected across sources: ${versionsBySource.entries.joinToString(", ") { "${it.key}=${it.value}" }}"
        }
        return ConsistencyReport(ok, versionsBySource, detail)
    }
}

/**
 * MS6-12: Release Notes Audience Formatter (User vs. Developer).
 */
object ReleaseNotesFormatterEngine {
    enum class Audience { END_USER, DEVELOPER }

    fun format(version: String, commits: List<GitCommitRecord>, audience: Audience): String = buildString {
        if (audience == Audience.END_USER) {
            appendLine("## What's New in v$version")
            val highlights = commits.filter { it.message.startsWith("feat", true) || it.message.startsWith("fix", true) }
            if (highlights.isEmpty()) appendLine("- Stability and performance improvements.")
            highlights.forEach { c ->
                val clean = c.message.substringAfter(":").trim().replaceFirstChar { it.uppercase(Locale.US) }
                appendLine("- $clean")
            }
        } else {
            appendLine("## Engineering Release Notes — v$version")
            commits.forEach { c ->
                appendLine("- `${c.sha.take(7)}` ${c.message} (files: ${c.files.size})")
            }
        }
    }.trim()
}

/**
 * MS6-13: Artifact Size Trend & Regression Guard.
 */
object ArtifactSizeRegressionGuard {
    data class SizeDelta(val deltaBytes: Long, val changePercent: Double, val regressed: Boolean, val summary: String)

    fun evaluate(previousBytes: Long, currentBytes: Long, maxGrowthPercent: Double = 5.0): SizeDelta {
        val delta = currentBytes - previousBytes
        val pct = if (previousBytes <= 0L) 0.0 else (delta.toDouble() / previousBytes.toDouble()) * 100.0
        val regressed = pct > maxGrowthPercent
        val summary = "Artifact size delta: ${delta / 1024} KB (${String.format(Locale.US, "%+.2f", pct)}%) — ${if (regressed) "REGRESSION" else "OK"}"
        return SizeDelta(delta, pct, regressed, summary)
    }
}

/**
 * MS6-14: Rollback Runbook Auto-Generator.
 */
object RollbackRunbookGenerator {
    fun generate(projectName: String, lastKnownGoodTag: String, stack: String): String = buildString {
        appendLine("# Emergency Rollback Runbook — $projectName")
        appendLine("- **Last Known Good Release:** `$lastKnownGoodTag`")
        appendLine("- **Stack:** $stack")
        appendLine()
        appendLine("## Steps")
        appendLine("1. Halt ongoing autonomous deployments and pause active release workflows.")
        appendLine("2. Verify `$lastKnownGoodTag` artifact checksum (`SHA256SUMS`).")
        appendLine("3. Restore `$lastKnownGoodTag` release binary or revert the offending commit cleanly.")
        appendLine("4. Run post-rollback smoke tests and generate an Incident Post-Mortem.")
    }.trim()
}

/**
 * MS6-15: Environment Parity Diff Checker (Dev vs. Prod Config).
 */
object EnvParityDiffEngine {
    data class ParityDiff(val onlyInDev: List<String>, val onlyInProd: List<String>, val inParity: Boolean)

    fun compareKeys(devKeys: Set<String>, prodKeys: Set<String>): ParityDiff {
        val onlyDev = (devKeys - prodKeys).sorted()
        val onlyProd = (prodKeys - devKeys).sorted()
        return ParityDiff(onlyDev, onlyProd, onlyDev.isEmpty() && onlyProd.isEmpty())
    }
}
