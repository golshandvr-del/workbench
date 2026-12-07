package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// ============================================================================
// MACRO-SPRINT 1 — GROUP D: Team UX, Analytics, Export & Extensibility
// MS1-16: Interactive Mission Replay & Time-Travel Controller
// MS1-17: Project Health & Velocity Digest Generator
// MS1-18: Custom Agent Persona & Prompt Template Studio
// MS1-19: Interactive Project Architecture Mermaid Diagram Generator
// MS1-20: Offline Workspace Backup & Encrypted Bundle Exporter
// ============================================================================

/**
 * MS1-16: Interactive Mission Replay & Time-Travel Controller.
 */
object MissionReplayController {
    data class ReplayStep(
        val index: Int,
        val timestamp: String,
        val eventType: String,
        val actor: String,
        val taskId: String,
        val message: String,
    )

    data class ReplaySession(
        val projectId: String,
        val totalSteps: Int,
        val steps: List<ReplayStep>,
    ) {
        fun frameAt(stepIndex: Int): ReplayStep? = steps.getOrNull(stepIndex.coerceIn(0, (steps.size - 1).coerceAtLeast(0)))

        fun filterByActor(actorQuery: String): List<ReplayStep> =
            steps.filter { it.actor.contains(actorQuery, ignoreCase = true) || it.message.contains(actorQuery, ignoreCase = true) }

        fun toTranscriptMarkdown(): String = buildString {
            appendLine("## Mission Replay Transcript ($projectId)")
            appendLine("- **Total Recorded Steps:** $totalSteps")
            steps.forEach { s ->
                appendLine("${s.index + 1}. `[${s.timestamp}]` **${s.actor}** (${s.eventType}) ${if (s.taskId.isNotBlank()) "[${s.taskId}] " else ""}${s.message}")
            }
        }
    }

    fun buildSession(state: ProjectAutonomousState): ReplaySession {
        val steps = state.events.mapIndexed { idx, ev ->
            val actor = when {
                ev.message.contains("Supervisor", ignoreCase = true) -> "Supervisor"
                ev.agentId.isNotBlank() -> ev.agentId
                else -> "ProjectManager"
            }
            ReplayStep(idx, ev.timestamp, ev.type, actor, ev.taskId, ev.message)
        }
        return ReplaySession(state.projectId, steps.size, steps)
    }
}

/**
 * MS1-17: Project Health & Velocity Digest Generator.
 */
object ProjectVelocityDigestEngine {
    data class VelocityDigest(
        val totalTasks: Int,
        val acceptedTasks: Int,
        val failedTasks: Int,
        val supervisorHeals: Int,
        val completionPercent: Double,
        val costPerAcceptedTaskUsd: Double,
        val markdown: String,
    )

    fun generate(state: ProjectAutonomousState): VelocityDigest {
        val total = state.tasks.size
        val accepted = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val failed = state.tasks.count { it.status == WorkerTaskStatus.FAILED }
        val heals = state.events.count { it.message.contains("Supervisor", ignoreCase = true) && it.message.contains("heal", ignoreCase = true) }
        val pct = if (total == 0) 0.0 else (accepted.toDouble() / total.toDouble()) * 100.0
        val costPerAccepted = if (accepted == 0) 0.0 else state.totalCostUsd() / accepted.toDouble()
        val md = buildString {
            appendLine("## Project Velocity & Health Digest")
            appendLine("- **Completion:** $accepted / $total tasks (${String.format(Locale.US, "%.1f", pct)}%)")
            appendLine("- **Failed Tasks:** $failed | **Supervisor Self-Heals:** $heals")
            appendLine("- **Total Spend:** \$${String.format(Locale.US, "%.4f", state.totalCostUsd())} | **Cost/Accepted Task:** \$${String.format(Locale.US, "%.4f", costPerAccepted)}")
            appendLine("- **Commits Recorded:** ${state.commits.size} | **Events:** ${state.events.size}")
        }.trim()
        return VelocityDigest(total, accepted, failed, heals, pct, costPerAccepted, md)
    }
}

