package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.util.UUID

/**
 * Model Intelligence Router, 4-Dimension Evaluation, Assignment Policies (Auto / Preferred / Fixed),
 * Explainable Routing Decisions, and Lightweight Internal Benchmark / Audition Framework (v4.9.0).
 */
enum class AssignmentPolicyMode(val wire: String) {
    AUTO("auto"),
    PREFERRED("preferred"),
    FIXED("fixed"),
    ;

    companion object {
        fun parse(raw: String): AssignmentPolicyMode = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: AUTO
    }
}

data class RoleRoutingPolicy(
    val role: String, // project_manager | chief_architect | developer | debugger | qa_tester | reviewer
    val mode: AssignmentPolicyMode = AssignmentPolicyMode.AUTO,
    val targetModelProfileId: String = "",
    val weightPerformance: Double = 0.40,
    val weightReliability: Double = 0.30,
    val weightCostQuota: Double = 0.20,
    val weightCapability: Double = 0.10,
)

data class TaskClassification(
    val taskId: String,
    val category: String, // coding | debugging | refactoring | architecture | ui_analysis | testing | docs
    val complexity: String = "medium", // low | medium | high
    val requiresVision: Boolean = false,
    val requiresToolCalling: Boolean = true,
    val requiresStructuredOutput: Boolean = false,
    val minContextTokens: Int = 0,
    val excludeModelId: String = "", // used when independent review requires a different model
)

data class ModelRoutingDecision(
    val id: String = "MRD-${UUID.randomUUID().toString().take(8)}",
    val taskId: String,
    val taskCategory: String,
    val policyMode: AssignmentPolicyMode,
    val selectedProviderId: String?,
    val selectedModelProfileId: String?,
    val selectedModelId: String?,
    val rejectedCandidates: Map<String, String>,
    val rankingScores: Map<String, Double>,
    val evidenceUsed: List<String>,
    val confidence: KnowledgeConfidence,
    val fallbackModelProfileIds: List<String>,
    val humanExplanation: String,
    val timestamp: String = State.nowUtc(),
)

data class BenchmarkResult(
    val id: String = "BMR-${UUID.randomUUID().toString().take(8)}",
    val suiteId: String,
    val category: String,
    val providerId: String,
    val modelId: String,
    val endpointUrl: String,
    val passed: Boolean,
    val score: Double, // 0.0..1.0
    val durationMs: Long,
    val tokensUsed: Int,
    val evidence: String,
    val timestamp: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "suite_id" to suiteId,
        "category" to category,
        "provider_id" to providerId,
        "model_id" to modelId,
        "endpoint_url" to endpointUrl,
        "passed" to passed,
        "score" to score,
        "duration_ms" to durationMs,
        "tokens_used" to tokensUsed.toLong(),
        "evidence" to evidence,
        "timestamp" to timestamp,
    )

    companion object {
        fun fromMap(m: Obj): BenchmarkResult = BenchmarkResult(
            id = Json.str(m["id"]),
            suiteId = Json.str(m["suite_id"]),
            category = Json.str(m["category"]),
            providerId = Json.str(m["provider_id"]),
            modelId = Json.str(m["model_id"]),
            endpointUrl = Json.str(m["endpoint_url"]),
            passed = (m["passed"] as? Boolean) ?: false,
            score = (m["score"] as? Number)?.toDouble() ?: 0.0,
            durationMs = (m["duration_ms"] as? Number)?.toLong() ?: 0L,
            tokensUsed = Json.int(m["tokens_used"]),
            evidence = Json.str(m["evidence"]),
            timestamp = Json.str(m["timestamp"]),
        )
    }
}

class BenchmarkStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<BenchmarkResult> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["results"]).map { BenchmarkResult.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    fun record(res: BenchmarkResult): BenchmarkResult = synchronized(lock) {
        val next = (loadAll() + res).takeLast(300)
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "results" to next.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
        res
    }
}

object ModelIntelligenceRouter {

