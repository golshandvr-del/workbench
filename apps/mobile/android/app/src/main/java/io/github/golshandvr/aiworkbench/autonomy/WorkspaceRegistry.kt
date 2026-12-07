package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.ModelError
import io.github.golshandvr.aiworkbench.core.State
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Durable local persistence for global autonomy settings (providers, model profiles,
 * agent templates, skills, default policy) and per-project autonomous state, including
 * crash/restart recovery and structured Markdown project artifacts (ADR-010).
 */
class GlobalConfigStore(private val configFile: File) {
    private val lock: Any get() = fileLockFor(configFile)

    fun load(): GlobalAutonomyConfig = synchronized(lock) {
        if (!configFile.isFile) {
            val defaults = defaultConfig()
            save(defaults)
            return defaults
        }
        return try {
            val loaded = GlobalAutonomyConfig.fromJson(configFile.readText(Charsets.UTF_8))
            if (loaded.agentTemplates.isEmpty() && loaded.skills.isEmpty()) {
                val merged = loaded.copy(agentTemplates = defaultAgentTemplates(), skills = defaultSkills())
                save(merged)
                merged
            } else {
                loaded
            }
        } catch (_: Exception) {
            backupCorrupt(configFile)
            val defaults = defaultConfig()
            save(defaults)
            defaults
        }
    }

    fun save(config: GlobalAutonomyConfig) = synchronized(lock) {
        atomicWrite(configFile, config.toJson())
    }

    fun update(transform: (GlobalAutonomyConfig) -> GlobalAutonomyConfig): GlobalAutonomyConfig = synchronized(lock) {
        val next = transform(load())
        save(next)
        next
    }

    companion object {
        fun defaultConfig(): GlobalAutonomyConfig = GlobalAutonomyConfig(
            agentTemplates = defaultAgentTemplates(),
            skills = defaultSkills(),
            defaultPolicy = AutonomyPolicy(level = AutonomyLevel.SUPERVISED, maxParallelWorkers = 2),
        )

        fun defaultAgentTemplates(): List<AgentTemplate> = listOf(
            AgentTemplate(
                id = "tpl-architect",
                name = "Software Architect",
                role = "architect",
                description = "Designs modular system architecture, interfaces, and data contracts.",
                systemInstructions = "You are a principal software architect. Define clean interfaces, module boundaries, and concise ARCHITECTURE.md / DECISIONS.md artifacts before implementation.",
                attachedSkillIds = listOf("skill-clean-arch"),
                allowedTools = listOf("list_files", "read_file", "write_file", "search_files", "inspect_structure", "run_validation", "git_diff", "complete_task"),
            ),
            AgentTemplate(
                id = "tpl-developer",
                name = "Developer",
                role = "developer",
                description = "Implements features cleanly with real workspace files and local validation.",
                systemInstructions = "You are a senior software developer. Write clean, idiomatic, production-ready code using the workspace tools. Always run validation before calling complete_task.",
                attachedSkillIds = listOf("skill-safe-edits", "skill-testing"),
            ),
            AgentTemplate(
                id = "tpl-debugger",
                name = "Debugger",
                role = "debugger",
                description = "Diagnoses root causes from logs/errors and applies minimal targeted fixes.",
                systemInstructions = "You are a root-cause debugger. Inspect failing logs and files, isolate the exact defect, apply a minimal patch, and verify with validation.",
                attachedSkillIds = listOf("skill-safe-edits"),
            ),
            AgentTemplate(
                id = "tpl-reviewer",
                name = "Code Reviewer",
                role = "reviewer",
                description = "Reviews diffs for correctness, security, edge cases, and maintainability.",
                systemInstructions = "You are a strict code reviewer. Inspect workspace diffs and files, check acceptance criteria, and flag any defects or security risks.",
                allowedTools = listOf("list_files", "read_file", "search_files", "inspect_structure", "git_diff", "run_validation", "complete_task"),
            ),
            AgentTemplate(
                id = "tpl-qa",
                name = "QA / Tester",
                role = "qa_tester",
                description = "Writes and runs tests and verifies acceptance criteria against real files.",
                systemInstructions = "You are a QA engineer. Write thorough tests covering edge cases and run local validation to gather concrete pass/fail evidence.",
                attachedSkillIds = listOf("skill-testing"),
            ),
            AgentTemplate(
                id = "tpl-docs",
                name = "Documentation Writer",
                role = "doc_writer",
                description = "Writes clear README, usage guides, API docs, and changelogs.",
                systemInstructions = "You are a technical writer. Produce concise, accurate documentation grounded strictly in the real codebase.",
                allowedTools = listOf("list_files", "read_file", "write_file", "search_files", "inspect_structure", "run_validation", "complete_task"),
            ),
        )

        fun defaultSkills(): List<SkillDefinition> = listOf(
            SkillDefinition(
                id = "skill-clean-arch",
                name = "Clean Modular Architecture",
                category = "architecture",
                description = "Keep modules cohesive, boundaries explicit, and dependencies one-way.",
                content = "Prefer small cohesive modules with explicit interfaces. Document key trade-offs in DECISIONS.md. Never couple domain logic to UI widgets.",
            ),
            SkillDefinition(
                id = "skill-safe-edits",
                name = "Safe Incremental File Edits",
                category = "engineering",
                description = "Read before editing, keep changes scoped, avoid destructive rewrites.",
                content = "Always read existing files before modifying them. Keep changes strictly inside allowed paths. Preserve existing working behavior and validate syntax before completing.",
            ),
            SkillDefinition(
                id = "skill-testing",
                name = "Verification & Regression Testing",
                category = "quality",
                description = "Verify every change with concrete test or syntax validation evidence.",
                content = "Never claim a task is complete without running a validation command. Report real command output and any limitations honestly.",
            ),
            SkillDefinition(
                id = "skill-security",
                name = "Secure Coding Hygiene",
                category = "security",
                description = "Validate paths, sanitize untrusted input, never hardcode secrets.",
                content = "Never embed API keys or credentials in source files. Validate file paths against traversal and check error conditions explicitly.",
            ),
        )
    }
}

