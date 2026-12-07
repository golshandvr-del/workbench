package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 1 — GROUP B: Code Quality, Refactoring & Developer Productivity
// MS1-06: Automated Technical Debt & Complexity Radar
// MS1-07: Smart Semantic Code Search & Symbol Jump
// MS1-08: Auto-Generated API Contract & OpenAPI Spec Extractor
// MS1-09: Dead Code & Unused File Detector
// MS1-10: Automated Conventional Changelog & SemVer Bumper
// ============================================================================

/**
 * MS1-06: Automated Technical Debt & Complexity Radar.
 */
object TechDebtRadarEngine {
    data class FileDebtHotspot(
        val path: String,
        val lineCount: Int,
        val branchCount: Int,
        val todoCount: Int,
        val debtScore: Int,
        val recommendations: List<String>,
    )

    data class TechDebtReport(
        val filesAnalyzed: Int,
        val averageDebtScore: Double,
        val hotspots: List<FileDebtHotspot>,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## Technical Debt & Complexity Radar")
            appendLine("- **Files Analyzed:** $filesAnalyzed")
            appendLine("- **Avg Debt Score:** ${String.format(Locale.US, "%.1f", averageDebtScore)} / 100")
            if (hotspots.isEmpty()) {
                appendLine("- No major complexity hotspots detected.")
            } else {
                hotspots.take(8).forEach { h ->
                    appendLine("- `${h.path}` — score **${h.debtScore}** (${h.lineCount} lines, ${h.branchCount} branches, ${h.todoCount} TODOs): ${h.recommendations.joinToString("; ")}")
                }
            }
        }
    }

    private val CODE_EXTS = setOf("kt", "java", "py", "ts", "tsx", "js", "jsx", "go", "rs")
    private val BRANCH_REGEX = Regex("""\b(if|else\s+if|when|switch|for|while|catch|&&|\|\|)\b""")
    private val TODO_REGEX = Regex("""\b(TODO|FIXME|HACK|XXX)\b""")

    fun scan(workspaceDir: File): TechDebtReport {
        val codeFiles = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase(Locale.US) in CODE_EXTS && !it.path.contains(".git") && !it.path.contains("/build/") }
            .toList()
        val hotspots = mutableListOf<FileDebtHotspot>()
        var totalScore = 0
        for (f in codeFiles) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            val text = runCatching { f.readText() }.getOrDefault("")
            val lines = text.lines()
            val branches = BRANCH_REGEX.findAll(text).count()
            val todos = TODO_REGEX.findAll(text).count()
            val recs = mutableListOf<String>()
            var score = 0
            if (lines.size > 500) {
                score += 35
                recs.add("Split large file (>500 lines)")
            } else if (lines.size > 300) {
                score += 15
                recs.add("Consider modularizing (>300 lines)")
            }
            if (branches > 60) {
                score += 35
                recs.add("High cyclomatic branching ($branches)")
            } else if (branches > 30) {
                score += 15
                recs.add("Moderate branching ($branches)")
            }
            if (todos > 0) {
                score += (todos * 6).coerceAtMost(30)
                recs.add("Resolve $todos TODO/FIXME marker(s)")
            }
            val capped = score.coerceAtMost(100)
            totalScore += capped
            if (capped >= 15) {
                hotspots.add(FileDebtHotspot(rel, lines.size, branches, todos, capped, recs))
            }
        }
        val avg = if (codeFiles.isEmpty()) 0.0 else totalScore.toDouble() / codeFiles.size.toDouble()
        return TechDebtReport(codeFiles.size, avg, hotspots.sortedByDescending { it.debtScore })
    }
}

/**
 * MS1-07: Smart Semantic Code Search & Symbol Jump.
 */
object SemanticCodeSearchEngine {
    data class SearchHit(
        val path: String,
        val lineNumber: Int,
        val symbolHint: String,
        val snippet: String,
        val score: Int,
    )

