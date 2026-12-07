package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 2 — GROUP A: Testing, QA & Verification Automation
// MS2-01: Smart Unit Test Skeleton Generator
// MS2-02: Mutation-Testing Weakness Probe
// MS2-03: Flaky Test & Non-Determinism Detector
// MS2-04: SQL & Database Migration Safety Auditor
// MS2-05: Contract & JSON Schema Drift Checker
// ============================================================================

/**
 * MS2-01: Smart Unit Test Skeleton Generator (Kotlin JUnit4 & Python pytest).
 */
object SmartTestGeneratorEngine {
    data class GeneratedTestStub(
        val sourceFile: String,
        val suggestedTestFile: String,
        val methodCount: Int,
        val code: String,
    )

    private val KT_FUN_RE = Regex("""^\s*(?:public\s+)?fun\s+([A-Za-z0-9_]+)\s*\(""")
    private val PY_DEF_RE = Regex("""^\s*def\s+([a-zA-Z][a-zA-Z0-9_]*)\s*\(""")

    fun generateForFile(sourceFile: File, workspaceDir: File): GeneratedTestStub {
        val rel = sourceFile.relativeTo(workspaceDir).path.replace('\\', '/')
        val lines = runCatching { sourceFile.readLines() }.getOrDefault(emptyList())
        val isPy = sourceFile.extension.equals("py", ignoreCase = true)
        val stem = sourceFile.nameWithoutExtension

        if (isPy) {
            val funcs = lines.mapNotNull { PY_DEF_RE.find(it)?.groupValues?.getOrNull(1) }
                .filterNot { it.startsWith("_") }.distinct()
            val code = buildString {
                appendLine("# Auto-generated pytest skeleton for $rel")
                appendLine("import pytest")
                appendLine()
                if (funcs.isEmpty()) {
                    appendLine("def test_${stem.lowercase(Locale.US)}_smoke():")
                    appendLine("    assert True")
                } else {
                    funcs.forEach { fn ->
                        appendLine("def test_${fn}_happy_path():")
                        appendLine("    # Arrange / Act / Assert")
                        appendLine("    assert True")
                        appendLine()
                    }
                }
            }
            return GeneratedTestStub(rel, "tests/test_${stem}.py", funcs.size, code.trim())
        } else {
            val funcs = lines.mapNotNull { KT_FUN_RE.find(it)?.groupValues?.getOrNull(1) }
                .filterNot { it.startsWith("to") && it == "toString" }.distinct()
            val testName = "${stem}GeneratedTest"
            val code = buildString {
                appendLine("import org.junit.Assert.*")
                appendLine("import org.junit.Test")
                appendLine()
                appendLine("class $testName {")
                if (funcs.isEmpty()) {
                    appendLine("    @Test fun ${stem.lowercase(Locale.US)}_smoke() { assertTrue(true) }")
                } else {
                    funcs.forEach { fn ->
                        appendLine("    @Test")
                        appendLine("    fun ${fn}_verifiesExpectedBehavior() {")
                        appendLine("        // Arrange, Act, Assert for $stem.$fn")
                        appendLine("        assertTrue(true)")
                        appendLine("    }")
                    }
                }
                appendLine("}")
            }
            return GeneratedTestStub(rel, "test/$testName.kt", funcs.size, code.trim())
        }
    }
}

/**
 * MS2-02: Mutation-Testing Weakness Probe.
 */
object MutationTestProbeEngine {
    data class MutationSite(
        val file: String,
        val lineNumber: Int,
        val operator: String,
        val suggestedMutant: String,
    )

    data class MutationReport(
        val filesScanned: Int,
        val totalSites: Int,
        val sites: List<MutationSite>,
        val estimatedRisk: String,
    )

    private val MUTANTS = listOf(
        "==" to "!=",
        ">=" to ">",
        "<=" to "<",
        "&&" to "||",
    )

    fun probe(workspaceDir: File): MutationReport {
        val codeFiles = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .toList()
        val sites = mutableListOf<MutationSite>()
        for (f in codeFiles) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("//") || trimmed.startsWith("#")) return@forEachIndexed
                for ((op, mut) in MUTANTS) {
                    if (trimmed.contains(op)) {
                        sites.add(MutationSite(rel, idx + 1, op, "Flip '$op' -> '$mut' to verify assertion strength"))
                        break
                    }
                }
            }
        }
        val risk = when {
            sites.size >= 40 -> "HIGH"
            sites.size >= 15 -> "MEDIUM"
            else -> "LOW"
        }
        return MutationReport(codeFiles.size, sites.size, sites.take(50), risk)
    }
}

/**
 * MS2-03: Flaky Test & Non-Determinism Detector.
 */
object FlakyTestDetectorEngine {
    data class FlakyFinding(
        val file: String,
        val lineNumber: Int,
        val pattern: String,
        val advice: String,
    )

