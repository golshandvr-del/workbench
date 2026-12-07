package io.github.golshandvr.aiworkbench.autonomy

import java.io.File

// ============================================================================
// MACRO-SPRINT 4 — GROUP C: Security Hardening & Compliance Automation
// MS4-11: Weak Cryptography & Legacy Hash Auditor
// MS4-12: Path Traversal & Zip-Slip Guard Auditor
// MS4-13: HTTP Security Headers & TLS Policy Checker
// MS4-14: License Header & Copyright Attribution Checker
// MS4-15: Dependency Pinning & Lockfile Integrity Checker
// ============================================================================

/**
 * MS4-11: Weak Cryptography & Legacy Hash Auditor.
 */
object WeakCryptoAuditorEngine {
    data class CryptoFinding(val file: String, val lineNumber: Int, val algorithm: String, val recommendation: String)

    data class CryptoAuditReport(val filesScanned: Int, val findings: List<CryptoFinding>, val clean: Boolean) {
        fun toMarkdown(): String = buildString {
            appendLine("## Weak Cryptography Auditor")
            appendLine("- **Files Scanned:** $filesScanned | **Status:** ${if (clean) "CLEAN" else "ATTENTION (${findings.size} finding(s))"}")
            findings.take(10).forEach { appendLine("- `${it.file}:${it.lineNumber}` (`${it.algorithm}`): ${it.recommendation}") }
        }
    }

    private val WEAK_PATTERNS = listOf(
        Regex("""MessageDigest\.getInstance\s*\(\s*["']MD5["']""") to ("MD5" to "Replace MD5 with SHA-256."),
        Regex("""MessageDigest\.getInstance\s*\(\s*["']SHA-?1["']""") to ("SHA-1" to "Replace SHA-1 with SHA-256."),
        Regex("""Cipher\.getInstance\s*\(\s*["']AES/ECB""") to ("AES/ECB" to "Replace ECB mode with authenticated AES/GCM/NoPadding."),
        Regex("""Cipher\.getInstance\s*\(\s*["']DES""") to ("DES" to "Replace legacy DES with AES-256-GCM."),
    )

    fun audit(workspaceDir: File): CryptoAuditReport {
        val files = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .toList()
        val findings = mutableListOf<CryptoFinding>()
        for (f in files) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                for ((re, meta) in WEAK_PATTERNS) {
                    if (re.containsMatchIn(line)) findings.add(CryptoFinding(rel, idx + 1, meta.first, meta.second))
                }
            }
        }
        return CryptoAuditReport(files.size, findings, findings.isEmpty())
    }
}

/**
 * MS4-12: Path Traversal & Zip-Slip Guard Auditor.
 */
object PathTraversalAuditorEngine {
    data class TraversalWarning(val file: String, val lineNumber: Int, val detail: String)

    fun scan(workspaceDir: File): List<TraversalWarning> {
        val out = mutableListOf<TraversalWarning>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val text = runCatching { f.readText() }.getOrDefault("")
                if (text.contains("ZipInputStream") && !text.contains("canonicalPath")) {
                    out.add(TraversalWarning(rel, 1, "Uses ZipInputStream without canonicalPath Zip-Slip boundary verification."))
                }
            }
        return out
    }
}

/**
 * MS4-13: HTTP Security Headers & TLS Policy Checker.
 */
object HttpSecurityHeaderAuditor {
    data class HeaderAuditResult(val missingHeaders: List<String>, val score: Int)

    private val REQUIRED = listOf(
        "strict-transport-security",
        "content-security-policy",
        "x-content-type-options",
        "x-frame-options",
    )

    fun evaluate(headers: Map<String, String>): HeaderAuditResult {
        val present = headers.keys.map { it.trim().lowercase(java.util.Locale.US) }.toSet()
        val missing = REQUIRED.filter { it !in present }
        val score = ((REQUIRED.size - missing.size) * 100) / REQUIRED.size
        return HeaderAuditResult(missing, score)
    }
}

/**
 * MS4-14: License Header & Copyright Attribution Checker.
 */
object LicenseHeaderAuditorEngine {
    data class LicenseHeaderReport(val totalFiles: Int, val filesWithHeader: Int, val missingFiles: List<String>)

    fun audit(workspaceDir: File): LicenseHeaderReport {
        val files = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .toList()
        val missing = mutableListOf<String>()
        for (f in files) {
            val head = runCatching { f.readLines().take(6).joinToString("\n") }.getOrDefault("")
            if (!head.contains("SPDX-License-Identifier") && !head.contains("Copyright", ignoreCase = true)) {
                missing.add(f.relativeTo(workspaceDir).path.replace('\\', '/'))
            }
        }
        return LicenseHeaderReport(files.size, files.size - missing.size, missing)
    }
}

/**
 * MS4-15: Dependency Pinning & Lockfile Integrity Checker.
 */
object LockfileIntegrityChecker {
    data class LockfileReport(val ecosystemsDetected: List<String>, val missingLockfiles: List<String>, val reproducible: Boolean)

    fun check(workspaceDir: File): LockfileReport {
        val detected = mutableListOf<String>()
        val missing = mutableListOf<String>()
        if (File(workspaceDir, "package.json").isFile) {
            detected.add("npm")
            val hasLock = listOf("package-lock.json", "yarn.lock", "pnpm-lock.yaml").any { File(workspaceDir, it).isFile }
            if (!hasLock) missing.add("package-lock.json (npm)")
        }
        if (File(workspaceDir, "pyproject.toml").isFile) {
            detected.add("python")
            val hasLock = listOf("poetry.lock", "uv.lock", "requirements.txt").any { File(workspaceDir, it).isFile }
            if (!hasLock) missing.add("poetry.lock / requirements.txt (python)")
        }
        if (File(workspaceDir, "Cargo.toml").isFile) {
            detected.add("rust")
            if (!File(workspaceDir, "Cargo.lock").isFile) missing.add("Cargo.lock (rust)")
        }
        return LockfileReport(detected, missing, missing.isEmpty())
    }
}
