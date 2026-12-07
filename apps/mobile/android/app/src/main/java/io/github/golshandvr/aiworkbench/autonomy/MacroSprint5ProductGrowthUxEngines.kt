package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.security.MessageDigest
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 5 — GROUP D: Product Growth, UX Intelligence & Team Operations
// MS5-16: Autonomous Onboarding Readiness Score
// MS5-17: Feature Adoption & Tool Usage Analytics Engine
// MS5-18: Smart Daily Standup & Progress Digest Composer
// MS5-19: Multi-Milestone Release Roadmap Tracker
// MS5-20: Workspace Export Manifest & Checksum Verifier
// ============================================================================

/**
 * MS5-16: Autonomous Onboarding Readiness Score.
 */
object OnboardingReadinessScorer {
    data class ReadinessResult(val score: Int, val presentItems: List<String>, val missingItems: List<String>) {
        fun toMarkdown(): String = buildString {
            appendLine("## Onboarding Readiness Score: $score / 100")
            if (presentItems.isNotEmpty()) appendLine("- **Present:** ${presentItems.joinToString(", ")}")
            if (missingItems.isNotEmpty()) appendLine("- **Missing:** ${missingItems.joinToString(", ")}")
        }
    }

    fun score(workspaceDir: File): ReadinessResult {
        val checks = listOf(
            "README.md" to File(workspaceDir, "README.md").isFile,
            "CONTRIBUTING.md" to File(workspaceDir, "CONTRIBUTING.md").isFile,
            ".env.example" to File(workspaceDir, ".env.example").isFile,
            "CI Workflow" to File(workspaceDir, ".github/workflows").let { it.isDirectory && it.listFiles().orEmpty().isNotEmpty() },
            "LICENSE" to listOf("LICENSE", "LICENSE.md", "LICENSE.txt").any { File(workspaceDir, it).isFile },
        )
        val present = checks.filter { it.second }.map { it.first }
        val missing = checks.filterNot { it.second }.map { it.first }
        val pts = (present.size * 100) / checks.size
        return ReadinessResult(pts, present, missing)
    }
}

/**
 * MS5-17: Feature Adoption & Tool Usage Analytics Engine.
 */
object ToolUsageAnalyticsEngine {
    data class AdoptionSummary(val totalInvocations: Int, val topTools: List<Pair<String, Int>>, val unusedTools: List<String>)

    fun summarize(registeredTools: Set<String>, invocationHistory: List<String>): AdoptionSummary {
        val counts = HashMap<String, Int>()
        invocationHistory.forEach { t -> counts[t] = (counts[t] ?: 0) + 1 }
        val top = counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
        val unused = registeredTools.filter { it !in counts }.sorted()
        return AdoptionSummary(invocationHistory.size, top, unused)
    }
}

/**
 * MS5-18: Smart Daily Standup & Progress Digest Composer.
 */
object DailyStandupComposerEngine {
    fun compose(state: ProjectAutonomousState): String = buildString {
        val done = state.tasks.filter { it.status == WorkerTaskStatus.ACCEPTED }
        val active = state.tasks.filter { it.status == WorkerTaskStatus.RUNNING || it.status == WorkerTaskStatus.QUEUED }
        val blockers = state.tasks.filter { it.status == WorkerTaskStatus.FAILED || it.status == WorkerTaskStatus.PAUSED }
        appendLine("## Daily Standup — ${state.projectId}")
        appendLine("### Completed (${done.size})")
        if (done.isEmpty()) appendLine("- None yet.") else done.take(6).forEach { appendLine("- ${it.title}") }
        appendLine("### Next / In Progress (${active.size})")
        if (active.isEmpty()) appendLine("- Queue clear.") else active.take(6).forEach { appendLine("- ${it.title}") }
        appendLine("### Blockers (${blockers.size})")
        if (blockers.isEmpty()) appendLine("- No blockers.") else blockers.take(6).forEach { appendLine("- ${it.title}: ${it.lastError.ifBlank { "Needs attention" }}") }
    }.trim()
}

/**
 * MS5-19: Multi-Milestone Release Roadmap Tracker.
 */
object MilestoneRoadmapTrackerEngine {
    data class Milestone(val id: String, val title: String, val totalItems: Int, val completedItems: Int) {
        val progressPercent: Double
            get() = if (totalItems <= 0) 100.0 else (completedItems.coerceIn(0, totalItems).toDouble() / totalItems.toDouble()) * 100.0
    }

    data class RoadmapSummary(val totalMilestones: Int, val completedMilestones: Int, val overallPercent: Double)

    fun summarize(milestones: List<Milestone>): RoadmapSummary {
        if (milestones.isEmpty()) return RoadmapSummary(0, 0, 100.0)
        val completed = milestones.count { it.completedItems >= it.totalItems }
        val avg = milestones.map { it.progressPercent }.average()
        return RoadmapSummary(milestones.size, completed, avg)
    }
}

/**
 * MS5-20: Workspace Export Manifest & Checksum Verifier (SHA256SUMS).
 */
object ExportChecksumVerifierEngine {
    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { String.format(Locale.US, "%02x", it) }

    fun generateManifest(workspaceDir: File): Map<String, String> {
        val out = linkedMapOf<String, String>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && !it.path.contains(".git") && !it.path.contains("/build/") }
            .sortedBy { it.path }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                out[rel] = sha256(f.readBytes())
            }
        return out
    }

    fun verifyManifest(workspaceDir: File, expected: Map<String, String>): List<String> {
        val mismatches = mutableListOf<String>()
        for ((rel, expectedHash) in expected) {
            val f = File(workspaceDir, rel)
            if (!f.isFile) {
                mismatches.add("MISSING: $rel")
            } else {
                val actual = sha256(f.readBytes())
                if (actual != expectedHash) mismatches.add("MODIFIED: $rel")
            }
        }
        return mismatches
    }
}
