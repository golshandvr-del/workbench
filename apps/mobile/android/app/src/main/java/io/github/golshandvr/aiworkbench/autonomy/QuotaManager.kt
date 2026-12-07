package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State

/**
 * Real-time API quota, rate-limit, credit balance, and smart multi-provider failover
 * engine (v4.6.0).
 *
 * Parses standard HTTP rate-limit headers (OpenAI, Groq, Anthropic, OpenRouter, Gemini),
 * OpenRouter 429 JSON `metadata.headers`, and OpenRouter `/auth/key` credit responses.
 */
data class ProviderQuotaStatus(
    val limitRequests: Int? = null,
    val remainingRequests: Int? = null,
    val resetAtEpochMs: Long = 0L,
    val cooldownUntilEpochMs: Long = 0L,
    val creditsRemainingUsd: Double? = null,
    val creditsUsageUsd: Double? = null,
    val isFreeTier: Boolean? = null,
    val requestsToday: Int = 0,
    val tokensToday: Int = 0,
    val lastResetDay: String = "",
    val lastMessage: String = "",
    val updatedAt: String = "",
) {
    fun isInCooldown(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (cooldownUntilEpochMs > nowMs) return true
        if (remainingRequests != null && remainingRequests <= 0 && resetAtEpochMs > nowMs) return true
        return false
    }

    fun effectiveResetMs(): Long = maxOf(cooldownUntilEpochMs, resetAtEpochMs)

    /** True when the provider supplied a real reset header rather than a local 60s fallback cooldown. */
    fun hasProviderResetTime(nowMs: Long = System.currentTimeMillis()): Boolean = resetAtEpochMs > nowMs

    fun skipReason(nowMs: Long = System.currentTimeMillis()): String? {
        if (isInCooldown(nowMs)) {
            val eta = if (hasProviderResetTime(nowMs)) "resets in ${QuotaParser.formatCountdown(resetAtEpochMs, nowMs)}" else "cooling down (~${QuotaParser.formatCountdown(cooldownUntilEpochMs, nowMs)}, provider reset time unknown)"
            return "Rate-limited ($eta)"
        }
        if (creditsRemainingUsd != null && creditsRemainingUsd <= 0.0) {
            return "Insufficient provider credits (\$0.00)"
        }
        return null
    }

    fun healthLabel(nowMs: Long = System.currentTimeMillis()): Pair<String, String> {
        if (isInCooldown(nowMs)) {
            return "COOLDOWN · ${QuotaParser.formatCountdown(effectiveResetMs(), nowMs)}" to "err"
        }
        if (creditsRemainingUsd != null && creditsRemainingUsd <= 0.0) {
            return "NO CREDITS" to "err"
        }
        if (limitRequests != null && limitRequests > 0 && remainingRequests != null) {
            val pct = (remainingRequests * 100) / limitRequests
            if (pct <= 15) return "LOW QUOTA ($remainingRequests/$limitRequests)" to "warn"
            return "QUOTA $remainingRequests/$limitRequests" to "ok"
        }
        if (creditsRemainingUsd != null) {
            return "CREDITS \$${String.format(Locale.US, "%.2f", creditsRemainingUsd)}" to "ok"
        }
        return if (requestsToday > 0) "$requestsToday REQ TODAY" to "ok" else "READY" to "muted"
    }

    fun toMap(): Obj = linkedMapOf(
        "limit_requests" to limitRequests?.toLong(),
        "remaining_requests" to remainingRequests?.toLong(),
        "reset_at_epoch_ms" to resetAtEpochMs,
        "cooldown_until_epoch_ms" to cooldownUntilEpochMs,
        "credits_remaining_usd" to creditsRemainingUsd,
        "credits_usage_usd" to creditsUsageUsd,
        "is_free_tier" to isFreeTier,
        "requests_today" to requestsToday.toLong(),
        "tokens_today" to tokensToday.toLong(),
        "last_reset_day" to lastResetDay,
        "last_message" to lastMessage,
        "updated_at" to updatedAt,
    )

    companion object {
        fun fromMap(m: Obj): ProviderQuotaStatus = ProviderQuotaStatus(
            limitRequests = (m["limit_requests"] as? Number)?.toInt(),
            remainingRequests = (m["remaining_requests"] as? Number)?.toInt(),
            resetAtEpochMs = (m["reset_at_epoch_ms"] as? Number)?.toLong() ?: 0L,
            cooldownUntilEpochMs = (m["cooldown_until_epoch_ms"] as? Number)?.toLong() ?: 0L,
            creditsRemainingUsd = (m["credits_remaining_usd"] as? Number)?.toDouble(),
            creditsUsageUsd = (m["credits_usage_usd"] as? Number)?.toDouble(),
            isFreeTier = m["is_free_tier"] as? Boolean,
            requestsToday = Json.int(m["requests_today"]),
            tokensToday = Json.int(m["tokens_today"]),
            lastResetDay = Json.str(m["last_reset_day"]),
            lastMessage = Json.str(m["last_message"]),
            updatedAt = Json.str(m["updated_at"]),
        )
    }
}

