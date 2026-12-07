package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

/**
 * Macro-Sprint 15 — Mobile-First Reliability & Offline Resilience Engines (MS15-11 .. MS15-15)
 */

// MS15-11: Battery & Thermal-Aware Parallelism Throttler
data class DeviceHealthSignals(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val thermalStatusSevere: Boolean,
    val isMeteredNetwork: Boolean,
)

data class ThrottleRecommendation(
    val recommendedParallelWorkers: Int,
    val pauseBackgroundSync: Boolean,
    val reason: String,
)

object BatteryThermalParallelismThrottler {
    fun recommend(requestedMaxParallel: Int, signals: DeviceHealthSignals): ThrottleRecommendation {
        val base = requestedMaxParallel.coerceIn(1, 4)
        if (signals.thermalStatusSevere) {
            return ThrottleRecommendation(1, true, "Severe thermal state detected; throttled to 1 worker.")
        }
        if (!signals.isCharging && signals.batteryPercent <= 15) {
            return ThrottleRecommendation(1, true, "Low battery (${signals.batteryPercent}%); throttled to 1 worker and paused sync.")
        }
        if (signals.isMeteredNetwork && base > 2) {
            return ThrottleRecommendation(2, false, "Metered network active; capped parallel workers at 2.")
        }
        return ThrottleRecommendation(base, false, "Device power/thermal envelope healthy; full parallelism ($base) permitted.")
    }
}

// MS15-12: Offline Queue & Deferred Sync Orchestrator
data class DeferredSyncIntent(
    val id: String,
    val action: String, // push_branch | trigger_ci | upload_artifact
    val target: String,
    val createdEpochMs: Long,
)

data class SyncReplayPlan(
    val deduplicatedIntents: List<DeferredSyncIntent>,
    val droppedDuplicates: Int,
)

object OfflineDeferredSyncOrchestrator {
    fun buildReplayPlan(intents: List<DeferredSyncIntent>): SyncReplayPlan {
        val sorted = intents.sortedBy { it.createdEpochMs }
        val latestByKey = LinkedHashMap<String, DeferredSyncIntent>()
        for (intent in sorted) {
            latestByKey["${intent.action}|${intent.target}"] = intent
        }
        val deduped = latestByKey.values.toList()
        return SyncReplayPlan(deduped, intents.size - deduped.size)
    }
}

// MS15-13: Incremental Workspace Zip Delta Packager
data class DeltaPackageManifest(
    val changedFiles: List<String>,
    val unchangedCount: Int,
    val savingsPercent: Int,
)

object IncrementalZipDeltaPackager {
    fun computeDelta(
        currentFileHashes: Map<String, String>,
        previousExportHashes: Map<String, String>,
    ): DeltaPackageManifest {
        val changed = currentFileHashes.entries
            .filter { (path, hash) -> previousExportHashes[path] != hash }
            .map { it.key }
            .sorted()
        val unchanged = currentFileHashes.size - changed.size
        val savings = if (currentFileHashes.isEmpty()) 0 else ((unchanged * 100) / currentFileHashes.size).coerceIn(0, 100)
        return DeltaPackageManifest(changed, unchanged, savings)
    }
}

// MS15-14: Storage Footprint & Cache Eviction Planner
data class CacheEntryMeta(
    val path: String,
    val bytes: Long,
    val ageHours: Int,
    val isProtected: Boolean,
)

data class EvictionPlan(
    val evictPaths: List<String>,
    val reclaimableBytes: Long,
)

object StorageCacheEvictionPlanner {
    fun planEviction(entries: List<CacheEntryMeta>, maxCacheBytes: Long): EvictionPlan {
        val total = entries.sumOf { it.bytes }
        if (total <= maxCacheBytes) return EvictionPlan(emptyList(), 0L)
        var excess = total - maxCacheBytes
        val evict = ArrayList<String>()
        var reclaimed = 0L
        val candidates = entries
            .filter { !it.isProtected }
            .sortedWith(compareByDescending<CacheEntryMeta> { it.ageHours }.thenByDescending { it.bytes })
        for (c in candidates) {
            if (excess <= 0L) break
            evict.add(c.path)
            reclaimed += c.bytes
            excess -= c.bytes
        }
        return EvictionPlan(evict, reclaimed)
    }
}

// MS15-15: Deep-Link & Intent Route Validator
data class RouteValidationResult(
    val valid: Boolean,
    val normalizedRoute: String,
    val error: String = "",
)

object DeepLinkRouteValidator {
    private val ALLOWED_ROUTES = setOf("projects", "workspace", "ai_team", "files", "events", "settings", "github")

    fun validate(uri: String): RouteValidationResult {
        val cleaned = uri.trim()
        if (!cleaned.startsWith("aiwb://", ignoreCase = true)) {
            return RouteValidationResult(false, "", "Unsupported URI scheme; expected aiwb://")
        }
        val host = cleaned.substringAfter("://").substringBefore('/').substringBefore('?').lowercase(Locale.US)
        if (host !in ALLOWED_ROUTES) {
            return RouteValidationResult(false, "", "Unknown deep-link route '$host'.")
        }
        if (cleaned.contains("..")) {
            return RouteValidationResult(false, "", "Path traversal sequence blocked in deep-link URI.")
        }
        return RouteValidationResult(true, "aiwb://$host")
    }
}
