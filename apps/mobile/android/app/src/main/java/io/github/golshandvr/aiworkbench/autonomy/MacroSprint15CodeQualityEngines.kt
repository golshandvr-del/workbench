package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

/**
 * Macro-Sprint 15 — Practical Codebase & Build Hygiene Engines (MS15-06 .. MS15-10)
 */

// MS15-06: Gradle & Android Manifest Consistency Auditor
data class ManifestAuditReport(
    val ok: Boolean,
    val warnings: List<String>,
)

object AndroidManifestConsistencyAuditor {
    fun audit(manifestXml: String, usesNetworkClient: Boolean): ManifestAuditReport {
        val warnings = ArrayList<String>()
        if (usesNetworkClient && !manifestXml.contains("android.permission.INTERNET")) {
            warnings.add("Network client detected but android.permission.INTERNET is missing in AndroidManifest.xml.")
        }
        val activityMatches = Regex("<activity\\b[^>]*>").findAll(manifestXml).toList()
        for (m in activityMatches) {
            if (!m.value.contains("android:exported=")) {
                warnings.add("Activity declaration is missing explicit android:exported attribute (required on Android 12+).")
                break
            }
        }
        if (manifestXml.contains("android:usesCleartextTraffic=\"true\"")) {
            warnings.add("android:usesCleartextTraffic=\"true\" is enabled; restrict cleartext HTTP to debug builds.")
        }
        return ManifestAuditReport(warnings.isEmpty(), warnings)
    }
}

// MS15-07: Dead Import & Unused Resource Detector
data class UnusedImportReport(
    val unusedImports: List<String>,
)

object DeadImportDetector {
    private val IMPORT_REGEX = Regex("^import\\s+([A-Za-z0-9_.]+)(?:\\s+as\\s+([A-Za-z0-9_]+))?\\s*$", RegexOption.MULTILINE)

    fun scanKotlinSource(source: String): UnusedImportReport {
        val bodyWithoutImports = source.lines().filterNot { it.trimStart().startsWith("import ") }.joinToString("\n")
        val unused = ArrayList<String>()
        for (m in IMPORT_REGEX.findAll(source)) {
            val fqn = m.groupValues[1]
            if (fqn.endsWith(".*")) continue
            val symbol = m.groupValues[2].ifBlank { fqn.substringAfterLast('.') }
            val symbolRegex = Regex("\\b${Regex.escape(symbol)}\\b")
            if (!symbolRegex.containsMatchIn(bodyWithoutImports)) {
                unused.add(fqn)
            }
        }
        return UnusedImportReport(unused)
    }
}

// MS15-08: Hardcoded Secret & Token Pattern Scanner
data class SecretScanHit(
    val filePath: String,
    val ruleName: String,
    val maskedMatch: String,
)

object HardcodedSecretScanner {
    private val RULES = listOf(
        "GITHUB_PAT" to Regex("\\b(?:ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})\\b"),
        "OPENAI_OR_API_KEY" to Regex("\\bsk-[A-Za-z0-9_-]{20,}\\b"),
        "AWS_ACCESS_KEY" to Regex("\\bAKIA[0-9A-Z]{16}\\b"),
        "PRIVATE_KEY_HEADER" to Regex("-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----"),
    )

    fun scanFiles(files: Map<String, String>): List<SecretScanHit> {
        val hits = ArrayList<SecretScanHit>()
        for ((path, content) in files) {
            for ((rule, regex) in RULES) {
                for (m in regex.findAll(content)) {
                    val raw = m.value
                    val masked = if (raw.length > 10) "${raw.take(6)}***${raw.takeLast(3)}" else "***"
                    hits.add(SecretScanHit(path, rule, masked))
                }
            }
        }
        return hits
    }
}

// MS15-09: API Backward-Compatibility Diff Guard
data class ApiCompatibilityReport(
    val compatible: Boolean,
    val removedSignatures: List<String>,
    val addedSignatures: List<String>,
)

object ApiCompatibilityDiffGuard {
    private val PUBLIC_FUN_REGEX = Regex("^\\s*(?:public\\s+)?fun\\s+([A-Za-z0-9_]+\\s*\\([^)]*\\))", RegexOption.MULTILINE)

    fun compareKotlinApi(oldSource: String, newSource: String): ApiCompatibilityReport {
        val oldFuns = PUBLIC_FUN_REGEX.findAll(oldSource).map { it.groupValues[1].replace(Regex("\\s+"), " ").trim() }.toSet()
        val newFuns = PUBLIC_FUN_REGEX.findAll(newSource).map { it.groupValues[1].replace(Regex("\\s+"), " ").trim() }.toSet()
        val removed = (oldFuns - newFuns).sorted()
        val added = (newFuns - oldFuns).sorted()
        return ApiCompatibilityReport(removed.isEmpty(), removed, added)
    }
}

// MS15-10: Deterministic Test-Coverage Gap Finder
data class CoverageGapReport(
    val totalMainModules: Int,
    val coveredModules: Int,
    val uncoveredModules: List<String>,
    val coveragePercent: Int,
)

object TestCoverageGapFinder {
    fun analyze(mainFiles: List<String>, testFiles: List<String>): CoverageGapReport {
        val mainNames = mainFiles
            .map { it.substringAfterLast('/').removeSuffix(".kt") }
            .filter { it.isNotBlank() && !it.endsWith("Activity") }
            .distinct()
        val testBlob = testFiles.joinToString(" ").lowercase(Locale.US)
        val uncovered = mainNames.filter { name ->
            !testBlob.contains(name.lowercase(Locale.US))
        }.sorted()
        val covered = mainNames.size - uncovered.size
        val pct = if (mainNames.isEmpty()) 100 else ((covered * 100) / mainNames.size).coerceIn(0, 100)
        return CoverageGapReport(mainNames.size, covered, uncovered, pct)
    }
}
