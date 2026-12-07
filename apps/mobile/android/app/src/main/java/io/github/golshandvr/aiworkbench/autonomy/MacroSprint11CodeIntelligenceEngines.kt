package io.github.golshandvr.aiworkbench.autonomy

import java.io.File

// ============================================================================
// MACRO-SPRINT 11 — GROUP B: Code Intelligence & Refactoring
// MS11-06: Unused Local Variable Hint Scanner
// MS11-07: Dependency Graph Fan-In / Fan-Out Hotspot Ranker
// MS11-08: String Literal Duplication & Resource-Extraction Advisor
// MS11-09: Test Assertion Density Meter
// MS11-10: Cross-Platform Feature Parity Matrix Builder
// ============================================================================

/**
 * MS11-06: Unused Local Variable Hint Scanner.
 */
object UnusedParamHintScanner {
    data class UnusedLocalHint(val file: String, val lineNumber: Int, val variableName: String)

    private val LOCAL_VAL_RE = Regex("""^\s*val\s+([a-z][A-Za-z0-9_]{2,})\s*=""")

    fun scan(workspaceDir: File): List<UnusedLocalHint> {
        val out = mutableListOf<UnusedLocalHint>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val text = runCatching { f.readText() }.getOrDefault("")
                val lines = text.lines()
                lines.forEachIndexed { idx, line ->
                    val name = LOCAL_VAL_RE.find(line)?.groupValues?.getOrNull(1) ?: return@forEachIndexed
                    val occurrences = Regex("""\b$name\b""").findAll(text).count()
                    if (occurrences == 1) out.add(UnusedLocalHint(rel, idx + 1, name))
                }
            }
        return out
    }
}

/**
 * MS11-07: Dependency Graph Fan-In / Fan-Out Hotspot Ranker.
 */
object GraphHubRankerEngine {
    data class HubScore(val node: String, val fanIn: Int, val fanOut: Int, val totalDegree: Int)

    fun rank(edges: List<Pair<String, String>>): List<HubScore> {
        val nodes = (edges.map { it.first } + edges.map { it.second }).distinct()
        return nodes.map { n ->
            val fi = edges.count { it.second == n }
            val fo = edges.count { it.first == n }
            HubScore(n, fi, fo, fi + fo)
        }.sortedByDescending { it.totalDegree }
    }
}

/**
 * MS11-08: String Literal Duplication & Resource-Extraction Advisor.
 */
object DuplicateStringAdvisorEngine {
    data class RepeatedLiteral(val literal: String, val occurrences: Int)

    private val STR_RE = Regex(""""([^"\\]{12,80})"""")

    fun scan(workspaceDir: File, minOccurrences: Int = 3): List<RepeatedLiteral> {
        val counts = HashMap<String, Int>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val text = runCatching { f.readText() }.getOrDefault("")
                STR_RE.findAll(text).forEach { m ->
                    val v = m.groupValues[1]
                    counts[v] = (counts[v] ?: 0) + 1
                }
            }
        return counts.entries
            .filter { it.value >= minOccurrences }
            .sortedByDescending { it.value }
            .map { RepeatedLiteral(it.key, it.value) }
    }
}

/**
 * MS11-09: Test Assertion Density Meter.
 */
object TestAssertionDensityMeter {
    data class TestDensityReport(val testFiles: Int, val totalTests: Int, val totalAssertions: Int, val hollowTestFiles: List<String>) {
        fun toMarkdown(): String = buildString {
            appendLine("## Test Assertion Density")
            appendLine("- **Test Files:** $testFiles | **@Test Count:** $totalTests | **Assertions:** $totalAssertions")
            if (hollowTestFiles.isNotEmpty()) appendLine("- **Zero-Assertion Files:** ${hollowTestFiles.joinToString(", ")}")
        }
    }

    private val TEST_ANN_RE = Regex("""@Test\b""")
    private val ASSERT_RE = Regex("""\bassert[A-Z][A-Za-z0-9_]*\s*\(""")

    fun measure(workspaceDir: File): TestDensityReport {
        val files = workspaceDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith("Test.kt") && !it.path.contains(".git") }
            .toList()
        var tests = 0
        var asserts = 0
        val hollow = mutableListOf<String>()
        for (f in files) {
            val text = runCatching { f.readText() }.getOrDefault("")
            val tCount = TEST_ANN_RE.findAll(text).count()
            val aCount = ASSERT_RE.findAll(text).count()
            tests += tCount
            asserts += aCount
            if (tCount > 0 && aCount == 0) hollow.add(f.relativeTo(workspaceDir).path.replace('\\', '/'))
        }
        return TestDensityReport(files.size, tests, asserts, hollow)
    }
}

/**
 * MS11-10: Cross-Platform Feature Parity Matrix Builder.
 */
object PlatformParityMatrixEngine {
    data class ParityReport(val shared: List<String>, val mobileOnly: List<String>, val desktopOnly: List<String>, val parityPercent: Double)

    fun compare(mobileFeatures: Set<String>, desktopFeatures: Set<String>): ParityReport {
        val shared = (mobileFeatures intersect desktopFeatures).sorted()
        val mobOnly = (mobileFeatures - desktopFeatures).sorted()
        val deskOnly = (desktopFeatures - mobileFeatures).sorted()
        val union = (mobileFeatures union desktopFeatures).size
        val pct = if (union == 0) 100.0 else (shared.size.toDouble() / union.toDouble()) * 100.0
        return ParityReport(shared, mobOnly, deskOnly, pct)
    }
}
