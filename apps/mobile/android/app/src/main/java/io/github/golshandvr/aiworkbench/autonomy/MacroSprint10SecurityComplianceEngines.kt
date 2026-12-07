package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.security.MessageDigest
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 10 — GROUP C: Security, Forensics & Zero-Trust
// MS10-11: SSRF Private-IP & Metadata Endpoint Blocker
// MS10-12: Deterministic File-Integrity Tripwire Monitor
// MS10-13: Input Length & Payload DoS Guard
// MS10-14: Least-Privilege Tool-Scope Minimizer
// MS10-15: Compliance Evidence Bundle Packager
// ============================================================================

/**
 * MS10-11: SSRF Private-IP & Metadata Endpoint Blocker.
 */
object SsrfUrlGuardEngine {
    data class SsrfCheck(val allowed: Boolean, val reason: String)

    private val HOST_RE = Regex("""^https?://(?:\[([^\]]+)\]|([^/:?#]+))""", RegexOption.IGNORE_CASE)

    fun checkUrl(url: String): SsrfCheck {
        val m = HOST_RE.find(url.trim()) ?: return SsrfCheck(false, "Invalid HTTP/HTTPS URL.")
        val host = (m.groupValues[1].ifEmpty { m.groupValues[2] }).lowercase(Locale.US)
        val blocked = host == "localhost" ||
            host == "::1" ||
            host.startsWith("127.") ||
            host.startsWith("10.") ||
            host.startsWith("192.168.") ||
            host == "169.254.169.254" ||
            host.startsWith("169.254.") ||
            Regex("""^172\.(1[6-9]|2\d|3[0-1])\.""").containsMatchIn(host)
        return if (blocked) SsrfCheck(false, "Blocked SSRF target host '$host'.") else SsrfCheck(true, "Public host '$host' permitted.")
    }
}

/**
 * MS10-12: Deterministic File-Integrity Tripwire Monitor.
 */
object FileIntegrityTripwireEngine {
    private fun sha256(f: File): String =
        MessageDigest.getInstance("SHA-256").digest(f.readBytes())
            .joinToString("") { String.format(Locale.US, "%02x", it) }

    fun baseline(workspaceDir: File, watchedRelativePaths: List<String>): Map<String, String> =
        watchedRelativePaths.mapNotNull { rel ->
            val f = File(workspaceDir, rel)
            if (f.isFile) rel to sha256(f) else null
        }.toMap()

    fun detectChanges(workspaceDir: File, baselineHashes: Map<String, String>): List<String> =
        baselineHashes.entries.mapNotNull { (rel, expected) ->
            val f = File(workspaceDir, rel)
            when {
                !f.isFile -> "DELETED: $rel"
                sha256(f) != expected -> "TAMPERED: $rel"
                else -> null
            }
        }
}

/**
 * MS10-13: Input Length & Payload DoS Guard.
 */
object PayloadDosGuardEngine {
    data class GuardResult(val safe: Boolean, val reason: String)

    fun checkJsonPayload(payload: String, maxBytes: Int = 1_048_576, maxNesting: Int = 32): GuardResult {
        if (payload.toByteArray(Charsets.UTF_8).size > maxBytes) {
            return GuardResult(false, "Payload exceeds max size of $maxBytes bytes.")
        }
        var depth = 0
        for (c in payload) {
            if (c == '{' || c == '[') {
                depth++
                if (depth > maxNesting) return GuardResult(false, "JSON nesting depth exceeds $maxNesting.")
            } else if (c == '}' || c == ']') {
                depth = (depth - 1).coerceAtLeast(0)
            }
        }
        return GuardResult(true, "Payload within DoS limits.")
    }
}

/**
 * MS10-14: Least-Privilege Tool-Scope Minimizer.
 */
object ToolScopeMinimizerEngine {
    fun minimalToolsForRole(role: String): List<String> = when (role.trim().lowercase(Locale.US)) {
        "reviewer" -> listOf("list_files", "read_file", "search_files")
        "doc_writer" -> listOf("list_files", "read_file", "write_file")
        "qa_tester" -> listOf("list_files", "read_file", "write_file", "run_validation")
        else -> listOf("list_files", "read_file", "write_file", "apply_patch", "run_validation")
    }
}

/**
 * MS10-15: Compliance Evidence Bundle Packager.
 */
object ComplianceEvidencePackager {
    fun buildCertificate(
        projectName: String,
        testsPassed: Int,
        lintErrors: Int,
        securityClean: Boolean,
        sbomCount: Int,
        auditChainHeadHash: String,
    ): String = buildString {
        appendLine("# Compliance Evidence Certificate — $projectName")
        appendLine("- **Unit Tests Passed:** $testsPassed")
        appendLine("- **Static Lint Errors:** $lintErrors")
        appendLine("- **Security Scans Clean:** ${if (securityClean) "YES" else "NO"}")
        appendLine("- **CycloneDX SBOM Components:** $sbomCount")
        appendLine("- **Audit Ledger Head SHA-256:** `$auditChainHeadHash`")
    }.trim()
}
