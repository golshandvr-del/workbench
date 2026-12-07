package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

/**
 * Macro-Sprint 15 — Interactive Transparency & Developer Productivity Engines (MS15-16 .. MS15-20)
 */

// MS15-16: One-Tap Failure Root-Cause Explainer
data class PlainFailureExplanation(
    val categoryLabel: String,
    val plainCause: String,
    val recommendedAction: String,
)

object FailureRootCauseExplainer {
    fun explain(rawError: String): PlainFailureExplanation {
        val lower = rawError.lowercase(Locale.US)
        return when {
            lower.contains("401") || lower.contains("invalid api key") || lower.contains("no enabled api provider") ->
                PlainFailureExplanation(
                    "API Credentials",
                    "The configured AI provider rejected the request or no active API key is set.",
                    "Open AI Providers & Models settings and verify your API key.",
                )
            lower.contains("429") || lower.contains("rate limit") ->
                PlainFailureExplanation(
                    "Provider Rate Limit",
                    "Your AI provider temporarily throttled requests.",
                    "Wait a few seconds or enable a backup provider for automatic failover.",
                )
            lower.contains(".apk") || lower.contains("gradlew") ->
                PlainFailureExplanation(
                    "On-Device Build Constraint",
                    "Android phones cannot run local Gradle APK compilation directly.",
                    "Supervisor & PM will automatically switch this step to GitHub Actions CI.",
                )
            lower.contains("file not found") || lower.contains("does not exist") ->
                PlainFailureExplanation(
                    "Missing Prerequisite File",
                    "The task referenced a file that has not been created yet in the workspace.",
                    "Supervisor will coordinate with PM to inject the missing prerequisite or fix the path.",
                )
            else ->
                PlainFailureExplanation(
                    "Execution Blocker",
                    rawError.trim().take(180).ifBlank { "Task did not pass quality validation." },
                    "Inspect the Supervisor Self-Heal timeline in Events or let PM auto-replan.",
                )
        }
    }
}

// MS15-17: Interactive Cost-to-Completion Forecaster
data class CostForecast(
    val remainingTasks: Int,
    val estimatedRemainingUsd: Double,
    val projectedTotalUsd: Double,
    val exceedsBudget: Boolean,
)

object CostToCompletionForecaster {
    fun forecast(state: ProjectAutonomousState): CostForecast {
        val spent = state.totalCostUsd()
        val acceptedCount = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val remaining = state.tasks.count { !it.status.isTerminal() }
        val avgPerTask = if (acceptedCount > 0 && spent > 0.0) spent / acceptedCount else 0.02
        val estRemaining = remaining * avgPerTask
        val projected = spent + estRemaining
        return CostForecast(
            remainingTasks = remaining,
            estimatedRemainingUsd = estRemaining,
            projectedTotalUsd = projected,
            exceedsBudget = projected > state.autonomyPolicy.maxBudgetUsd,
        )
    }
}

// MS15-18: Bilingual (EN/FA) UI String Parity Verifier
data class BilingualParityReport(
    val ok: Boolean,
    val missingInFa: List<String>,
    val missingInEn: List<String>,
    val placeholderMismatches: List<String>,
)

object BilingualStringParityVerifier {
    private val STRING_TAG_REGEX = Regex("<string\\s+name=\"([^\"]+)\"[^>]*>(.*?)</string>", setOf(RegexOption.DOT_MATCHES_ALL))
    private val PLACEHOLDER_REGEX = Regex("%(?:\\d+\\$)?[sdfox]")

    fun verify(enXml: String, faXml: String): BilingualParityReport {
        val enMap = STRING_TAG_REGEX.findAll(enXml).associate { it.groupValues[1] to it.groupValues[2] }
        val faMap = STRING_TAG_REGEX.findAll(faXml).associate { it.groupValues[1] to it.groupValues[2] }
        val missingFa = (enMap.keys - faMap.keys).sorted()
        val missingEn = (faMap.keys - enMap.keys).sorted()
        val mismatches = ArrayList<String>()
        for (key in (enMap.keys intersect faMap.keys).sorted()) {
            val enPh = PLACEHOLDER_REGEX.findAll(enMap.getValue(key)).map { it.value }.sorted().toList()
            val faPh = PLACEHOLDER_REGEX.findAll(faMap.getValue(key)).map { it.value }.sorted().toList()
            if (enPh != faPh) mismatches.add(key)
        }
        return BilingualParityReport(missingFa.isEmpty() && missingEn.isEmpty() && mismatches.isEmpty(), missingFa, missingEn, mismatches)
    }
}

// MS15-19: Smart Prompt-Refinement Coach
data class PromptRefinementAdvice(
    val clarityScore: Int,
    val suggestedQuestions: List<String>,
)

object SmartPromptRefinementCoach {
    fun evaluatePrompt(userRequest: String): PromptRefinementAdvice {
        val lower = userRequest.lowercase(Locale.US)
        val questions = ArrayList<String>()
        var score = 100
        if (lower.length < 30) {
            score -= 30
            questions.add("What are the 2-3 core screens or user actions you need in the first version?")
        }
        if (!lower.contains("offline") && !lower.contains("api") && !lower.contains("database") && !lower.contains("local") && !lower.contains("cloud")) {
            score -= 20
            questions.add("Should data be stored locally offline on the device or synced with a backend API?")
        }
        if (!lower.contains("android") && !lower.contains("web") && !lower.contains("python") && !lower.contains("kotlin") && !lower.contains("cli")) {
            score -= 20
            questions.add("Which target platform or language do you prefer (e.g., Android Kotlin, Web, Python CLI)?")
        }
        return PromptRefinementAdvice(score.coerceIn(10, 100), questions.take(3))
    }
}

// MS15-20: Autonomous Health Score & Readiness Card Builder
data class ProjectHealthCard(
    val score: Int,
    val grade: String,
    val summary: String,
)

object AutonomousHealthCardBuilder {
    fun build(
        state: ProjectAutonomousState,
        secretHits: Int = 0,
        coveragePercent: Int = 80,
    ): ProjectHealthCard {
        val total = state.tasks.size.coerceAtLeast(1)
        val accepted = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val failed = state.tasks.count { it.status == WorkerTaskStatus.FAILED }
        val acceptanceScore = ((accepted * 50) / total).coerceIn(0, 50)
        val failurePenalty = (failed * 10).coerceAtMost(25)
        val secretPenalty = (secretHits * 20).coerceAtMost(30)
        val coverageScore = (coveragePercent * 30 / 100).coerceIn(0, 30)
        val bonus = if (state.spec.approved) 20 else 5
        val score = (acceptanceScore + coverageScore + bonus - failurePenalty - secretPenalty).coerceIn(0, 100)
        val grade = when {
            score >= 85 -> "A"
            score >= 70 -> "B"
            score >= 55 -> "C"
            else -> "D"
        }
        return ProjectHealthCard(
            score = score,
            grade = grade,
            summary = "Health $score/100 (Grade $grade) · $accepted/$total accepted · $failed failed · $secretHits secret alert(s)",
        )
    }
}
