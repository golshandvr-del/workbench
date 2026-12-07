package io.github.golshandvr.aiworkbench.autonomy

/**
 * Dependency-aware DAG Task Scheduler (ADR-010).
 *
 * Enforces prerequisite ordering, detects dependency cycles, computes transitive
 * downstream impact, prioritizes ready work, bounds parallel worker execution for
 * mobile hardware, enforces retry limits and circuit breakers, and guards against
 * stale attempt writes.
 */
object TaskScheduler {

    /** Returns IDs of any tasks participating in a dependency cycle, or empty if acyclic. */
    fun detectCycles(tasks: List<AutonomousTask>): List<String> {
        val byId = tasks.associateBy { it.id }
        val inDegree = LinkedHashMap<String, Int>()
        val dependents = LinkedHashMap<String, MutableList<String>>()
        for (t in tasks) {
            inDegree[t.id] = 0
            dependents[t.id] = ArrayList()
        }
        for (t in tasks) {
            for (dep in t.dependsOn) {
                if (dep in byId) {
                    inDegree[t.id] = (inDegree[t.id] ?: 0) + 1
                    dependents.getValue(dep).add(t.id)
                }
            }
        }
        val queue = ArrayDeque<String>()
        inDegree.filterValues { it == 0 }.keys.forEach { queue.addLast(it) }
        var visited = 0
        while (queue.isNotEmpty()) {
            val u = queue.removeFirst()
            visited++
            for (v in dependents[u].orEmpty()) {
                val next = (inDegree[v] ?: 0) - 1
                inDegree[v] = next
                if (next == 0) queue.addLast(v)
            }
        }
        return if (visited == tasks.size) emptyList()
        else inDegree.filterValues { it > 0 }.keys.sorted()
    }

    /**
     * Returns all direct and transitive downstream task IDs that depend on [rootTaskId],
     * excluding terminal ACCEPTED/CANCELLED tasks.
     */
    fun findTransitiveDependents(tasks: List<AutonomousTask>, rootTaskId: String): List<String> {
        val result = LinkedHashSet<String>()
        val queue = ArrayDeque<String>()
        queue.addLast(rootTaskId)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (t in tasks) {
                if (t.id == rootTaskId || t.id in result || t.status.isTerminal()) continue
                if (current in t.dependsOn) {
                    result.add(t.id)
                    queue.addLast(t.id)
                }
            }
        }
        return result.toList()
    }

    /** True iff every prerequisite task exists and has reached ACCEPTED status. */
    fun prerequisitesSatisfied(task: AutonomousTask, allTasks: Map<String, AutonomousTask>): Boolean {
        return task.dependsOn.all { depId ->
            val dep = allTasks[depId]
            dep != null && dep.status == WorkerTaskStatus.ACCEPTED
        }
    }

    /** Selects the next batch of ready tasks respecting [maxParallel] and per-agent concurrency. */
    fun selectNextBatch(
        tasks: List<AutonomousTask>,
        agents: Map<String, AgentTemplate>,
        policy: AutonomyPolicy,
        consecutiveFailures: Int,
    ): List<AutonomousTask> {
        if (consecutiveFailures >= policy.circuitBreakerFailures) return emptyList()
        val byId = tasks.associateBy { it.id }
        val activeTasks = tasks.filter { it.status.isActive() }
        val availableSlots = (policy.maxParallelWorkers - activeTasks.size).coerceAtLeast(0)
        if (availableSlots == 0) return emptyList()

        val activeByAgent = activeTasks.groupingBy { it.ownerAgentId }.eachCount().toMutableMap()
        val candidates = tasks
            .filter { it.status in setOf(WorkerTaskStatus.QUEUED, WorkerTaskStatus.DRAFT) }
            .filter { prerequisitesSatisfied(it, byId) }
            .sortedWith(compareByDescending<AutonomousTask> { it.priority }.thenBy { it.id })

        val selected = ArrayList<AutonomousTask>()
        for (task in candidates) {
            if (selected.size >= availableSlots) break
            val agent = agents[task.ownerAgentId]
            if (agent != null && !agent.enabled) continue
            val agentLimit = agent?.maxConcurrency ?: 1
            val currentAgentLoad = activeByAgent[task.ownerAgentId] ?: 0
            if (currentAgentLoad >= agentLimit) continue
            selected.add(task)
            activeByAgent[task.ownerAgentId] = currentAgentLoad + 1
        }
        return selected
    }

    /** Guards against stale worker results overwriting a newer task revision or attempt. */
    fun isAttemptCurrent(currentTask: AutonomousTask, attemptId: String, expectedRevision: Int): Boolean {
        if (currentTask.status.isTerminal() || currentTask.status == WorkerTaskStatus.CANCELLED) return false
        if (currentTask.attemptId.isNotEmpty() && currentTask.attemptId != attemptId) return false
        return currentTask.revision == expectedRevision
    }

    /**
     * Detects QUEUED/DRAFT tasks that cannot make progress because a prerequisite is
     * missing, failed, cancelled, paused, or part of a dependency cycle (including
     * transitive chains). Returns map of taskId -> human-readable blocker reason.
     */
    fun findBlockedByDependencies(tasks: List<AutonomousTask>): Map<String, String> {
        val byId = tasks.associateBy { it.id }
        val cycleIds = detectCycles(tasks).toSet()
        val blocked = LinkedHashMap<String, String>()
        for (t in tasks) {
            if (t.status !in setOf(WorkerTaskStatus.QUEUED, WorkerTaskStatus.DRAFT)) continue
            if (t.id in cycleIds) {
                blocked[t.id] = "Dependency cycle detected involving ${t.id}"
                continue
            }
            for (depId in t.dependsOn) {
                val dep = byId[depId]
                when {
                    dep == null -> {
                        blocked[t.id] = "Missing prerequisite task '$depId'"
                        break
                    }
                    dep.status == WorkerTaskStatus.FAILED -> {
                        blocked[t.id] = "Prerequisite $depId failed"
                        break
                    }
                    dep.status == WorkerTaskStatus.CANCELLED -> {
                        blocked[t.id] = "Prerequisite $depId was cancelled"
                        break
                    }
                    dep.status == WorkerTaskStatus.PAUSED -> {
                        blocked[t.id] = "Prerequisite $depId is paused"
                        break
                    }
                }
            }
        }
        // Transitive propagation: if T5 depends on T4 and T4 is blocked, mark T5 blocked too
        var changed = true
        while (changed) {
            changed = false
            for (t in tasks) {
                if (t.id in blocked || t.status !in setOf(WorkerTaskStatus.QUEUED, WorkerTaskStatus.DRAFT)) continue
                val badDep = t.dependsOn.firstOrNull { it in blocked }
                if (badDep != null) {
                    blocked[t.id] = "Blocked transitively by $badDep (${blocked[badDep]})"
                    changed = true
                }
            }
        }
        return blocked
    }

    /** True if a failed task is eligible for automatic retry under policy and task limits. */
    fun canRetry(task: AutonomousTask, policy: AutonomyPolicy, consecutiveFailures: Int): Boolean {
        if (consecutiveFailures >= policy.circuitBreakerFailures) return false
        val limit = minOf(task.maxRetries, policy.maxRetriesPerTask)
        return task.attemptCount <= limit
    }
}
