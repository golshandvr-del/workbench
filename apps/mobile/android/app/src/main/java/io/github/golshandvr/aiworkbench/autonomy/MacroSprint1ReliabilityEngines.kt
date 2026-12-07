package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.security.MessageDigest
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 1 — GROUP C: Resilience, Security, Performance & Data Safety
// MS1-11: Pre-Flight Workspace Snapshot & 1-Tap Rollback Guard
// MS1-12: PII & Privacy Compliance Scanner
// MS1-13: Performance Budget & APK/Bundle Size Estimator
// MS1-14: Deterministic Prompt & Output Cache
// MS1-15: Multi-Language i18n & RTL Completeness Auditor
// ============================================================================

/**
 * MS1-11: Pre-Flight Workspace Snapshot & 1-Tap Rollback Guard.
 */
object SnapshotRollbackGuard {
    data class WorkspaceSnapshot(
        val id: String,
        val createdAtMs: Long,
        val files: Map<String, ByteArray>,
        val hashes: Map<String, String>,
    )

    data class RollbackSummary(
        val restoredFiles: List<String>,
        val deletedExtraFiles: List<String>,
    )

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { String.format(Locale.US, "%02x", it) }

    fun capture(workspaceDir: File, targetPaths: List<String>? = null): WorkspaceSnapshot {
        val data = linkedMapOf<String, ByteArray>()
        val hashes = linkedMapOf<String, String>()
        val candidates = if (targetPaths != null) {
            targetPaths.map { File(workspaceDir, it) }.filter { it.isFile }
        } else {
            workspaceDir.walkTopDown().filter { it.isFile && !it.path.contains(".git") && it.length() < 2_000_000 }.toList()
        }
        for (f in candidates) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            val bytes = f.readBytes()
            data[rel] = bytes
            hashes[rel] = sha256(bytes)
        }
        return WorkspaceSnapshot("snap_${System.currentTimeMillis()}", System.currentTimeMillis(), data, hashes)
    }

    fun rollback(workspaceDir: File, snapshot: WorkspaceSnapshot, deleteNewFiles: Boolean = false): RollbackSummary {
        val restored = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        for ((rel, origBytes) in snapshot.files) {
            val target = File(workspaceDir, rel)
            val currentHash = if (target.isFile) sha256(target.readBytes()) else ""
            if (currentHash != snapshot.hashes[rel]) {
                target.parentFile?.mkdirs()
                target.writeBytes(origBytes)
                restored.add(rel)
            }
        }
        if (deleteNewFiles) {
            workspaceDir.walkTopDown()
                .filter { it.isFile && !it.path.contains(".git") }
                .forEach { f ->
                    val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                    if (rel !in snapshot.files) {
                        if (f.delete()) deleted.add(rel)
                    }
                }
        }
        return RollbackSummary(restored, deleted)
    }
}

/**
 * MS1-12: PII & Privacy Compliance Scanner.
 */
object PrivacyComplianceScanner {
    data class PrivacyFinding(
        val file: String,
        val category: String,
        val severity: String,
        val lineNumber: Int,
        val preview: String,
    )