    private val RULES = listOf(
        Regex("""Thread\.sleep\s*\(""") to ("THREAD_SLEEP" to "Replace Thread.sleep with deterministic CountDownLatch or virtual clock."),
        Regex("""time\.sleep\s*\(""") to ("PYTHON_SLEEP" to "Avoid wall-clock sleep in unit tests; inject a fake clock."),
        Regex("""System\.currentTimeMillis\s*\(""") to ("WALL_CLOCK" to "Inject a testable clock parameter instead of System.currentTimeMillis()."),
        Regex("""Random\s*\(\s*\)""") to ("UNSEEDED_RANDOM" to "Pass a fixed seed (e.g. Random(42)) for reproducible tests."),
        Regex("""https?://(?!localhost|127\.0\.0\.1)""") to ("LIVE_NETWORK_URL" to "Mock external HTTP calls to prevent flaky CI network failures."),
    )

    fun scan(workspaceDir: File): List<FlakyFinding> {
        val findings = mutableListOf<FlakyFinding>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && (it.name.contains("Test") || it.name.startsWith("test_")) && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    for ((re, meta) in RULES) {
                        if (re.containsMatchIn(line)) {
                            findings.add(FlakyFinding(rel, idx + 1, meta.first, meta.second))
                        }
                    }
                }
            }
        return findings
    }
}

/**
 * MS2-04: SQL & Database Migration Safety Auditor.
 */
object SqlMigrationAuditorEngine {
    data class SqlRisk(
        val file: String,
        val lineNumber: Int,
        val severity: String,
        val rule: String,
        val detail: String,
    )

    data class SqlAuditReport(
        val scannedFiles: Int,
        val risks: List<SqlRisk>,
        val safeToMigrate: Boolean,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## SQL & Schema Migration Safety Audit")
            appendLine("- **Files Scanned:** $scannedFiles | **Safe:** ${if (safeToMigrate) "YES" else "BLOCKED"}")
            if (risks.isEmpty()) appendLine("- No destructive SQL migration statements detected.")
            risks.forEach { appendLine("- **[${it.severity}]** `${it.file}:${it.lineNumber}` (${it.rule}): ${it.detail}") }
        }
    }

    private val DROP_RE = Regex("""\bDROP\s+(TABLE|DATABASE|COLUMN)\b""", RegexOption.IGNORE_CASE)
    private val TRUNC_RE = Regex("""\bTRUNCATE\s+TABLE\b""", RegexOption.IGNORE_CASE)
    private val DELETE_NO_WHERE_RE = Regex("""\bDELETE\s+FROM\s+[A-Za-z0-9_]+\s*;""", RegexOption.IGNORE_CASE)
    private val NOT_NULL_NO_DEFAULT_RE = Regex("""\bADD\s+COLUMN\b.*\bNOT\s+NULL\b""", RegexOption.IGNORE_CASE)

    fun audit(workspaceDir: File): SqlAuditReport {
        val files = workspaceDir.walkTopDown()
            .filter { it.isFile && (it.extension.equals("sql", true) || it.name.contains("Migration", true)) && !it.path.contains(".git") }
            .toList()
        val risks = mutableListOf<SqlRisk>()
        for (f in files) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                if (DROP_RE.containsMatchIn(line)) {
                    risks.add(SqlRisk(rel, idx + 1, "HIGH", "DESTRUCTIVE_DROP", "Irreversible DROP statement detected."))
                }
                if (TRUNC_RE.containsMatchIn(line)) {
                    risks.add(SqlRisk(rel, idx + 1, "HIGH", "DESTRUCTIVE_TRUNCATE", "TRUNCATE TABLE wipes all rows immediately."))
                }
                if (DELETE_NO_WHERE_RE.containsMatchIn(line)) {
                    risks.add(SqlRisk(rel, idx + 1, "HIGH", "UNBOUNDED_DELETE", "DELETE FROM without WHERE clause detected."))
                }
                if (NOT_NULL_NO_DEFAULT_RE.containsMatchIn(line) && !line.contains("DEFAULT", ignoreCase = true)) {
                    risks.add(SqlRisk(rel, idx + 1, "MEDIUM", "NOT_NULL_WITHOUT_DEFAULT", "Adding NOT NULL column without DEFAULT fails on populated tables."))
                }
            }
        }
        return SqlAuditReport(files.size, risks, risks.none { it.severity == "HIGH" })
    }
}

/**
 * MS2-05: Contract & JSON Schema Drift Checker.
 */
object JsonSchemaDriftChecker {
    data class DriftReport(
        val missingRequiredKeys: List<String>,
        val unexpectedKeys: List<String>,
        val compliant: Boolean,
    )

    fun check(expectedRequiredKeys: Set<String>, allowedOptionalKeys: Set<String>, actualPayload: Map<String, Any?>): DriftReport {
        val actualKeys = actualPayload.keys
        val missing = expectedRequiredKeys.filter { it !in actualKeys || actualPayload[it] == null }.sorted()
        val allowed = expectedRequiredKeys + allowedOptionalKeys
        val unexpected = actualKeys.filter { it !in allowed }.sorted()
        return DriftReport(missing, unexpected, missing.isEmpty() && unexpected.isEmpty())
    }
}
