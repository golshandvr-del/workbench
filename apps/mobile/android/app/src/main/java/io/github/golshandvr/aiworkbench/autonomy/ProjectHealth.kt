package io.github.golshandvr.aiworkbench.autonomy

import java.io.File

/**
 * Starter project blueprints & deterministic local Project Health Audit (v4.4.0).
 */
data class StarterBlueprint(
    val id: String,
    val title: String,
    val description: String,
    val projectInstructions: String,
    val samplePrompt: String,
)

data class ProjectHealthReport(
    val score: Int, // 0..100
    val grade: String, // HEALTHY | GOOD | NEEDS_ATTENTION
    val fileCount: Int,
    val totalLines: Int,
    val syntaxOk: Boolean,
    val jsonOk: Boolean,
    val xmlOk: Boolean,
    val specApproved: Boolean,
    val acceptedTasks: Int,
    val totalTasks: Int,
    val commitCount: Int,
    val findings: List<String>,
) {
    fun toMarkdown(): String = buildString {
        appendLine("# Project Health: $score% ($grade)")
        appendLine()
        appendLine("## Metrics")
        appendLine("- Workspace files: $fileCount ($totalLines lines of code/docs)")
        appendLine("- Specification: ${if (specApproved) "Approved" else "Not approved yet"}")
        appendLine("- Tasks completed: $acceptedTasks / $totalTasks")
        appendLine("- Local commits: $commitCount")
        appendLine()
        appendLine("## Automated Checks")
        appendLine("- Syntax check: ${if (syntaxOk) "PASSED" else "ISSUES FOUND"}")
        appendLine("- JSON validation: ${if (jsonOk) "PASSED" else "ISSUES FOUND"}")
        appendLine("- XML validation: ${if (xmlOk) "PASSED" else "ISSUES FOUND"}")
        if (findings.isNotEmpty()) {
            appendLine()
            appendLine("## Recommendations")
            findings.forEach { appendLine("- $it") }
        }
    }
}

object ProjectBlueprints {
    val ALL: List<StarterBlueprint> = listOf(
        StarterBlueprint(
            id = "android-kotlin",
            title = "Android Kotlin App",
            description = "Modern Kotlin + Material/clean architecture targeting Android.",
            projectInstructions = "Target Android (Kotlin). Keep UI modular, follow clean separation of state and views, and include unit tests.",
            samplePrompt = "Build a clean, offline-first Android app in Kotlin with intuitive UI and unit tests.",
        ),
        StarterBlueprint(
            id = "python-cli",
            title = "Python CLI / Automation Tool",
            description = "Clean Python 3 command-line utility with modular packages and tests.",
            projectInstructions = "Use Python 3 standard library where possible, type hints, clean CLI argument parsing, and unittest coverage.",
            samplePrompt = "Build a modular Python 3 CLI tool with clean error handling and automated tests.",
        ),
        StarterBlueprint(
            id = "web-app",
            title = "Web App (HTML / CSS / JS)",
            description = "Responsive, modern single-page web application with zero build bloat.",
            projectInstructions = "Build responsive, accessible HTML5/CSS3/ES6 JavaScript with clean state management and dark/light aesthetics.",
            samplePrompt = "Build a sleek responsive web application with modern UI and local storage persistence.",
        ),
        StarterBlueprint(
            id = "rest-api",
            title = "Backend REST API Service",
            description = "Structured API service with JSON schemas, validation, and tests.",
            projectInstructions = "Design clean REST endpoints, strict input validation, structured error responses, and integration tests.",
            samplePrompt = "Build a clean REST API service with JSON schema validation and automated endpoint tests.",
        ),
        StarterBlueprint(
            id = "blank",
            title = "Blank Custom Project",
            description = "Start completely from scratch with no preset constraints.",
            projectInstructions = "",
            samplePrompt = "",
        ),
    )
}

object ProjectHealthAudit {
    fun analyze(
        state: ProjectAutonomousState,
        filesDir: File,
        backend: ExecutionBackend,
    ): ProjectHealthReport {
        val files = backend.listFiles(filesDir)
        var totalLines = 0
        for (rel in files) {
            val txt = runCatching { backend.readFile(filesDir, rel) }.getOrDefault("")
            if (txt.isNotEmpty()) totalLines += txt.lines().size
        }

        val syntaxRes = if (files.isNotEmpty()) backend.runCommand(filesDir, "check-syntax") else CommandResult("check-syntax", 0, "", "")
        val jsonRes = backend.runCommand(filesDir, "validate-json")
        val xmlRes = backend.runCommand(filesDir, "validate-xml")

        val accepted = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val total = state.tasks.size
        val findings = ArrayList<String>()

        var score = 0
        if (state.spec.approved) score += 20 else findings.add("Approve your Project Specification in PM Chat.")
        if (files.isNotEmpty()) score += 20 else findings.add("No workspace files generated yet.")
        if (syntaxRes.ok) score += 25 else findings.add("Syntax issues: ${syntaxRes.stderr.take(180)}")
        if (jsonRes.ok) score += 10 else findings.add("JSON validation issues: ${jsonRes.stderr.take(180)}")
        if (xmlRes.ok) score += 10 else findings.add("XML validation issues: ${xmlRes.stderr.take(180)}")
        if (total > 0 && accepted == total) score += 10 else if (total > 0) findings.add("${total - accepted} task(s) still open.")
        if (state.commits.isNotEmpty()) score += 5 else findings.add("Create a local snapshot commit in Files & Git.")

        val grade = when {
            score >= 85 -> "HEALTHY"
            score >= 60 -> "GOOD"
            else -> "NEEDS_ATTENTION"
        }

        return ProjectHealthReport(
            score = score.coerceIn(0, 100),
            grade = grade,
            fileCount = files.size,
            totalLines = totalLines,
            syntaxOk = syntaxRes.ok,
            jsonOk = jsonRes.ok,
            xmlOk = xmlRes.ok,
            specApproved = state.spec.approved,
            acceptedTasks = accepted,
            totalTasks = total,
            commitCount = state.commits.size,
            findings = findings,
        )
    }
}
