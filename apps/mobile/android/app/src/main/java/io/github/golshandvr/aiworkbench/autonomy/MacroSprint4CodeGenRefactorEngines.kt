package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 4 — GROUP A: Code Generation, Refactoring & Static Intelligence
// MS4-01: Duplicate Code & Clone Block Detector
// MS4-02: Magic Number & Hardcoded Constant Extractor
// MS4-03: Deep Nesting & Arrow-Code Flattening Advisor
// MS4-04: Breaking Public API Signature Diff Checker
// MS4-05: Smart Import Hygiene & Wildcard Cleaner
// ============================================================================

/**
 * MS4-01: Duplicate Code & Clone Block Detector (normalized N-line window hashing).
 */
object CodeCloneDetectorEngine {
    data class CloneGroup(
        val snippetPreview: String,
        val occurrences: List<String>, // file:line
    )

    data class CloneReport(
        val filesScanned: Int,
        val duplicateGroups: List<CloneGroup>,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## Duplicate Code & Clone Detector")
            appendLine("- **Files Scanned:** $filesScanned | **Duplicate Block Groups:** ${duplicateGroups.size}")
            duplicateGroups.take(8).forEach { g ->
                appendLine("- `${g.snippetPreview}` -> ${g.occurrences.take(4).joinToString(", ")}")
            }
        }
    }

    fun detect(workspaceDir: File, windowLines: Int = 5): CloneReport {
        val codeFiles = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "ts", "js") && !it.path.contains(".git") && !it.path.contains("/build/") }
            .toList()
        val buckets = linkedMapOf<String, MutableList<String>>()
        val previews = hashMapOf<String, String>()
        for (f in codeFiles) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            val normLines = runCatching { f.readLines() }.getOrDefault(emptyList())
                .mapIndexed { idx, raw -> (idx + 1) to raw.trim() }
                .filter { (_, s) -> s.length >= 8 && !s.startsWith("//") && !s.startsWith("#") && !s.startsWith("import ") && !s.startsWith("package ") }
            if (normLines.size < windowLines) continue
            for (i in 0..(normLines.size - windowLines)) {
                val block = normLines.subList(i, i + windowLines).joinToString("\n") { it.second }
                val loc = "$rel:${normLines[i].first}"
                buckets.getOrPut(block) { mutableListOf() }.add(loc)
                previews.putIfAbsent(block, normLines[i].second.take(60))
            }
        }
        val groups = buckets.entries
            .filter { it.value.size >= 2 }
            .map { CloneGroup(previews[it.key].orEmpty(), it.value.distinct()) }
            .filter { it.occurrences.size >= 2 }
            .sortedByDescending { it.occurrences.size }
        return CloneReport(codeFiles.size, groups)
    }
}

/**
 * MS4-02: Magic Number & Hardcoded Constant Extractor.
 */
object MagicNumberDetectorEngine {
    data class MagicNumberHit(val file: String, val lineNumber: Int, val literal: String)

    private val NUM_RE = Regex("""(?<![A-Za-z0-9_."'])\b(\d{2,})\b(?![A-Za-z0-9_."'])""")
    private val ALLOWED = setOf("10", "16", "24", "32", "60", "64", "100", "200", "400", "401", "403", "404", "429", "500", "1000", "1024")

    fun scan(workspaceDir: File): List<MagicNumberHit> {
        val hits = mutableListOf<MagicNumberHit>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    val t = line.trim()
                    if (t.startsWith("//") || t.startsWith("#") || t.contains("const val") || t.contains("static final")) return@forEachIndexed
                    NUM_RE.findAll(t).forEach { m ->
                        val num = m.groupValues[1]
                        if (num !in ALLOWED) hits.add(MagicNumberHit(rel, idx + 1, num))
                    }
                }
            }
        return hits
    }
}

/**
 * MS4-03: Deep Nesting & Arrow-Code Flattening Advisor.
 */
object NestingDepthAnalyzerEngine {
    data class DeepNestingFile(val path: String, val maxDepth: Int, val deepestLine: Int)

    fun analyze(workspaceDir: File, thresholdDepth: Int = 5): List<DeepNestingFile> {
        val out = mutableListOf<DeepNestingFile>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "js", "ts") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                var depth = 0
                var maxD = 0
                var maxLine = 0
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    for (c in line) {
                        if (c == '{') {
                            depth++
                            if (depth > maxD) {
                                maxD = depth
                                maxLine = idx + 1
                            }
                        } else if (c == '}') {
                            depth = (depth - 1).coerceAtLeast(0)
                        }
                    }
                }
                if (maxD >= thresholdDepth) out.add(DeepNestingFile(rel, maxD, maxLine))
            }
        return out.sortedByDescending { it.maxDepth }
    }
}

/**
 * MS4-04: Breaking Public API Signature Diff Checker.
 */
object ApiBreakingChangeDetector {
    data class BreakingChangeReport(
        val removedSignatures: List<String>,
        val addedSignatures: List<String>,
        val hasBreakingChanges: Boolean,
    )

    private val PUB_SIG_RE = Regex("""^\s*(?:public\s+)?fun\s+([A-Za-z0-9_]+\s*\([^)]*\))""")

    fun extractSignatures(code: String): Set<String> =
        code.lines()
            .filterNot { it.trimStart().startsWith("private ") || it.trimStart().startsWith("internal ") }
            .mapNotNull { PUB_SIG_RE.find(it)?.groupValues?.getOrNull(1)?.replace(Regex("""\s+"""), " ") }
            .toSet()

    fun compare(oldCode: String, newCode: String): BreakingChangeReport {
        val oldSigs = extractSignatures(oldCode)
        val newSigs = extractSignatures(newCode)
        val removed = (oldSigs - newSigs).sorted()
        val added = (newSigs - oldSigs).sorted()
        return BreakingChangeReport(removed, added, removed.isNotEmpty())
    }
}

/**
 * MS4-05: Smart Import Hygiene & Wildcard Cleaner.
 */
object ImportHygieneAuditorEngine {
    data class ImportIssue(val file: String, val lineNumber: Int, val kind: String, val importLine: String)

    fun audit(workspaceDir: File): List<ImportIssue> {
        val issues = mutableListOf<ImportIssue>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val seen = hashSetOf<String>()
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, raw ->
                    val t = raw.trim()
                    if (t.startsWith("import ") || (t.startsWith("from ") && t.contains(" import "))) {
                        if (!seen.add(t)) {
                            issues.add(ImportIssue(rel, idx + 1, "DUPLICATE_IMPORT", t))
                        }
                        if (t.endsWith(".*") || t.endsWith(" import *")) {
                            issues.add(ImportIssue(rel, idx + 1, "WILDCARD_IMPORT", t))
                        }
                    }
                }
            }
        return issues
    }
}
