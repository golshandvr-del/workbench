package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.ProjectBundle
import io.github.golshandvr.aiworkbench.core.ProjectStore
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class DiagnosticLogFilter(val label: String) {
    ALL("All"),
    ERRORS("Errors"),
    TOOLS("Tools"),
    COMMANDS("Commands"),
}

data class DiagnosticLogEntry(
    val timestamp: String,
    val level: String,      // ERROR | WARN | TOOL | CMD | AGENT | INFO
    val source: String,
    val message: String,
    val taskId: String = "",
)

data class DiagnosticLogReport(
    val projectId: String,
    val totalEvents: Int,
    val errorCount: Int,
    val toolCallCount: Int,
    val commandCount: Int,
    val entries: List<DiagnosticLogEntry>,
) {
    fun filtered(filter: DiagnosticLogFilter): List<DiagnosticLogEntry> = when (filter) {
        DiagnosticLogFilter.ALL -> entries
        DiagnosticLogFilter.ERRORS -> entries.filter { it.level == "ERROR" || it.level == "WARN" }
        DiagnosticLogFilter.TOOLS -> entries.filter { it.level == "TOOL" }
        DiagnosticLogFilter.COMMANDS -> entries.filter { it.level == "CMD" }
    }

    fun formatText(filter: DiagnosticLogFilter = DiagnosticLogFilter.ALL, maxEntries: Int = 300): String {
        val list = filtered(filter).takeLast(maxEntries)
        return buildString {
            appendLine("=== AI Workbench Diagnostic Log: $projectId ===")
            appendLine("Filter: ${filter.label} | Events: $totalEvents | Errors/Warnings: $errorCount | Tools: $toolCallCount | Commands: $commandCount")
            appendLine()
            if (list.isEmpty()) {
                appendLine("(No log entries match this filter.)")
            } else {
                for (e in list.reversed()) {
                    val ts = e.timestamp.take(19).replace('T', ' ')
                    val taskPart = if (e.taskId.isNotEmpty()) " [${e.taskId}]" else ""
                    appendLine("[$ts] [${e.level}]$taskPart (${e.source}) ${redactSecrets(e.message)}")
                }
            }
        }.trimEnd()
    }

    companion object {
        private val SECRET_PATTERNS = listOf(
            Regex("""ghp_[A-Za-z0-9_]{16,}"""),
            Regex("""github_pat_[A-Za-z0-9_]{16,}"""),
            Regex("""sk-[A-Za-z0-9_\-]{16,}"""),
            Regex("""AIza[A-Za-z0-9_\-]{16,}"""),
            Regex("""Bearer\s+[A-Za-z0-9._\-]{16,}""", RegexOption.IGNORE_CASE),
        )

        fun redactSecrets(input: String): String {
            var out = input
            for (re in SECRET_PATTERNS) out = re.replace(out, "[REDACTED]")
            return out
        }
    }
}

/**
 * Builds a complete, redaction-safe diagnostic log for any project from its execution events,
 * task failures/retries, agent observability messages, and live runtime problems.
 */
