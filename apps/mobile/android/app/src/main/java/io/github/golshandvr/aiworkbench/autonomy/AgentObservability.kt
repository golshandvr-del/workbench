package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.util.UUID

/**
 * Agent Communication & Collaboration Observability, Communication Graph,
 * Read-Only Mission Replay, and Evidence-Based Collaboration Analytics (v4.9.0).
 *
 * Privacy & Honesty guarantees:
 * - All message payloads are redacted through [LogRedactor] before persistence.
 * - Supports optional payload deletion while preserving non-sensitive execution metadata.
 * - Graph edges reflect ONLY real recorded communications (never inferred).
 * - Mission Replay is explicitly read-only and non-deterministic (external APIs vary).
 */
enum class AgentMessageType(val wire: String) {
    TASK_ASSIGNMENT("task_assignment"),
    TASK_UPDATE("task_update"),
    QUESTION("question"),
    ANSWER("answer"),
    PROPOSAL("proposal"),
    REVIEW("review"),
    APPROVAL("approval"),
    REJECTION("rejection"),
    BLOCKER("blocker"),
    HANDOFF("handoff"),
    ESCALATION("escalation"),
    COMPLETION_REPORT("completion_report"),
    ;

    companion object {
        fun parse(raw: String): AgentMessageType = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: TASK_UPDATE
    }
}

data class AgentMessage(
    val messageId: String = "AMSG-${UUID.randomUUID().toString().take(8)}",
    val missionId: String,
    val taskId: String = "",
    val senderAgentId: String,
    val receiverAgentId: String,
    val senderRole: String,
    val modelId: String = "",
    val messageType: AgentMessageType,
    val timestamp: String = State.nowUtc(),
    val correlationId: String = "",
    val parentMessageId: String = "",
    val relatedArtifactIds: List<String> = emptyList(),
    val skillVersionsUsed: Map<String, String> = emptyMap(),
    val payload: String,
    val deliveryStatus: String = "delivered",
    val payloadPurged: Boolean = false,
) {
    fun toMap(): Obj = linkedMapOf(
        "message_id" to messageId,
        "mission_id" to missionId,
        "task_id" to taskId,
        "sender_agent_id" to senderAgentId,
        "receiver_agent_id" to receiverAgentId,
        "sender_role" to senderRole,
        "model_id" to modelId,
        "message_type" to messageType.wire,
        "timestamp" to timestamp,
        "correlation_id" to correlationId,
        "parent_message_id" to parentMessageId,
        "related_artifact_ids" to relatedArtifactIds,
        "skill_versions_used" to skillVersionsUsed,
        "payload" to payload,
        "delivery_status" to deliveryStatus,
        "payload_purged" to payloadPurged,
    )

    companion object {
        fun fromMap(m: Obj): AgentMessage {
            val svObj = Json.obj(m["skill_versions_used"])
            val svMap = LinkedHashMap<String, String>()
            for ((k, v) in svObj) svMap[k] = Json.str(v)
            return AgentMessage(
                messageId = Json.str(m["message_id"]),
                missionId = Json.str(m["mission_id"]),
                taskId = Json.str(m["task_id"]),
                senderAgentId = Json.str(m["sender_agent_id"]),
                receiverAgentId = Json.str(m["receiver_agent_id"]),
                senderRole = Json.str(m["sender_role"]),
                modelId = Json.str(m["model_id"]),
                messageType = AgentMessageType.parse(Json.str(m["message_type"])),
                timestamp = Json.str(m["timestamp"]),
                correlationId = Json.str(m["correlation_id"]),
                parentMessageId = Json.str(m["parent_message_id"]),
                relatedArtifactIds = Json.strs(m["related_artifact_ids"]),
                skillVersionsUsed = svMap,
                payload = Json.str(m["payload"]),
                deliveryStatus = Json.str(m["delivery_status"]).ifEmpty { "delivered" },
                payloadPurged = (m["payload_purged"] as? Boolean) ?: false,
            )
        }
    }
}

class AgentObservabilityStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    companion object {
        const val MAX_MESSAGES = 500
    }

    fun loadAll(): List<AgentMessage> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["messages"]).map { AgentMessage.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    private fun saveAll(list: List<AgentMessage>) {
        val bounded = if (list.size > MAX_MESSAGES) list.takeLast(MAX_MESSAGES) else list
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "messages" to bounded.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
    }

    /** Validates structure and redacts secrets before recording an agent-to-agent message. */
    fun record(msg: AgentMessage): AgentMessage = synchronized(lock) {
        require(msg.missionId.isNotBlank()) { "AgentMessage requires missionId" }
        require(msg.senderAgentId.isNotBlank() && msg.receiverAgentId.isNotBlank()) { "AgentMessage requires sender and receiver" }
        val safe = msg.copy(payload = LogRedactor.redact(msg.payload))
        saveAll(loadAll() + safe)
        safe
    }

    fun query(
        missionId: String? = null,
        agentId: String? = null,
        modelId: String? = null,
        taskId: String? = null,
        type: AgentMessageType? = null,
        searchText: String = "",
    ): List<AgentMessage> {
        val q = searchText.trim().lowercase(Locale.US)
        return loadAll().filter { m ->
            (missionId.isNullOrBlank() || m.missionId == missionId) &&
                (agentId.isNullOrBlank() || m.senderAgentId == agentId || m.receiverAgentId == agentId) &&
                (modelId.isNullOrBlank() || m.modelId == modelId) &&
                (taskId.isNullOrBlank() || m.taskId == taskId) &&
                (type == null || m.messageType == type) &&
                (q.isEmpty() || m.payload.lowercase(Locale.US).contains(q) || m.senderAgentId.lowercase(Locale.US).contains(q) || m.receiverAgentId.lowercase(Locale.US).contains(q))
        }
    }

    /** Deletes sensitive message payloads while preserving non-sensitive communication metadata. */
    fun purgePayloadsKeepMetadata(): Int = synchronized(lock) {
        val all = loadAll()
        var purged = 0
        val next = all.map { m ->
            if (!m.payloadPurged) {
                purged++
                m.copy(payload = "[PAYLOAD PURGED BY USER]", payloadPurged = true)
            } else m
        }
        saveAll(next)
        purged
    }
}

// --- Communication Graph (strictly derived from recorded messages) ---

data class CommEdge(
    val fromAgentId: String,
    val toAgentId: String,
    val messageCount: Int,
    val messageTypes: Set<AgentMessageType>,
)

data class CommunicationGraph(
    val nodes: Set<String>,
    val edges: List<CommEdge>,
) {
    fun renderMarkdown(): String = buildString {
        appendLine("# Agent Communication Graph (${nodes.size} agents, ${edges.size} directed links)")
        if (edges.isEmpty()) {
            appendLine("- No direct agent-to-agent messages recorded yet.")
            return@buildString
        }
        for (e in edges.sortedByDescending { it.messageCount }) {
            appendLine("- **${e.fromAgentId}** -> **${e.toAgentId}** (${e.messageCount} msg): ${e.messageTypes.joinToString(", ") { it.wire }}")
        }
    }
}

object CommunicationGraphBuilder {
    fun build(messages: List<AgentMessage>): CommunicationGraph {
        val nodes = LinkedHashSet<String>()
        val grouped = LinkedHashMap<Pair<String, String>, MutableList<AgentMessage>>()
        for (m in messages) {
            nodes.add(m.senderAgentId)
            nodes.add(m.receiverAgentId)
            grouped.getOrPut(m.senderAgentId to m.receiverAgentId) { ArrayList() }.add(m)
        }
        val edges = grouped.map { (pair, list) ->
            CommEdge(pair.first, pair.second, list.size, list.map { it.messageType }.toSet())
        }
        return CommunicationGraph(nodes, edges)
    }
}

// --- Read-Only Mission Replay & Collaboration Analytics ---