    fun classifyTask(task: AutonomousTask, agentRole: String): TaskClassification {
        val text = "${task.title} ${task.description}".lowercase(Locale.US)
        val category = when {
            agentRole == "architect" || text.contains("architect") || text.contains("adr") -> "architecture"
            agentRole == "debugger" || text.contains("fix") || text.contains("bug") || text.contains("crash") -> "debugging"
            agentRole == "qa_tester" || text.contains("test") -> "testing"
            agentRole == "doc_writer" || text.contains("readme") || text.contains("doc") -> "docs"
            text.contains("screenshot") || text.contains("visual") || text.contains("layout") -> "ui_analysis"
            text.contains("refactor") -> "refactoring"
            else -> "coding"
        }
        val needsVision = category == "ui_analysis" || text.contains("screenshot") || text.contains("image")
        return TaskClassification(
            taskId = task.id,
            category = category,
            requiresVision = needsVision,
            requiresToolCalling = true,
            requiresStructuredOutput = false,
        )
    }

    /**
     * Selects the best model using hard-constraint filtering followed by 4-dimension
     * confidence-aware ranking, strictly honoring AUTO, PREFERRED, and FIXED policies.
     */
    fun route(
        task: TaskClassification,
        policy: RoleRoutingPolicy,
        config: GlobalAutonomyConfig,
        capabilities: List<ModelCapabilityProfile> = emptyList(),
        benchmarks: List<BenchmarkResult> = emptyList(),
        realStats: List<WorkerPerformanceStats> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ): ModelRoutingDecision {
        val providersById = config.providers.associateBy { it.id }
        val capMap = capabilities.associateBy { Triple(it.providerId, it.modelId, it.endpointUrl) }
        val rejected = LinkedHashMap<String, String>()
        val eligible = ArrayList<Pair<ProviderConnection, ModelProfile>>()

        // 1. Hard constraints first (eliminate ineligible models before ranking)
        for (prof in config.modelProfiles) {
            val prov = providersById[prof.providerId]
            if (!prof.enabled || prov == null || !prov.enabled) {
                rejected[prof.id] = "Model or provider is disabled."
                continue
            }
            if (policy.mode == AssignmentPolicyMode.FIXED && prof.id != policy.targetModelProfileId) {
                rejected[prof.id] = "Excluded by FIXED policy (only '${policy.targetModelProfileId}' allowed)."
                continue
            }
            if (prov.quota.isInCooldown(nowMs)) {
                rejected[prof.id] = prov.quota.skipReason(nowMs) ?: "Provider in rate-limit cooldown."
                continue
            }
            if (task.excludeModelId.isNotBlank() && prof.modelId == task.excludeModelId) {
                rejected[prof.id] = "Excluded to preserve independent model review."
                continue
            }
            val cap = capMap[Triple(prov.id, prof.modelId, prov.baseUrl)]
            if (task.requiresVision && cap?.visionInput != CapabilityState.SUPPORTED) {
                rejected[prof.id] = "Vision capability is not verified as SUPPORTED."
                continue
            }
            if (task.requiresToolCalling && cap?.toolCalling == CapabilityState.UNSUPPORTED) {
                rejected[prof.id] = "Tool calling is explicitly UNSUPPORTED."
                continue
            }
            if (task.requiresStructuredOutput && cap?.structuredOutput == CapabilityState.UNSUPPORTED) {
                rejected[prof.id] = "Structured output is explicitly UNSUPPORTED."
                continue
            }
            if (task.minContextTokens > 0 && cap != null && cap.contextWindowTokens in 1 until task.minContextTokens) {
                rejected[prof.id] = "Context window (${cap.contextWindowTokens}) is smaller than required (${task.minContextTokens})."
                continue
            }
            eligible.add(prov to prof)
        }

        if (eligible.isEmpty()) {
            val fixedHint = if (policy.mode == AssignmentPolicyMode.FIXED) {
                "FIXED model '${policy.targetModelProfileId}' is unavailable; Workbench did not silently substitute another model."
            } else {
                "No enabled model satisfied the hard constraints for ${task.category}."
            }
            return ModelRoutingDecision(
                taskId = task.taskId,
                taskCategory = task.category,
                policyMode = policy.mode,
                selectedProviderId = null,
                selectedModelProfileId = null,
                selectedModelId = null,
                rejectedCandidates = rejected,
                rankingScores = emptyMap(),
                evidenceUsed = emptyList(),
                confidence = KnowledgeConfidence.VERIFIED,
                fallbackModelProfileIds = emptyList(),
                humanExplanation = fixedHint,
            )
        }

        // 2. Score eligible models across 4 separate dimensions with confidence awareness
        val scores = LinkedHashMap<String, Double>()
        val evidenceByProfile = LinkedHashMap<String, MutableList<String>>()
        val confByProfile = LinkedHashMap<String, KnowledgeConfidence>()

        for ((prov, prof) in eligible) {
            val ev = ArrayList<String>()
            val cap = capMap[Triple(prov.id, prof.modelId, prov.baseUrl)]

            // Dimension A: Capabilities
            var capScore = 0.5
            if (cap != null) {
                if (task.requiresToolCalling && cap.toolCalling == CapabilityState.SUPPORTED) {
                    capScore += 0.35; ev.add("Tool calling verified")
                }
                if (task.requiresVision && cap.visionInput == CapabilityState.SUPPORTED) {
                    capScore += 0.15; ev.add("Vision verified")
                }
            }
            capScore = capScore.coerceIn(0.0, 1.0)

            // Dimension B: Task-specific Performance (benchmark + real work, kept separate & confidence-weighted)
            val catBench = benchmarks.filter { it.modelId == prof.modelId && it.category == task.category }
            val catReal = realStats.firstOrNull { it.modelId == prof.id && it.taskCategory == task.category }
            val benchScore = if (catBench.isNotEmpty()) catBench.map { it.score }.average() else null
            val realScore = if (catReal != null && catReal.attempted >= 2) catReal.completionRate else null
            val perfScore = when {
                benchScore != null && realScore != null -> {
                    ev.add("Benchmark=${String.format(Locale.US, "%.2f", benchScore)} & Real=${String.format(Locale.US, "%.0f", realScore * 100)}%")
                    0.5 * benchScore + 0.5 * realScore
                }
                benchScore != null -> {
                    ev.add("Benchmark=${String.format(Locale.US, "%.2f", benchScore)}")
                    benchScore * 0.85 // slight discount when only benchmark exists
                }
                realScore != null -> {
                    ev.add("Real success=${String.format(Locale.US, "%.0f", realScore * 100)}% (${catReal?.attempted ?: 0} runs)")
                    realScore
                }
                else -> {
                    ev.add("Limited prior task evidence")
                    0.45 // unknown candidate gets conservative neutral score
                }
            }

            // Dimension C: Operational Reliability
            val relScore = if (prov.status == "ok") 0.9 else 0.55

            // Dimension D: Cost & Quota
            val costScore = when {
                prof.costPer1kInputUsd == 0.0 && prof.costPer1kOutputUsd == 0.0 -> { ev.add("Zero token cost"); 0.95 }
                prof.costPer1kInputUsd <= 1.0 -> 0.80
                else -> 0.55
            }

            var total = policy.weightCapability * capScore +
                policy.weightPerformance * perfScore +
                policy.weightReliability * relScore +
                policy.weightCostQuota * costScore

            // PREFERRED policy gives strong deterministic boost to the preferred model when eligible
            if (policy.mode == AssignmentPolicyMode.PREFERRED && prof.id == policy.targetModelProfileId) {
                total += 1.0
                ev.add("Matches PREFERRED policy")
            }

            scores[prof.id] = total
            evidenceByProfile[prof.id] = ev
            confByProfile[prof.id] = when {
                benchScore != null && realScore != null -> KnowledgeConfidence.VERIFIED
                benchScore != null || realScore != null -> KnowledgeConfidence.HIGH
                else -> KnowledgeConfidence.LOW
            }
        }

        val ranked = eligible.sortedByDescending { scores[it.second.id] ?: 0.0 }
        val (bestProv, bestProf) = ranked.first()
        val evList = evidenceByProfile[bestProf.id].orEmpty()
        val explanation = "${bestProf.displayName} (${bestProv.name}) was selected for ${task.category}: ${evList.joinToString(", ").ifEmpty { "best eligible candidate" }}."

        return ModelRoutingDecision(
            taskId = task.taskId,
            taskCategory = task.category,
            policyMode = policy.mode,
            selectedProviderId = bestProv.id,
            selectedModelProfileId = bestProf.id,
            selectedModelId = bestProf.modelId,
            rejectedCandidates = rejected,
            rankingScores = scores,
            evidenceUsed = evList,
            confidence = confByProfile[bestProf.id] ?: KnowledgeConfidence.LOW,
            fallbackModelProfileIds = ranked.drop(1).map { it.second.id },
            humanExplanation = explanation,
        )
    }
}
