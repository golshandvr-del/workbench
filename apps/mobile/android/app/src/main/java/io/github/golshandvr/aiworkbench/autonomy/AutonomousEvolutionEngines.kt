package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.util.UUID

/**
 * Overnight Autonomous Sprint Mode (#11), Cross-Project Engineering Memory (#12),
 * Chaos & Resilience Test Generator (#13), Legacy Codebase Modernization Engine (#14),
 * and Deep Security & Threat-Model Auditor (#15) — v6.0.0.
 */

// --- #11 Overnight Autonomous Sprint Mode ---
data class OvernightSprintPolicy(
    val enabled: Boolean = false,
    val requireWifi: Boolean = true,
    val requireCharging: Boolean = true,
    val maxNightlyBudgetUsd: Double = 1.50,
    val sprintBranch: String = "aiwb/overnight-sprint",
    val autoPushPrBranch: Boolean = false,
) {
    fun toJson(): String = StrictJson.stringify(
        linkedMapOf<String, Any?>(
            "enabled" to enabled,
            "require_wifi" to requireWifi,
            "require_charging" to requireCharging,
            "max_nightly_budget_usd" to maxNightlyBudgetUsd,
            "sprint_branch" to sprintBranch,
            "auto_push_pr_branch" to autoPushPrBranch,
        ),
    )

    companion object {
        fun fromJson(raw: String): OvernightSprintPolicy {
            val m = Json.parseObj(raw)
            return OvernightSprintPolicy(
                enabled = (m["enabled"] as? Boolean) ?: false,
                requireWifi = (m["require_wifi"] as? Boolean) ?: true,
                requireCharging = (m["require_charging"] as? Boolean) ?: true,
                maxNightlyBudgetUsd = (m["max_nightly_budget_usd"] as? Number)?.toDouble() ?: 1.50,
                sprintBranch = Json.str(m["sprint_branch"]).ifEmpty { "aiwb/overnight-sprint" },
                autoPushPrBranch = (m["auto_push_pr_branch"] as? Boolean) ?: false,
            )
        }
    }
}

class OvernightPolicyStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun load(): OvernightSprintPolicy = synchronized(lock) {
        if (!file.isFile) return OvernightSprintPolicy()
        return runCatching { OvernightSprintPolicy.fromJson(file.readText(Charsets.UTF_8)) }.getOrDefault(OvernightSprintPolicy())
    }

    fun save(policy: OvernightSprintPolicy): OvernightSprintPolicy = synchronized(lock) {
        atomicWrite(file, policy.toJson())
        policy
    }
}

object OvernightSprintPlanner {
    fun evaluateConstraints(
        policy: OvernightSprintPolicy,
        isWifi: Boolean,
        isCharging: Boolean,
        currentProjectCostUsd: Double,
    ): Pair<Boolean, String> {
        if (!policy.enabled) return false to "Overnight Sprint Mode is disabled."
        if (policy.requireWifi && !isWifi) return false to "Waiting for Wi-Fi connection."
        if (policy.requireCharging && !isCharging) return false to "Waiting for device charger."
        if (currentProjectCostUsd >= policy.maxNightlyBudgetUsd) {
            return false to "Nightly budget cap (\$${String.format(Locale.US, "%.2f", policy.maxNightlyBudgetUsd)}) reached."
        }
        return true to "All overnight sprint constraints satisfied (branch: ${policy.sprintBranch})."
    }

    fun buildMorningBriefing(state: ProjectAutonomousState, policy: OvernightSprintPolicy): String {
        val done = state.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val failed = state.tasks.count { it.status == WorkerTaskStatus.FAILED }
        val heals = state.events.count { it.type == "supervisor" }
        return buildString {
            appendLine("# Morning Executive Sprint Briefing — ${state.projectId}")
            appendLine("- **Sprint Branch:** `${policy.sprintBranch}`")
            appendLine("- **Progress:** $done / ${state.tasks.size} tasks accepted ($failed failed)")
            appendLine("- **Supervisor Auto-Heals:** $heals")
            appendLine("- **Commits Recorded:** ${state.commits.size}")
            appendLine("- **Estimated Spend:** \$${String.format(Locale.US, "%.4f", state.totalCostUsd())} / \$${String.format(Locale.US, "%.2f", policy.maxNightlyBudgetUsd)}")
        }.trimEnd()
    }
}

