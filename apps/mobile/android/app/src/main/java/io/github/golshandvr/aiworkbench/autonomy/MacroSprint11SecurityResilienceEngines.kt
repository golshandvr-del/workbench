package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.security.SecureRandom
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 11 — GROUP C: Security, Supply-Chain & Data Protection
// MS11-11: API Key Prefix & Provider Auto-Detector
// MS11-12: Secure Random Token & Nonce Generator
// MS11-13: Sensitive File .gitignore Coverage Auditor
// MS11-14: TLS Certificate Pinning Config Validator
// MS11-15: Permission Escalation Diff Watcher
// ============================================================================

/**
 * MS11-11: API Key Prefix & Provider Auto-Detector (never stores raw key).
 */
object ApiKeyProviderDetector {
    fun detectProvider(rawKey: String): String {
        val k = rawKey.trim()
        return when {
            k.startsWith("sk-ant-") -> "Anthropic"
            k.startsWith("sk-or-") -> "OpenRouter"
            k.startsWith("sk-") -> "OpenAI"
            k.startsWith("AIza") -> "Google Gemini"
            k.startsWith("gsk_") -> "Groq"
            k.startsWith("ghp_") || k.startsWith("github_pat_") -> "GitHub"
            else -> "Unknown"
        }
    }
}

/**
 * MS11-12: Secure Random Token & Nonce Generator (Locale.US safe).
 */
object SecureNonceGeneratorEngine {
    private val rng = SecureRandom()

    fun generateHexNonce(byteLength: Int = 16): String {
        val bytes = ByteArray(byteLength.coerceIn(8, 64))
        rng.nextBytes(bytes)
        return bytes.joinToString("") { String.format(Locale.US, "%02x", it) }
    }
}

/**
 * MS11-13: Sensitive File .gitignore Coverage Auditor.
 */
object GitignoreSecurityAuditor {
    data class GitignoreAudit(val hasGitignore: Boolean, val missingPatterns: List<String>, val secure: Boolean)

    private val RECOMMENDED = listOf(".env", "*.jks", "*.keystore", "local.properties", "*.pem")

    fun audit(workspaceDir: File): GitignoreAudit {
        val gi = File(workspaceDir, ".gitignore")
        if (!gi.isFile) return GitignoreAudit(false, RECOMMENDED, false)
        val lines = runCatching { gi.readLines() }.getOrDefault(emptyList()).map { it.trim() }.toSet()
        val missing = RECOMMENDED.filterNot { pat -> lines.any { it == pat || it.endsWith(pat) } }
        return GitignoreAudit(true, missing, missing.isEmpty())
    }
}

/**
 * MS11-14: TLS Certificate Pinning Config Validator.
 */
object TlsPinningConfigValidator {
    data class PinValidation(val valid: Boolean, val errors: List<String>)

    private val PIN_RE = Regex("""^sha256/[A-Za-z0-9+/=]{43,44}$""")

    fun validate(pins: List<String>): PinValidation {
        val errors = mutableListOf<String>()
        if (pins.size < 2) errors.add("Configure at least 2 pins (primary + backup) to prevent rotation lockouts.")
        pins.forEach { p ->
            if (!PIN_RE.matches(p.trim())) errors.add("Invalid SHA-256 SPKI pin format: '$p'.")
        }
        return PinValidation(errors.isEmpty(), errors)
    }
}

/**
 * MS11-15: Permission Escalation Diff Watcher.
 */
object PermissionEscalationWatcher {
    data class EscalationDiff(val addedPermissions: List<String>, val dangerousAdded: List<String>, val requiresSecurityReview: Boolean)

    private val DANGEROUS = setOf(
        "android.permission.CAMERA",
        "android.permission.RECORD_AUDIO",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.READ_CONTACTS",
        "android.permission.READ_SMS",
    )

    fun compare(oldPermissions: Set<String>, newPermissions: Set<String>): EscalationDiff {
        val added = (newPermissions - oldPermissions).sorted()
        val dangerous = added.filter { it in DANGEROUS }
        return EscalationDiff(added, dangerous, dangerous.isNotEmpty())
    }
}