    private val SYMBOL_DECL = Regex("""^\s*(class|object|interface|data\s+class|fun|def|function|export\s+function|const)\s+([A-Za-z0-9_]+)""")

    fun search(workspaceDir: File, query: String, limit: Int = 20): List<SearchHit> {
        val tokens = query.lowercase(Locale.US).split(Regex("""\s+""")).filter { it.length >= 2 }
        if (tokens.isEmpty()) return emptyList()
        val hits = mutableListOf<SearchHit>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.length() < 512_000 && !it.path.contains(".git") && !it.path.contains("/build/") }
            .forEach { file ->
                val rel = file.relativeTo(workspaceDir).path.replace('\\', '/')
                val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
                lines.forEachIndexed { idx, raw ->
                    val low = raw.lowercase(Locale.US)
                    val matchedTokens = tokens.count { low.contains(it) }
                    if (matchedTokens > 0) {
                        val decl = SYMBOL_DECL.find(raw)
                        var score = matchedTokens * 20
                        if (decl != null) score += 35
                        if (rel.lowercase(Locale.US).contains(tokens.first())) score += 15
                        hits.add(
                            SearchHit(
                                path = rel,
                                lineNumber = idx + 1,
                                symbolHint = decl?.groupValues?.getOrNull(2).orEmpty(),
                                snippet = raw.trim().take(140),
                                score = score,
                            ),
                        )
                    }
                }
            }
        return hits.sortedByDescending { it.score }.take(limit)
    }
}

/**
 * MS1-08: Auto-Generated API Contract & OpenAPI 3.0 Spec Extractor.
 */
object ApiContractExtractorEngine {
    data class DiscoveredEndpoint(
        val method: String,
        val path: String,
        val sourceFile: String,
        val lineNumber: Int,
    )

    private val PATTERNS = listOf(
        Regex("""@(GetMapping|PostMapping|PutMapping|DeleteMapping|PatchMapping)\(\s*["']([^"']+)["']"""),
        Regex("""@(GET|POST|PUT|DELETE|PATCH)\(\s*["']([^"']+)["']"""),
        Regex("""(?:app|router)\.(get|post|put|delete|patch)\(\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""@app\.route\(\s*["']([^"']+)["']"""),
    )

    fun extractEndpoints(workspaceDir: File): List<DiscoveredEndpoint> {
        val out = mutableListOf<DiscoveredEndpoint>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "js", "ts") && !it.path.contains(".git") }
            .forEach { file ->
                val rel = file.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { file.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    for (pat in PATTERNS) {
                        val m = pat.find(line) ?: continue
                        val (method, path) = if (m.groupValues.size >= 3) {
                            val rawMethod = m.groupValues[1].uppercase(Locale.US).replace("MAPPING", "")
                            rawMethod to m.groupValues[2]
                        } else {
                            "GET" to m.groupValues[1]
                        }
                        out.add(DiscoveredEndpoint(method, path, rel, idx + 1))
                        break
                    }
                }
            }
        return out.distinctBy { "${it.method}:${it.path}" }
    }

    fun generateOpenApiYaml(title: String, version: String, endpoints: List<DiscoveredEndpoint>): String = buildString {
        appendLine("openapi: 3.0.3")
        appendLine("info:")
        appendLine("  title: \"$title\"")
        appendLine("  version: \"$version\"")
        appendLine("paths:")
        if (endpoints.isEmpty()) {
            appendLine("  {}")
        } else {
            val grouped = endpoints.groupBy { it.path }
            for ((path, eps) in grouped) {
                appendLine("  \"$path\":")
                for (ep in eps) {
                    appendLine("    ${ep.method.lowercase(Locale.US)}:")
                    appendLine("      summary: \"Extracted from ${ep.sourceFile}:${ep.lineNumber}\"")
                    appendLine("      responses:")
                    appendLine("        \"200\":")
                    appendLine("          description: \"OK\"")
                }
            }
        }
    }
}