    data class PrivacyReport(
        val scannedFiles: Int,
        val findings: List<PrivacyFinding>,
        val compliant: Boolean,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## PII & Privacy Compliance Audit")
            appendLine("- **Files Scanned:** $scannedFiles")
            appendLine("- **Status:** ${if (compliant) "PASS (No unmasked PII found)" else "ATTENTION (${findings.size} finding(s))"}")
            findings.take(10).forEach { f ->
                appendLine("- **[${f.severity}]** `${f.file}:${f.lineNumber}` (${f.category}): ${f.preview}")
            }
        }
    }

    private val EMAIL_RE = Regex("""[A-Za-z0-9._%+-]+@(?!example\.com|test\.local)[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val SSN_RE = Regex("""\b\d{3}-\d{2}-\d{4}\b""")
    private val CARD_RE = Regex("""\b(?:4\d{3}|5[1-5]\d{2})[- ]?\d{4}[- ]?\d{4}[- ]?\d{4}\b""")
    private val PHONE_RE = Regex("""\b(?:\+1|0098|\+98)[- ]?\d{3}[- ]?\d{3}[- ]?\d{4}\b""")

    fun scan(workspaceDir: File): PrivacyReport {
        val files = workspaceDir.walkTopDown()
            .filter { it.isFile && it.length() < 512_000 && !it.path.contains(".git") && !it.path.contains("/build/") }
            .toList()
        val findings = mutableListOf<PrivacyFinding>()
        for (f in files) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                if (CARD_RE.containsMatchIn(line)) {
                    findings.add(PrivacyFinding(rel, "PAYMENT_CARD_PAN", "HIGH", idx + 1, "Potential unmasked payment card number"))
                }
                if (SSN_RE.containsMatchIn(line)) {
                    findings.add(PrivacyFinding(rel, "GOV_ID_SSN", "HIGH", idx + 1, "Potential unmasked SSN/ID pattern"))
                }
                if (EMAIL_RE.containsMatchIn(line)) {
                    findings.add(PrivacyFinding(rel, "PERSONAL_EMAIL", "MEDIUM", idx + 1, "Hardcoded non-example email address"))
                }
                if (PHONE_RE.containsMatchIn(line)) {
                    findings.add(PrivacyFinding(rel, "PHONE_NUMBER", "MEDIUM", idx + 1, "Hardcoded international phone number"))
                }
            }
        }
        return PrivacyReport(files.size, findings, findings.none { it.severity == "HIGH" })
    }
}

/**
 * MS1-13: Performance Budget & APK/Bundle Size Estimator.
 */
object PerformanceBudgetEngine {
    data class OversizedAsset(
        val path: String,
        val sizeKb: Long,
        val recommendation: String,
    )

    data class BudgetReport(
        val totalSizeKb: Long,
        val budgetKb: Long,
        val withinBudget: Boolean,
        val oversizedAssets: List<OversizedAsset>,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## Performance & Size Budget Report")
            appendLine("- **Estimated Workspace Payload:** $totalSizeKb KB / $budgetKb KB (${if (withinBudget) "WITHIN BUDGET" else "OVER BUDGET"})")
            if (oversizedAssets.isEmpty()) {
                appendLine("- No oversized assets detected.")
            } else {
                oversizedAssets.take(8).forEach {
                    appendLine("- `${it.path}` (${it.sizeKb} KB): ${it.recommendation}")
                }
            }
        }
    }

    fun evaluate(workspaceDir: File, budgetKb: Long = 10_240L, singleAssetLimitKb: Long = 500L): BudgetReport {
        var totalBytes = 0L
        val oversized = mutableListOf<OversizedAsset>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && !it.path.contains(".git") && !it.path.contains("/build/") }
            .forEach { f ->
                val len = f.length()
                totalBytes += len
                val kb = len / 1024L
                if (kb >= singleAssetLimitKb) {
                    val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                    val tip = when (f.extension.lowercase(Locale.US)) {
                        "png", "jpg", "jpeg" -> "Convert to WebP or downscale resolution."
                        "json", "csv" -> "Compress or lazy-load dataset."
                        else -> "Consider splitting or externalizing large binary."
                    }
                    oversized.add(OversizedAsset(rel, kb, tip))
                }
            }
        val totalKb = totalBytes / 1024L
        return BudgetReport(totalKb, budgetKb, totalKb <= budgetKb, oversized.sortedByDescending { it.sizeKb })
    }
}

/**
 * MS1-14: Deterministic Prompt & Output Cache (Bounded TTL LRU).
 */
class LlmResponseCacheEngine(
    private val maxEntries: Int = 64,
    private val ttlMs: Long = 15 * 60 * 1000L,
) {
    private data class CacheEntry(val response: String, val storedAtMs: Long)

    private val entries = LinkedHashMap<String, CacheEntry>(32, 0.75f, true)
    private var hits = 0
    private var misses = 0

    @Synchronized
    fun cacheKey(modelId: String, systemPrompt: String, userPrompt: String): String {
        val raw = "$modelId\u0000$systemPrompt\u0000$userPrompt".toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    @Synchronized
    fun get(key: String, nowMs: Long = System.currentTimeMillis()): String? {
        val entry = entries[key]
        if (entry == null || (nowMs - entry.storedAtMs) > ttlMs) {
            if (entry != null) entries.remove(key)
            misses++
            return null
        }
        hits++
        return entry.response
    }

    @Synchronized
    fun put(key: String, response: String, nowMs: Long = System.currentTimeMillis()) {
        entries[key] = CacheEntry(response, nowMs)
        while (entries.size > maxEntries) {
            val eldest = entries.entries.iterator().next().key
            entries.remove(eldest)
        }
    }

    @Synchronized
    fun stats(): Map<String, Int> = mapOf("size" to entries.size, "hits" to hits, "misses" to misses)
}

/**
 * MS1-15: Multi-Language i18n & RTL Completeness Auditor.
 */
object I18nRtlAuditorEngine {
    data class I18nAuditReport(
        val defaultKeysCount: Int,
        val missingTranslations: Map<String, List<String>>,
        val rtlLayoutWarnings: List<String>,
        val score: Int,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## i18n & RTL Readiness Audit")
            appendLine("- **Base String Keys:** $defaultKeysCount | **Score:** $score / 100")
            if (missingTranslations.isEmpty()) {
                appendLine("- All detected locale files are complete.")
            } else {
                missingTranslations.forEach { (loc, keys) ->
                    appendLine("- Locale `$loc`: missing ${keys.size} key(s) (${keys.take(5).joinToString(", ")})")
                }
            }
            if (rtlLayoutWarnings.isNotEmpty()) {
                appendLine("- **RTL Layout Warnings (${rtlLayoutWarnings.size}):** ${rtlLayoutWarnings.take(5).joinToString("; ")}")
            }
        }
    }

    private val STRING_KEY_RE = Regex("""<string\s+name="([^"]+)"""")
    private val NON_RTL_ATTR_RE = Regex("""android:(?:layout_marginLeft|layout_marginRight|paddingLeft|paddingRight|layout_alignParentLeft|layout_alignParentRight)=""")

    fun audit(workspaceDir: File): I18nAuditReport {
        val resDirs = workspaceDir.walkTopDown().filter { it.isDirectory && it.name == "res" && !it.path.contains("/build/") }.toList()
        val defaultKeys = linkedSetOf<String>()
        val localeKeys = linkedMapOf<String, MutableSet<String>>()
        val rtlWarnings = mutableListOf<String>()

        for (res in resDirs) {
            val baseStrings = File(res, "values/strings.xml")
            if (baseStrings.isFile) {
                STRING_KEY_RE.findAll(baseStrings.readText()).forEach { defaultKeys.add(it.groupValues[1]) }
            }
            res.listFiles().orEmpty()
                .filter { it.isDirectory && it.name.startsWith("values-") }
                .forEach { vDir ->
                    val sFile = File(vDir, "strings.xml")
                    if (sFile.isFile) {
                        val set = localeKeys.getOrPut(vDir.name) { linkedSetOf() }
                        STRING_KEY_RE.findAll(sFile.readText()).forEach { set.add(it.groupValues[1]) }
                    }
                }
            val layoutDir = File(res, "layout")
            layoutDir.listFiles().orEmpty().filter { it.isFile && it.extension == "xml" }.forEach { lf ->
                val hits = NON_RTL_ATTR_RE.findAll(lf.readText()).count()
                if (hits > 0) {
                    rtlWarnings.add("${lf.name} uses $hits Left/Right attr(s) instead of Start/End")
                }
            }
        }

        val missing = linkedMapOf<String, List<String>>()
        for ((loc, keys) in localeKeys) {
            val diff = defaultKeys.filter { it !in keys }
            if (diff.isNotEmpty()) missing[loc] = diff
        }
        val penalty = (missing.values.sumOf { it.size } * 2 + rtlWarnings.size * 5).coerceAtMost(100)
        return I18nAuditReport(defaultKeys.size, missing, rtlWarnings, (100 - penalty).coerceAtLeast(0))
    }
}
