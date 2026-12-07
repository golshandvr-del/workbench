package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 5 — GROUP B: Developer Tools & Advanced Testing
// MS5-06: Automated Golden-File Snapshot Diff Engine
// MS5-07: Test Coverage Gap Prioritizer
// MS5-08: Regex Pattern Testbench & Edge-Case Simulator
// MS5-09: Mock HTTP Fixture Generator from Endpoints
// MS5-10: Git Commit Message Conventional-Commits Linter
// ============================================================================

/**
 * MS5-06: Automated Golden-File Snapshot Diff Engine.
 */
object GoldenSnapshotDiffEngine {
    data class DiffResult(val matches: Boolean, val diffLines: List<String>)

    fun diff(expected: String, actual: String): DiffResult {
        val exp = expected.lines()
        val act = actual.lines()
        if (exp == act) return DiffResult(true, emptyList())
        val out = mutableListOf<String>()
        val maxLen = maxOf(exp.size, act.size)
        for (i in 0 until maxLen) {
            val e = exp.getOrNull(i)
            val a = act.getOrNull(i)
            if (e != a) {
                if (e != null) out.add("- L${i + 1}: $e")
                if (a != null) out.add("+ L${i + 1}: $a")
            }
        }
        return DiffResult(false, out)
    }
}

/**
 * MS5-07: Test Coverage Gap Prioritizer.
 */
object TestCoverageGapPrioritizer {
    data class UntestedFileGap(val path: String, val lineCount: Int, val priority: String)

    data class CoverageGapReport(val productionFiles: Int, val testedFiles: Int, val gaps: List<UntestedFileGap>) {
        fun toMarkdown(): String = buildString {
            appendLine("## Test Coverage Gap Prioritizer")
            appendLine("- **Production Files:** $productionFiles | **Matched Tests:** $testedFiles | **Gaps:** ${gaps.size}")
            gaps.take(10).forEach { appendLine("- **[${it.priority}]** `${it.path}` (${it.lineCount} lines)") }
        }
    }

    fun analyze(workspaceDir: File): CoverageGapReport {
        val all = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "py") && !it.path.contains(".git") && !it.path.contains("/build/") }
            .toList()
        val testCorpus = all.filter { it.name.contains("Test") || it.name.startsWith("test_") }
            .joinToString("\n") { it.nameWithoutExtension + " " + runCatching { it.readText() }.getOrDefault("") }
        val prod = all.filterNot { it.name.contains("Test") || it.name.startsWith("test_") }
        val gaps = mutableListOf<UntestedFileGap>()
        for (f in prod) {
            val stem = f.nameWithoutExtension
            if (!testCorpus.contains(stem)) {
                val lines = runCatching { f.readLines().size }.getOrDefault(0)
                val prio = when {
                    lines >= 200 -> "HIGH"
                    lines >= 80 -> "MEDIUM"
                    else -> "LOW"
                }
                gaps.add(UntestedFileGap(f.relativeTo(workspaceDir).path.replace('\\', '/'), lines, prio))
            }
        }
        return CoverageGapReport(prod.size, prod.size - gaps.size, gaps.sortedByDescending { it.lineCount })
    }
}

/**
 * MS5-08: Regex Pattern Testbench & Edge-Case Simulator.
 */
object RegexTestbenchEngine {
    data class TestbenchReport(
        val validRegex: Boolean,
        val errorMessage: String?,
        val passedPositive: Int,
        val failedPositive: List<String>,
        val passedNegative: Int,
        val failedNegative: List<String>,
    )

    fun run(pattern: String, shouldMatch: List<String>, shouldNotMatch: List<String>): TestbenchReport {
        val re = runCatching { Regex(pattern) }.getOrElse {
            return TestbenchReport(false, it.message, 0, shouldMatch, 0, shouldNotMatch)
        }
        val failPos = shouldMatch.filterNot { re.containsMatchIn(it) }
        val failNeg = shouldNotMatch.filter { re.containsMatchIn(it) }
        return TestbenchReport(
            validRegex = true,
            errorMessage = null,
            passedPositive = shouldMatch.size - failPos.size,
            failedPositive = failPos,
            passedNegative = shouldNotMatch.size - failNeg.size,
            failedNegative = failNeg,
        )
    }
}

/**
 * MS5-09: Mock HTTP Fixture Generator from Endpoints.
 */
object MockHttpFixtureGenerator {
    fun generateMockJson(endpoints: List<ApiContractExtractorEngine.DiscoveredEndpoint>): String = buildString {
        appendLine("{")
        endpoints.forEachIndexed { idx, ep ->
            val comma = if (idx < endpoints.lastIndex) "," else ""
            appendLine("  \"${ep.method} ${ep.path}\": { \"status\": 200, \"body\": { \"ok\": true, \"source\": \"${ep.sourceFile}\" } }$comma")
        }
        appendLine("}")
    }.trim()
}

/**
 * MS5-10: Git Commit Message Conventional-Commits Linter.
 */
object ConventionalCommitLinter {
    data class LintResult(val valid: Boolean, val errors: List<String>)

    private val HEADER_RE = Regex("""^(feat|fix|docs|style|refactor|perf|test|build|ci|chore|revert)(\([a-z0-9._/-]+\))?!?: .+$""")

    fun lint(message: String): LintResult {
        val firstLine = message.lines().firstOrNull().orEmpty().trim()
        val errors = mutableListOf<String>()
        if (firstLine.isEmpty()) errors.add("Commit header cannot be empty.")
        if (firstLine.length > 72) errors.add("Commit header exceeds 72 characters (${firstLine.length}).")
        if (!HEADER_RE.matches(firstLine)) errors.add("Header must follow 'type(scope): description' Conventional Commits format.")
        if (firstLine.endsWith(".")) errors.add("Commit header should not end with a trailing period.")
        return LintResult(errors.isEmpty(), errors)
    }
}
