package io.github.golshandvr.aiworkbench.autonomy

import java.io.File

// ============================================================================
// MACRO-SPRINT 9 — GROUP C: Security, Crypto & Integrity Hardening
// MS9-11: Constant-Time Secret Comparison Utility
// MS9-12: Password & Passphrase Strength Estimator
// MS9-13: Content Security Policy (CSP) Directive Builder
// MS9-14: Symlink Escape & Boundary Path Guard
// MS9-15: Dependency Vulnerability Advisory Matcher
// ============================================================================

/**
 * MS9-11: Constant-Time Secret Comparison Utility.
 */
object ConstantTimeCompareEngine {
    fun equalsConstantTime(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].toInt() xor b[i].toInt())
        }
        return diff == 0
    }

    fun equalsConstantTime(a: String, b: String): Boolean =
        equalsConstantTime(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
}

/**
 * MS9-12: Password & Passphrase Strength Estimator.
 */
object PassphraseStrengthEstimator {
    data class StrengthResult(val score: Int, val rating: String, val suggestions: List<String>)

    fun evaluate(passphrase: String): StrengthResult {
        var score = 0
        val tips = mutableListOf<String>()
        if (passphrase.length >= 12) score += 40 else if (passphrase.length >= 8) score += 20 else tips.add("Use at least 12 characters.")
        if (passphrase.any { it.isLowerCase() }) score += 15 else tips.add("Add lowercase letters.")
        if (passphrase.any { it.isUpperCase() }) score += 15 else tips.add("Add uppercase letters.")
        if (passphrase.any { it.isDigit() }) score += 15 else tips.add("Add digits.")
        if (passphrase.any { !it.isLetterOrDigit() }) score += 15 else tips.add("Add symbols.")
        val rating = when {
            score >= 80 -> "STRONG"
            score >= 55 -> "FAIR"
            else -> "WEAK"
        }
        return StrengthResult(score.coerceIn(0, 100), rating, tips)
    }
}

/**
 * MS9-13: Content Security Policy (CSP) Directive Builder.
 */
object CspHeaderBuilderEngine {
    fun buildStrict(scriptNonce: String? = null, connectOrigins: List<String> = emptyList()): String {
        val scriptSrc = if (scriptNonce.isNullOrBlank()) "'self'" else "'self' 'nonce-$scriptNonce'"
        val connectSrc = (listOf("'self'") + connectOrigins).distinct().joinToString(" ")
        return "default-src 'none'; script-src $scriptSrc; style-src 'self'; img-src 'self' data:; connect-src $connectSrc; frame-ancestors 'none'; base-uri 'self'"
    }
}

/**
 * MS9-14: Symlink Escape & Boundary Path Guard.
 */
object PathBoundaryGuardEngine {
    fun resolveSafely(workspaceRoot: File, relativePath: String): File? {
        val rootCanon = runCatching { workspaceRoot.canonicalFile }.getOrNull() ?: return null
        val target = runCatching { File(rootCanon, relativePath).canonicalFile }.getOrNull() ?: return null
        val rootPath = rootCanon.path
        val targetPath = target.path
        return if (targetPath == rootPath || targetPath.startsWith(rootPath + File.separator)) target else null
    }
}

/**
 * MS9-15: Dependency Vulnerability Advisory Matcher.
 */
object AdvisoryMatcherEngine {
    data class Advisory(val cveId: String, val packageName: String, val affectedVersion: String, val severity: String)

    data class MatchedVulnerability(val cveId: String, val packageName: String, val version: String, val severity: String)

    fun match(installed: Map<String, String>, advisories: List<Advisory>): List<MatchedVulnerability> {
        val out = mutableListOf<MatchedVulnerability>()
        for (adv in advisories) {
            val ver = installed[adv.packageName] ?: continue
            if (ver == adv.affectedVersion) {
                out.add(MatchedVulnerability(adv.cveId, adv.packageName, ver, adv.severity))
            }
        }
        return out
    }
}
