package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 8 — GROUP C: Security, Supply-Chain & Policy Enforcement
// MS8-11: SQL Injection String-Concatenation Scanner
// MS8-12: Unsafe WebView Configuration Auditor for Android
// MS8-13: Outbound Domain Allowlist Policy Checker
// MS8-14: JWT Structure & Expiration Inspector (minSdk 24 safe)
// MS8-15: Archive Compression Ratio (Zip-Bomb) Pre-Check Calculator
// ============================================================================

/**
 * MS8-11: SQL Injection String-Concatenation Scanner.
 */
object SqlInjectionPatternScanner {
    data class SqliFinding(val file: String, val lineNumber: Int, val snippet: String)

    private val SQLI_RE = Regex("""["']\s*(?:SELECT|INSERT|UPDATE|DELETE)\b[^"']*(?:\$\{|\$[A-Za-z_]|"\s*\+)""", RegexOption.IGNORE_CASE)

    fun scan(workspaceDir: File): List<SqliFinding> {
        val out = mutableListOf<SqliFinding>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "js", "ts") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    if (SQLI_RE.containsMatchIn(line)) out.add(SqliFinding(rel, idx + 1, line.trim().take(120)))
                }
            }
        return out
    }
}

/**
 * MS8-12: Unsafe WebView Configuration Auditor for Android.
 */
object WebViewSecurityAuditorEngine {
    data class WebViewRisk(val file: String, val rule: String, val detail: String)

    fun audit(workspaceDir: File): List<WebViewRisk> {
        val out = mutableListOf<WebViewRisk>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val text = runCatching { f.readText() }.getOrDefault("")
                if (text.contains("allowUniversalAccessFromFileURLs = true") || text.contains("setAllowUniversalAccessFromFileURLs(true)")) {
                    out.add(WebViewRisk(rel, "WEBVIEW_UNIVERSAL_FILE_ACCESS", "Universal file URL access in WebView exposes local files to XSS."))
                }
                if (text.contains("javaScriptEnabled = true") && text.contains("allowFileAccess = true")) {
                    out.add(WebViewRisk(rel, "WEBVIEW_JS_AND_FILE_ACCESS", "Disable allowFileAccess when JavaScript is enabled in WebView."))
                }
            }
        return out
    }
}

/**
 * MS8-13: Outbound Domain Allowlist Policy Checker.
 */
object DomainAllowlistPolicyEngine {
    data class PolicyDecision(val allowed: Boolean, val host: String, val reason: String)

    private val HOST_RE = Regex("""^https?://([^/:?#]+)""", RegexOption.IGNORE_CASE)

    fun check(url: String, allowedDomains: Set<String>): PolicyDecision {
        val host = HOST_RE.find(url.trim())?.groupValues?.getOrNull(1)?.lowercase(Locale.US).orEmpty()
        if (host.isEmpty()) return PolicyDecision(false, "", "Malformed URL without host.")
        val ok = allowedDomains.any { d ->
            val clean = d.trim().lowercase(Locale.US)
            host == clean || host.endsWith(".$clean")
        }
        return PolicyDecision(ok, host, if (ok) "Host '$host' is allowlisted." else "Host '$host' is not in outbound allowlist.")
    }
}

/**
 * MS8-14: JWT Structure & Expiration Inspector (pure-Kotlin Base64URL, API 24 safe).
 */
object JwtExpiryInspectorEngine {
    data class JwtReport(val wellFormed: Boolean, val algNoneHazard: Boolean, val expired: Boolean, val detail: String)

    private val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private fun decodeBase64Url(segment: String): String {
        val std = segment.replace('-', '+').replace('_', '/').let { s ->
            val rem = s.length % 4
            if (rem == 0) s else s + "=".repeat(4 - rem)
        }
        val out = java.io.ByteArrayOutputStream((std.length * 3) / 4)
        var i = 0
        while (i + 3 < std.length) {
            val c0 = B64.indexOf(std[i]); val c1 = B64.indexOf(std[i + 1])
            val c2 = if (std[i + 2] == '=') -1 else B64.indexOf(std[i + 2])
            val c3 = if (std[i + 3] == '=') -1 else B64.indexOf(std[i + 3])
            if (c0 < 0 || c1 < 0) return ""
            val n = (c0 shl 18) or (c1 shl 12) or ((if (c2 < 0) 0 else c2) shl 6) or (if (c3 < 0) 0 else c3)
            out.write((n ushr 16) and 0xFF)
            if (c2 >= 0) out.write((n ushr 8) and 0xFF)
            if (c3 >= 0) out.write(n and 0xFF)
            i += 4
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    fun inspect(jwt: String, nowEpochSeconds: Long): JwtReport {
        val parts = jwt.trim().split(".")
        if (parts.size != 3) return JwtReport(false, false, false, "JWT must have 3 dot-separated segments.")
        val header = decodeBase64Url(parts[0])
        val payload = decodeBase64Url(parts[1])
        val algNone = Regex(""""alg"\s*:\s*"none"""", RegexOption.IGNORE_CASE).containsMatchIn(header)
        val exp = Regex(""""exp"\s*:\s*(\d+)""").find(payload)?.groupValues?.getOrNull(1)?.toLongOrNull()
        val expired = exp != null && exp <= nowEpochSeconds
        val detail = when {
            algNone -> "CRITICAL: JWT specifies alg=none."
            expired -> "JWT is expired (exp=$exp <= now=$nowEpochSeconds)."
            else -> "JWT structure valid."
        }
        return JwtReport(true, algNone, expired, detail)
    }
}

/**
 * MS8-15: Archive Compression Ratio (Zip-Bomb) Pre-Check Calculator.
 */
object ZipBombRatioGuardEngine {
    data class ZipSafetyResult(val safe: Boolean, val compressionRatio: Double, val reason: String)

    fun evaluate(compressedBytes: Long, uncompressedBytes: Long, entryCount: Int, maxRatio: Double = 100.0, maxEntries: Int = 5000): ZipSafetyResult {
        val ratio = if (compressedBytes <= 0L) 0.0 else uncompressedBytes.toDouble() / compressedBytes.toDouble()
        return when {
            entryCount > maxEntries -> ZipSafetyResult(false, ratio, "Archive entry count ($entryCount) exceeds max ($maxEntries).")
            ratio > maxRatio -> ZipSafetyResult(false, ratio, "Compression ratio (${String.format(Locale.US, "%.1f", ratio)}x) exceeds Zip-Bomb threshold (${maxRatio}x).")
            else -> ZipSafetyResult(true, ratio, "Archive ratio and entry count are safe.")
        }
    }
}
