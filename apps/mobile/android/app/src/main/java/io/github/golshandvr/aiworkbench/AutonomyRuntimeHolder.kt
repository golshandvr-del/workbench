package io.github.golshandvr.aiworkbench

import android.content.Context
import io.github.golshandvr.aiworkbench.autonomy.AndroidLocalExecutionBackend
import io.github.golshandvr.aiworkbench.autonomy.AutonomousProjectStore
import io.github.golshandvr.aiworkbench.autonomy.GlobalConfigStore
import io.github.golshandvr.aiworkbench.autonomy.LlmGateway
import io.github.golshandvr.aiworkbench.autonomy.LocalGitManager
import io.github.golshandvr.aiworkbench.autonomy.ProjectManagerEngine
import io.github.golshandvr.aiworkbench.autonomy.AdrStore
import io.github.golshandvr.aiworkbench.autonomy.CapabilityRegistryStore
import io.github.golshandvr.aiworkbench.autonomy.HumanAssistanceQueueStore
import io.github.golshandvr.aiworkbench.autonomy.MissionStore
import io.github.golshandvr.aiworkbench.autonomy.ProjectIntelligenceStore
import io.github.golshandvr.aiworkbench.autonomy.UserFacingProblem
import io.github.golshandvr.aiworkbench.autonomy.AgentObservabilityStore
import io.github.golshandvr.aiworkbench.autonomy.BenchmarkStore
import io.github.golshandvr.aiworkbench.autonomy.ModelCatalogStore
import io.github.golshandvr.aiworkbench.autonomy.ModelTestStore
import io.github.golshandvr.aiworkbench.autonomy.SkillRegistryStore
import io.github.golshandvr.aiworkbench.autonomy.GitHubBindingStore
import io.github.golshandvr.aiworkbench.autonomy.OptionalModuleManager
import io.github.golshandvr.aiworkbench.autonomy.RemoteExecutionStore
import io.github.golshandvr.aiworkbench.autonomy.CrossProjectMemoryStore
import io.github.golshandvr.aiworkbench.autonomy.OvernightPolicyStore
import io.github.golshandvr.aiworkbench.autonomy.VerificationStore
import io.github.golshandvr.aiworkbench.autonomy.VisualDiffTimelineStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared runtime coordinator for the Android autonomous platform (ADR-010, upgraded v4.7.0).
 * Tracks active runs, live status messages, and structured runtime problems for guided recovery.
 */
object AutonomyRuntimeHolder {
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val liveStatuses = ConcurrentHashMap<String, String>()
    private val lastProblems = ConcurrentHashMap<String, UserFacingProblem>()
    private val backend = AndroidLocalExecutionBackend()

    fun projectsRoot(context: Context): File = File(context.applicationContext.filesDir, "projects").apply { mkdirs() }

    fun configStore(context: Context): GlobalConfigStore {
        val dir = File(context.applicationContext.filesDir, "autonomy").apply { mkdirs() }
        return GlobalConfigStore(File(dir, "config.json"))
    }

    fun secretVault(context: Context): AndroidSecretVault = AndroidSecretVault(context.applicationContext)

    fun projectStore(context: Context, projectId: String): AutonomousProjectStore =
        AutonomousProjectStore(File(projectsRoot(context), projectId).apply { mkdirs() }, projectId)

    fun capabilityStore(context: Context): CapabilityRegistryStore {
        val dir = File(context.applicationContext.filesDir, "autonomy").apply { mkdirs() }
        return CapabilityRegistryStore(File(dir, "capabilities.json"))
    }

    fun intelligenceStore(context: Context, projectId: String): ProjectIntelligenceStore =
        ProjectIntelligenceStore(File(File(projectsRoot(context), projectId).apply { mkdirs() }, "intelligence_graph.json"), projectId)

    fun adrStore(context: Context, projectId: String): AdrStore =
        AdrStore(File(File(projectsRoot(context), projectId).apply { mkdirs() }, "adrs.json"))

    fun missionStore(context: Context, projectId: String): MissionStore =
        MissionStore(File(File(projectsRoot(context), projectId).apply { mkdirs() }, "missions.json"))

    fun verificationStore(context: Context, projectId: String): VerificationStore =
        VerificationStore(File(File(projectsRoot(context), projectId).apply { mkdirs() }, "verifications.json"))

    fun assistanceStore(context: Context, projectId: String): HumanAssistanceQueueStore =
        HumanAssistanceQueueStore(File(File(projectsRoot(context), projectId).apply { mkdirs() }, "assistance_queue.json"))

    fun modelCatalogStore(context: Context): ModelCatalogStore {
        val dir = File(context.applicationContext.filesDir, "autonomy").apply { mkdirs() }
        return ModelCatalogStore(File(dir, "model_catalog.json"))
    }

    fun modelTestStore(context: Context): ModelTestStore {
        val dir = File(context.applicationContext.filesDir, "autonomy").apply { mkdirs() }
        return ModelTestStore(File(dir, "model_tests.json"))
    }

