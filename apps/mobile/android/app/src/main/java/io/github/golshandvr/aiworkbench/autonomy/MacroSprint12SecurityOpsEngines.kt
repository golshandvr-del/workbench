package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// ============================================================================
// MACRO-SPRINT 12 — GROUP C: Security, Forensics & Operational Safety
// MS12-11: HTTP Redirect Chain & Downgrade Guard
// MS12-12: Sensitive File Location Auditor (assets/res/raw)
// MS12-13: Rate-Limit Burst Cost Guard
// MS12-14: Backup Retention & Rotation Policy Planner
// MS12-15: Zero-Trust Webhook Signature Verifier (HMAC-SHA256)
// ============================================================================

/**
 * MS12-11: HTTP Redirect Chain & Downgrade Guard.
 */
object HttpsDowngradeGuardEngine {
    fun isSafeRedirect(originalUrl: String, redirectUrl: String): Boolean {
        val origHttps = originalUrl.trim().lowercase(Locale.US).startsWith("https://")
        val redirHttps = redirectUrl.trim().lowercase(Locale.US).startsWith("https://")
        return !(origHttps && !redirHttps)
    }
}

/**
 * MS12-12: Sensitive File Location Auditor.
 */
object SensitiveFileLocationAuditor {
    data class ExposedFileAlert(val path: String, val reason: String)

    private val SENSITIVE_EXTS = setOf("jks", "keystore", "pem", "key", "p12", "env")

    fun scanPublicDirs(workspaceDir: File): List<ExposedFileAlert> {
        val alerts = mutableListOf<ExposedFileAlert>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val inPublic = rel.contains("/assets/") || rel.contains("/res/raw/") || rel.startsWith("assets/")
                if (inPublic && (f.extension.lowercase(Locale.US) in SENSITIVE_EXTS || f.name.contains("secret", ignoreCase = true))) {
                    alerts.add(ExposedFileAlert(rel, "Sensitive material inside packaged public asset/raw directory."))
                }
            }
        return alerts
    }
}

/**
 * MS12-13: Rate-Limit Burst Cost Guard.
 */
object BurstSpendGuardEngine {
    data class BurstDecision(val allowed: Boolean, val projectedCycleUsd: Double, val reason: String)

    fun evaluate(projectedCycleUsd: Double, maxPerCycleUsd: Double = 0.50): BurstDecision {
        val ok = projectedCycleUsd <= maxPerCycleUsd
        val msg = if (ok) {
            "Cycle cost (\$${String.format(Locale.US, "%.4f", projectedCycleUsd)}) within per-cycle cap (\$${String.format(Locale.US, "%.2f", maxPerCycleUsd)})."
        } else {
            "BLOCKED: Projected cycle cost (\$${String.format(Locale.US, "%.4f", projectedCycleUsd)}) exceeds per-cycle guard (\$${String.format(Locale.US, "%.2f", maxPerCycleUsd)})."
        }
        return BurstDecision(ok, projectedCycleUsd, msg)
    }
}

/**
 * MS12-14: Backup Retention & Rotation Policy Planner.
 */
object BackupRetentionPlanner {
    data class RetentionPlan(val keepIds: List<String>, val pruneIds: List<String>)

    fun plan(sortedOldestToNewestBackupIds: List<String>, keepLatestCount: Int = 5): RetentionPlan {
        val safeKeep = keepLatestCount.coerceAtLeast(1)
        if (sortedOldestToNewestBackupIds.size <= safeKeep) {
            return RetentionPlan(sortedOldestToNewestBackupIds, emptyList())
        }
        val keep = sortedOldestToNewestBackupIds.takeLast(safeKeep)
        val prune = sortedOldestToNewestBackupIds.dropLast(safeKeep)
        return RetentionPlan(keep, prune)
    }
}

/**
 * MS12-15: Zero-Trust Webhook Signature Verifier (HMAC-SHA256 + constant-time compare).
 */
object WebhookHmacVerifierEngine {
    fun signSha256(payload: String, secret: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val hex = mac.doFinal(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { String.format(Locale.US, "%02x", it) }
        return "sha256=$hex"
    }

    fun verify(payload: String, secret: String, signatureHeader: String): Boolean {
        val expected = signSha256(payload, secret)
        return ConstantTimeCompareEngine.equalsConstantTime(expected, signatureHeader.trim())
    }
}
