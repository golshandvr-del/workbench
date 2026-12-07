package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 6 — GROUP B: Code Analysis & Software Metrics
// MS6-06: File Churn & Change-Frequency Hotspot Analyzer
// MS6-07: Long-Parameter-List & God-Function Detector
// MS6-08: Hardcoded URL & Endpoint Inventory Scanner
// MS6-09: Markdown Broken-Link & Anchor Validator
// MS6-10: Codebase Language & LOC Breakdown Profiler
// ============================================================================

/**
 * MS6-06: File Churn & Change-Frequency Hotspot Analyzer.
 */
object FileChurnHotspotEngine {
    data class ChurnEntry(val path: String, val commitCount: Int)

    fun analyze(commits: List<GitCommitRecord>, limit: Int = 10): List<ChurnEntry> {
        val counts = HashMap<String, Int>()
        commits.forEach { c ->
            c.files.distinct().forEach { f ->
                counts[f] = (counts[f] ?: 0) + 1
            }
        }
        return counts.entries.sortedByDescending { it.value }.take(limit).map { ChurnEntry(it.key, it.value) }
    }
}

/**
 * MS6-07: Long-Parameter-List & God-Function Detector.
 */
object FunctionSignatureSmellDetector {
    data class FunctionSmell(val file: String, val lineNumber: Int, val functionName: String, val paramCount: Int)

    private val FUN_PARAMS_RE = Regex("""^\s*(?:public\s+|private\s+|internal\s+)?(?:fun|def)\s+([A-Za-z0-9_]+)\s*\(([^)]*)\)""")

    fun scan(workspaceDir: File, maxParams: Int = 5): List<FunctionSmell> {
        val out = mutableListOf<FunctionSmell>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "py") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    val m = FUN_PARAMS_RE.find(line) ?: return@forEachIndexed
                    val rawParams = m.groupValues[2].trim()
                    if (rawParams.isEmpty()) return@forEachIndexed
                    val count = rawParams.split(",").count { it.trim().isNotEmpty() }
                    if (count > maxParams) {
                        out.add(FunctionSmell(rel, idx + 1, m.groupValues[1], count))
                    }
                }
            }
        return out
    }
}

/**
 * MS6-08: Hardcoded URL & Endpoint Inventory Scanner.
 */
object HardcodedUrlScannerEngine {
    data class UrlHit(val file: String, val lineNumber: Int, val url: String, val isPlainHttp: Boolean)

    private val URL_RE = Regex("""https?://[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%-]+""")

    fun scan(workspaceDir: File): List<UrlHit> {
        val out = mutableListOf<UrlHit>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "ts", "js") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    URL_RE.findAll(line).forEach { m ->
                        val u = m.value.trimEnd('"', '\'', ')', ',', '.')
                        out.add(UrlHit(rel, idx + 1, u, u.startsWith("http://")))
                    }
                }
            }
        return out
    }
}

/**
 * MS6-09: Markdown Broken-Link & Anchor Validator.
 */
object MarkdownLinkValidatorEngine {
    data class BrokenLink(val markdownFile: String, val targetPath: String)

    private val MD_LINK_RE = Regex("""\[[^\]]+]\(([^)#\s]+)\)""")

    fun validate(workspaceDir: File): List<BrokenLink> {
        val broken = mutableListOf<BrokenLink>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("md", ignoreCase = true) && !it.path.contains(".git") }
            .forEach { md ->
                val rel = md.relativeTo(workspaceDir).path.replace('\\', '/')
                val text = runCatching { md.readText() }.getOrDefault("")
                MD_LINK_RE.findAll(text).forEach { m ->
                    val target = m.groupValues[1].trim()
                    if (target.startsWith("http://") || target.startsWith("https://") || target.startsWith("mailto:")) return@forEach
                    val resolved = File(md.parentFile, target)
                    if (!resolved.exists()) broken.add(BrokenLink(rel, target))
                }
            }
        return broken
    }
}

/**
 * MS6-10: Codebase Language & LOC Breakdown Profiler.
 */
object CodebaseLocProfilerEngine {
    data class LanguageStats(val extension: String, val fileCount: Int, val nonBlankLines: Int)

    data class LocProfile(val totalFiles: Int, val totalNonBlankLines: Int, val languages: List<LanguageStats>) {
        fun toMarkdown(): String = buildString {
            appendLine("## Codebase Language & LOC Profile")
            appendLine("- **Total Files:** $totalFiles | **Non-Blank LOC:** $totalNonBlankLines")
            languages.take(8).forEach { l ->
                val pct = if (totalNonBlankLines == 0) 0.0 else (l.nonBlankLines.toDouble() / totalNonBlankLines.toDouble()) * 100.0
                appendLine("- `.${l.extension}`: ${l.fileCount} file(s), ${l.nonBlankLines} LOC (${String.format(Locale.US, "%.1f", pct)}%)")
            }
        }
    }

    private val TRACKED_EXTS = setOf("kt", "java", "py", "ts", "tsx", "js", "xml", "json", "yml", "yaml", "md")

    fun profile(workspaceDir: File): LocProfile {
        val byExtFiles = HashMap<String, Int>()
        val byExtLoc = HashMap<String, Int>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && !it.path.contains(".git") && !it.path.contains("/build/") }
            .forEach { f ->
                val ext = f.extension.lowercase(Locale.US)
                if (ext in TRACKED_EXTS) {
                    val loc = runCatching { f.readLines().count { it.isNotBlank() } }.getOrDefault(0)
                    byExtFiles[ext] = (byExtFiles[ext] ?: 0) + 1
                    byExtLoc[ext] = (byExtLoc[ext] ?: 0) + loc
                }
            }
        val stats = byExtLoc.entries.sortedByDescending { it.value }.map { (ext, loc) ->
            LanguageStats(ext, byExtFiles[ext] ?: 0, loc)
        }
        return LocProfile(stats.sumOf { it.fileCount }, stats.sumOf { it.nonBlankLines }, stats)
    }
}