object ProjectDiagnosticLogBuilder {
    fun build(
        state: ProjectAutonomousState,
        agentMessages: List<AgentMessage> = emptyList(),
        lastProblem: UserFacingProblem? = null,
    ): DiagnosticLogReport {
        val entries = ArrayList<DiagnosticLogEntry>()

        // 1. Live runtime problem (if any)
        if (lastProblem != null) {
            entries.add(
                DiagnosticLogEntry(
                    timestamp = State.nowUtc(),
                    level = "ERROR",
                    source = "runtime/${lastProblem.code}",
                    message = "${lastProblem.title}: ${lastProblem.blockerReason} (${lastProblem.diagnosticId})",
                ),
            )
        }

        // 2. Execution events (tool calls, commands, errors, retries, file changes, progress)
        for (ev in state.events) {
            val typeLower = ev.type.lowercase(Locale.US)
            val msgLower = ev.message.lowercase(Locale.US)
            val level = when {
                typeLower in setOf("error", "test_failed", "failed") || msgLower.contains("http 4") || msgLower.contains("http 5") -> "ERROR"
                typeLower == "needs_input" || msgLower.contains("watchdog") || msgLower.contains("auto-retry") || msgLower.contains("failover") || msgLower.contains("rate limit") -> "WARN"
                typeLower in setOf("tool_started", "tool_completed", "file_read", "file_changed") ->
                    if (msgLower.contains("run_validation") || msgLower.contains("command")) "CMD" else "TOOL"
                msgLower.startsWith("validation ") || msgLower.contains("exit ") -> "CMD"
                else -> "INFO"
            }
            val detailSuffix = if (ev.details.isNotEmpty()) {
                " | " + ev.details.entries.joinToString(", ") { "${it.key}=${it.value}" }
            } else ""
            entries.add(
                DiagnosticLogEntry(
                    timestamp = ev.timestamp,
                    level = level,
                    source = ev.agentId.ifEmpty { ev.type },
                    message = "[${ev.type}] ${ev.message}$detailSuffix",
                    taskId = ev.taskId,
                ),
            )
        }

        // 3. Task failure / pause diagnostics (ensures task errors are visible even if events were trimmed)
        for (t in state.tasks) {
            if (t.lastError.isNotBlank()) {
                entries.add(
                    DiagnosticLogEntry(
                        timestamp = t.updatedAt.ifEmpty { State.nowUtc() },
                        level = if (t.status == WorkerTaskStatus.FAILED) "ERROR" else "WARN",
                        source = "task-gate",
                        message = "Task ${t.id} (${t.status.wire}, attempts=${t.attemptCount}): ${t.lastError}",
                        taskId = t.id,
                    ),
                )
            }
        }

        // 4. Agent-to-agent observability messages
        for (m in agentMessages.takeLast(80)) {
            entries.add(
                DiagnosticLogEntry(
                    timestamp = m.timestamp,
                    level = "AGENT",
                    source = "${m.senderAgentId}->${m.receiverAgentId}",
                    message = "[${m.messageType.wire}] ${m.payload}",
                    taskId = m.taskId,
                ),
            )
        }

        val sorted = entries.sortedBy { it.timestamp }
        return DiagnosticLogReport(
            projectId = state.projectId,
            totalEvents = sorted.size,
            errorCount = sorted.count { it.level == "ERROR" || it.level == "WARN" },
            toolCallCount = sorted.count { it.level == "TOOL" },
            commandCount = sorted.count { it.level == "CMD" },
            entries = sorted,
        )
    }
}

data class ProjectArchiveSummary(
    val projectId: String,
    val fileCount: Int,
    val totalBytes: Long,
    val format: String,
)

/**
 * Full-project ZIP archive export, safe Zip-Slip-protected import, rename, and delete
 * for autonomous Workbench projects (v5.1.0). Never exports API keys or secrets.
 */
object ProjectArchiveManager {
    private const val ARCHIVE_MANIFEST = "aiwb_archive_manifest.json"
    private const val MAX_IMPORT_BYTES = 25L * 1024 * 1024 // 25 MB safety cap
    private val SAFE_ID_RE = Regex("[^A-Za-z0-9_.-]+")

    private val EXPORTABLE_META_FILES = listOf(
        "autonomy_state.json",
        "state.json",
        "agent_comms.json",
        "github_binding.json",
        "adrs.json",
        "missions.json",
        "verifications.json",
        "intelligence_graph.json",
        "assistance_queue.json",
        "remote_executions.json",
    )

    fun sanitizeProjectId(raw: String): String =
        raw.trim().replace(SAFE_ID_RE, "-").trim('-', '.').take(60)