object QuotaParser {
    /** Extracts quota info from HTTP headers AND optional JSON error body (e.g. OpenRouter 429 metadata.headers). */
    fun mergeFromResponse(
        prev: ProviderQuotaStatus,
        httpHeaders: Map<String, String>,
        rawBody: String,
        statusCode: Int,
        tokensUsed: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
    ): ProviderQuotaStatus {
        val headers = LinkedHashMap<String, String>()
        for ((k, v) in httpHeaders) headers[k.lowercase(Locale.US)] = v.trim()

        // Also parse OpenRouter-style JSON error metadata.headers
        if (rawBody.trimStart().startsWith("{")) {
            runCatching {
                val obj = Json.parseObj(rawBody)
                val err = Json.obj(obj["error"])
                val meta = Json.obj(err["metadata"])
                val metaHeaders = Json.obj(meta["headers"])
                for ((k, v) in metaHeaders) {
                    val s = Json.str(v).ifEmpty { v?.toString().orEmpty() }
                    if (s.isNotEmpty()) headers[k.lowercase(Locale.US)] = s.trim()
                }
            }
        }

        val limit = firstInt(
            headers,
            "x-ratelimit-limit",
            "x-ratelimit-limit-requests",
            "anthropic-ratelimit-requests-limit",
        ) ?: prev.limitRequests

        val remaining = firstInt(
            headers,
            "x-ratelimit-remaining",
            "x-ratelimit-remaining-requests",
            "anthropic-ratelimit-requests-remaining",
        ) ?: prev.remainingRequests

        val resetMs = parseResetMs(
            headers["x-ratelimit-reset"]
                ?: headers["x-ratelimit-reset-requests"]
                ?: headers["anthropic-ratelimit-requests-reset"]
                ?: headers["retry-after"],
            nowMs,
        ) ?: prev.resetAtEpochMs

        var cooldown = prev.cooldownUntilEpochMs
        var msg = prev.lastMessage
        if (statusCode == 429) {
            cooldown = if (resetMs > nowMs) resetMs else (nowMs + 60_000L)
            msg = "Rate limited (HTTP 429)"
        } else if (statusCode == 402) {
            cooldown = nowMs + 3_600_000L
            msg = "Insufficient credits (HTTP 402)"
        } else if (statusCode in 200..299) {
            if (cooldown <= nowMs) cooldown = 0L
            msg = "OK"
        }

        val today = State.nowUtc().take(10)
        val sameDay = prev.lastResetDay == today
        val reqsToday = (if (sameDay) prev.requestsToday else 0) + (if (statusCode in 200..299) 1 else 0)
        val toksToday = (if (sameDay) prev.tokensToday else 0) + tokensUsed.coerceAtLeast(0)

        return prev.copy(
            limitRequests = limit,
            remainingRequests = remaining,
            resetAtEpochMs = resetMs,
            cooldownUntilEpochMs = cooldown,
            requestsToday = reqsToday,
            tokensToday = toksToday,
            lastResetDay = today,
            lastMessage = msg,
            updatedAt = State.nowUtc(),
        )
    }