class AutonomousProjectStore(val projectRoot: File, val projectId: String) {
    companion object {
        const val MAX_EVENTS = 300
        const val MAX_USAGE_RECORDS = 500
    }
    private val lock: Any get() = fileLockFor(stateFile)
    val stateFile: File get() = File(projectRoot, "autonomy_state.json")
    val filesDir: File get() = File(projectRoot, "files").apply { mkdirs() }

    fun exists(): Boolean = stateFile.isFile

    fun load(): ProjectAutonomousState = synchronized(lock) {
        if (!stateFile.isFile) return ProjectAutonomousState(projectId = projectId)
        return try {
            ProjectAutonomousState.fromJson(stateFile.readText(Charsets.UTF_8), projectId)
        } catch (_: Exception) {
            backupCorrupt(stateFile)
            ProjectAutonomousState(projectId = projectId)
        }
    }

    fun update(transform: (ProjectAutonomousState) -> ProjectAutonomousState): ProjectAutonomousState = synchronized(lock) {
        val current = load()
        val rawUpdated = transform(current)
        val boundedEvents = if (rawUpdated.events.size > MAX_EVENTS) rawUpdated.events.takeLast(MAX_EVENTS) else rawUpdated.events
        val boundedUsage = if (rawUpdated.usage.size > MAX_USAGE_RECORDS) rawUpdated.usage.takeLast(MAX_USAGE_RECORDS) else rawUpdated.usage
        val updated = rawUpdated.copy(
            events = boundedEvents,
            usage = boundedUsage,
            stateRevision = current.stateRevision + 1,
            updatedAt = State.nowUtc(),
        )
        atomicWrite(stateFile, updated.toJson())
        updated
    }

    /**
     * Crash/restart recovery: any task left in STARTING/RUNNING/PAUSING/CANCELLING
     * when the Android process died is safely transitioned to PAUSED (or CANCELLED)
     * with a durable recovery event so nothing is silently stuck.
     */
    fun recoverInterruptedTasks(): ProjectAutonomousState {
        val current = load()
        val hasInterrupted = current.tasks.any {
            it.status in setOf(
                WorkerTaskStatus.STARTING,
                WorkerTaskStatus.RUNNING,
                WorkerTaskStatus.PAUSING,
                WorkerTaskStatus.CANCELLING,
            )
        }
        if (!hasInterrupted) return current
        return update { st ->
        val recoveredEvents = ArrayList(st.events)
        val updatedTasks = st.tasks.map { task ->
            when (task.status) {
                WorkerTaskStatus.STARTING, WorkerTaskStatus.RUNNING, WorkerTaskStatus.PAUSING -> {
                    recoveredEvents.add(
                        ExecutionEvent(
                            id = "EVT-${UUID.randomUUID().toString().take(8)}",
                            projectId = projectId,
                            taskId = task.id,
                            agentId = task.ownerAgentId,
                            attemptId = task.attemptId,
                            type = "recovery",
                            message = "Recovered interrupted task '${task.title}' after app restart; moved to PAUSED",
                        ),
                    )
                    task.copy(status = WorkerTaskStatus.PAUSED, updatedAt = State.nowUtc())
                }
                WorkerTaskStatus.CANCELLING -> task.copy(status = WorkerTaskStatus.CANCELLED, updatedAt = State.nowUtc())
                else -> task
            }
        }
        st.copy(tasks = updatedTasks, events = recoveredEvents)
        }
    }