    /** Exports the entire project (metadata, workspace files, and full diagnostic log) to a ZIP stream. */
    fun exportProjectZip(
        projectDir: File,
        projectId: String,
        outputStream: OutputStream,
        appVersion: String = "5.1.0",
    ): ProjectArchiveSummary {
        var fileCount = 0
        var totalBytes = 0L
        val store = AutonomousProjectStore(projectDir, projectId)
        val state = store.load()
        val comms = AgentObservabilityStore(File(projectDir, "agent_comms.json")).loadAll()
        val diagLog = ProjectDiagnosticLogBuilder.build(state, comms).formatText(DiagnosticLogFilter.ALL, 500)

        ZipOutputStream(outputStream).use { zos ->
            fun putBytes(entryName: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(bytes)
                zos.closeEntry()
                fileCount++
                totalBytes += bytes.size
            }

            // 1. Metadata JSON files
            for (metaName in EXPORTABLE_META_FILES) {
                val f = File(projectDir, metaName)
                if (f.isFile) putBytes("meta/$metaName", f.readBytes())
            }

            // 2. Workspace source files
            val wsDir = File(projectDir, "files")
            if (wsDir.isDirectory) {
                wsDir.walkTopDown().filter { it.isFile }.forEach { f ->
                    val rel = f.relativeTo(wsDir).path.replace('\\', '/')
                    if (!rel.startsWith(".aiwb_staging/") && !rel.contains("..")) {
                        putBytes("workspace/$rel", f.readBytes())
                    }
                }
            }

            // 3. Human-readable diagnostic log
            putBytes("diagnostic_log.txt", diagLog.toByteArray(Charsets.UTF_8))

            // 4. Archive manifest
            val manifest = StrictJson.stringify(
                linkedMapOf<String, Any?>(
                    "archive_type" to "aiwb-project-archive",
                    "archive_version" to 1L,
                    "project_id" to projectId,
                    "app_version" to appVersion,
                    "exported_at" to State.nowUtc(),
                    "task_count" to state.tasks.size.toLong(),
                    "file_count" to fileCount.toLong(),
                ),
                sortKeys = true,
            )
            putBytes(ARCHIVE_MANIFEST, manifest.toByteArray(Charsets.UTF_8))
        }
        return ProjectArchiveSummary(projectId, fileCount, totalBytes, "aiwb-project-archive.zip")
    }

    /**
     * Imports either an `aiwb-project-archive.zip` OR a legacy `aiwb-bundle.v1` JSON file
     * into [projectsRoot] with strict Zip-Slip protection and collision-safe naming.
     */
    fun importProject(
        projectsRoot: File,
        inputStream: InputStream,
        preferredName: String = "",
    ): ProjectArchiveSummary {
        val rawBytes = readBounded(inputStream, MAX_IMPORT_BYTES)
            ?: throw IllegalArgumentException("Import file exceeds 25 MB safety limit.")
        if (rawBytes.isEmpty()) throw IllegalArgumentException("Import file is empty.")

        // Detect ZIP magic header (PK\x03\x04) vs JSON legacy bundle
        val isZip = rawBytes.size >= 4 && rawBytes[0] == 0x50.toByte() && rawBytes[1] == 0x4B.toByte()
        if (!isZip) {
            val text = rawBytes.toString(Charsets.UTF_8)
            val (bundle, _) = ProjectBundle.read(text)
            val rawPid = Json.str(Json.obj(bundle["project"])["project_id"]).ifEmpty { "imported-project" }
            val targetId = uniqueProjectId(projectsRoot, preferredName.ifEmpty { rawPid })
            val targetDir = File(projectsRoot, targetId).apply { mkdirs() }
            ProjectBundle.importInto(ProjectStore(targetDir, targetId), text, force = true)
            AutonomousProjectStore(targetDir, targetId).update { it.copy(projectId = targetId) }
            return ProjectArchiveSummary(targetId, 1, rawBytes.size.toLong(), "aiwb-bundle.v1")
        }

        val entries = LinkedHashMap<String, ByteArray>()
        var extractedTotal = 0L
        ZipInputStream(rawBytes.inputStream()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val cleanName = entry.name.replace('\\', '/').trimStart('/')
                if (cleanName.isEmpty() || cleanName.contains("..") || cleanName.startsWith("/")) {
                    throw SecurityException("Rejected unsafe archive path: ${entry.name}")
                }
                val remaining = MAX_IMPORT_BYTES - extractedTotal
                val data = readBounded(zis, remaining)
                    ?: throw IllegalArgumentException("Archive uncompressed content exceeds 25 MB safety limit.")
                extractedTotal += data.size
                entries[cleanName] = data
                zis.closeEntry()
            }
        }

        val manifestBytes = entries[ARCHIVE_MANIFEST]
        val manifestProjectId = if (manifestBytes != null) {
            runCatching { Json.str(Json.parseObj(manifestBytes.toString(Charsets.UTF_8))["project_id"]) }.getOrDefault("")
        } else ""

        val targetId = uniqueProjectId(projectsRoot, preferredName.ifEmpty { manifestProjectId }.ifEmpty { "imported-project" })
        val targetDir = File(projectsRoot, targetId).apply { mkdirs() }
        val wsDir = File(targetDir, "files").apply { mkdirs() }
        val canonicalTarget = targetDir.canonicalPath + File.separator