// --- #12 Cross-Project Engineering Memory ---
data class EngineeringLesson(
    val id: String = "LES-${UUID.randomUUID().toString().take(8)}",
    val stack: String,
    val errorPattern: String,
    val rootCause: String,
    val provenFix: String,
    val sourceProjectId: String,
    val timesReused: Int = 0,
    val timestamp: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "stack" to stack,
        "error_pattern" to errorPattern,
        "root_cause" to rootCause,
        "proven_fix" to provenFix,
        "source_project_id" to sourceProjectId,
        "times_reused" to timesReused.toLong(),
        "timestamp" to timestamp,
    )

    companion object {
        fun fromMap(m: Obj): EngineeringLesson = EngineeringLesson(
            id = Json.str(m["id"]),
            stack = Json.str(m["stack"]).ifEmpty { "general" },
            errorPattern = Json.str(m["error_pattern"]),
            rootCause = Json.str(m["root_cause"]),
            provenFix = Json.str(m["proven_fix"]),
            sourceProjectId = Json.str(m["source_project_id"]),
            timesReused = Json.int(m["times_reused"]),
            timestamp = Json.str(m["timestamp"]),
        )
    }
}

class CrossProjectMemoryStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<EngineeringLesson> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["lessons"]).map { EngineeringLesson.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    fun recordLesson(lesson: EngineeringLesson): EngineeringLesson = synchronized(lock) {
        val existing = loadAll()
        val dedup = existing.filterNot { it.errorPattern.equals(lesson.errorPattern, ignoreCase = true) }
        val next = (dedup + lesson).takeLast(200)
        atomicWrite(
            file,
            StrictJson.stringify(linkedMapOf<String, Any?>("schema_version" to 1L, "lessons" to next.map { it.toMap() })),
        )
        lesson
    }

    fun recallLessonsFor(contextText: String, limit: Int = 5): List<EngineeringLesson> {
        val lower = contextText.lowercase(Locale.US)
        val tokens = lower.split(Regex("[^a-z0-9_.-]+")).filter { it.length >= 4 }.toSet()
        return loadAll()
            .map { les ->
                val target = "${les.stack} ${les.errorPattern} ${les.rootCause}".lowercase(Locale.US)
                val score = tokens.count { it in target }
                les to score
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }
}

// --- #13 Chaos & Resilience Test Generator ---
data class ChaosScenario(
    val id: String,
    val title: String,
    val category: String, // network | storage | concurrency | input | lifecycle
    val testObjective: String,
)

object ChaosTestGenerator {
    fun generateScenarios(stack: ProjectStack): List<ChaosScenario> {
        val common = listOf(
            ChaosScenario("CH-01", "Corrupt / Truncated JSON Storage Recovery", "storage", "Verify store backs up corrupt JSON and recovers cleanly without crashing."),
            ChaosScenario("CH-02", "HTTP 500 & Timeout Failover Resilience", "network", "Simulate HTTP 500 and SocketTimeoutException; assert graceful retry/failover."),
            ChaosScenario("CH-03", "Concurrent Read-Modify-Write Stress", "concurrency", "Run 8 parallel threads updating state; assert zero lost updates or races."),
            ChaosScenario("CH-04", "Oversized & Malicious Path Input Guard", "input", "Feed ../ traversal paths, empty strings, and oversized buffers; assert safe rejection."),
        )
        return when (stack) {
            ProjectStack.ANDROID_GRADLE -> common + ChaosScenario("CH-05", "Rotation & Activity Destruction Mid-Call", "lifecycle", "Verify background callbacks guard isFinishing/isDestroyed and state survives recreation.")
            else -> common
        }
    }

