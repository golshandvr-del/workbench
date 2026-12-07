package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 1 — GROUP A: Autonomous Intelligence & Execution Control
// MS1-01: Live Dynamic Cost-Aware Model Routing Coordinator
// MS1-02: Live Dual-Model Adversarial Review Gate Coordinator
// MS1-03: Prompt Token Budget & Context Compactor
// MS1-04: Smart Task Auto-Splitter for Oversized Tasks
// MS1-05: Dependency License & Supply-Chain Auditor
// ============================================================================

/**
 * MS1-01: Bridges DynamicCostRouter with live ProjectManagerEngine worker dispatch.
 */
object LiveCostRoutingCoordinator {
    data class DispatchChoice(
        val provider: ProviderConnection,
        val profile: ModelProfile,
        val reason: String,
        val rerouted: Boolean,
    )

    fun selectCandidate(
        config: GlobalAutonomyConfig,
        task: AutonomousTask,
        agentRole: String,
        candidates: List<Pair<ProviderConnection, ModelProfile>>,
        currentProjectCostUsd: Double,
    ): DispatchChoice {
        require(candidates.isNotEmpty()) { "Candidate list must not be empty." }
        val defaultPair = candidates.first()
        if (!config.dynamicCostRouting || candidates.size < 2) {
            return DispatchChoice(defaultPair.first, defaultPair.second, "Default worker route", false)
        }
        val decision = DynamicCostRouter.selectModel(
            config = config,
            task = task,
            agentRole = agentRole,
            currentProjectCostUsd = currentProjectCostUsd,
        )
        val selectedId = decision.selected?.second?.id
        val matched = if (selectedId != null) {
            candidates.firstOrNull { it.second.id == selectedId } ?: decision.selected
        } else {
            defaultPair
        }
        return DispatchChoice(
            provider = matched.first,
            profile = matched.second,
            reason = decision.reason,
            rerouted = matched.second.id != defaultPair.second.id,
        )
    }
}

/**
 * MS1-02: Evaluates whether a task requires an independent dual-model adversarial review
 * via DualModelReviewCoordinator and builds the structured gate outcome.
 */
object LiveAdversarialReviewGate {
    private val HIGH_RISK_KEYWORDS = listOf(
        "auth", "security", "crypto", "keystore", "secret", "token", "payment",
        "sql", "migration", "delete", "permission", "vault", "oauth", "release",
    )

    data class GateOutcome(
        val triggered: Boolean,
        val reviewerProfileId: String?,
        val verdict: String,
        val summary: String,
    )

    fun isHighRiskTask(task: AutonomousTask): Boolean {
        val hay = "${task.title} ${task.description} ${task.requiredFiles.joinToString(" ")}".lowercase(Locale.US)
        return task.priority >= 80 || HIGH_RISK_KEYWORDS.any { hay.contains(it) }
    }

    fun evaluateForTask(
        config: GlobalAutonomyConfig,
        task: AutonomousTask,
        authorModelId: String,
    ): GateOutcome {
        if (!config.adversarialReviewEnabled || !isHighRiskTask(task)) {
            return GateOutcome(false, null, "SKIPPED", "Adversarial review not required for this task.")
        }
        val plan = DualModelReviewCoordinator.buildReviewPlan(
            config = config,
            authorModelId = authorModelId,
            diffs = mapOf(task.id to "${task.title}\n${task.description}"),
        ) ?: return GateOutcome(false, null, "NO_ALTERNATE_MODEL", "No healthy alternate model available for adversarial review.")
        return GateOutcome(
            triggered = true,
            reviewerProfileId = plan.reviewerProfile.id,
            verdict = "ASSIGNED",
            summary = "High-risk task '${task.id}' queued for independent critique by ${plan.reviewerProfile.displayName} (${plan.reviewerProvider.name}).",
        )
    }
}

/**
 * MS1-03: Prompt Token Budget & Context Compactor.
 * Prevents HTTP 413 / context overflow by scoring, prioritizing, and compacting context chunks.
 */