    /** Writes structured Markdown project artifacts into `<projectRoot>/files/`. */
    fun syncMarkdownArtifacts(st: ProjectAutonomousState, backend: ExecutionBackend) {
        if (st.spec.summary.isNotBlank() || st.spec.goals.isNotEmpty()) {
            backend.writeFile(filesDir, "PROJECT_SPEC.md", st.spec.toMarkdown())
        }
        if (st.spec.architectureOverview.isNotBlank()) {
            val arch = buildString {
                appendLine("# Architecture")
                appendLine()
                appendLine(st.spec.architectureOverview)
                if (st.spec.technicalConstraints.isNotEmpty()) {
                    appendLine()
                    appendLine("## Technical Constraints")
                    st.spec.technicalConstraints.forEach { appendLine("- $it") }
                }
            }
            backend.writeFile(filesDir, "ARCHITECTURE.md", arch)
        }
        if (st.decisions.isNotEmpty()) {
            val decs = buildString {
                appendLine("# Project Decisions")
                appendLine()
                st.decisions.forEach { d ->
                    appendLine("## ${d.id}: ${d.title}")
                    appendLine("- Recorded: ${d.timestamp}")
                    appendLine("- Rationale: ${d.rationale}")
                    appendLine()
                }
            }
            backend.writeFile(filesDir, "DECISIONS.md", decs)
        }
        if (st.tasks.isNotEmpty()) {
            val tasksMd = buildString {
                appendLine("# Tasks")
                appendLine()
                st.tasks.forEach { t ->
                    val mark = if (t.status == WorkerTaskStatus.ACCEPTED) "x" else " "
                    appendLine("- [$mark] **${t.id}** (${t.status.wire}) — ${t.title} [owner: ${t.ownerAgentId}]")
                    if (t.dependsOn.isNotEmpty()) appendLine("  - Depends on: ${t.dependsOn.joinToString(", ")}")
                    if (t.changedFiles.isNotEmpty()) appendLine("  - Changed files: ${t.changedFiles.joinToString(", ")}")
                }
            }
            backend.writeFile(filesDir, "TASKS.md", tasksMd)
        }
        if (st.commits.isNotEmpty()) {
            val cl = buildString {
                appendLine("# Changelog")
                appendLine()
                st.commits.reversed().forEach { c ->
                    appendLine("- `${c.sha.take(8)}` (${c.timestamp.take(10)}) [${c.branch}] ${c.message}")
                }
            }
            backend.writeFile(filesDir, "CHANGELOG.md", cl)
        }
    }
}

private val FILE_LOCKS = ConcurrentHashMap<String, Any>()

internal fun fileLockFor(file: File): Any {
    val key = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
    return FILE_LOCKS.computeIfAbsent(key) { Any() }
}

internal fun atomicWrite(dest: File, content: String) {
    val parent = dest.parentFile ?: throw ModelError("Missing parent directory for ${dest.name}")
    if (!parent.isDirectory && !parent.mkdirs()) throw ModelError("Cannot create directory ${parent.absolutePath}")
    val tmp = File.createTempFile(".aiwb-", ".tmp", parent)
    try {
        FileOutputStream(tmp).use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!tmp.renameTo(dest)) {
            dest.writeText(content, Charsets.UTF_8)
        }
    } finally {
        tmp.delete()
    }
}

internal fun backupCorrupt(file: File) {
    if (!file.isFile) return
    val backup = File(file.parentFile, "${file.name}.corrupt-${System.currentTimeMillis()}")
    runCatching { file.copyTo(backup, overwrite = true) }
}
