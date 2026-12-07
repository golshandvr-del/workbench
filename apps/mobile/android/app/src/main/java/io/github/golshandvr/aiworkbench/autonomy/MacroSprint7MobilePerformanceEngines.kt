package io.github.golshandvr.aiworkbench.autonomy

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.GZIPOutputStream

// ============================================================================
// MACRO-SPRINT 7 — GROUP C: Mobile Performance & Battery Intelligence
// MS7-11: Battery-Aware Background Sprint Throttler
// MS7-12: Memory Pressure & Cache Eviction Advisor
// MS7-13: Drawable & Bitmap Resolution Density Auditor
// MS7-14: Cold-Start Initialization Budget Checker
// MS7-15: Offline Payload Compression Ratio Estimator
// ============================================================================

/**
 * MS7-11: Battery-Aware Background Sprint Throttler.
 */
object BatterySprintThrottlerEngine {
    data class ThrottlePlan(val allowBackgroundSprint: Boolean, val maxWorkers: Int, val reason: String)

    fun evaluate(batteryPercent: Int, isCharging: Boolean, thermalHigh: Boolean): ThrottlePlan = when {
        thermalHigh -> ThrottlePlan(false, 1, "Device thermal throttling active — pause heavy background sprints.")
        !isCharging && batteryPercent < 20 -> ThrottlePlan(false, 1, "Battery below 20% and unplugged — deferring autonomous sprint.")
        !isCharging && batteryPercent < 50 -> ThrottlePlan(true, 1, "Moderate battery ($batteryPercent%) — capping background sprint to 1 worker.")
        else -> ThrottlePlan(true, 3, "Power state healthy (battery=$batteryPercent%, charging=$isCharging) — full concurrency allowed.")
    }
}

/**
 * MS7-12: Memory Pressure & Cache Eviction Advisor.
 */
object MemoryPressureAdvisorEngine {
    enum class TrimLevel { NONE, TRIM_MODERATE, TRIM_CRITICAL }

    data class MemoryAdvice(val usedPercent: Double, val trimLevel: TrimLevel)

    fun advise(usedMb: Long, maxMb: Long): MemoryAdvice {
        val safeMax = maxMb.coerceAtLeast(1L)
        val pct = (usedMb.toDouble() / safeMax.toDouble()) * 100.0
        val level = when {
            pct >= 85.0 -> TrimLevel.TRIM_CRITICAL
            pct >= 70.0 -> TrimLevel.TRIM_MODERATE
            else -> TrimLevel.NONE
        }
        return MemoryAdvice(pct, level)
    }
}

/**
 * MS7-13: Drawable & Bitmap Resolution Density Auditor.
 */
object ImageResolutionAuditorEngine {
    data class HeavyImageAsset(val path: String, val fileKb: Long)

    fun scan(workspaceDir: File, maxKb: Long = 300L): List<HeavyImageAsset> =
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase(Locale.US) in setOf("png", "jpg", "jpeg", "webp") && !it.path.contains("/build/") }
            .filter { (it.length() / 1024L) > maxKb }
            .map { HeavyImageAsset(it.relativeTo(workspaceDir).path.replace('\\', '/'), it.length() / 1024L) }
            .sortedByDescending { it.fileKb }
            .toList()
}

/**
 * MS7-14: Cold-Start Initialization Budget Checker.
 */
object StartupBudgetCheckerEngine {
    data class StartupAudit(val totalMs: Long, val budgetMs: Long, val withinBudget: Boolean, val slowestPhase: String?)

    fun evaluate(phaseDurationsMs: Map<String, Long>, budgetMs: Long = 500L): StartupAudit {
        val total = phaseDurationsMs.values.sum()
        val slowest = phaseDurationsMs.entries.maxByOrNull { it.value }?.key
        return StartupAudit(total, budgetMs, total <= budgetMs, slowest)
    }
}

/**
 * MS7-15: Offline Payload Compression Ratio Estimator (GZIP).
 */
object PayloadCompressionEstimator {
    data class CompressionStats(val rawBytes: Int, val compressedBytes: Int, val savingsPercent: Double)

    fun estimate(text: String): CompressionStats {
        val raw = text.toByteArray(Charsets.UTF_8)
        if (raw.isEmpty()) return CompressionStats(0, 0, 0.0)
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(raw) }
        val compLen = baos.size()
        val savings = ((raw.size - compLen).toDouble() / raw.size.toDouble()) * 100.0
        return CompressionStats(raw.size, compLen, savings)
    }
}