    fun benchmarkStore(context: Context): BenchmarkStore {
        val dir = File(context.applicationContext.filesDir, "autonomy").apply { mkdirs() }
        return BenchmarkStore(File(dir, "benchmarks.json"))
    }

    fun skillRegistryStore(context: Context): SkillRegistryStore {
        val dir = File(context.applicationContext.filesDir, "autonomy").apply { mkdirs() }
        return SkillRegistryStore(File(dir, "skill_registry.json"))
    }

    fun observabilityStore(context: Context, projectId: String): AgentObservabilityStore =
        AgentObservabilityStore(File(File(projectsRoot(context), projectId).apply { mkdirs() }, "agent_comms.json"))

    fun githubTokenVault(context: Context): TokenVault = TokenVault(context.applicationContext)

    fun moduleManager(context: Context): OptionalModuleManager {
        val dir = File(context.applicationContext.filesDir, "autonomy").apply { mkdirs() }
        return OptionalModuleManager(File(dir, "modules.json"))
    }

    fun githubBindingStore(context: Context, projectId: String): GitHubBindingStore =
        GitHubBindingStore(File(File(projectsRoot(context), projectId).apply { mkdirs() }, "github_binding.json"), projectId)

    fun crossProjectMemoryStore(context: Context): CrossProjectMemoryStore {
        val dir = File(context.applicationContext.filesDir, "autonomy").apply { mkdirs() }
        return CrossProjectMemoryStore(File(dir, "engineering_memory.json"))
    }

    fun overnightPolicyStore(context: Context): OvernightPolicyStore {
        val dir = File(context.applicationContext.filesDir, "autonomy").apply { mkdirs() }
        return OvernightPolicyStore(File(dir, "overnight_sprint.json"))
    }

    fun visualTimelineStore(context: Context, projectId: String): VisualDiffTimelineStore =
        VisualDiffTimelineStore(File(File(projectsRoot(context), projectId).apply { mkdirs() }, "visual_timeline.json"))

    fun remoteExecutionStore(context: Context, projectId: String): RemoteExecutionStore =
        RemoteExecutionStore(File(File(projectsRoot(context), projectId).apply { mkdirs() }, "remote_executions.json"))

    fun gitManager(context: Context, projectId: String): LocalGitManager =
        LocalGitManager(File(projectsRoot(context), projectId).apply { mkdirs() }, backend)

    fun gateway(context: Context): LlmGateway {
        val cfgStore = configStore(context)
        return LlmGateway(
            secrets = secretVault(context),
            onQuotaUpdated = { providerId, quota ->
                cfgStore.update { cfg ->
                    cfg.copy(providers = cfg.providers.map { p -> if (p.id == providerId) p.copy(quota = quota) else p })
                }
            },
        )
    }

    fun localBackend(): AndroidLocalExecutionBackend = backend

    fun engineFor(context: Context, projectId: String): ProjectManagerEngine {
        val pStore = projectStore(context, projectId)
        return ProjectManagerEngine(
            projectStore = pStore,
            configStore = configStore(context),
            gateway = gateway(context),
            backend = backend,
            gitManager = gitManager(context, projectId),
            observabilityStore = observabilityStore(context, projectId),
            githubBindingStore = githubBindingStore(context, projectId),
            remoteExecutionStore = remoteExecutionStore(context, projectId),
            assistanceStore = assistanceStore(context, projectId),
            crossProjectMemoryStore = crossProjectMemoryStore(context),
        )
    }

    fun isRunning(projectId: String): Boolean = cancelFlags.containsKey(projectId)

    fun hasAnyRunning(): Boolean = cancelFlags.isNotEmpty()

    fun liveStatus(projectId: String): String = liveStatuses[projectId].orEmpty()

    fun recordLiveStatus(projectId: String, message: String) {
        liveStatuses[projectId] = message.take(140)
    }

    fun lastProblem(projectId: String): UserFacingProblem? = lastProblems[projectId]

    fun recordLastProblem(projectId: String, problem: UserFacingProblem) {
        lastProblems[projectId] = problem
    }

    fun clearLastProblem(projectId: String) {
        lastProblems.remove(projectId)
    }

    fun tryBeginRun(projectId: String): AtomicBoolean? {
        val flag = AtomicBoolean(false)
        if (cancelFlags.putIfAbsent(projectId, flag) != null) return null
        lastProblems.remove(projectId)
        liveStatuses[projectId] = "Starting autonomous workers…"
        return flag
    }

    fun beginRun(projectId: String): AtomicBoolean {
        val flag = AtomicBoolean(false)
        cancelFlags[projectId] = flag
        lastProblems.remove(projectId)
        liveStatuses[projectId] = "Starting autonomous workers…"
        return flag
    }

    fun cancelProject(projectId: String) {
        val flag = cancelFlags[projectId]
        if (flag != null) {
            flag.set(true)
            liveStatuses[projectId] = "Cancelling active workers…"
        } else {
            liveStatuses.remove(projectId)
        }
        backend.cancelActiveProcess()
    }

    fun endRun(projectId: String) {
        cancelFlags.remove(projectId)
        liveStatuses.remove(projectId)
    }
}
