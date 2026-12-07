package io.github.golshandvr.aiworkbench.autonomy

import java.io.File

/**
 * Deterministic On-Device Pre-Push & Release Readiness Auditor (v5.6.0).
 *
 * Evaluates a real project workspace across 6 objective engineering gates before pushing
 * to GitHub or cutting a release:
 * 1. Task completion status
 * 2. Code syntax & delimiter validation (`check-syntax`)
 * 3. Hardcoded secret / credential leak scan across all workspace files
 * 4. GitHub Actions CI workflow presence & YAML validity (`validate-yaml`)
 * 5. Project documentation presence (`README.md` / `PROJECT_SPEC.md`)
 * 6. GitHub repository binding status
 */
data class ReadinessCheck(
    val id: String,
    val title: String,
    val passed: Boolean,
    val weight: Int,
    val detail: String,
    val isBlocker: Boolean = false,
)

data class ReleaseReadinessReport(
    val projectId: String,
    val score: Int,
    val grade: String,
    val readyToShip: Boolean,
    val checks: List<ReadinessCheck>,
) {
    fun toMarkdown(): String = buildString {
        appendLine("# Release Readiness Audit — $projectId")
        appendLine()
        appendLine("**Score:** $score / 100 (Grade **$grade**) · **Status:** ${if (readyToShip) "READY TO PUSH / SHIP" else "NEEDS ATTENTION"}")
        appendLine()
        for (c in checks) {
            val icon = if (c.passed) "PASS" else if (c.isBlocker) "BLOCKER" else "WARN"
            appendLine("- **[$icon] ${c.title}** (${if (c.passed) "+${c.weight}" else "0"}/${c.weight}): ${c.detail}")
        }
    }.trimEnd()
}

object ReleaseReadinessAuditor {
    private val SECRET_SCAN_PATTERNS = listOf(
        "GitHub PAT" to Regex("""ghp_[A-Za-z0-9_]{16,}"""),
        "GitHub Fine-Grained PAT" to Regex("""github_pat_[A-Za-z0-9_]{16,}"""),
        "OpenAI / Generic API Key" to Regex("""sk-[A-Za-z0-9_\-]{20,}"""),
        "Google API Key" to Regex("""AIza[A-Za-z0-9_\-]{20,}"""),
        "Private Key Block" to Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----"""),
    )

    fun evaluate(
        state: ProjectAutonomousState,
        filesDir: File,
        backend: ExecutionBackend,
        githubBinding: GitHubRepositoryBinding? = null,
    ): ReleaseReadinessReport {
        val checks = ArrayList<ReadinessCheck>()
        val files = backend.listFiles(filesDir)

        // 1. Task completion (25 pts)
        val total = state.tasks.size
        val done = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val failed = state.tasks.count { it.status == WorkerTaskStatus.FAILED }
        val tasksOk = total > 0 && done == total
        checks.add(
            ReadinessCheck(
                id = "tasks",
                title = "Task Completion",
                passed = tasksOk,
                weight = 25,
                detail = when {
                    total == 0 -> "No autonomous tasks planned yet."
                    tasksOk -> "All $done/$total tasks accepted."
                    else -> "$done/$total tasks accepted ($failed failed)."
                },
                isBlocker = failed > 0,
            ),
        )

        // 2. Syntax validation (20 pts)
        val syntaxRes = if (files.isNotEmpty()) backend.runCommand(filesDir, "check-syntax") else null
        val syntaxOk = syntaxRes != null && syntaxRes.ok
        checks.add(
            ReadinessCheck(
                id = "syntax",
                title = "Code Syntax Validation",
                passed = syntaxOk,
                weight = 20,
                detail = when {
                    files.isEmpty() -> "Workspace has no files yet."
                    syntaxOk -> syntaxRes?.stdout.orEmpty().ifBlank { "All ${files.size} file(s) passed syntax check." }
                    else -> syntaxRes?.stderr?.take(180).orEmpty().ifBlank { "Syntax check reported issues." }
                },
                isBlocker = files.isNotEmpty() && !syntaxOk,
            ),
        )

        // 3. Hardcoded secret leak scan (25 pts — hard security blocker!)
        val secretFindings = ArrayList<String>()
        for (rel in files) {
            val content = runCatching { backend.readFile(filesDir, rel, maxBytes = 200_000) }.getOrNull() ?: continue
            for ((label, regex) in SECRET_SCAN_PATTERNS) {
                if (regex.containsMatchIn(content)) {
                    secretFindings.add("$rel ($label)")
                }
            }
        }
        val secretsClean = secretFindings.isEmpty()
        checks.add(
            ReadinessCheck(
                id = "secrets",
                title = "Secret & Credential Leak Scan",
                passed = secretsClean,
                weight = 25,
                detail = if (secretsClean) {
                    "Scanned ${files.size} file(s) — 0 hardcoded API keys or private keys detected."
                } else {
                    "BLOCKED: Potential credential leak in ${secretFindings.take(4).joinToString(", ")}."
                },
                isBlocker = !secretsClean,
            ),
        )

        // 4. CI Workflow presence & YAML validity (15 pts)
        val workflows = files.filter { it.startsWith(".github/workflows/") && (it.endsWith(".yml") || it.endsWith(".yaml")) }
        val failedWorkflows = workflows.filter { wf -> !backend.runCommand(filesDir, "validate-yaml $wf").ok }
        val ciValid = workflows.isNotEmpty() && failedWorkflows.isEmpty()
        checks.add(
            ReadinessCheck(
                id = "ci",
                title = "GitHub Actions CI Workflow",
                passed = ciValid,
                weight = 15,
                detail = when {
                    workflows.isEmpty() -> "No .github/workflows/*.yml found — tap 'Generate CI Workflow' in GitHub sheet."
                    ciValid -> "Verified all ${workflows.size} workflow(s) (${workflows.joinToString(", ")}) with validate-yaml."
                    else -> "Workflow YAML failed validation: ${failedWorkflows.joinToString(", ")}."
                },
            ),
        )

        // 5. Documentation presence (10 pts)
        val hasDocs = files.any { it.equals("README.md", ignoreCase = true) || it.equals("PROJECT_SPEC.md", ignoreCase = true) }
        checks.add(
            ReadinessCheck(
                id = "docs",
                title = "Project Documentation",
                passed = hasDocs,
                weight = 10,
                detail = if (hasDocs) "README.md / PROJECT_SPEC.md present." else "Missing README.md or PROJECT_SPEC.md.",
            ),
        )

        // 6. GitHub remote binding (5 pts)
        val activeBinding = githubBinding?.takeIf { it.isBound }
        val bound = activeBinding != null
        checks.add(
            ReadinessCheck(
                id = "github",
                title = "GitHub Repository Binding",
                passed = bound,
                weight = 5,
                detail = if (activeBinding != null) "Bound to ${activeBinding.fullName} (${activeBinding.activeBranch})." else "Local-only project (not yet bound to GitHub).",
            ),
        )

        val score = checks.filter { it.passed }.sumOf { it.weight }.coerceIn(0, 100)
        val hasBlocker = checks.any { !it.passed && it.isBlocker }
        val grade = when {
            !secretsClean -> "F"
            score >= 95 -> "A+"
            score >= 85 -> "A"
            score >= 75 -> "B"
            score >= 60 -> "C"
            else -> "D"
        }
        return ReleaseReadinessReport(
            projectId = state.projectId,
            score = score,
            grade = grade,
            readyToShip = !hasBlocker && score >= 75,
            checks = checks,
        )
    }
}