/**
 * MS1-18: Custom Agent Persona & Prompt Template Studio.
 */
object AgentPersonaStudio {
    data class PersonaValidation(
        val valid: Boolean,
        val errors: List<String>,
    )

    fun createPersona(
        id: String,
        name: String,
        role: String,
        systemInstructions: String,
        allowedPaths: List<String> = listOf("*"),
        modelProfileId: String = "",
    ): AgentTemplate = AgentTemplate(
        id = id.trim().lowercase(Locale.US).replace(Regex("""[^a-z0-9_-]"""), "_"),
        name = name.trim(),
        role = role.trim().lowercase(Locale.US),
        systemInstructions = systemInstructions.trim(),
        modelProfileId = modelProfileId,
        allowedPaths = allowedPaths.ifEmpty { listOf("*") },
        enabled = true,
    )

    fun validate(template: AgentTemplate): PersonaValidation {
        val errors = mutableListOf<String>()
        if (template.id.isBlank()) errors.add("Persona ID cannot be blank.")
        if (template.name.length < 2) errors.add("Persona name must be at least 2 characters.")
        if (template.systemInstructions.length < 20) errors.add("System instructions should be at least 20 characters for reliable execution.")
        if (template.allowedPaths.any { it.contains("..") }) errors.add("Allowed paths must not contain '..' traversal.")
        return PersonaValidation(errors.isEmpty(), errors)
    }

    fun builtInPresets(): List<AgentTemplate> = listOf(
        createPersona(
            id = "security_hardener",
            name = "Security Hardener",
            role = "reviewer",
            systemInstructions = "You are a principal application security engineer. Audit every modified file for injection, SSRF, Zip-Slip, secret leaks, and unsafe crypto.",
            allowedPaths = listOf("apps/*", "src/*"),
        ),
        createPersona(
            id = "mobile_ui_polisher",
            name = "Mobile UI Polisher",
            role = "developer",
            systemInstructions = "You are a senior Android UX engineer. Improve visual hierarchy, RTL support, accessibility content descriptions, and zero-jank layouts.",
            allowedPaths = listOf("apps/mobile/*"),
        ),
    )
}

/**
 * MS1-19: Interactive Project Architecture Mermaid Diagram Generator.
 */
object ArchitectureDiagramEngine {
    data class DiagramResult(
        val moduleCount: Int,
        val edgeCount: Int,
        val mermaidCode: String,
    )

    private val PACKAGE_RE = Regex("""^\s*package\s+([A-Za-z0-9_.]+)""")
    private val IMPORT_RE = Regex("""^\s*import\s+([A-Za-z0-9_.]+)""")

    fun generateMermaid(workspaceDir: File): DiagramResult {
        val pkgFiles = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains(".git") && !it.path.contains("/test/") }
            .toList()
        val modules = linkedSetOf<String>()
        val edges = linkedSetOf<Pair<String, String>>()

        for (f in pkgFiles) {
            val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
            val pkg = lines.firstNotNullOfOrNull { PACKAGE_RE.find(it)?.groupValues?.getOrNull(1) } ?: continue
            val shortPkg = pkg.substringAfterLast('.')
            modules.add(shortPkg)
            for (l in lines) {
                val imp = IMPORT_RE.find(l)?.groupValues?.getOrNull(1) ?: continue
                val parts = imp.split('.')
                if (parts.size >= 2) {
                    val targetPkg = parts[parts.size - 2]
                    if (targetPkg != shortPkg && imp.startsWith(pkg.substringBeforeLast('.', pkg))) {
                        modules.add(targetPkg)
                        edges.add(shortPkg to targetPkg)
                    }
                }
            }
        }
        val mermaid = buildString {
            appendLine("graph TD")
            if (modules.isEmpty()) {
                appendLine("  root[\"Workspace Root\"]")
            } else {
                modules.forEach { m ->
                    val safeId = m.replace(Regex("""[^A-Za-z0-9_]"""), "_")
                    appendLine("  $safeId[\"$m\"]")
                }
                edges.forEach { (from, to) ->
                    val fId = from.replace(Regex("""[^A-Za-z0-9_]"""), "_")
                    val tId = to.replace(Regex("""[^A-Za-z0-9_]"""), "_")
                    appendLine("  $fId --> $tId")
                }
            }
        }.trim()
        return DiagramResult(modules.size, edges.size, mermaid)
    }
}