        var restoredFiles = 0
        for ((name, data) in entries) {
            if (name == ARCHIVE_MANIFEST || name == "diagnostic_log.txt") continue
            val dest = when {
                name.startsWith("meta/") -> {
                    val base = name.removePrefix("meta/")
                    if (base in EXPORTABLE_META_FILES) File(targetDir, base) else null
                }
                name.startsWith("workspace/") -> File(wsDir, name.removePrefix("workspace/"))
                else -> File(wsDir, name)
            } ?: continue
            if (!dest.canonicalPath.startsWith(canonicalTarget)) {
                throw SecurityException("Path escape blocked during import: $name")
            }
            dest.parentFile?.mkdirs()
            dest.writeBytes(data)
            restoredFiles++
        }

        // Ensure projectId in autonomy_state.json matches the imported folder name
        AutonomousProjectStore(targetDir, targetId).update { it.copy(projectId = targetId) }
        return ProjectArchiveSummary(targetId, restoredFiles, extractedTotal, "aiwb-project-archive.zip")
    }

    /** Safely renames a project directory and updates its persisted projectId metadata. */
    fun renameProject(projectsRoot: File, oldId: String, newRawName: String): String {
        val newId = sanitizeProjectId(newRawName)
        if (newId.isEmpty()) throw IllegalArgumentException("Project name cannot be empty.")
        if (newId == oldId) return oldId
        val oldDir = File(projectsRoot, oldId)
        val newDir = File(projectsRoot, newId)
        if (!oldDir.isDirectory) throw IllegalArgumentException("Project '$oldId' not found.")
        if (newDir.exists()) throw IllegalArgumentException("A project named '$newId' already exists.")
        if (!oldDir.renameTo(newDir)) throw IllegalStateException("Could not rename project directory.")
        AutonomousProjectStore(newDir, newId).update { it.copy(projectId = newId) }
        val ghFile = File(newDir, "github_binding.json")
        if (ghFile.isFile) {
            GitHubBindingStore(ghFile, newId).update { it.copy(projectId = newId) }
        }
        return newId
    }

    /** Clones an existing project's workspace files, spec, and instructions into a new project ID. */
    fun duplicateProject(projectsRoot: File, sourceId: String, newRawName: String): String {
        val srcDir = File(projectsRoot, sourceId)
        if (!srcDir.isDirectory) throw IllegalArgumentException("Source project '$sourceId' not found.")
        val targetId = uniqueProjectId(projectsRoot, newRawName.ifBlank { "$sourceId-copy" })
        val dstDir = File(projectsRoot, targetId).apply { mkdirs() }
        val srcFiles = File(srcDir, "files")
        val dstFiles = File(dstDir, "files").apply { mkdirs() }
        if (srcFiles.isDirectory) {
            srcFiles.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = f.relativeTo(srcFiles).path.replace('\\', '/')
                if (!rel.startsWith(".aiwb_staging/") && !rel.contains("..")) {
                    val out = File(dstFiles, rel)
                    out.parentFile?.mkdirs()
                    out.writeBytes(f.readBytes())
                }
            }
        }
        val srcState = AutonomousProjectStore(srcDir, sourceId).load()
        AutonomousProjectStore(dstDir, targetId).update {
            srcState.copy(
                projectId = targetId,
                events = emptyList(),
                approvals = emptyList(),
                usage = emptyList(),
                commits = emptyList(),
                consecutiveFailures = 0,
                stateRevision = 0,
                updatedAt = State.nowUtc(),
            )
        }
        return targetId
    }

    /** Safely deletes a project directory inside [projectsRoot]. */
    fun deleteProject(projectsRoot: File, projectId: String): Boolean {
        val dir = File(projectsRoot, projectId)
        val canonicalRoot = projectsRoot.canonicalPath + File.separator
        if (!dir.canonicalPath.startsWith(canonicalRoot)) {
            throw SecurityException("Refused to delete path outside projects root.")
        }
        return dir.deleteRecursively()
    }

    private fun uniqueProjectId(projectsRoot: File, raw: String): String {
        val base = sanitizeProjectId(raw).ifEmpty { "project" }
        if (!File(projectsRoot, base).exists()) return base
        for (i in 2..99) {
            val candidate = "$base-$i"
            if (!File(projectsRoot, candidate).exists()) return candidate
        }
        return "$base-${System.currentTimeMillis() % 10000}"
    }

    private fun readBounded(stream: InputStream, maxBytes: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
