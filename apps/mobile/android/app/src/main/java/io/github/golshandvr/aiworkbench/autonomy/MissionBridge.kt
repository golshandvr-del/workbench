package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.MissionModel
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State

/**
 * Bridges [ProjectAutonomousState] into the shared Workbench [MissionModel]
 * so `MissionMapView` renders live autonomous AI worker lanes, task status circles
 * (done/active/blocked/needs_decision/idle), and dependency waves natively on Android.
 */
object AutonomyMissionBridge {
    fun buildMissionModel(state: ProjectAutonomousState, config: GlobalAutonomyConfig): Obj {
        val v2 = State.empty(state.projectId)
        val agents = State.coll(v2, "agents")
        val tasks = State.coll(v2, "tasks")
        val milestones = State.coll(v2, "milestones")
        val versions = State.coll(v2, "versions")

        // Map referenced worker templates into V2 agents
        val usedAgentIds = state.tasks.map { it.ownerAgentId }.distinct()
        val templates = config.agentTemplates.associateBy { it.id }
        usedAgentIds.forEachIndexed { idx, id ->
            val tpl = templates[id]
            val v2Id = "agent-${idx + 1}"
            agents[v2Id] = linkedMapOf<String, Any?>(
                "agent_id" to v2Id,
                "name" to (tpl?.name ?: id),
                "role" to (tpl?.role ?: "developer"),
                "enabled" to (tpl?.enabled ?: true),
            )
        }
        val agentIdMap = usedAgentIds.mapIndexed { idx, id -> id to "agent-${idx + 1}" }.toMap()

        val taskIds = ArrayList<Any?>()
        for (t in state.tasks) {
            val v2Status = when (t.status) {
                WorkerTaskStatus.ACCEPTED, WorkerTaskStatus.COMPLETED -> "done"
                WorkerTaskStatus.RUNNING, WorkerTaskStatus.STARTING, WorkerTaskStatus.UNDER_REVIEW -> "in_progress"
                WorkerTaskStatus.WAITING_INPUT -> "needs_decision"
                WorkerTaskStatus.FAILED, WorkerTaskStatus.PAUSED, WorkerTaskStatus.PAUSING -> "blocked"
                WorkerTaskStatus.CANCELLED, WorkerTaskStatus.CANCELLING -> "cancelled"
                WorkerTaskStatus.DRAFT, WorkerTaskStatus.QUEUED, WorkerTaskStatus.REJECTED -> "ready"
            }
            tasks[t.id] = linkedMapOf<String, Any?>(
                "task_id" to t.id,
                "title" to t.title,
                "status" to v2Status,
                "owner_agent_id" to (agentIdMap[t.ownerAgentId] ?: "agent-1"),
                "depends_on" to ArrayList<Any?>(t.dependsOn),
                "blocked_reason" to t.lastError,
            )
            taskIds.add(t.id)
        }

        if (taskIds.isNotEmpty()) {
            milestones["MS-0001"] = linkedMapOf<String, Any?>(
                "milestone_id" to "MS-0001",
                "title" to (state.spec.title.ifBlank { state.projectId }),
                "task_ids" to taskIds,
                "status" to if (state.tasks.all { it.status == WorkerTaskStatus.ACCEPTED }) "accepted" else "in_progress",
            )
            versions["VER-0001"] = linkedMapOf<String, Any?>(
                "version_id" to "VER-0001",
                "label" to "v1.0",
                "milestone_ids" to listOf("MS-0001"),
                "status" to "planned",
            )
        }
        return MissionModel.build(v2)
    }
}
