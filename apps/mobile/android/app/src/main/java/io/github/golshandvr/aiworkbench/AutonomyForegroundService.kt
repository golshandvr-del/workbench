package io.github.golshandvr.aiworkbench

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import io.github.golshandvr.aiworkbench.autonomy.ExecutionEvent
import io.github.golshandvr.aiworkbench.autonomy.PermissionAction
import io.github.golshandvr.aiworkbench.autonomy.ProblemClassifier
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Foreground service for durable autonomous multi-agent execution on Android (ADR-010, v4.7.0).
 *
 * Displays a persistent notification with live task status and a Stop action, persists
 * classified runtime errors into project state + [AutonomyRuntimeHolder], and posts a
 * tappable completion/recovery notification so failures are never silent.
 */
class AutonomyForegroundService : Service() {
    private val executor = Executors.newSingleThreadExecutor()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_RUN
        val projectId = intent?.getStringExtra(EXTRA_PROJECT_ID).orEmpty()

        if (action == ACTION_STOP) {
            if (projectId.isNotEmpty()) AutonomyRuntimeHolder.cancelProject(projectId)
            if (!AutonomyRuntimeHolder.hasAnyRunning()) stopSelf()
            return START_NOT_STICKY
        }

        if (projectId.isEmpty()) {
            if (!AutonomyRuntimeHolder.hasAnyRunning()) stopSelf()
            return START_NOT_STICKY
        }
        val cancelFlag = AutonomyRuntimeHolder.tryBeginRun(projectId)
        if (cancelFlag == null) {
            return START_NOT_STICKY
        }

        val notification = buildOngoingNotification(projectId, "Running autonomous agents…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        val approved = intent?.getStringArrayListExtra(EXTRA_APPROVED_ACTIONS).orEmpty()
            .mapNotNull { PermissionAction.parse(it) }.toSet()

        executor.execute {
            try {
                val engine = AutonomyRuntimeHolder.engineFor(this, projectId)
                val summary = engine.runAutonomousCycle(approvedActions = approved, cancelFlag = cancelFlag) { ev ->
                    AutonomyRuntimeHolder.recordLiveStatus(projectId, ev.message)
                    updateOngoingNotification(projectId, ev.message.take(100))
                }
                val resultText = when {
                    summary.waitingApprovals.isNotEmpty() ->
                        "Paused: ${summary.waitingApprovals.size} approval(s) needed — tap to review"
                    summary.failedTasks.isNotEmpty() ->
                        "Stopped with ${summary.failedTasks.size} issue(s) — tap for guided recovery"
                    summary.completedTasks.isNotEmpty() ->
                        "Completed ${summary.completedTasks.size} task(s) (${summary.mergedFiles.size} files) — tap to inspect"
                    else -> null
                }
                if (resultText != null) postResultNotification(projectId, resultText)
            } catch (e: Exception) {
                val cfg = AutonomyRuntimeHolder.configStore(this).load()
                val resetMs = cfg.providers.filter { it.enabled }.minOfOrNull { it.quota.effectiveResetMs() } ?: 0L
                val problem = ProblemClassifier.fromThrowable(
                    error = e,
                    attemptedAction = "Run autonomous workers for $projectId",
                    projectId = projectId,
                    quotaResetMs = resetMs,
                )
                AutonomyRuntimeHolder.recordLastProblem(projectId, problem)
                runCatching {
                    AutonomyRuntimeHolder.projectStore(this, projectId).update { cur ->
                        cur.copy(
                            events = cur.events + ExecutionEvent(
                                id = "EVT-${UUID.randomUUID().toString().take(8)}",
                                projectId = projectId,
                                agentId = "project-manager",
                                type = "error",
                                message = "[${problem.code}] ${problem.title}: ${problem.blockerReason.take(120)}",
                            ),
                        )
                    }
                }
                postResultNotification(projectId, "${problem.title} — tap to fix")
            } finally {
                AutonomyRuntimeHolder.endRun(projectId)
                if (!AutonomyRuntimeHolder.hasAnyRunning()) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Autonomous Agents", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Active AI Workbench autonomous development tasks"
                    },
                )
            }
        }
    }

    private fun updateOngoingNotification(projectId: String, text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildOngoingNotification(projectId, text))
    }

    private fun postResultNotification(projectId: String, text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = Intent(this, ProjectWorkspaceActivity::class.java).apply {
            putExtra(ProjectWorkspaceActivity.EXTRA_PROJECT_ID, projectId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openPending = PendingIntent.getActivity(this, projectId.hashCode(), openIntent, piFlags)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val n = builder
            .setContentTitle("AI Workbench — $projectId")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_launcher)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
        nm.notify(NOTIF_RESULT_ID, n)
    }

    private fun buildOngoingNotification(projectId: String, text: String): Notification {
        val stopIntent = Intent(this, AutonomyForegroundService::class.java).apply {
            action = ACTION_STOP
            putExtra(EXTRA_PROJECT_ID, projectId)
        }
        val openIntent = Intent(this, ProjectWorkspaceActivity::class.java).apply {
            putExtra(ProjectWorkspaceActivity.EXTRA_PROJECT_ID, projectId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stopPending = PendingIntent.getService(this, 1, stopIntent, piFlags)
        val openPending = PendingIntent.getActivity(this, 2, openIntent, piFlags)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("AI Workbench — $projectId")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_launcher)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(Notification.Action.Builder(null, "Stop", stopPending).build())
            .build()
    }

    companion object {
        const val CHANNEL_ID = "aiwb_autonomy_channel"
        const val NOTIF_ID = 4101
        const val NOTIF_RESULT_ID = 4102
        const val ACTION_RUN = "io.github.golshandvr.aiworkbench.ACTION_RUN_AUTONOMY"
        const val ACTION_STOP = "io.github.golshandvr.aiworkbench.ACTION_STOP_AUTONOMY"
        const val EXTRA_PROJECT_ID = "project_id"
        const val EXTRA_APPROVED_ACTIONS = "approved_actions"

        fun start(context: Context, projectId: String, approvedActions: Set<PermissionAction> = emptySet()) {
            val intent = Intent(context, AutonomyForegroundService::class.java).apply {
                action = ACTION_RUN
                putExtra(EXTRA_PROJECT_ID, projectId)
                putStringArrayListExtra(EXTRA_APPROVED_ACTIONS, ArrayList(approvedActions.map { it.wire }))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
