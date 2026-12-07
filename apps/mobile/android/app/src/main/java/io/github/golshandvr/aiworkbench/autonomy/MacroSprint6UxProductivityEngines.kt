package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 6 — GROUP D: UX, Productivity & Team Insights
// MS6-16: Smart Task Priority Auto-Ranker
// MS6-17: Workspace Quick-Stats Dashboard Aggregator
// MS6-18: Bilingual (EN/FA) Technical Glossary & Term Normalizer
// MS6-19: Interactive Checklist & Runbook Progress Tracker
// MS6-20: Autonomous Session Export-to-HTML Executive Report
// ============================================================================

/**
 * MS6-16: Smart Task Priority Auto-Ranker.
 */
object TaskPriorityRankerEngine {
    data class RankedTask(val taskId: String, val compositeScore: Int, val reason: String)

    fun rank(tasks: List<AutonomousTask>): List<RankedTask> {
        val fanOut = HashMap<String, Int>()
        tasks.forEach { t -> t.dependsOn.forEach { dep -> fanOut[dep] = (fanOut[dep] ?: 0) + 1 } }
        return tasks.map { t ->
            val unblocks = fanOut[t.id] ?: 0
            val score = t.priority + (unblocks * 20) + (if (t.status == WorkerTaskStatus.FAILED) 15 else 0)
            RankedTask(t.id, score, "base=${t.priority}, unblocks=$unblocks, status=${t.status.wire}")
        }.sortedByDescending { it.compositeScore }
    }
}

/**
 * MS6-17: Workspace Quick-Stats Dashboard Aggregator.
 */
object WorkspaceQuickStatsEngine {
    data class QuickStats(
        val projectId: String,
        val tasksTotal: Int,
        val tasksAccepted: Int,
        val commitsCount: Int,
        val eventsCount: Int,
        val totalSpendUsd: Double,
        val summaryLine: String,
    )

    fun summarize(state: ProjectAutonomousState): QuickStats {
        val acc = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val spend = state.totalCostUsd()
        val line = "${state.projectId}: $acc/${state.tasks.size} tasks · ${state.commits.size} commits · \$${String.format(Locale.US, "%.4f", spend)}"
        return QuickStats(state.projectId, state.tasks.size, acc, state.commits.size, state.events.size, spend, line)
    }
}

/**
 * MS6-18: Bilingual (EN/FA) Technical Glossary & Term Normalizer.
 */
object BilingualGlossaryEngine {
    private val GLOSSARY = mapOf(
        "commit" to "ثبت تغییر (Commit)",
        "push" to "انتشار روی مخزن (Push)",
        "sandbox" to "محیط ایزوله سندباکس (Sandbox)",
        "rollback" to "بازگشت به نسخه سالم (Rollback)",
        "supervisor" to "ناظر اجرایی (Supervisor)",
        "latency" to "تأخیر پاسخ (Latency)",
    )

    fun translateTerm(englishTerm: String): String =
        GLOSSARY[englishTerm.trim().lowercase(Locale.US)] ?: englishTerm.trim()

    fun allTerms(): Map<String, String> = GLOSSARY
}

/**
 * MS6-19: Interactive Checklist & Runbook Progress Tracker.
 */
object RunbookChecklistTracker {
    data class ChecklistProgress(
        val totalItems: Int,
        val completedItems: Int,
        val percentComplete: Double,
        val nextUncheckedItem: String?,
    )

    private val CHECKED_RE = Regex("""^\s*-\s*\[[xX]]\s+(.+)$""")
    private val UNCHECKED_RE = Regex("""^\s*-\s*\[\s]\s+(.+)$""")

    fun parse(markdown: String): ChecklistProgress {
        var done = 0
        var todo = 0
        var nextItem: String? = null
        markdown.lines().forEach { line ->
            if (CHECKED_RE.matches(line)) {
                done++
            } else {
                UNCHECKED_RE.find(line)?.let { m ->
                    todo++
                    if (nextItem == null) nextItem = m.groupValues[1].trim()
                }
            }
        }
        val total = done + todo
        val pct = if (total == 0) 100.0 else (done.toDouble() / total.toDouble()) * 100.0
        return ChecklistProgress(total, done, pct, nextItem)
    }
}

/**
 * MS6-20: Autonomous Session Export-to-HTML Executive Report (XSS-escaped).
 */
object SessionHtmlReportExporter {
    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    fun exportHtml(state: ProjectAutonomousState): String {
        val stats = WorkspaceQuickStatsEngine.summarize(state)
        return buildString {
            appendLine("<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><title>${escapeHtml(state.projectId)} Report</title></head><body>")
            appendLine("<h1>AI Workbench Report — ${escapeHtml(state.projectId)}</h1>")
            appendLine("<p>${escapeHtml(stats.summaryLine)}</p>")
            appendLine("<ul>")
            state.tasks.forEach { t ->
                appendLine("<li><strong>${escapeHtml(t.title)}</strong> [${escapeHtml(t.status.wire)}]</li>")
            }
            appendLine("</ul></body></html>")
        }.trim()
    }
}