    fun buildChaosTask(state: ProjectAutonomousState, workspaceFiles: List<String>, qaAgentId: String = "tpl-qa"): AutonomousTask {
        val stack = CiWorkflowGenerator.detectStack(workspaceFiles)
        val scenarios = generateScenarios(stack)
        val nextNum = state.tasks.size + 1
        return AutonomousTask(
            id = "T$nextNum",
            title = "Chaos & Resilience Test Suite (${stack.label})",
            description = buildString {
                appendLine("Write deterministic chaos & resilience unit tests covering these failure scenarios:")
                scenarios.forEach { s -> appendLine("- [${s.id}] ${s.title}: ${s.testObjective}") }
                append("Run check-syntax and call complete_task.")
            },
            expectedOutput = "Runnable resilience & edge-case test suite covering all ${scenarios.size} chaos scenarios.",
            ownerAgentId = qaAgentId,
            status = WorkerTaskStatus.QUEUED,
            priority = 75,
            validationCommand = "check-syntax",
        )
    }
}

// --- #14 Legacy Codebase Modernization Engine ---
data class ModernizationFinding(
    val category: String,
    val severity: String,
    val detail: String,
    val recommendedPhase: Int,
)

data class ModernizationPlan(
    val detectedStack: ProjectStack,
    val findings: List<ModernizationFinding>,
    val phases: List<String>,
) {
    fun toMarkdown(): String = buildString {
        appendLine("# Legacy Codebase Modernization Plan (${detectedStack.label})")
        appendLine()
        appendLine("## Findings (${findings.size})")
        if (findings.isEmpty()) {
            appendLine("- No major legacy modernization blockers detected.")
        } else {
            for (f in findings) appendLine("- **[${f.severity}] ${f.category}** (Phase ${f.recommendedPhase}): ${f.detail}")
        }
        appendLine()
        appendLine("## Safe Modernization Phases")
        phases.forEachIndexed { idx, p -> appendLine("${idx + 1}. $p") }
    }.trimEnd()
}

object LegacyModernizationEngine {
    fun analyze(filesDir: File, backend: ExecutionBackend): ModernizationPlan {
        val files = backend.listFiles(filesDir)
        val stack = CiWorkflowGenerator.detectStack(files)
        val findings = ArrayList<ModernizationFinding>()

        val hasTests = files.any { it.contains("test", ignoreCase = true) }
        if (!hasTests && files.isNotEmpty()) {
            findings.add(ModernizationFinding("Missing Characterization Tests", "HIGH", "No test files found; add safety-net tests before refactoring.", 1))
        }
        val hasCi = files.any { it.startsWith(".github/workflows/") }
        if (!hasCi && files.isNotEmpty()) {
            findings.add(ModernizationFinding("Missing CI Pipeline", "MEDIUM", "No GitHub Actions workflow found; generate .github/workflows/ci.yml first.", 1))
        }
        val javaFiles = files.filter { it.endsWith(".java") }
        val ktFiles = files.filter { it.endsWith(".kt") }
        if (javaFiles.isNotEmpty() && ktFiles.isEmpty() && stack == ProjectStack.ANDROID_GRADLE) {
            findings.add(ModernizationFinding("Java-Only Android Codebase", "MEDIUM", "${javaFiles.size} Java file(s) eligible for incremental Kotlin migration.", 2))
        }
        for (rel in files.take(60)) {
            val txt = runCatching { backend.readFile(filesDir, rel, maxBytes = 60_000) }.getOrNull() ?: continue
            if (txt.contains("AsyncTask")) {
                findings.add(ModernizationFinding("Deprecated Android AsyncTask", "HIGH", "$rel uses deprecated AsyncTask; migrate to Executor/Coroutines.", 2))
            }
            if (rel.endsWith(".py") && Regex("""print\s+["']""").containsMatchIn(txt)) {
                findings.add(ModernizationFinding("Legacy Python 2 Print Syntax", "HIGH", "$rel contains Python 2 print statements.", 2))
            }
        }
        val phases = listOf(
            "Phase 1 — Safety Net: Add characterization unit tests and CI workflow before altering behavior.",
            "Phase 2 — Incremental Modernization: Replace deprecated APIs/languages module by module.",
            "Phase 3 — Verification & Hardening: Run regression tests, security audit, and Release Readiness check.",
        )
        return ModernizationPlan(stack, findings, phases)
    }
}

// --- #15 Deep Security & Threat-Model Auditor ---
data class SecurityThreatFinding(
    val strideCategory: String, // Spoofing | Tampering | Repudiation | InfoDisclosure | DoS | Elevation
    val severity: String, // CRITICAL | HIGH | MEDIUM
    val path: String,
    val title: String,
    val remediation: String,
)

data class ThreatModelReport(
    val projectId: String,
    val scannedFiles: Int,
    val findings: List<SecurityThreatFinding>,
) {
    fun toMarkdown(): String = buildString {
        appendLine("# Deep Security & STRIDE Threat-Model Report — $projectId")
        appendLine("Scanned **$scannedFiles** workspace file(s) · Findings: **${findings.size}**")
        appendLine()
        if (findings.isEmpty()) {
            appendLine("- **CLEAN:** Zero static security vulnerabilities detected across scanned files.")
        } else {
            for (f in findings) {
                appendLine("- **[${f.severity} · ${f.strideCategory}] ${f.title}** (`${f.path}`): ${f.remediation}")
            }
        }
    }.trimEnd()
}

object DeepSecurityThreatAuditor {
    private data class Rule(val stride: String, val sev: String, val title: String, val regex: Regex, val fix: String)

