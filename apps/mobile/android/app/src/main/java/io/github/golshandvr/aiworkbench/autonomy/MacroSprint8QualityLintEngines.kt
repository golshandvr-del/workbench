package io.github.golshandvr.aiworkbench.autonomy

import java.io.File

// ============================================================================
// MACRO-SPRINT 8 — GROUP B: Advanced Code Quality & Static Linters
// MS8-06: Long File & God-Class Modularization Splitter Advisor
// MS8-07: Hardcoded IPv4 / Localhost Binding Scanner
// MS8-08: Empty Catch Block & Swallowed Exception Detector
// MS8-09: Commented-Out Code Block Detector
// MS8-10: Trailing Whitespace & Line-Ending Consistency Checker
// ============================================================================

/**
 * MS8-06: Long File & God-Class Modularization Splitter Advisor.
 */
object FileModularizationAdvisor {
    data class SplitSuggestion(val file: String, val lineCount: Int, val topLevelTypes: List<String>)

    private val TYPE_RE = Regex("""^(?:data\s+|sealed\s+|enum\s+)?(?:class|object|interface)\s+([A-Za-z0-9_]+)""")

    fun analyze(workspaceDir: File, maxLines: Int = 400): List<SplitSuggestion> {
        val out = mutableListOf<SplitSuggestion>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
                if (lines.size > maxLines) {
                    val types = lines.mapNotNull { TYPE_RE.find(it.trim())?.groupValues?.getOrNull(1) }
                    out.add(SplitSuggestion(f.relativeTo(workspaceDir).path.replace('\\', '/'), lines.size, types))
                }
            }
        return out.sortedByDescending { it.lineCount }
    }
}

/**
 * MS8-07: Hardcoded IPv4 / Localhost Binding Scanner.
 */
object HardcodedIpScannerEngine {
    data class IpHit(val file: String, val lineNumber: Int, val ip: String)

    private val IPV4_RE = Regex("""\b(?:(?:25[0-5]|2[0-4]\d|[01]?\d\d?)\.){3}(?:25[0-5]|2[0-4]\d|[01]?\d\d?)\b""")

    fun scan(workspaceDir: File): List<IpHit> {
        val out = mutableListOf<IpHit>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "ts", "js") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    IPV4_RE.findAll(line).forEach { m ->
                        val ip = m.value
                        if (ip != "127.0.0.1" && ip != "0.0.0.0") {
                            out.add(IpHit(rel, idx + 1, ip))
                        }
                    }
                }
            }
        return out
    }
}

/**
 * MS8-08: Empty Catch Block & Swallowed Exception Detector.
 */
object SwallowedExceptionDetector {
    data class SwallowedHit(val file: String, val lineNumber: Int, val snippet: String)

    private val EMPTY_CATCH_RE = Regex("""catch\s*\([^)]*\)\s*\{\s*\}""")

    fun scan(workspaceDir: File): List<SwallowedHit> {
        val out = mutableListOf<SwallowedHit>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    if (EMPTY_CATCH_RE.containsMatchIn(line)) {
                        out.add(SwallowedHit(rel, idx + 1, line.trim().take(100)))
                    }
                }
            }
        return out
    }
}

/**
 * MS8-09: Commented-Out Code Block Detector.
 */
object CommentedCodeDetectorEngine {
    data class CommentedBlock(val file: String, val startLine: Int, val lineCount: Int)

    private val CODE_COMMENT_RE = Regex("""^\s*//\s*(?:val|var|fun|if|for|while|return|class)\b""")

    fun scan(workspaceDir: File, minConsecutive: Int = 5): List<CommentedBlock> {
        val out = mutableListOf<CommentedBlock>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
                var streak = 0
                var start = 0
                lines.forEachIndexed { idx, line ->
                    if (CODE_COMMENT_RE.containsMatchIn(line)) {
                        if (streak == 0) start = idx + 1
                        streak++
                    } else {
                        if (streak >= minConsecutive) out.add(CommentedBlock(rel, start, streak))
                        streak = 0
                    }
                }
                if (streak >= minConsecutive) out.add(CommentedBlock(rel, start, streak))
            }
        return out
    }
}

/**
 * MS8-10: Trailing Whitespace & Line-Ending Consistency Checker.
 */
object LineEndingConsistencyChecker {
    data class LineEndingReport(val filesChecked: Int, val mixedCrlfFiles: List<String>, val trailingSpaceLines: Int)

    fun check(workspaceDir: File): LineEndingReport {
        val files = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "md", "yml", "yaml") && !it.path.contains(".git") }
            .toList()
        val mixed = mutableListOf<String>()
        var trailing = 0
        for (f in files) {
            val raw = runCatching { f.readText() }.getOrDefault("")
            if (raw.contains("\r\n") && raw.replace("\r\n", "").contains("\n")) {
                mixed.add(f.relativeTo(workspaceDir).path.replace('\\', '/'))
            }
            trailing += raw.lines().count { it.endsWith(" ") || it.endsWith("\t") }
        }
        return LineEndingReport(files.size, mixed, trailing)
    }
}
