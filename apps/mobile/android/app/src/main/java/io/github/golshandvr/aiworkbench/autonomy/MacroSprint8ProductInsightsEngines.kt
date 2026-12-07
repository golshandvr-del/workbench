package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 8 — GROUP D: Product Insights, Automation & Developer UX
// MS8-16: Autonomous ROI & Developer-Hours-Saved Estimator
// MS8-17: Smart Issue-Label Auto-Tagger
// MS8-18: Changelog Diff-to-Migration Guide Helper
// MS8-19: Workspace Dependency Graph Cycle Visualizer (Mermaid)
// MS8-20: Interactive Audit Summary JSON-to-CSV Exporter
// ============================================================================

/**
 * MS8-16: Autonomous ROI & Developer-Hours-Saved Estimator.
 */
object RoiTimeSavedEstimatorEngine {
    data class RoiReport(
        val estimatedHoursSaved: Double,
        val totalApiSpendUsd: Double,
        val netValueUsd: Double,
        val markdown: String,
    )

    fun estimate(state: ProjectAutonomousState, hourlyEngineerRateUsd: Double = 65.0): RoiReport {
        val accepted = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val heals = state.events.count { it.type == "recovery" || it.message.contains("heal", ignoreCase = true) }
        val hoursSaved = (accepted * 0.75) + (heals * 0.25)
        val spend = state.totalCostUsd()
        val net = (hoursSaved * hourlyEngineerRateUsd) - spend
        val md = buildString {
            appendLine("## Autonomous Engineering ROI")
            appendLine("- **Est. Developer Time Saved:** ${String.format(Locale.US, "%.2f", hoursSaved)} hr(s) ($accepted accepted tasks, $heals heals)")
            appendLine("- **API Spend:** \$${String.format(Locale.US, "%.4f", spend)} | **Est. Net Value:** \$${String.format(Locale.US, "%.2f", net)}")
        }.trim()
        return RoiReport(hoursSaved, spend, net, md)
    }
}

/**
 * MS8-17: Smart Issue-Label Auto-Tagger.
 */
object IssueAutoTaggerEngine {
    fun suggestLabels(title: String, body: String): Set<String> {
        val hay = "$title $body".lowercase(Locale.US)
        val labels = linkedSetOf<String>()
        if (hay.contains("crash") || hay.contains("bug") || hay.contains("error") || hay.contains("exception")) labels.add("bug")
        if (hay.contains("security") || hay.contains("token") || hay.contains("cve") || hay.contains("auth")) labels.add("security")
        if (hay.contains("ui") || hay.contains("layout") || hay.contains("rtl") || hay.contains("button")) labels.add("ui")
        if (hay.contains("slow") || hay.contains("latency") || hay.contains("memory") || hay.contains("oom")) labels.add("performance")
        if (hay.contains("doc") || hay.contains("readme") || hay.contains("guide")) labels.add("docs")
        if (hay.contains("workflow") || hay.contains("gradle") || hay.contains("ci")) labels.add("ci")
        if (labels.isEmpty()) labels.add("enhancement")
        return labels
    }
}

/**
 * MS8-18: Changelog Diff-to-Migration Guide Helper.
 */
object MigrationGuideGeneratorEngine {
    fun generate(fromVersion: String, toVersion: String, removedSignatures: List<String>): String = buildString {
        appendLine("# Migration Guide: v$fromVersion -> v$toVersion")
        if (removedSignatures.isEmpty()) {
            appendLine("- Drop-in upgrade: no breaking public API signatures detected.")
        } else {
            appendLine("## Breaking API Changes (${removedSignatures.size})")
            removedSignatures.forEach { sig ->
                appendLine("- Replace removed/altered signature: `$sig`")
            }
        }
    }.trim()
}

/**
 * MS8-19: Workspace Dependency Graph Cycle Visualizer (Mermaid).
 */
object DependencyCycleMermaidEngine {
    fun renderCycle(cycleNodes: List<String>): String = buildString {
        appendLine("graph LR")
        if (cycleNodes.size < 2) {
            appendLine("  clean[\"No Dependency Cycles\"]")
        } else {
            for (i in cycleNodes.indices) {
                val cur = cycleNodes[i]
                val next = cycleNodes[(i + 1) % cycleNodes.size]
                appendLine("  ${cur.replace(Regex("[^A-Za-z0-9_]"), "_")}[\"$cur\"] --> ${next.replace(Regex("[^A-Za-z0-9_]"), "_")}[\"$next\"]")
            }
        }
    }.trim()
}

/**
 * MS8-20: Interactive Audit Summary JSON-to-CSV Exporter (RFC 4180 escaped).
 */
object AuditCsvExporterEngine {
    private fun csvCell(v: String): String {
        val needsQuote = v.contains(',') || v.contains('"') || v.contains('\n') || v.contains('\r')
        return if (needsQuote) "\"${v.replace("\"", "\"\"")}\"" else v
    }

    fun exportRows(headers: List<String>, rows: List<List<String>>): String = buildString {
        appendLine(headers.joinToString(",") { csvCell(it) })
        rows.forEach { r -> appendLine(r.joinToString(",") { csvCell(it) }) }
    }.trim()
}
