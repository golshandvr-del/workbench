package io.github.golshandvr.aiworkbench.autonomy

import kotlin.math.min

// ============================================================================
// MACRO-SPRINT 7 — GROUP A: Runtime Resilience & Distributed Control
// MS7-01: Token-Bucket Rate Limiter for Outbound LLM Calls
// MS7-02: Idempotency Key Ledger for Retried Agent Actions
// MS7-03: Watchdog Heartbeat & Stall Detector
// MS7-04: Graceful Degradation Mode Selector
// MS7-05: Dead-Letter Queue (DLQ) for Permanently Failed Tasks
// ============================================================================

/**
 * MS7-01: Token-Bucket Rate Limiter for Outbound LLM Calls.
 */
class TokenBucketRateLimiter(
    private val capacity: Double = 10.0,
    private val refillPerSecond: Double = 2.0,
    initialNowMs: Long = 0L,
) {
    private var tokens: Double = capacity
    private var lastRefillMs: Long = initialNowMs

    @Synchronized
    fun tryAcquire(cost: Double = 1.0, nowMs: Long): Boolean {
        val elapsedSec = ((nowMs - lastRefillMs).coerceAtLeast(0L)).toDouble() / 1000.0
        tokens = min(capacity, tokens + elapsedSec * refillPerSecond)
        lastRefillMs = nowMs
        if (tokens >= cost) {
            tokens -= cost
            return true
        }
        return false
    }

    @Synchronized
    fun availableTokens(): Double = tokens
}

/**
 * MS7-02: Idempotency Key Ledger for Retried Agent Actions.
 */
class IdempotencyKeyLedger(private val ttlMs: Long = 30 * 60 * 1000L) {
    private val seen = LinkedHashMap<String, Long>()

    @Synchronized
    fun claim(actionKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val iter = seen.entries.iterator()
        while (iter.hasNext()) {
            if (nowMs - iter.next().value > ttlMs) iter.remove()
        }
        if (actionKey in seen) return false
        seen[actionKey] = nowMs
        return true
    }

    @Synchronized
    fun size(): Int = seen.size
}

/**
 * MS7-03: Watchdog Heartbeat & Stall Detector.
 */
object HeartbeatStallDetectorEngine {
    data class WorkerHeartbeat(val workerId: String, val taskId: String, val lastBeatMs: Long)

    fun findStalled(heartbeats: List<WorkerHeartbeat>, nowMs: Long, stallThresholdMs: Long = 120_000L): List<WorkerHeartbeat> =
        heartbeats.filter { (nowMs - it.lastBeatMs) > stallThresholdMs }
}

/**
 * MS7-04: Graceful Degradation Mode Selector.
 */
object GracefulDegradationEngine {
    enum class Mode { FULL, ECONOMY, OFFLINE_READONLY }

    data class ModeDecision(val mode: Mode, val reason: String)

    fun selectMode(networkOnline: Boolean, healthyProviders: Int, remainingBudgetUsd: Double): ModeDecision = when {
        !networkOnline || healthyProviders <= 0 ->
            ModeDecision(Mode.OFFLINE_READONLY, "Offline or 0 healthy providers — switched to local read-only/audit mode.")
        remainingBudgetUsd < 0.10 || healthyProviders == 1 ->
            ModeDecision(Mode.ECONOMY, "Low remaining budget or single provider — switched to Economy Mode.")
        else ->
            ModeDecision(Mode.FULL, "Healthy multi-provider pool and sufficient budget — Full Autonomy enabled.")
    }
}

/**
 * MS7-05: Dead-Letter Queue (DLQ) for Permanently Failed Tasks.
 */
class TaskDeadLetterQueueEngine {
    data class DeadLetterEntry(val taskId: String, val title: String, val lastError: String, val attempts: Int)

    private val entries = linkedMapOf<String, DeadLetterEntry>()

    @Synchronized
    fun quarantine(task: AutonomousTask) {
        entries[task.id] = DeadLetterEntry(task.id, task.title, task.lastError, task.attemptCount)
    }

    @Synchronized
    fun replay(taskId: String): DeadLetterEntry? = entries.remove(taskId)

    @Synchronized
    fun listAll(): List<DeadLetterEntry> = entries.values.toList()
}
