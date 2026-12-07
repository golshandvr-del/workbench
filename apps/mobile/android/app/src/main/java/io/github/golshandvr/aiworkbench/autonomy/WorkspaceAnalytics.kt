package io.github.golshandvr.aiworkbench.autonomy

/**
 * Cross-Project Mission Control & Global Analytics Engine (v5.6.0).
 *
 * Aggregates real persisted state across all local projects to provide:
 * - Global portfolio KPIs (projects, tasks done/total, tokens, cost, commits, supervisor heals)
 * - Unified chronological activity feed filterable by All / Errors / Supervisor / Commits
 */
enum class GlobalActivityFilter(val label: String) {
    ALL("All"),
    ERRORS("Errors"),
    SUPERVISOR("Supervisor"),
    COMMITS("Commits"),
}

data class GlobalActivityItem(
    val projectId: String,
    val timestamp: String,
    val category: String, // error | supervisor | commit | event
    val summary: String,
)

data class GlobalPortfolioSummary(
    val projectCount: Int,
    val totalTasks: Int,
    val acceptedTasks: Int,
    val failedTasks: Int,
    val totalTokens: Long,
    val totalCostUsd: Double,
    val totalCommits: Int,
    val supervisorInterventions: Int,
    val feed: List<GlobalActivityItem>,
) {
    fun filteredFeed(filter: GlobalActivityFilter): List<GlobalActivityItem> = when (filter) {
        GlobalActivityFilter.ALL -> feed
        GlobalActivityFilter.ERRORS -> feed.filter { it.category == "error" }
        GlobalActivityFilter.SUPERVISOR -> feed.filter { it.category == "supervisor" }
        GlobalActivityFilter.COMMITS -> feed.filter { it.category == "commit" }
    }
}

object WorkspaceAnalyticsEngine {
    fun summarize(projects: List<ProjectAutonomousState>, maxFeedItems: Int = 80): GlobalPortfolioSummary {
        var totalTasks = 0
        var acceptedTasks = 0
        var failedTasks = 0
        var totalTokens = 0L
        var totalCost = 0.0
        var totalCommits = 0
        var supervisorHeals = 0
        val feed = ArrayList<GlobalActivityItem>()

        for (st in projects) {
            totalTasks += st.tasks.size
            acceptedTasks += st.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
            failedTasks += st.tasks.count { it.status == WorkerTaskStatus.FAILED }
            totalTokens += st.usage.sumOf { it.inputTokens.toLong() + it.outputTokens.toLong() }
            totalCost += st.totalCostUsd()
            totalCommits += st.commits.size

            for (ev in st.events.takeLast(40)) {
                val cat = when {
                    ev.type == "supervisor" -> {
                        supervisorHeals++
                        "supervisor"
                    }
                    ev.type in setOf("error", "test_failed", "blocked") -> "error"
                    else -> "event"
                }
                feed.add(
                    GlobalActivityItem(
                        projectId = st.projectId,
                        timestamp = ev.timestamp,
                        category = cat,
                        summary = "[${ev.type}] ${ev.message.take(140)}",
                    ),
                )
            }
            for (c in st.commits.takeLast(15)) {
                feed.add(
                    GlobalActivityItem(
                        projectId = st.projectId,
                        timestamp = c.timestamp,
                        category = "commit",
                        summary = "Commit ${c.sha.take(8)} [${c.branch}] ${c.message.take(100)} (${c.files.size} files)",
                    ),
                )
            }
        }

        val sortedFeed = feed.sortedByDescending { it.timestamp }.take(maxFeedItems)
        return GlobalPortfolioSummary(
            projectCount = projects.size,
            totalTasks = totalTasks,
            acceptedTasks = acceptedTasks,
            failedTasks = failedTasks,
            totalTokens = totalTokens,
            totalCostUsd = totalCost,
            totalCommits = totalCommits,
            supervisorInterventions = supervisorHeals,
            feed = sortedFeed,
        )
    }
}