/**
 * MS1-09: Dead Code & Unused File Detector.
 */
object DeadCodeDetectorEngine {
    data class UnusedFileCandidate(
        val path: String,
        val reason: String,
    )

    private val ENTRY_NAMES = setOf("Main.kt", "MainActivity.kt", "App.kt", "index.js", "index.ts", "main.py", "app.py", "__init__.py")

    fun findUnusedFiles(workspaceDir: File): List<UnusedFileCandidate> {
        val allFiles = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "js", "ts") && !it.path.contains(".git") && !it.path.contains("/test/") }
            .toList()
        if (allFiles.size <= 1) return emptyList()
        val corpus = allFiles.associateWith { runCatching { it.readText() }.getOrDefault("") }
        val unused = mutableListOf<UnusedFileCandidate>()
        for (file in allFiles) {
            if (file.name in ENTRY_NAMES) continue
            val stem = file.nameWithoutExtension
            val referencedElsewhere = corpus.any { (other, text) ->
                other != file && text.contains(stem)
            }
            if (!referencedElsewhere) {
                val rel = file.relativeTo(workspaceDir).path.replace('\\', '/')
                unused.add(UnusedFileCandidate(rel, "Symbol/filename '$stem' has 0 references across ${allFiles.size - 1} other source file(s)."))
            }
        }
        return unused
    }
}

/**
 * MS1-10: Automated Conventional Changelog & SemVer Bumper.
 */
object SemanticReleaseEngine {
    data class SemVerPlan(
        val currentVersion: String,
        val nextVersion: String,
        val bumpKind: String, // MAJOR, MINOR, PATCH, NONE
        val changelogMarkdown: String,
    )

    fun computeNextRelease(currentVersion: String, commits: List<GitCommitRecord>): SemVerPlan {
        val parts = currentVersion.removePrefix("v").split(".").mapNotNull { it.toIntOrNull() }
        val major = parts.getOrElse(0) { 1 }
        val minor = parts.getOrElse(1) { 0 }
        val patch = parts.getOrElse(2) { 0 }

        val breaking = commits.filter { it.message.contains("BREAKING CHANGE", ignoreCase = true) || Regex("""^[a-z]+(\([^)]+\))?!:""").containsMatchIn(it.message) }
        val feats = commits.filter { it.message.startsWith("feat", ignoreCase = true) && it !in breaking }
        val fixes = commits.filter { it.message.startsWith("fix", ignoreCase = true) && it !in breaking }
        val others = commits.filter { it !in breaking && it !in feats && it !in fixes }

        val (bump, nextVer) = when {
            commits.isEmpty() -> "NONE" to "$major.$minor.$patch"
            breaking.isNotEmpty() -> "MAJOR" to "${major + 1}.0.0"
            feats.isNotEmpty() -> "MINOR" to "$major.${minor + 1}.0"
            else -> "PATCH" to "$major.$minor.${patch + 1}"
        }

        val md = buildString {
            appendLine("## v$nextVer ($bump)")
            if (breaking.isNotEmpty()) {
                appendLine("### Breaking Changes")
                breaking.forEach { appendLine("- ${it.message} (`${it.sha.take(7)}`)") }
            }
            if (feats.isNotEmpty()) {
                appendLine("### Features")
                feats.forEach { appendLine("- ${it.message} (`${it.sha.take(7)}`)") }
            }
            if (fixes.isNotEmpty()) {
                appendLine("### Fixes")
                fixes.forEach { appendLine("- ${it.message} (`${it.sha.take(7)}`)") }
            }
            if (others.isNotEmpty()) {
                appendLine("### Maintenance")
                others.forEach { appendLine("- ${it.message} (`${it.sha.take(7)}`)") }
            }
        }.trim()

        return SemVerPlan(currentVersion, nextVer, bump, md)
    }
}