    private val RULES = listOf(
        Rule("InfoDisclosure", "CRITICAL", "Hardcoded Private Key", Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----"""), "Remove private key from source; load via secure Keystore/CI secret."),
        Rule("InfoDisclosure", "CRITICAL", "Hardcoded API Token", Regex("""(ghp_[A-Za-z0-9_]{16,}|github_pat_[A-Za-z0-9_]{16,}|sk-[A-Za-z0-9_\-]{20,}|AIza[A-Za-z0-9_\-]{20,})"""), "Move credential to Android Keystore or environment secret."),
        Rule("Elevation", "HIGH", "WebView JavaScript Enabled", Regex("""setJavaScriptEnabled\s*\(\s*true\s*\)"""), "Verify WebView only loads trusted HTTPS origins and disable file/universal access."),
        Rule("Tampering", "HIGH", "Potential SQL Injection via String Concatenation", Regex("""rawQuery\s*\([^)]*\+"""), "Use parameterized SQL queries with '?' selectionArgs."),
        Rule("InfoDisclosure", "HIGH", "World-Readable File Mode", Regex("""MODE_WORLD_READABLE|MODE_WORLD_WRITEABLE"""), "Use Context.MODE_PRIVATE exclusively."),
        Rule("Tampering", "MEDIUM", "Unencrypted HTTP Endpoint", Regex("""http://(?!localhost|127\.0\.0\.1|schemas\.android\.com|apache\.org|xml\.org)[A-Za-z0-9.-]+"""), "Switch external endpoints to HTTPS."),
    )

    fun audit(projectId: String, filesDir: File, backend: ExecutionBackend): ThreatModelReport {
        val files = backend.listFiles(filesDir)
        val findings = ArrayList<SecurityThreatFinding>()
        for (rel in files) {
            val content = runCatching { backend.readFile(filesDir, rel, maxBytes = 150_000) }.getOrNull() ?: continue
            for (rule in RULES) {
                if (rule.regex.containsMatchIn(content)) {
                    findings.add(SecurityThreatFinding(rule.stride, rule.sev, rel, rule.title, rule.fix))
                }
            }
        }
        return ThreatModelReport(projectId, files.size, findings)
    }
}