    /** Parses OpenRouter `/api/v1/auth/key` JSON response for credit & free-tier quota details. */
    fun mergeFromOpenRouterKey(prev: ProviderQuotaStatus, body: String): ProviderQuotaStatus {
        return runCatching {
            val obj = Json.parseObj(body)
            val data = Json.obj(obj["data"]).ifEmpty { obj }
            val limitRemaining = (data["limit_remaining"] as? Number)?.toDouble()
            val usage = (data["usage"] as? Number)?.toDouble()
            val isFree = data["is_free_tier"] as? Boolean
            val rl = Json.obj(data["rate_limit"])
            val rlReqs = (rl["requests"] as? Number)?.toInt()
            prev.copy(
                creditsRemainingUsd = limitRemaining ?: prev.creditsRemainingUsd,
                creditsUsageUsd = usage ?: prev.creditsUsageUsd,
                isFreeTier = isFree ?: prev.isFreeTier,
                limitRequests = rlReqs ?: prev.limitRequests,
                updatedAt = State.nowUtc(),
            )
        }.getOrDefault(prev)
    }

    fun isDailyOrHardQuota429(rawBody: String): Boolean {
        val lower = rawBody.lowercase(Locale.US)
        return lower.contains("per-day") || lower.contains("daily") ||
            lower.contains("add 10 credits") || lower.contains("quota exceeded") ||
            lower.contains("insufficient_quota")
    }

    fun formatCountdown(targetEpochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffSec = ((targetEpochMs - nowMs) / 1000L).coerceAtLeast(0L)
        if (diffSec <= 0L) return "ready"
        val hrs = diffSec / 3600L
        val mins = (diffSec % 3600L) / 60L
        val secs = diffSec % 60L
        return when {
            hrs > 0 -> "${hrs}h ${mins}m"
            mins > 0 -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }

    private fun firstInt(map: Map<String, String>, vararg keys: String): Int? {
        for (k in keys) {
            val v = map[k]?.toIntOrNull()
            if (v != null) return v
        }
        return null
    }

    private fun parseResetMs(raw: String?, nowMs: Long): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val num = s.toLongOrNull()
        if (num != null) {
            return when {
                num > 1_000_000_000_000L -> num // epoch ms (e.g. OpenRouter 1796515200000)
                num > 1_000_000_000L -> num * 1000L // epoch seconds
                else -> nowMs + num * 1000L // Retry-After seconds
            }
        }
        // Parse ISO-8601 UTC timestamps (e.g. Anthropic 'anthropic-ratelimit-requests-reset': 2026-12-06T18:30:00Z)
        if (s.contains("T") && (s.endsWith("Z") || s.endsWith("z"))) {
            val cleanIso = s.replace(Regex("\\.\\d+(?=[Zz]$)"), "").uppercase(Locale.US)
            val parsed = runCatching {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
                    .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                    .parse(cleanIso)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        // Parse compact durations like "12s", "5m30s", "2h"
        var addMs = 0L
        Regex("""(\d+)(ms|s|m|h)""").findAll(s.lowercase(Locale.US)).forEach { m ->
            val v = m.groupValues[1].toLongOrNull() ?: 0L
            addMs += when (m.groupValues[2]) {
                "ms" -> v
                "s" -> v * 1000L
                "m" -> v * 60_000L
                "h" -> v * 3_600_000L
                else -> 0L
            }
        }
        return if (addMs > 0L) nowMs + addMs else null
    }
}

/**
 * Selects ordered candidate `(ProviderConnection, ModelProfile)` pairs for smart failover,
 * starting with the preferred profile and falling back to other enabled healthy providers
 * sorted by priority.
 */
object ProviderRouter {
    fun buildCandidates(
        config: GlobalAutonomyConfig,
        preferredProfileId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<Pair<ProviderConnection, ModelProfile>> {
        val providersById = config.providers.filter { it.enabled }.associateBy { it.id }
        val allPairs = config.modelProfiles
            .filter { it.enabled && it.providerId in providersById }
            .map { prof -> providersById.getValue(prof.providerId) to prof }
        if (allPairs.isEmpty()) return emptyList()

        val preferred = allPairs.firstOrNull { it.second.id == preferredProfileId }
        val others = allPairs
            .filterNot { it.second.id == preferred?.second?.id }
            .sortedWith(compareBy<Pair<ProviderConnection, ModelProfile>> { it.first.priority }.thenBy { it.first.name })

        val ordered = if (preferred != null) listOf(preferred) + others else others
        if (!config.autoFailover) return listOf(ordered.first())

        val healthy = ordered.filterNot { it.first.quota.isInCooldown(nowMs) }
        return healthy.ifEmpty { ordered }
    }
}