object PromptContextCompactor {
    data class ContextChunk(
        val id: String,
        val label: String,
        val content: String,
        val priority: Int = 5, // 1..10
    )

    data class CompactionResult(
        val compactedText: String,
        val originalEstimatedTokens: Int,
        val finalEstimatedTokens: Int,
        val includedIds: List<String>,
        val droppedIds: List<String>,
        val savedPercent: Double,
    )

    fun estimateTokens(text: String): Int = ((text.length + 3) / 4).coerceAtLeast(0)

    fun compact(chunks: List<ContextChunk>, maxTokens: Int): CompactionResult {
        val safeMax = maxTokens.coerceAtLeast(64)
        val originalTokens = chunks.sumOf { estimateTokens(it.content) }
        val ordered = chunks.sortedWith(compareByDescending<ContextChunk> { it.priority }.thenBy { it.content.length })
        val included = mutableListOf<String>()
        val dropped = mutableListOf<String>()
        val sb = StringBuilder()
        var usedTokens = 0

        for (chunk in ordered) {
            val header = "### ${chunk.label}\n"
            val normalized = chunk.content.lines()
                .map { it.trimEnd() }
                .filterIndexed { idx, line -> line.isNotBlank() || idx == 0 }
                .joinToString("\n")
            val fullBlock = header + normalized + "\n\n"
            val tok = estimateTokens(fullBlock)
            if (usedTokens + tok <= safeMax) {
                sb.append(fullBlock)
                usedTokens += tok
                included.add(chunk.id)
            } else {
                val remainingChars = ((safeMax - usedTokens) * 4) - header.length - 40
                if (remainingChars >= 120 && chunk.priority >= 7) {
                    val trimmed = normalized.take(remainingChars) + "\n...[compacted]"
                    sb.append(header).append(trimmed).append("\n\n")
                    usedTokens += estimateTokens(header + trimmed)
                    included.add(chunk.id)
                } else {
                    dropped.add(chunk.id)
                }
            }
        }
        val finalText = sb.toString().trim()
        val finalTokens = estimateTokens(finalText)
        val saved = if (originalTokens > 0) {
            (((originalTokens - finalTokens).coerceAtLeast(0)).toDouble() / originalTokens.toDouble()) * 100.0
        } else 0.0
        return CompactionResult(
            compactedText = finalText,
            originalEstimatedTokens = originalTokens,
            finalEstimatedTokens = finalTokens,
            includedIds = included,
            droppedIds = dropped,
            savedPercent = saved,
        )
    }
}

/**
 * MS1-04: Smart Task Auto-Splitter for Oversized Tasks.
 * Detects multi-deliverable or multi-layer tasks and splits them into atomic DAG subtasks.
 */
object TaskAutoSplitterEngine {
    data class SplitPlan(
        val shouldSplit: Boolean,
        val reason: String,
        val subtasks: List<AutonomousTask>,
    )

    fun analyzeAndSplit(task: AutonomousTask, maxDeliverablesPerTask: Int = 3): SplitPlan {
        val delivs = task.requiredFiles.distinct()
        if (delivs.size <= maxDeliverablesPerTask && task.description.length < 700) {
            return SplitPlan(false, "Task '${task.id}' is already atomic (${delivs.size} deliverables).", listOf(task))
        }
        val chunks: List<List<String>> = if (delivs.isNotEmpty()) {
            delivs.chunked(maxDeliverablesPerTask.coerceAtLeast(1))
        } else {
            listOf(emptyList(), emptyList())
        }
        val result = mutableListOf<AutonomousTask>()
        var prevId: String? = null
        chunks.forEachIndexed { idx, group ->
            val partNum = idx + 1
            val subId = "${task.id}_p$partNum"
            val deps = if (idx == 0) task.dependsOn else listOfNotNull(prevId)
            result.add(
                task.copy(
                    id = subId,
                    title = "${task.title} (Part $partNum/${chunks.size})",
                    description = "${task.description}\nFocus exclusively on part $partNum deliverables: ${group.joinToString(", ").ifBlank { "stage $partNum" }}.",
                    requiredFiles = group,
                    dependsOn = deps,
                    status = WorkerTaskStatus.QUEUED,
                ),
            )
            prevId = subId
        }
        return SplitPlan(
            shouldSplit = true,
            reason = "Split oversized task '${task.id}' (${delivs.size} deliverables) into ${result.size} sequential DAG subtasks.",
            subtasks = result,
        )
    }
}

