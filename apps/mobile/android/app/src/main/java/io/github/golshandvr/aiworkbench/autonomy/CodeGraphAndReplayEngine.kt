package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File

/**
 * On-Device Symbol & Reference Graph (#5), Interactive Mission Replay & Time-Travel (#8),
 * Hybrid Local Compute Offload via Companion (#9), and Shareable Agent & Skill Packs (#10) — v6.0.0.
 */
data class SymbolDef(
    val name: String,
    val kind: String, // class | object | interface | fun | def
    val path: String,
    val line: Int,
)

data class SymbolUsage(
    val symbol: String,
    val path: String,
    val line: Int,
    val snippet: String,
)

data class SymbolIndex(
    val definitions: List<SymbolDef>,
    val fileCount: Int,
) {
    fun findDefinition(name: String): List<SymbolDef> =
        definitions.filter { it.name.equals(name, ignoreCase = true) }

    fun toMarkdown(limit: Int = 50): String = buildString {
        appendLine("# On-Device Symbol Graph ($fileCount files, ${definitions.size} symbols)")
        appendLine()
        for (d in definitions.take(limit)) {
            appendLine("- `${d.kind}` **${d.name}** — `${d.path}:${d.line}`")
        }
    }.trimEnd()
}

object OnDeviceSymbolGraph {
    private val DEF_PATTERNS = listOf(
        "class" to Regex("""^\s*(?:public\s+|private\s+|internal\s+|data\s+|sealed\s+|open\s+|abstract\s+)*class\s+([A-Za-z_][A-Za-z0-9_]*)"""),
        "object" to Regex("""^\s*(?:public\s+|private\s+|internal\s+)*object\s+([A-Za-z_][A-Za-z0-9_]*)"""),
        "interface" to Regex("""^\s*(?:public\s+|private\s+|internal\s+)*interface\s+([A-Za-z_][A-Za-z0-9_]*)"""),
        "fun" to Regex("""^\s*(?:override\s+|suspend\s+|private\s+|internal\s+|public\s+)*fun\s+(?:<[^>]+>\s*)?(?:[A-Za-z0-9_.]+\.)?([A-Za-z_][A-Za-z0-9_]*)\s*\("""),
        "def" to Regex("""^\s*(?:async\s+)?def\s+([A-Za-z_][A-Za-z0-9_]*)\s*\("""),
    )

    fun indexWorkspace(filesDir: File, backend: ExecutionBackend): SymbolIndex {
        val codeFiles = backend.listFiles(filesDir).filter { rel ->
            val l = rel.lowercase(Locale.US)
            l.endsWith(".kt") || l.endsWith(".java") || l.endsWith(".py") || l.endsWith(".ts") || l.endsWith(".js")
        }
        val defs = ArrayList<SymbolDef>()
        for (rel in codeFiles) {
            val content = runCatching { backend.readFile(filesDir, rel, maxBytes = 120_000) }.getOrNull() ?: continue
            content.lines().forEachIndexed { idx, line ->
                for ((kind, re) in DEF_PATTERNS) {
                    val m = re.find(line)
                    if (m != null) {
                        defs.add(SymbolDef(m.groupValues[1], kind, rel, idx + 1))
                        break
                    }
                }
            }
        }
        return SymbolIndex(defs, codeFiles.size)
    }

    fun findUsages(filesDir: File, backend: ExecutionBackend, symbolName: String, maxResults: Int = 30): List<SymbolUsage> {
        if (symbolName.isBlank()) return emptyList()
        val wordRe = Regex("""\b${Regex.escape(symbolName)}\b""")
        val out = ArrayList<SymbolUsage>()
        for (rel in backend.listFiles(filesDir)) {
            if (out.size >= maxResults) break
            val content = runCatching { backend.readFile(filesDir, rel, maxBytes = 120_000) }.getOrNull() ?: continue
            content.lines().forEachIndexed { idx, line ->
                if (out.size < maxResults && wordRe.containsMatchIn(line)) {
                    out.add(SymbolUsage(symbolName, rel, idx + 1, line.trim().take(120)))
                }
            }
        }
        return out
    }