/**
 * MS1-20: Offline Workspace Backup & Encrypted Bundle Exporter (AES-256-GCM + SHA-256 integrity).
 */
object EncryptedBackupBundleEngine {
    data class EncryptedEnvelope(
        val formatVersion: Int,
        val ivBase64: String,
        val ciphertextBase64: String,
        val plaintextSha256: String,
    )

    private fun deriveKey(passphrase: String): SecretKeySpec {
        val hash = MessageDigest.getInstance("SHA-256").digest(passphrase.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(hash, "AES")
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { String.format(Locale.US, "%02x", it) }

    private val B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private fun b64Encode(data: ByteArray): String {
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val has1 = i + 1 < data.size
            val has2 = i + 2 < data.size
            val b1 = if (has1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) data[i + 2].toInt() and 0xFF else 0
            val n = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(B64_CHARS[(n ushr 18) and 0x3F])
            sb.append(B64_CHARS[(n ushr 12) and 0x3F])
            sb.append(if (has1) B64_CHARS[(n ushr 6) and 0x3F] else '=')
            sb.append(if (has2) B64_CHARS[n and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun b64Decode(s: String): ByteArray {
        val clean = s.filter { !it.isWhitespace() }
        if (clean.isEmpty()) return ByteArray(0)
        require(clean.length % 4 == 0) { "Malformed Base64 payload (length ${clean.length} not divisible by 4)." }
        val out = java.io.ByteArrayOutputStream((clean.length * 3) / 4)
        var i = 0
        while (i < clean.length) {
            val c0 = B64_CHARS.indexOf(clean[i])
            val c1 = B64_CHARS.indexOf(clean[i + 1])
            val c2 = if (clean[i + 2] == '=') -1 else B64_CHARS.indexOf(clean[i + 2])
            val c3 = if (clean[i + 3] == '=') -1 else B64_CHARS.indexOf(clean[i + 3])
            require(c0 >= 0 && c1 >= 0 && (clean[i + 2] == '=' || c2 >= 0) && (clean[i + 3] == '=' || c3 >= 0)) {
                "Malformed Base64 character at offset $i."
            }
            val n = (c0 shl 18) or (c1 shl 12) or ((if (c2 < 0) 0 else c2) shl 6) or (if (c3 < 0) 0 else c3)
            out.write((n ushr 16) and 0xFF)
            if (c2 >= 0) out.write((n ushr 8) and 0xFF)
            if (c3 >= 0) out.write(n and 0xFF)
            i += 4
        }
        return out.toByteArray()
    }

    fun encryptPayload(plaintext: String, passphrase: String): EncryptedEnvelope {
        require(passphrase.length >= 6) { "Backup passphrase must be at least 6 characters." }
        val plainBytes = plaintext.toByteArray(Charsets.UTF_8)
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(passphrase), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plainBytes)
        return EncryptedEnvelope(
            formatVersion = 1,
            ivBase64 = b64Encode(iv),
            ciphertextBase64 = b64Encode(encrypted),
            plaintextSha256 = sha256(plainBytes),
        )
    }

    fun decryptPayload(envelope: EncryptedEnvelope, passphrase: String): String {
        val iv = b64Decode(envelope.ivBase64)
        val cipherBytes = b64Decode(envelope.ciphertextBase64)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(passphrase), GCMParameterSpec(128, iv))
        val plainBytes = cipher.doFinal(cipherBytes)
        val actualSha = sha256(plainBytes)
        require(actualSha == envelope.plaintextSha256) { "Backup integrity check failed (SHA-256 mismatch)." }
        return String(plainBytes, Charsets.UTF_8)
    }
}
