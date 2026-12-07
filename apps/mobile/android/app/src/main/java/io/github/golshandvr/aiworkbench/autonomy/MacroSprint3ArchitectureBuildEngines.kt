package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 3 — GROUP B: Architecture, Build Optimization & Code Generation
// MS3-06: Circular Dependency & Layer Violation Enforcer
// MS3-07: Build Time & Task Bottleneck Profiler
// MS3-08: Smart Feature-Flag Lifecycle Auditor
// MS3-09: Automated Benchmark Regression Tracker
// MS3-10: Multi-Stack Project Scaffold & Template Composer
// ============================================================================

/**
 * MS3-06: Circular Dependency & Layer Violation Enforcer.
 */
object LayerBoundaryEnforcerEngine {
    data class LayerRule(val sourcePackageContains: String, val forbiddenImportContains: String, val rationale: String)

    data class LayerViolation(val file: String, val lineNumber: Int, val offendingImport: String, val rationale: String)

    data class LayerAuditReport(val filesChecked: Int, val violations: List<LayerViolation>, val compliant: Boolean) {
        fun toMarkdown(): String = buildString {
            appendLine("## Architecture Layer Boundary Audit")
            appendLine("- **Files Checked:** $filesChecked | **Compliant:** ${if (compliant) "YES" else "NO (${violations.size} violation(s))"}")
            violations.take(10).forEach { v ->
                appendLine("- `${v.file}:${v.lineNumber}` imports `${v.offendingImport}` — ${v.rationale}")
            }
        }
    }

    val DEFAULT_ANDROID_RULES = listOf(
        LayerRule(".core", "android.app.Activity", "Core layer must stay pure JVM and not depend on Android Activity."),
        LayerRule(".autonomy", "android.widget.", "Autonomy engines must remain decoupled from Android UI widgets."),
    )

    fun enforce(workspaceDir: File, rules: List<LayerRule> = DEFAULT_ANDROID_RULES): LayerAuditReport {
        val files = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .toList()
        val violations = mutableListOf<LayerViolation>()
        for (f in files) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
            val pkgLine = lines.firstOrNull { it.trimStart().startsWith("package ") }.orEmpty()
            for (rule in rules) {
                if (pkgLine.contains(rule.sourcePackageContains)) {
                    lines.forEachIndexed { idx, line ->
                        val t = line.trim()
                        if (t.startsWith("import ") && t.contains(rule.forbiddenImportContains)) {
                            violations.add(LayerViolation(rel, idx + 1, t.removePrefix("import ").trim(), rule.rationale))
                        }
                    }
                }
            }
        }
        return LayerAuditReport(files.size, violations, violations.isEmpty())
    }
}

/**
 * MS3-07: Build Time & Task Bottleneck Profiler.
 */
object BuildBottleneckProfilerEngine {
    data class TaskTiming(val taskName: String, val durationSeconds: Double)

    data class BuildProfileReport(
        val totalRecordedSeconds: Double,
        val slowestTasks: List<TaskTiming>,
        val recommendations: List<String>,
    )

    private val GRADLE_LINE_RE = Regex("""(:[A-Za-z0-9:_-]+)\s+(?:took\s+)?(\d+(?:\.\d+)?)s""")

    fun profileLog(buildLog: String): BuildProfileReport {
        val timings = GRADLE_LINE_RE.findAll(buildLog).mapNotNull { m ->
            val sec = m.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
            TaskTiming(m.groupValues[1], sec)
        }.sortedByDescending { it.durationSeconds }.toList()
        val total = timings.sumOf { it.durationSeconds }
        val recs = mutableListOf<String>()
        if (timings.any { it.taskName.contains("lint", true) && it.durationSeconds > 20.0 }) {
            recs.add("Enable Gradle configuration cache and incremental Lint analysis.")
        }
        if (timings.any { it.taskName.contains("compile", true) && it.durationSeconds > 15.0 }) {
            recs.add("Increase org.gradle.jvmargs Metaspace (e.g. -XX:MaxMetaspaceSize=768m) to avoid daemon restarts.")
        }
        return BuildProfileReport(total, timings.take(10), recs)
    }
}

/**
 * MS3-08: Smart Feature-Flag Lifecycle Auditor.
 */
object FeatureFlagAuditorEngine {
    data class FlagAuditReport(
        val flagUsageCounts: Map<String, Int>,
        val singleUseOrOrphanFlags: List<String>,
    )

    private val FLAG_RE = Regex("""\b(?:FEATURE|FF)_[A-Z0-9_]{3,}\b""")

    fun audit(workspaceDir: File): FlagAuditReport {
        val counts = linkedMapOf<String, Int>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "ts", "js") && !it.path.contains(".git") }
            .forEach { f ->
                val text = runCatching { f.readText() }.getOrDefault("")
                FLAG_RE.findAll(text).forEach { m ->
                    val k = m.value
                    counts[k] = (counts[k] ?: 0) + 1
                }
            }
        val orphans = counts.filterValues { it <= 1 }.keys.sorted()
        return FlagAuditReport(counts, orphans)
    }
}

/**
 * MS3-09: Automated Benchmark Regression Tracker.
 */
object BenchmarkRegressionTracker {
    data class MetricDelta(
        val metricName: String,
        val baseline: Double,
        val candidate: Double,
        val changePercent: Double,
        val regressed: Boolean,
    )

    fun compare(baseline: Map<String, Double>, candidate: Map<String, Double>, maxRegressionPercent: Double = 10.0): List<MetricDelta> {
        val out = mutableListOf<MetricDelta>()
        for ((name, baseVal) in baseline) {
            val candVal = candidate[name] ?: continue
            val pct = if (baseVal == 0.0) 0.0 else ((candVal - baseVal) / baseVal) * 100.0
            out.add(MetricDelta(name, baseVal, candVal, pct, pct > maxRegressionPercent))
        }
        return out.sortedByDescending { it.changePercent }
    }
}

/**
 * MS3-10: Multi-Stack Project Scaffold & Template Composer.
 */
object ProjectScaffoldComposerEngine {
    data class ScaffoldBlueprint(
        val stack: String,
        val files: Map<String, String>,
    )

    fun compose(stack: String, projectName: String): ScaffoldBlueprint {
        val norm = stack.trim().lowercase(Locale.US)
        val files = linkedMapOf<String, String>()
        files["README.md"] = "# $projectName\n\nGenerated scaffold for stack `$norm`.\n"
        files[".gitignore"] = "build/\n__pycache__/\nnode_modules/\n.env\n"
        when {
            norm.contains("python") -> {
                files["requirements.txt"] = "fastapi==0.115.0\nuvicorn==0.30.6\npytest==8.3.3\n"
                files["src/app.py"] = "def health():\n    return {'status': 'ok', 'app': '$projectName'}\n"
            }
            norm.contains("node") || norm.contains("web") || norm.contains("ts") || norm.contains("typescript") || norm.contains("javascript") -> {
                files["package.json"] = "{\n  \"name\": \"${projectName.lowercase(Locale.US)}\",\n  \"version\": \"1.0.0\"\n}\n"
                files["src/index.ts"] = "export function main(): string { return '$projectName ready'; }\n"
            }
            else -> {
                files["src/Main.kt"] = "fun main() { println(\"$projectName ready\") }\n"
            }
        }
        return ScaffoldBlueprint(norm, files)
    }
}