    /** Builds a token-saving focused context excerpt containing only matching symbol definitions & usages. */
    fun buildFocusedContext(filesDir: File, backend: ExecutionBackend, querySymbols: List<String>, maxChars: Int = 3500): String {
        val idx = indexWorkspace(filesDir, backend)
        return buildString {
            for (sym in querySymbols.distinct()) {
                val defs = idx.findDefinition(sym)
                for (d in defs.take(3)) {
                    appendLine("DEF ${d.kind} ${d.name} @ ${d.path}:${d.line}")
                }
                val uses = findUsages(filesDir, backend, sym, maxResults = 5)
                for (u in uses) {
                    appendLine("  USE ${u.path}:${u.line}: ${u.snippet}")
                }
                if (length >= maxChars) break
            }
        }.take(maxChars).trim()
    }
}

/** Idea #8: Interactive Mission Replay & Time-Travel Rollback. */
data class ReplayFrame(
    val step: Int,
    val timestamp: String,
    val kind: String, // event | supervisor | commit | message
    val actor: String,
    val summary: String,
    val rollbackSha: String = "",
)

object MissionReplayEngine {
    fun buildTimeline(state: ProjectAutonomousState, agentMessages: List<AgentMessage> = emptyList()): List<ReplayFrame> {
        val raw = ArrayList<ReplayFrame>()
        for (ev in state.events) {
            raw.add(ReplayFrame(0, ev.timestamp, if (ev.type == "supervisor") "supervisor" else "event", ev.agentId.ifEmpty { "system" }, "[${ev.type}] ${ev.message}"))
        }
        for (c in state.commits) {
            raw.add(ReplayFrame(0, c.timestamp, "commit", c.branch, "Commit ${c.sha.take(8)}: ${c.message} (${c.files.size} files)", rollbackSha = c.sha))
        }
        for (m in agentMessages) {
            raw.add(ReplayFrame(0, m.timestamp, "message", "${m.senderAgentId}->${m.receiverAgentId}", "[${m.messageType.wire}] ${m.payload}"))
        }
        return raw.sortedBy { it.timestamp }.mapIndexed { idx, frame -> frame.copy(step = idx + 1) }
    }

    fun timeTravelRollback(gitManager: LocalGitManager, sha: String): List<String> = gitManager.checkoutCommit(sha)
}

/** Idea #9: Hybrid Local Compute Offload via Desktop Companion (protocol adapter). */
data class CompanionOffloadRequest(
    val projectId: String,
    val command: String,
    val timeoutSeconds: Int = 120,
) {
    fun toPayloadJson(): String = StrictJson.stringify(
        linkedMapOf<String, Any?>(
            "op" to "run_validation",
            "project_id" to projectId,
            "command" to command,
            "timeout_seconds" to timeoutSeconds.toLong(),
        ),
    )
}

object HybridCompanionOffload {
    fun parseOffloadResponse(command: String, responseJson: String, durationMs: Long = 0L): CommandResult {
        val obj = runCatching { Json.parseObj(responseJson) }.getOrDefault(LinkedHashMap())
        val exitCode = Json.int(obj["exit_code"])
        val stdout = Json.str(obj["stdout"])
        val stderr = Json.str(obj["stderr"])
        val supported = (obj["supported"] as? Boolean) ?: true
        return CommandResult(
            command = command,
            exitCode = exitCode,
            stdout = stdout,
            stderr = stderr,
            supported = supported,
            durationMs = durationMs,
        )
    }
}

