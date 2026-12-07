package io.github.golshandvr.aiworkbench.autonomy

import java.io.File

// ============================================================================
// MACRO-SPRINT 7 — GROUP B: Data Quality, Parsing & Schema Tools
// MS7-06: CSV & Tabular Dataset Integrity Validator
// MS7-07: YAML Indentation & Duplicate-Key Linter
// MS7-08: Semantic Diff Summary Generator for JSON Configs
// MS7-09: Cron Expression Validator & Humanizer
// MS7-10: Unicode & Bidirectional (BiDi) Trojan-Source Scanner
// ============================================================================

/**
 * MS7-06: CSV & Tabular Dataset Integrity Validator.
 */
object CsvIntegrityValidatorEngine {
    data class CsvReport(val rowCount: Int, val columnCount: Int, val issues: List<String>, val valid: Boolean)

    fun validate(csvText: String): CsvReport {
        val lines = csvText.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return CsvReport(0, 0, listOf("CSV is empty."), false)
        val headers = lines.first().split(",").map { it.trim() }
        val issues = mutableListOf<String>()
        if (headers.any { it.isEmpty() }) issues.add("Header contains empty column name.")
        if (headers.distinct().size != headers.size) issues.add("Header contains duplicate column names.")
        lines.drop(1).forEachIndexed { idx, row ->
            val cols = row.split(",").size
            if (cols != headers.size) issues.add("Row ${idx + 2} has $cols column(s), expected ${headers.size}.")
        }
        return CsvReport(lines.size - 1, headers.size, issues, issues.isEmpty())
    }
}

/**
 * MS7-07: YAML Indentation & Duplicate-Key Linter.
 */
object YamlDuplicateKeyLinter {
    data class YamlLintIssue(val lineNumber: Int, val rule: String, val detail: String)

    fun lint(yamlText: String): List<YamlLintIssue> {
        val issues = mutableListOf<YamlLintIssue>()
        val seenTopLevel = hashSetOf<String>()
        yamlText.lines().forEachIndexed { idx, line ->
            if (line.contains('\t')) {
                issues.add(YamlLintIssue(idx + 1, "TAB_INDENTATION", "YAML forbids tab characters for indentation."))
            }
            if (line.isNotBlank() && !line.startsWith(" ") && !line.startsWith("#") && line.contains(":")) {
                val key = line.substringBefore(":").trim()
                if (key.isNotEmpty() && !seenTopLevel.add(key)) {
                    issues.add(YamlLintIssue(idx + 1, "DUPLICATE_TOP_KEY", "Duplicate top-level YAML key '$key'."))
                }
            }
        }
        return issues
    }
}

/**
 * MS7-08: Semantic Diff Summary Generator for JSON Configs.
 */
object JsonConfigDiffEngine {
    data class ConfigDiff(val added: List<String>, val removed: List<String>, val changed: List<String>)

    fun diff(before: Map<String, Any?>, after: Map<String, Any?>): ConfigDiff {
        val added = (after.keys - before.keys).sorted()
        val removed = (before.keys - after.keys).sorted()
        val changed = (before.keys intersect after.keys).filter { before[it] != after[it] }.sorted()
        return ConfigDiff(added, removed, changed)
    }
}

/**
 * MS7-09: Cron Expression Validator & Humanizer (5-field cron).
 */
object CronExpressionValidator {
    data class CronValidation(val valid: Boolean, val summary: String)

    private val FIELD_RE = Regex("""^(\*|\*/\d+|\d+(-\d+)?(,\d+(-\d+)?)*)$""")

    fun validate(expr: String): CronValidation {
        val parts = expr.trim().split(Regex("""\s+"""))
        if (parts.size != 5) return CronValidation(false, "Expected 5 space-separated cron fields, got ${parts.size}.")
        if (parts.any { !FIELD_RE.matches(it) }) return CronValidation(false, "Invalid cron token syntax in '$expr'.")
        val summary = when (expr.trim()) {
            "0 * * * *" -> "Hourly at minute 0"
            "0 0 * * *" -> "Daily at midnight"
            else -> "Valid 5-field cron schedule ($expr)"
        }
        return CronValidation(true, summary)
    }
}

/**
 * MS7-10: Unicode & Bidirectional (BiDi) Trojan-Source Scanner (CVE-2021-42574).
 */
object BidiTrojanSourceScanner {
    data class BidiHit(val file: String, val lineNumber: Int, val codePointHex: String)

    data class BidiScanReport(val filesScanned: Int, val hits: List<BidiHit>, val clean: Boolean) {
        fun toMarkdown(): String = buildString {
            appendLine("## BiDi Trojan-Source Security Scan")
            appendLine("- **Files Scanned:** $filesScanned | **Status:** ${if (clean) "CLEAN" else "BLOCKED (${hits.size} BiDi control char(s))"}")
            hits.take(10).forEach { appendLine("- `${it.file}:${it.lineNumber}` contains invisible BiDi override `${it.codePointHex}`") }
        }
    }

    private val BIDI_OVERRIDES = setOf(
        0x202A, 0x202B, 0x202C, 0x202D, 0x202E,
        0x2066, 0x2067, 0x2068, 0x2069,
    )

    fun scan(workspaceDir: File): BidiScanReport {
        val files = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "ts", "js", "xml", "yml", "yaml") && !it.path.contains(".git") }
            .toList()
        val hits = mutableListOf<BidiHit>()
        for (f in files) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                for (ch in line) {
                    if (ch.code in BIDI_OVERRIDES) {
                        hits.add(BidiHit(rel, idx + 1, "U+${ch.code.toString(16).uppercase(java.util.Locale.US)}"))
                        break
                    }
                }
            }
        }
        return BidiScanReport(files.size, hits, hits.isEmpty())
    }
}
