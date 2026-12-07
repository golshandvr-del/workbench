package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 7 — GROUP D: Team Governance, Planning & Knowledge
// MS7-16: CODEOWNERS File Parser & Reviewer Assigner
// MS7-17: Risk-Weighted Testing Matrix Generator
// MS7-18: Sprint Retrospective Auto-Synthesizer
// MS7-19: SLA Escalation & Response-Time Tracker
// MS7-20: Workspace Health Badge SVG Generator
// ============================================================================

/**
 * MS7-16: CODEOWNERS File Parser & Reviewer Assigner.
 */
object CodeOwnersAssignerEngine {
    data class OwnerRule(val pattern: String, val owners: List<String>)

    fun parseRules(codeOwnersText: String): List<OwnerRule> =
        codeOwnersText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split(Regex("""\s+"""))
                if (parts.size < 2) null else OwnerRule(parts.first(), parts.drop(1))
            }

    fun assignReviewers(rules: List<OwnerRule>, changedPaths: List<String>): Set<String> {
        val reviewers = linkedSetOf<String>()
        for (path in changedPaths) {
            val matched = rules.lastOrNull { rule ->
                val pat = rule.pattern.trimStart('/')
                pat == "*" || path.startsWith(pat.trimEnd('*')) || path.endsWith(pat.trimStart('*'))
            }
            if (matched != null) reviewers.addAll(matched.owners)
        }
        return reviewers
    }
}

/**
 * MS7-17: Risk-Weighted Testing Matrix Generator.
 */
object RiskTestMatrixEngine {
    data class ModuleTestRequirement(val module: String, val riskScore: Int, val requiredTier: String)

    fun buildMatrix(modules: Map<String, Int>): List<ModuleTestRequirement> =
        modules.entries.map { (mod, score) ->
            val tier = when {
                score >= 70 -> "UNIT + INTEGRATION + SECURITY_REVIEW"
                score >= 40 -> "UNIT + INTEGRATION"
                else -> "UNIT_SMOKE"
            }
            ModuleTestRequirement(mod, score, tier)
        }.sortedByDescending { it.riskScore }
}

/**
 * MS7-18: Sprint Retrospective Auto-Synthesizer.
 */
object SprintRetroSynthesizerEngine {
    fun synthesize(state: ProjectAutonomousState): String {
        val accepted = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val failed = state.tasks.count { it.status == WorkerTaskStatus.FAILED }
        val heals = state.events.count { it.type == "recovery" || it.message.contains("heal", ignoreCase = true) }
        return buildString {
            appendLine("## Sprint Retrospective — ${state.projectId}")
            appendLine("### What Went Well")
            appendLine("- Accepted **$accepted** task(s) with **$heals** autonomous Supervisor recovery event(s).")
            appendLine("### What Needs Improvement")
            if (failed == 0) appendLine("- Zero failed tasks remain open.")
            else appendLine("- **$failed** task(s) ended in FAILED state and need root-cause regression tests.")
            appendLine("### Action Items")
            appendLine("1. Feed healed failure signatures into Cross-Project Engineering Memory.")
            appendLine("2. Re-run Release Sign-Off Gatekeeper before next milestone.")
        }.trim()
    }
}

/**
 * MS7-19: SLA Escalation & Response-Time Tracker.
 */
object SlaEscalationTrackerEngine {
    data class EscalationTicket(val id: String, val openedAtMs: Long, val slaMinutes: Long)

    fun findOverdue(tickets: List<EscalationTicket>, nowMs: Long): List<EscalationTicket> =
        tickets.filter { (nowMs - it.openedAtMs) > (it.slaMinutes * 60_000L) }
}

/**
 * MS7-20: Workspace Health Badge SVG Generator (XSS-escaped).
 */
object HealthBadgeSvgGenerator {
    private fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun generateSvg(label: String, score: Int): String {
        val clamped = score.coerceIn(0, 100)
        val color = when {
            clamped >= 85 -> "#2ea043"
            clamped >= 60 -> "#d29922"
            else -> "#cf222e"
        }
        val safeLabel = esc(label)
        val valueText = "$clamped/100"
        return """<svg xmlns="http://www.w3.org/2000/svg" width="160" height="20" role="img" aria-label="$safeLabel: $valueText"><rect width="90" height="20" fill="#555"/><rect x="90" width="70" height="20" fill="$color"/><text x="45" y="14" fill="#fff" font-size="11" text-anchor="middle">$safeLabel</text><text x="125" y="14" fill="#fff" font-size="11" text-anchor="middle">$valueText</text></svg>"""
    }
}
