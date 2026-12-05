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
import io.github.golshandvr.aiworkbench.autonomy.PermissionAction
import java.util.concurrent.Executors

/**
 * Foreground service for durable autonomous multi-agent execution on Android (ADR-010).
 *
 * Displays a persistent notification with live task status and a Stop action so
 * background execution remains visible and resilient under Android Doze limits.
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
            stopSelf()
            return START_NOT_STICKY
        }

        if (projectId.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification(projectId, "Running autonomous agents…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        val approved = intent?.getStringArrayListExtra(EXTRA_APPROVED_ACTIONS).orEmpty()
            .mapNotNull { PermissionAction.parse(it) }.toSet()

        executor.execute {
            val cancelFlag = AutonomyRuntimeHolder.beginRun(projectId)
            try {
                val engine = AutonomyRuntimeHolder.engineFor(this, projectId)
                engine.runAutonomousCycle(approvedActions = approved, cancelFlag = cancelFlag) { ev ->
                    AutonomyRuntimeHolder.recordLiveStatus(projectId, ev.message)
                    updateNotification(projectId, ev.message.take(100))
                }
            } catch (e: Exception) {
                updateNotification(projectId, "Stopped: ${e.message?.take(80) ?: "error"}")
            } finally {
                AutonomyRuntimeHolder.endRun(projectId)
                stopSelf()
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

    private fun updateNotification(projectId: String, text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(projectId, text))
    }

    private fun buildNotification(projectId: String, text: String): Notification {
        val stopIntent = Intent(this, AutonomyForegroundService::class.java).apply {
            action = ACTION_STOP
            putExtra(EXTRA_PROJECT_ID, projectId)
        }
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val stopPending = PendingIntent.getService(this, 1, stopIntent, piFlags)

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
            .addAction(Notification.Action.Builder(null, "Stop", stopPending).build())
            .build()
    }

    companion object {
        const val CHANNEL_ID = "aiwb_autonomy_channel"
        const val NOTIF_ID = 4101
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
