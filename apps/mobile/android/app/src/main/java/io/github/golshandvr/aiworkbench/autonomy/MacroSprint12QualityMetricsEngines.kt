package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 12 — GROUP B: Code Quality & Architectural Metrics
// MS12-06: Exception Hierarchy & Specific-Catch Auditor
// MS12-07: File Naming Convention Enforcer (Kotlin/Python)
// MS12-08: XML Resource Duplicate-ID & Empty-String Auditor
// MS12-09: Function Cognitive Complexity Estimator
// MS12-10: Public Constant & Enum Wire Integrity Checker
// ============================================================================

/**
 * MS12-06: Exception Hierarchy & Specific-Catch Auditor.
 */
object GenericCatchAuditorEngine {
    data class BroadCatchHit(val file: String, val lineNumber: Int, val snippet: String)

    private val BROAD_RE = Regex("""catch\s*\(\s*[A-Za-z0-9_]+\s*:\s*(?:Throwable|Error)\s*\)""")

    fun scan(workspaceDir: File): List<BroadCatchHit> {
        val out = mutableListOf<BroadCatchHit>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    if (BROAD_RE.containsMatchIn(line)) out.add(BroadCatchHit(rel, idx + 1, line.trim().take(100)))
                }
            }
        return out
    }
}

/**
 * MS12-07: File Naming Convention Enforcer (Kotlin PascalCase, Python snake_case).
 */
object FileNamingConventionAuditor {
    data class NamingViolation(val path: String, val expectedStyle: String)

    private val PASCAL_RE = Regex("""^[A-Z][A-Za-z0-9]*$""")
    private val SNAKE_RE = Regex("""^[a-z_][a-z0-9_]*$""")

    fun audit(workspaceDir: File): List<NamingViolation> {
        val out = mutableListOf<NamingViolation>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && !it.path.contains(".git") && !it.path.contains("/build/") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                when (f.extension.lowercase(Locale.US)) {
                    "kt" -> if (!PASCAL_RE.matches(f.nameWithoutExtension)) out.add(NamingViolation(rel, "PascalCase.kt"))
                    "py" -> if (!SNAKE_RE.matches(f.nameWithoutExtension)) out.add(NamingViolation(rel, "snake_case.py"))
                }
            }
        return out
    }
}

/**
 * MS12-08: XML Resource Duplicate-ID & Empty-String Auditor.
 */
object XmlResourceHygieneAuditor {
    data class XmlIssue(val rule: String, val key: String)

    private val STR_ENTRY_RE = Regex("""<string\s+name="([^"]+)"[^>]*>(.*?)</string>""")

    fun auditStringsXml(xmlText: String): List<XmlIssue> {
        val seen = hashSetOf<String>()
        val issues = mutableListOf<XmlIssue>()
        STR_ENTRY_RE.findAll(xmlText).forEach { m ->
            val key = m.groupValues[1]
            val value = m.groupValues[2].trim()
            if (!seen.add(key)) issues.add(XmlIssue("DUPLICATE_STRING_KEY", key))
            if (value.isEmpty()) issues.add(XmlIssue("EMPTY_STRING_VALUE", key))
        }
        return issues
    }
}

/**
 * MS12-09: Function Cognitive Complexity Estimator.
 */
object CognitiveComplexityEngine {
    data class FileComplexity(val path: String, val cognitiveScore: Int)

    private val CONTROL_RE = Regex("""\b(if|else\s+if|when|for|while|catch)\b""")

    fun scoreCode(code: String): Int {
        var depth = 0
        var score = 0
        for (line in code.lines()) {
            val t = line.trim()
            if (t.startsWith("//")) continue
            val hits = CONTROL_RE.findAll(t).count()
            if (hits > 0) score += hits * (1 + depth)
            depth = (depth + t.count { it == '{' } - t.count { it == '}' }).coerceAtLeast(0)
        }
        return score
    }

    fun rankWorkspace(workspaceDir: File, limit: Int = 10): List<FileComplexity> =
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .map { f -> FileComplexity(f.relativeTo(workspaceDir).path.replace('\\', '/'), scoreCode(runCatching { f.readText() }.getOrDefault(""))) }
            .sortedByDescending { it.cognitiveScore }
            .take(limit)
            .toList()
}

/**
 * MS12-10: Public Constant & Enum Wire Integrity Checker.
 */
object EnumWireIntegrityChecker {
    data class WireCheck(val valid: Boolean, val errors: List<String>)

    private val WIRE_RE = Regex("""^[a-z][a-z0-9_]*$""")

    fun validateWires(wires: List<String>): WireCheck {
        val errors = mutableListOf<String>()
        val seen = hashSetOf<String>()
        wires.forEach { w ->
            if (!WIRE_RE.matches(w)) errors.add("Invalid wire token '$w' (must be lowercase snake_case).")
            if (!seen.add(w)) errors.add("Duplicate wire token '$w'.")
        }
        return WireCheck(errors.isEmpty(), errors)
    }
}
