package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 13 — GROUP C: Security, Supply-Chain & Governance
// MS13-11: Command-Injection Metacharacter Guard
// MS13-12: OAuth Scope Least-Privilege Auditor
// MS13-13: Secret Rotation Age & Expiry Reminder Engine
// MS13-14: Deterministic Redacted Crash-Report Packager
// MS13-15: Zero-Trust Config Diff Approval Gate
// ============================================================================

/**
 * MS13-11: Command-Injection Metacharacter Guard.
 */
object ShellInjectionGuardEngine {
    data class GuardCheck(val safe: Boolean, val blockedToken: String?)

    private val DANGEROUS = listOf(";", "&&", "||", "`", "$(", "|", "\n", "\r")

    fun checkArgument(untrustedArg: String): GuardCheck {
        val hit = DANGEROUS.firstOrNull { untrustedArg.contains(it) }
        return GuardCheck(hit == null, hit)
    }
}

/**
 * MS13-12: OAuth Scope Least-Privilege Auditor.
 */
object OAuthScopeAuditorEngine {
    data class ScopeAudit(val overbroadScopes: List<String>, val leastPrivilege: Boolean)

    private val OVERBROAD = setOf("admin:org", "delete_repo", "admin:repo_hook", "write:public_key", "site_admin")

    fun audit(grantedScopes: Set<String>): ScopeAudit {
        val hits = grantedScopes.map { it.trim().lowercase(Locale.US) }.filter { it in OVERBROAD }.sorted()
        return ScopeAudit(hits, hits.isEmpty())
    }
}

/**
 * MS13-13: Secret Rotation Age & Expiry Reminder Engine.
 */
object SecretRotationTrackerEngine {
    data class SecretMeta(val name: String, val createdAtEpochDays: Long)

    fun findDueForRotation(secrets: List<SecretMeta>, todayEpochDays: Long, maxAgeDays: Long = 90L): List<SecretMeta> =
        secrets.filter { (todayEpochDays - it.createdAtEpochDays) >= maxAgeDays }
}

/**
 * MS13-14: Deterministic Redacted Crash-Report Packager.
 */
object RedactedCrashPackagerEngine {
    fun packageCrash(appVersion: String, rawStackTrace: String): String {
        val step1 = SecretRedactionPipeline.sanitize(rawStackTrace)
        val step2 = PromptPiiPreSendGuard.redact(step1).sanitizedPrompt
        return buildString {
            appendLine("## Redacted Crash Report (v$appVersion)")
            appendLine("```")
            appendLine(step2.take(2500))
            appendLine("```")
        }.trim()
    }
}

/**
 * MS13-15: Zero-Trust Config Diff Approval Gate.
 */
object ConfigDiffApprovalGate {
    private val SENSITIVE_KEYS = setOf("base_url", "max_budget_usd", "allowed_paths", "auto_failover", "autonomy_level")

    fun requiresHumanApproval(changedKeys: Set<String>): Boolean =
        changedKeys.any { it.trim().lowercase(Locale.US) in SENSITIVE_KEYS }
}
