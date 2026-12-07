package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale
import kotlin.math.ln

// ============================================================================
// MACRO-SPRINT 2 — GROUP B: Security, Entropy & Environment Governance
// MS2-06: High-Entropy Secret & Token Scanner
// MS2-07: .env & Configuration Completeness Validator
// MS2-08: Regex ReDoS Vulnerability Scanner
// MS2-09: Android Manifest & Permission Least-Privilege Auditor
// MS2-10: Dependency Upgrade & EOL Risk Radar
// ============================================================================

/**
 * MS2-06: High-Entropy Secret & Token Scanner (Shannon Entropy).
 */
object EntropySecretScannerEngine {
    data class EntropyHit(
        val file: String,
        val lineNumber: Int,
        val entropyBits: Double,
        val preview: String,
    )

    data class EntropyScanReport(
        val filesScanned: Int,
        val hits: List<EntropyHit>,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## High-Entropy Secret Scanner")
            appendLine("- **Files Scanned:** $filesScanned | **Suspicious Tokens:** ${hits.size}")
            hits.take(10).forEach { h ->
                appendLine("- `${h.file}:${h.lineNumber}` (H=${String.format(Locale.US, "%.2f", h.entropyBits)} bits): `${h.preview}`")
            }
        }
    }

    private val LITERAL_RE = Regex("""["']([A-Za-z0-9_+/=-]{24,120})["']""")

    fun shannonEntropy(s: String): Double {
        if (s.isEmpty()) return 0.0
        val counts = HashMap<Char, Int>()
        for (c in s) counts[c] = (counts[c] ?: 0) + 1
        var h = 0.0
        val len = s.length.toDouble()
        for (cnt in counts.values) {
            val p = cnt / len
            h -= p * (ln(p) / ln(2.0))
        }
        return h
    }

    fun scan(workspaceDir: File, thresholdBits: Double = 4.3): EntropyScanReport {
        val files = workspaceDir.walkTopDown()
            .filter { it.isFile && it.length() < 512_000 && !it.path.contains(".git") && !it.path.contains("/build/") }
            .toList()
        val hits = mutableListOf<EntropyHit>()
        for (f in files) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                LITERAL_RE.findAll(line).forEach { m ->
                    val token = m.groupValues[1]
                    if (!token.contains("/") || token.startsWith("sk-") || token.startsWith("ghp_") || token.startsWith("AIza")) {
                        val h = shannonEntropy(token)
                        if (h >= thresholdBits) {
                            val masked = token.take(6) + "..." + token.takeLast(4)
                            hits.add(EntropyHit(rel, idx + 1, h, masked))
                        }
                    }
                }
            }
        }
        return EntropyScanReport(files.size, hits)
    }
}

/**
 * MS2-07: .env & Configuration Completeness Validator.
 */
object EnvConfigValidatorEngine {
    data class EnvAuditReport(
        val declaredInExample: Set<String>,
        val referencedInCode: Set<String>,
        val undocumentedVars: List<String>,
        val unusedExampleVars: List<String>,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## Environment & Config Validator")
            appendLine("- **Declared (.env.example):** ${declaredInExample.size} | **Referenced in Code:** ${referencedInCode.size}")
            if (undocumentedVars.isNotEmpty()) appendLine("- **Undocumented Vars:** ${undocumentedVars.joinToString(", ")}")
            if (unusedExampleVars.isNotEmpty()) appendLine("- **Unused Template Vars:** ${unusedExampleVars.joinToString(", ")}")
            if (undocumentedVars.isEmpty() && unusedExampleVars.isEmpty()) appendLine("- Environment configuration is fully synchronized.")
        }
    }

    private val CODE_ENV_RE = Regex("""(?:System\.getenv|os\.environ\.get|os\.getenv|process\.env\.)\s*\(?["']?([A-Z][A-Z0-9_]{2,})["']?""")

    fun validate(workspaceDir: File): EnvAuditReport {
        val exampleFile = listOf(".env.example", ".env.template", ".env.sample")
            .map { File(workspaceDir, it) }.firstOrNull { it.isFile }
        val declared = linkedSetOf<String>()
        if (exampleFile != null) {
            exampleFile.readLines().map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") && it.contains("=") }
                .forEach { declared.add(it.substringBefore("=").trim()) }
        }
        val referenced = linkedSetOf<String>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "js", "ts") && !it.path.contains(".git") }
            .forEach { f ->
                val text = runCatching { f.readText() }.getOrDefault("")
                CODE_ENV_RE.findAll(text).forEach { referenced.add(it.groupValues[1]) }
            }
        val undocumented = referenced.filter { it !in declared }.sorted()
        val unused = declared.filter { it !in referenced }.sorted()
        return EnvAuditReport(declared, referenced, undocumented, unused)
    }
}

