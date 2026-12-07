package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 9 — GROUP B: Build, CI & Dependency Analytics
// MS9-06: Gradle Properties & JVM Memory Tuning Auditor
// MS9-07: CI Flake-Rate & Pass-Rate Trend Tracker
// MS9-08: Monorepo Path-Filter CI Trigger Optimizer
// MS9-09: Test Suite Execution Time Budgeter
// MS9-10: Git Branch Hygiene & Stale Branch Detector
// ============================================================================

/**
 * MS9-06: Gradle Properties & JVM Memory Tuning Auditor.
 */
object GradleMemoryConfigAuditor {
    data class GradleTuningReport(val issues: List<String>, val optimal: Boolean) {
        fun toMarkdown(): String = buildString {
            appendLine("## Gradle Memory & Cache Audit")
            appendLine("- **Status:** ${if (optimal) "OPTIMAL" else "TUNING RECOMMENDED (${issues.size})"}")
            issues.forEach { appendLine("- $it") }
        }
    }

    fun audit(gradlePropsFile: File): GradleTuningReport {
        if (!gradlePropsFile.isFile) return GradleTuningReport(listOf("gradle.properties not found."), false)
        val text = runCatching { gradlePropsFile.readText() }.getOrDefault("")
        val issues = mutableListOf<String>()
        Regex("""-Xmx(\d+)([mMgG])""").find(text)?.let { m ->
            val v = m.groupValues[1].toIntOrNull() ?: 0
            val mb = if (m.groupValues[2].equals("g", true)) v * 1024 else v
            if (mb < 1024) issues.add("JVM heap (-Xmx) is below 1024MB (${mb}MB).")
        } ?: issues.add("No explicit -Xmx heap setting in org.gradle.jvmargs.")
        Regex("""-XX:MaxMetaspaceSize=(\d+)([mMgG])""").find(text)?.let { m ->
            val v = m.groupValues[1].toIntOrNull() ?: 0
            val mb = if (m.groupValues[2].equals("g", true)) v * 1024 else v
            if (mb < 512) issues.add("JVM Metaspace (${mb}MB) is below recommended 512MB.")
        }
        if (!text.contains("org.gradle.caching=true")) issues.add("Enable org.gradle.caching=true for faster incremental builds.")
        return GradleTuningReport(issues, issues.isEmpty())
    }
}

/**
 * MS9-07: CI Flake-Rate & Pass-Rate Trend Tracker.
 */
object CiFlakeRateTrackerEngine {
    data class CiTrend(val totalRuns: Int, val passRatePercent: Double, val flipCount: Int, val flaky: Boolean)

    fun analyze(outcomesChronological: List<Boolean>): CiTrend {
        if (outcomesChronological.isEmpty()) return CiTrend(0, 100.0, 0, false)
        val passed = outcomesChronological.count { it }
        var flips = 0
        for (i in 1 until outcomesChronological.size) {
            if (outcomesChronological[i] != outcomesChronological[i - 1]) flips++
        }
        val passPct = (passed.toDouble() / outcomesChronological.size.toDouble()) * 100.0
        val flaky = outcomesChronological.size >= 4 && flips >= (outcomesChronological.size / 2)
        return CiTrend(outcomesChronological.size, passPct, flips, flaky)
    }
}

/**
 * MS9-08: Monorepo Path-Filter CI Trigger Optimizer.
 */
object CiPathFilterAdvisorEngine {
    fun affectedTargets(changedFiles: List<String>): Set<String> {
        val targets = linkedSetOf<String>()
        for (f in changedFiles) {
            val norm = f.replace('\\', '/')
            when {
                norm.startsWith("apps/mobile/") -> targets.add("mobile-android")
                norm.startsWith("apps/desktop/") -> targets.add("desktop-python")
                norm.startsWith("packages/") || norm.startsWith("tools/") -> {
                    targets.add("contracts")
                    targets.add("mobile-android")
                    targets.add("desktop-python")
                }
                norm.endsWith(".md") -> targets.add("docs-only")
                else -> targets.add("full-ci")
            }
        }
        return targets
    }
}

/**
 * MS9-09: Test Suite Execution Time Budgeter.
 */
object TestTimeBudgeterEngine {
    data class SlowTestAlert(val testName: String, val durationMs: Long)

    fun findSlowTests(durationsMs: Map<String, Long>, slaMs: Long = 1000L): List<SlowTestAlert> =
        durationsMs.entries
            .filter { it.value > slaMs }
            .sortedByDescending { it.value }
            .map { SlowTestAlert(it.key, it.value) }
}

/**
 * MS9-10: Git Branch Hygiene & Stale Branch Detector.
 */
object StaleBranchDetectorEngine {
    data class BranchInfo(val name: String, val lastCommitAgeDays: Int, val merged: Boolean)

    private val PROTECTED = setOf("main", "master", "develop", "release")

    fun findStale(branches: List<BranchInfo>, maxAgeDays: Int = 30): List<BranchInfo> =
        branches.filter { b ->
            b.name.lowercase(Locale.US) !in PROTECTED && (b.merged || b.lastCommitAgeDays > maxAgeDays)
        }
}