/**
 * MS1-05: Dependency License & Supply-Chain Auditor.
 * Scans Gradle, npm, Python, and Rust manifests for unpinned versions, risky registries, and copyleft flags.
 */
object LicenseAndSupplyChainAuditor {
    data class SupplyChainFinding(
        val file: String,
        val severity: String, // HIGH, MEDIUM, LOW
        val rule: String,
        val detail: String,
    )

    data class SupplyChainReport(
        val scannedManifests: Int,
        val findings: List<SupplyChainFinding>,
        val riskScore: Int, // 0 = clean, 100 = critical
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## Dependency & Supply-Chain Audit")
            appendLine("- **Manifests Scanned:** $scannedManifests")
            appendLine("- **Risk Score:** $riskScore / 100")
            if (findings.isEmpty()) {
                appendLine("- All scanned dependency manifests look clean and pinned.")
            } else {
                findings.forEach { appendLine("- **[${it.severity}]** `${it.file}` (${it.rule}): ${it.detail}") }
            }
        }
    }

    private val MANIFEST_NAMES = setOf(
        "build.gradle", "build.gradle.kts", "package.json", "requirements.txt", "pyproject.toml", "Cargo.toml",
    )

    fun audit(workspaceDir: File): SupplyChainReport {
        val manifests = workspaceDir.walkTopDown()
            .filter { it.isFile && it.name in MANIFEST_NAMES && !it.path.contains(".git") }
            .toList()
        val findings = mutableListOf<SupplyChainFinding>()
        for (m in manifests) {
            val rel = m.relativeTo(workspaceDir).path.replace('\\', '/')
            val text = runCatching { m.readText() }.getOrDefault("")
            if (text.contains("http://") && !text.contains("http://localhost") && !text.contains("http://127.0.0.1")) {
                findings.add(SupplyChainFinding(rel, "HIGH", "INSECURE_REGISTRY_HTTP", "Uses plain HTTP URL in dependency manifest."))
            }
            if (m.name.startsWith("build.gradle") && Regex("""['"][^'"]+:\+['"]""").containsMatchIn(text)) {
                findings.add(SupplyChainFinding(rel, "HIGH", "UNPINNED_DYNAMIC_VERSION", "Dynamic '+' Gradle dependency version detected."))
            }
            if (m.name == "package.json" && Regex(""""\*"|":\s*"latest"""").containsMatchIn(text)) {
                findings.add(SupplyChainFinding(rel, "MEDIUM", "UNPINNED_NPM_VERSION", "Wildcard '*' or 'latest' version detected in package.json."))
            }
            if (m.name == "requirements.txt") {
                val unpinned = text.lines().map { it.trim() }
                    .filter { it.isNotBlank() && !it.startsWith("#") && !it.contains("==") && !it.startsWith("-") }
                if (unpinned.isNotEmpty()) {
                    findings.add(SupplyChainFinding(rel, "MEDIUM", "UNPINNED_PYTHON_REQ", "${unpinned.size} Python requirement(s) lack '==' pin: ${unpinned.take(3).joinToString(", ")}."))
                }
            }
            if (Regex("""\b(AGPL|GPL-3\.0|GPL-2\.0)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                findings.add(SupplyChainFinding(rel, "LOW", "STRONG_COPYLEFT_NOTICE", "Strong copyleft license reference detected; verify compatibility."))
            }
        }
        val score = findings.sumOf {
            when (it.severity) {
                "HIGH" -> 35
                "MEDIUM" -> 15
                else -> 5
            }
        }.coerceAtMost(100)
        return SupplyChainReport(manifests.size, findings, score)
    }
}