data class ReplayEntry(
    val timestamp: String,
    val kind: String, // MESSAGE | EXECUTION_EVENT | VERIFICATION
    val actor: String,
    val summary: String,
)

data class MissionReplay(
    val missionId: String,
    val deterministicReplay: Boolean = false, // Always false for external API workflows
    val disclaimer: String = "Read-only historical timeline. Re-running against external LLM APIs is non-deterministic.",
    val entries: List<ReplayEntry>,
) {
    fun renderMarkdown(): String = buildString {
        appendLine("# Mission Replay: $missionId (${entries.size} entries)")
        appendLine("- Note: $disclaimer")
        if (entries.isEmpty()) {
            appendLine("- No recorded events for this mission yet.")
            return@buildString
        }
        for (e in entries) {
            appendLine("- `${e.timestamp.takeLast(9).trimEnd('Z')}` [${e.kind}] **${e.actor}**: ${e.summary}")
        }
    }
}

object MissionReplayBuilder {
    fun build(
        missionId: String,
        messages: List<AgentMessage>,
        events: List<ExecutionEvent>,
        verifications: List<VerificationRecord>,
    ): MissionReplay {
        val entries = ArrayList<ReplayEntry>()
        messages.filter { it.missionId == missionId }.forEach { m ->
            entries.add(ReplayEntry(m.timestamp, "MESSAGE", "${m.senderAgentId} -> ${m.receiverAgentId}", "[${m.messageType.wire}] ${m.payload.take(140)}"))
        }
        events.forEach { ev ->
            entries.add(ReplayEntry(ev.timestamp, "EXECUTION_EVENT", ev.agentId.ifEmpty { "system" }, "[${ev.type}] ${ev.message.take(140)}"))
        }
        verifications.filter { it.missionId == missionId }.forEach { v ->
            entries.add(ReplayEntry(v.timestamp, "VERIFICATION", v.kind.wire, "[${v.status.wire}] ${v.summary}"))
        }
        entries.sortBy { it.timestamp }
        return MissionReplay(missionId = missionId, entries = entries)
    }
}

data class CollaborationAnalyticsReport(
    val sampleMessageCount: Int,
    val lowConfidenceNotice: String?,
    val findings: List<String>,
) {
    fun renderMarkdown(): String = buildString {
        appendLine("# Collaboration Analytics ($sampleMessageCount recorded messages)")
        if (lowConfidenceNotice != null) appendLine("- Notice: $lowConfidenceNotice")
        if (findings.isEmpty()) {
            appendLine("- No collaboration bottlenecks detected in recorded events.")
        } else {
            findings.forEach { appendLine("- $it") }
        }
    }
}

object CollaborationAnalyticsEngine {
    fun analyze(messages: List<AgentMessage>, state: ProjectAutonomousState): CollaborationAnalyticsReport {
        val findings = ArrayList<String>()
        val lowConf = if (messages.size < 3) {
            "Small sample size (${messages.size} messages); treat patterns as preliminary."
        } else null

        val rejections = messages.count { it.messageType == AgentMessageType.REJECTION }
        if (rejections >= 2) {
            findings.add("Repeated review rejections detected ($rejections times) — clarify task acceptance criteria or ADRs.")
        }
        val questions = messages.count { it.messageType == AgentMessageType.QUESTION }
        if (questions >= 3) {
            findings.add("Frequent agent clarification questions ($questions) — enrich task briefs or Project Knowledge Graph.")
        }
        val blockers = messages.count { it.messageType == AgentMessageType.BLOCKER }
        if (blockers >= 2) {
            findings.add("Recurring blockers reported ($blockers) — inspect dependencies and readiness checks.")
        }
        val failedTasks = state.tasks.count { it.status == WorkerTaskStatus.FAILED }
        if (failedTasks >= 2) {
            findings.add("$failedTasks task(s) currently failed — review Troubleshooting Center.")
        }

        return CollaborationAnalyticsReport(messages.size, lowConf, findings)
    }
}