/**
 * MS2-08: Regex ReDoS Vulnerability Scanner.
 */
object RegexRedosScannerEngine {
    data class RedosFinding(
        val file: String,
        val lineNumber: Int,
        val snippet: String,
        val reason: String,
    )

    private val NESTED_QUANTIFIER_RE = Regex("""\([^)]*[+*][^)]*\)[+*]""")

    fun scan(workspaceDir: File): List<RedosFinding> {
        val out = mutableListOf<RedosFinding>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "js", "ts") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    if ((line.contains("Regex(") || line.contains("re.compile(") || line.contains("Pattern.compile(")) &&
                        NESTED_QUANTIFIER_RE.containsMatchIn(line)
                    ) {
                        out.add(RedosFinding(rel, idx + 1, line.trim().take(120), "Nested quantifier inside regex group risks exponential ReDoS backtracking."))
                    }
                }
            }
        return out
    }
}

/**
 * MS2-09: Android Manifest & Permission Least-Privilege Auditor.
 */
object AndroidManifestSecurityAuditor {
    data class ManifestIssue(
        val severity: String,
        val rule: String,
        val detail: String,
    )

    data class ManifestAuditReport(
        val foundManifest: Boolean,
        val issues: List<ManifestIssue>,
        val score: Int,
    )

    fun audit(manifestFile: File): ManifestAuditReport {
        if (!manifestFile.isFile) return ManifestAuditReport(false, emptyList(), 100)
        val xml = runCatching { manifestFile.readText() }.getOrDefault("")
        val issues = mutableListOf<ManifestIssue>()
        if (xml.contains("android:debuggable=\"true\"")) {
            issues.add(ManifestIssue("HIGH", "DEBUGGABLE_ENABLED", "android:debuggable=\"true\" must never be hardcoded in AndroidManifest.xml."))
        }
        if (xml.contains("android:usesCleartextTraffic=\"true\"")) {
            issues.add(ManifestIssue("HIGH", "CLEARTEXT_TRAFFIC", "Cleartext HTTP traffic is globally enabled; prefer HTTPS network_security_config."))
        }
        if (xml.contains("android:allowBackup=\"true\"")) {
            issues.add(ManifestIssue("MEDIUM", "ALLOW_BACKUP_ENABLED", "android:allowBackup=\"true\" can expose app data via ADB backup."))
        }
        if (Regex("""<(?:service|receiver|provider)[^>]*android:exported="true"[^>]*>""").containsMatchIn(xml) &&
            !xml.contains("android:permission=")
        ) {
            issues.add(ManifestIssue("MEDIUM", "EXPORTED_WITHOUT_PERMISSION", "Exported background component detected without explicit android:permission."))
        }
        val penalty = issues.sumOf { if (it.severity == "HIGH") 35 else 15 }.coerceAtMost(100)
        return ManifestAuditReport(true, issues, 100 - penalty)
    }
}

/**
 * MS2-10: Dependency Upgrade & EOL Risk Radar.
 */
object DependencyFreshnessRadar {
    data class OutdatedTarget(
        val file: String,
        val component: String,
        val detectedVersion: String,
        val recommendedMinimum: String,
    )

    fun scan(workspaceDir: File): List<OutdatedTarget> {
        val out = mutableListOf<OutdatedTarget>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.name in setOf("build.gradle", "build.gradle.kts", "pyproject.toml", "package.json") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val text = runCatching { f.readText() }.getOrDefault("")
                Regex("""targetSdk(?:Version)?\s*[= ]+(\d+)""").find(text)?.let { m ->
                    val sdk = m.groupValues[1].toIntOrNull() ?: 99
                    if (sdk < 34) out.add(OutdatedTarget(rel, "Android targetSdk", "$sdk", "34+"))
                }
                Regex("""minSdk(?:Version)?\s*[= ]+(\d+)""").find(text)?.let { m ->
                    val sdk = m.groupValues[1].toIntOrNull() ?: 99
                    if (sdk < 23) out.add(OutdatedTarget(rel, "Android minSdk", "$sdk", "23+"))
                }
                Regex("""python_requires\s*=\s*["']>=3\.(\d+)""").find(text)?.let { m ->
                    val minor = m.groupValues[1].toIntOrNull() ?: 99
                    if (minor < 9) out.add(OutdatedTarget(rel, "Python", "3.$minor", "3.9+"))
                }
            }
        return out
    }
}