/** Idea #10: Shareable Agent & Skill Packs (JSON export/import + built-in starter packs, zero secrets). */
data class AgentSkillPack(
    val packId: String,
    val name: String,
    val description: String,
    val version: String = "1.0.0",
    val agents: List<AgentTemplate>,
    val skills: List<SkillDefinition>,
) {
    fun toJson(): String = StrictJson.stringify(
        linkedMapOf<String, Any?>(
            "pack_format" to "aiwb-agent-pack.v1",
            "pack_id" to packId,
            "name" to name,
            "description" to description,
            "version" to version,
            "exported_at" to State.nowUtc(),
            "agents" to agents.map { it.toMap() },
            "skills" to skills.map { it.toMap() },
        ),
        sortKeys = true,
    )

    companion object {
        fun fromJson(raw: String): AgentSkillPack {
            val m = Json.parseObj(raw)
            return AgentSkillPack(
                packId = Json.str(m["pack_id"]).ifEmpty { "custom-pack" },
                name = Json.str(m["name"]).ifEmpty { "Imported Pack" },
                description = Json.str(m["description"]),
                version = Json.str(m["version"]).ifEmpty { "1.0.0" },
                agents = Json.list(m["agents"]).map { AgentTemplate.fromMap(Json.obj(it)) },
                skills = Json.list(m["skills"]).map { SkillDefinition.fromMap(Json.obj(it)) },
            )
        }
    }
}

object AgentSkillPackManager {
    val BUILT_IN_PACKS: List<AgentSkillPack> = listOf(
        AgentSkillPack(
            packId = "pack-android-pro",
            name = "Android Kotlin Pro Pack",
            description = "Android UI/Lifecycle specialist + Gradle CI workflow skill.",
            agents = listOf(
                AgentTemplate(
                    id = "tpl-android-ui",
                    name = "Android UI Engineer",
                    role = "developer",
                    description = "Builds responsive, crash-safe Android UIs with proper state restoration.",
                    systemInstructions = "Build clean Android UI with onSaveInstanceState, background threading, and zero ANR risks.",
                    attachedSkillIds = listOf("skill-android-lifecycle"),
                ),
            ),
            skills = listOf(
                SkillDefinition(
                    id = "skill-android-lifecycle",
                    name = "Android Lifecycle & State Safety",
                    category = "android",
                    description = "Save state across rotation, guard isFinishing/isDestroyed, decode bitmaps with inSampleSize.",
                    content = "Always guard main-thread callbacks with !isFinishing && !isDestroyed, use inJustDecodeBounds for images, and persist picker state in onSaveInstanceState.",
                ),
            ),
        ),
        AgentSkillPack(
            packId = "pack-security-audit",
            name = "Security & Threat Audit Pack",
            description = "Dedicated Security Auditor agent + OWASP mobile/web checklist skill.",
            agents = listOf(
                AgentTemplate(
                    id = "tpl-sec-auditor",
                    name = "Security Auditor",
                    role = "reviewer",
                    description = "Audits code for secret leaks, path traversal, XXE, injection, and unsafe permissions.",
                    systemInstructions = "Audit every diff strictly for OWASP vulnerabilities, secret leaks, Zip-Slip, XXE, and unsafe IPC.",
                    attachedSkillIds = listOf("skill-owasp-mobile"),
                    allowedTools = listOf("list_files", "read_file", "search_files", "inspect_structure", "git_diff", "run_validation", "complete_task"),
                ),
            ),
            skills = listOf(
                SkillDefinition(
                    id = "skill-owasp-mobile",
                    name = "OWASP Mobile Security Checklist",
                    category = "security",
                    description = "No hardcoded secrets, Keystore encryption, bounded stream reads, XXE/Zip-Slip guards.",
                    content = "Reject hardcoded credentials, require bounded stream reads on untrusted input, disable XML DOCTYPE/external entities, and enforce canonical path checks.",
                ),
            ),
        ),
    )

    fun installPackIntoConfig(config: GlobalAutonomyConfig, pack: AgentSkillPack): GlobalAutonomyConfig {
        val existingAgentIds = config.agentTemplates.map { it.id }.toSet()
        val existingSkillIds = config.skills.map { it.id }.toSet()
        val addedAgents = pack.agents.filter { it.id !in existingAgentIds }
        val addedSkills = pack.skills.filter { it.id !in existingSkillIds }
        return config.copy(
            agentTemplates = config.agentTemplates + addedAgents,
            skills = config.skills + addedSkills,
        )
    }
}
