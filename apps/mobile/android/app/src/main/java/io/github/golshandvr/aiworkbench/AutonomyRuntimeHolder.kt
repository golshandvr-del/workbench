package io.github.golshandvr.aiworkbench

import android.content.Context
import io.github.golshandvr.aiworkbench.autonomy.AndroidLocalExecutionBackend
import io.github.golshandvr.aiworkbench.autonomy.AutonomousProjectStore
import io.github.golshandvr.aiworkbench.autonomy.GlobalConfigStore
import io.github.golshandvr.aiworkbench.autonomy.LlmGateway
import io.github.golshandvr.aiworkbench.autonomy.LocalGitManager
import io.github.golshandvr.aiworkbench.autonomy.ProjectManagerEngine
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared runtime coordinator for the Android autonomous platform (ADR-010).
 */
object AutonomyRuntimeHolder {
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val backend = AndroidLocalExecutionBackend()

    fun projectsRoot(context: Context): File = File(context.applicationContext.filesDir, "projects").apply { mkdirs() }

    fun configStore(context: Context): GlobalConfigStore {
        val dir = File(context.applicationContext.filesDir, "autonomy").apply { mkdirs() }
        return GlobalConfigStore(File(dir, "config.json"))
    }

    fun secretVault(context: Context): AndroidSecretVault = AndroidSecretVault(context.applicationContext)

    fun projectStore(context: Context, projectId: String): AutonomousProjectStore =
        AutonomousProjectStore(File(projectsRoot(context), projectId).apply { mkdirs() }, projectId)

    fun gitManager(context: Context, projectId: String): LocalGitManager =
        LocalGitManager(File(projectsRoot(context), projectId).apply { mkdirs() }, backend)

    fun gateway(context: Context): LlmGateway = LlmGateway(secretVault(context))

    fun localBackend(): AndroidLocalExecutionBackend = backend

    fun engineFor(context: Context, projectId: String): ProjectManagerEngine {
        val pStore = projectStore(context, projectId)
        return ProjectManagerEngine(
            projectStore = pStore,
            configStore = configStore(context),
            gateway = gateway(context),
            backend = backend,
            gitManager = gitManager(context, projectId),
        )
    }

    fun isRunning(projectId: String): Boolean = cancelFlags.containsKey(projectId)

    fun beginRun(projectId: String): AtomicBoolean {
        val flag = AtomicBoolean(false)
        cancelFlags[projectId] = flag
        return flag
    }

    fun cancelProject(projectId: String) {
        cancelFlags[projectId]?.set(true)
        backend.cancelActiveProcess()
    }

    fun endRun(projectId: String) {
        cancelFlags.remove(projectId)
    }
}
